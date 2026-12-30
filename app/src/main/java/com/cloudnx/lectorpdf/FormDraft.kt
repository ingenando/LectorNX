package com.cloudnx.lectorpdf

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin JSON codec for AcroForm field drafts (`Map<String, List<String>>`).
 * Produces and parses the same `{"field":["v1","v2"]}` representation previously
 * written with `org.json.JSONObject`, so existing Room `documents.formData` rows
 * remain 100% compatible while remaining directly testable on JVM.
 */
internal object FormDraftCodec {
    fun encode(fields: Map<String, List<String>>): String {
        if (fields.isEmpty()) return "{}"
        return buildString {
            append('{')
            var firstField = true
            for ((name, values) in fields) {
                if (!firstField) append(',')
                firstField = false
                appendJsonString(name)
                append(":[")
                values.forEachIndexed { index, value ->
                    if (index > 0) append(',')
                    appendJsonString(value)
                }
                append(']')
            }
            append('}')
        }
    }

    fun decode(raw: String): Map<String, List<String>> = runCatching {
        val parser = JsonReader(raw)
        parser.parseObjectOfStringLists()
    }.getOrDefault(emptyMap())
}

/**
 * Debounces form field edits per document URI so rapid typing does not hit SQLite
 * on every keystroke, while guaranteeing an immediate flush on exit / pause / clear.
 */
internal class FormDraftSaver(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 400L,
    private val persist: suspend (uri: String, formData: String) -> Unit
) {
    private val lock = Any()
    private val pending = linkedMapOf<String, Map<String, List<String>>>()
    private val jobs = mutableMapOf<String, Job>()

    fun schedule(uri: String, values: Map<String, List<String>>) {
        val snapshot = values.mapValues { (_, list) -> list.toList() }
        synchronized(lock) {
            pending[uri] = snapshot
            jobs.remove(uri)?.cancel()
            jobs[uri] = scope.launch {
                delay(debounceMs)
                writeNow(uri)
            }
        }
    }

    fun cancelPending(uri: String) {
        synchronized(lock) {
            jobs.remove(uri)?.cancel()
            pending.remove(uri)
        }
    }

    suspend fun flush(uri: String? = null) {
        val targets = synchronized(lock) {
            if (uri != null) {
                jobs.remove(uri)?.cancel()
                pending.remove(uri)?.let { listOf(uri to it) }.orEmpty()
            } else {
                jobs.values.forEach(Job::cancel)
                jobs.clear()
                pending.entries.map { it.key to it.value }.also { pending.clear() }
            }
        }
        if (targets.isEmpty()) return
        withContext(NonCancellable) {
            for ((targetUri, values) in targets) {
                persist(targetUri, FormDraftCodec.encode(values))
            }
        }
    }

    fun flushAsync(uri: String? = null) {
        scope.launch { flush(uri) }
    }

    fun hasPending(uri: String? = null): Boolean = synchronized(lock) {
        if (uri == null) pending.isNotEmpty() else uri in pending
    }

    private suspend fun writeNow(uri: String) {
        val snapshot = synchronized(lock) {
            jobs.remove(uri)
            pending.remove(uri)
        } ?: return
        persist(uri, FormDraftCodec.encode(snapshot))
    }
}

internal fun StringBuilder.appendJsonString(value: String) {
    append('"')
    for (ch in value) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) {
                append("\\u")
                append(ch.code.toString(16).padStart(4, '0'))
            } else {
                append(ch)
            }
        }
    }
    append('"')
}

internal class JsonReader(private val input: String) {
    private var pos = 0

    fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }

    fun expect(ch: Char) {
        skipWhitespace()
        require(pos < input.length && input[pos] == ch) { "Expected '$ch' at $pos" }
        pos++
    }

    fun peek(): Char? {
        skipWhitespace()
        return input.getOrNull(pos)
    }

    fun readString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    require(pos < input.length) { "Unterminated escape" }
                    when (val esc = input[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            require(pos + 4 <= input.length) { "Invalid unicode escape" }
                            val hex = input.substring(pos, pos + 4)
                            out.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Unknown escape \\$esc")
                    }
                }
                else -> out.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    fun readInt(): Int = readNumberToken().toInt()
    fun readFloat(): Float = readNumberToken().toFloat()

    fun readBoolean(): Boolean {
        skipWhitespace()
        return when {
            input.startsWith("true", pos) -> { pos += 4; true }
            input.startsWith("false", pos) -> { pos += 5; false }
            else -> throw IllegalArgumentException("Expected boolean at $pos")
        }
    }

    private fun readNumberToken(): String {
        skipWhitespace()
        val start = pos
        while (pos < input.length && input[pos] in "0123456789+-eE.") pos++
        require(pos > start) { "Expected number at $pos" }
        return input.substring(start, pos)
    }

    fun readStringList(): List<String> {
        expect('[')
        val list = mutableListOf<String>()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(readString())
            when (peek()) {
                ',' -> pos++
                ']' -> { pos++; return list }
                else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
    }

    fun parseObjectOfStringLists(): Map<String, List<String>> {
        expect('{')
        val result = linkedMapOf<String, List<String>>()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            val key = readString()
            expect(':')
            result[key] = readStringList()
            when (peek()) {
                ',' -> pos++
                '}' -> { pos++; return result }
                else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
    }
}

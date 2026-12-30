package com.cloudnx.lectorpdf

import java.io.File
import java.security.MessageDigest

/**
 * Pending annotation edits for a single document when auto-save is turned off.
 *
 * Committed rows in Room's `annotations` table remain untouched while this overlay
 * exists: additions and edits live in [upserts] (with `auto = false`), and pending
 * deletions of already-saved rows live in [deletedIds]. Discarding simply drops the
 * overlay so Room's committed annotations stay exactly as they were.
 */
internal data class AnnotationDraftOverlay(
    val upserts: Map<String, Annotation> = emptyMap(),
    val deletedIds: Set<String> = emptySet()
) {
    val isEmpty: Boolean get() = upserts.isEmpty() && deletedIds.isEmpty()

    fun applyTo(saved: List<Annotation>): List<Annotation> {
        if (isEmpty) return saved.sortedBy(Annotation::page)
        val merged = linkedMapOf<String, Annotation>()
        for (item in saved) {
            if (item.id !in deletedIds) merged[item.id] = item
        }
        for ((id, draft) in upserts) {
            if (id !in deletedIds) merged[id] = draft
        }
        return merged.values.sortedBy(Annotation::page)
    }

    fun normalizedAgainst(savedById: Map<String, Annotation>): AnnotationDraftOverlay {
        if (isEmpty) return this
        val nextUpserts = linkedMapOf<String, Annotation>()
        for ((id, draft) in upserts) {
            if (id in deletedIds) continue
            val committed = savedById[id]
            if (committed == null || draft.copy(auto = true) != committed.copy(auto = true)) {
                nextUpserts[id] = draft.copy(auto = false)
            }
        }
        val nextDeleted = deletedIds.filterTo(linkedSetOf()) { it in savedById }
        return AnnotationDraftOverlay(nextUpserts, nextDeleted)
    }

    fun recordEdit(
        savedById: Map<String, Annotation>,
        before: List<Annotation>,
        after: List<Annotation>
    ): AnnotationDraftOverlay {
        val keys = (before + after).map(Annotation::id).toSet()
        if (keys.isEmpty()) return this
        val nextUpserts = linkedMapOf<String, Annotation>().apply { putAll(upserts) }
        val nextDeleted = linkedSetOf<String>().apply { addAll(deletedIds) }
        val afterById = after.associateBy(Annotation::id)
        for (id in keys) {
            nextUpserts.remove(id)
            nextDeleted.remove(id)
            val target = afterById[id]
            val committed = savedById[id]
            if (target == null) {
                if (committed != null) nextDeleted.add(id)
            } else if (committed == null || target.copy(auto = true) != committed.copy(auto = true)) {
                nextUpserts[id] = target.copy(auto = false)
            }
        }
        return AnnotationDraftOverlay(nextUpserts, nextDeleted)
    }

    fun withoutKeys(keys: Set<String>): AnnotationDraftOverlay {
        if (isEmpty || keys.isEmpty()) return this
        return AnnotationDraftOverlay(
            upserts = upserts.filterKeys { it !in keys },
            deletedIds = deletedIds.filterTo(linkedSetOf()) { it !in keys }
        )
    }

    fun toCommitBatch(): Pair<List<String>, List<Annotation>> =
        deletedIds.toList() to upserts.values.map { it.copy(auto = true) }
}

internal object AnnotationDraftCodec {
    fun encode(overlay: AnnotationDraftOverlay): String = buildString {
        append("{\"deletedIds\":[")
        overlay.deletedIds.forEachIndexed { index, id ->
            if (index > 0) append(',')
            appendJsonString(id)
        }
        append("],\"upserts\":[")
        overlay.upserts.values.forEachIndexed { index, note ->
            if (index > 0) append(',')
            append('{')
            append("\"id\":"); appendJsonString(note.id)
            append(",\"uri\":"); appendJsonString(note.uri)
            append(",\"page\":"); append(note.page)
            append(",\"kind\":"); appendJsonString(note.kind)
            append(",\"color\":"); append(note.color)
            append(",\"geometry\":"); appendJsonString(note.geometry)
            append(",\"text\":"); appendJsonString(note.text)
            append(",\"size\":"); append(note.size)
            append(",\"auto\":"); append(note.auto)
            append('}')
        }
        append("]}")
    }

    fun decode(raw: String): AnnotationDraftOverlay = runCatching {
        val reader = JsonReader(raw)
        var deletedIds = linkedSetOf<String>()
        val upserts = linkedMapOf<String, Annotation>()
        reader.expect('{')
        if (reader.peek() != '}') {
            while (true) {
                val field = reader.readString()
                reader.expect(':')
                when (field) {
                    "deletedIds" -> deletedIds = reader.readStringList().toCollection(linkedSetOf())
                    "upserts" -> {
                        reader.expect('[')
                        if (reader.peek() != ']') {
                            while (true) {
                                val note = readAnnotation(reader)
                                upserts[note.id] = note.copy(auto = false)
                                when (reader.peek()) {
                                    ',' -> reader.expect(',')
                                    ']' -> { reader.expect(']'); break }
                                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                                }
                            }
                        } else {
                            reader.expect(']')
                        }
                    }
                    else -> throw IllegalArgumentException("Unknown draft key $field")
                }
                when (reader.peek()) {
                    ',' -> reader.expect(',')
                    '}' -> { reader.expect('}'); break }
                    else -> throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
        } else {
            reader.expect('}')
        }
        AnnotationDraftOverlay(upserts = upserts, deletedIds = deletedIds)
    }.getOrDefault(AnnotationDraftOverlay())

    private fun readAnnotation(reader: JsonReader): Annotation {
        reader.expect('{')
        var id = ""
        var uri = ""
        var page = 0
        var kind = ""
        var color = 0
        var geometry = ""
        var text = ""
        var size = 14f
        var auto = false
        if (reader.peek() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expect(':')
                when (key) {
                    "id" -> id = reader.readString()
                    "uri" -> uri = reader.readString()
                    "page" -> page = reader.readInt()
                    "kind" -> kind = reader.readString()
                    "color" -> color = reader.readInt()
                    "geometry" -> geometry = reader.readString()
                    "text" -> text = reader.readString()
                    "size" -> size = reader.readFloat()
                    "auto" -> auto = reader.readBoolean()
                    else -> throw IllegalArgumentException("Unknown annotation key $key")
                }
                when (reader.peek()) {
                    ',' -> reader.expect(',')
                    '}' -> { reader.expect('}'); break }
                    else -> throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
        } else {
            reader.expect('}')
        }
        require(id.isNotEmpty() && uri.isNotEmpty() && kind.isNotEmpty()) { "Invalid annotation draft" }
        return Annotation(id, uri, page, kind, color, geometry, text, size, auto)
    }
}

/**
 * Atomic file-backed persistence for [AnnotationDraftOverlay] so unsaved annotation
 * additions, edits, and deletions survive Android process death without mutating
 * committed Room rows.
 */
internal class AnnotationDraftStore(private val directory: File) {
    private val lock = Any()

    private fun fileFor(uri: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(uri.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$hash.json")
    }

    fun load(uri: String): AnnotationDraftOverlay = synchronized(lock) {
        val target = fileFor(uri)
        if (!target.isFile) return AnnotationDraftOverlay()
        runCatching { AnnotationDraftCodec.decode(target.readText(Charsets.UTF_8)) }
            .getOrDefault(AnnotationDraftOverlay())
    }

    fun save(uri: String, overlay: AnnotationDraftOverlay) {
        synchronized(lock) {
            val target = fileFor(uri)
            if (overlay.isEmpty) {
                target.delete()
                return
            }
            directory.mkdirs()
            val temp = File.createTempFile("borrador-", ".json", directory)
            try {
                temp.writeText(AnnotationDraftCodec.encode(overlay), Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                }
            } finally {
                temp.delete()
            }
        }
    }

    fun clear(uri: String) {
        synchronized(lock) {
            fileFor(uri).delete()
        }
    }
}

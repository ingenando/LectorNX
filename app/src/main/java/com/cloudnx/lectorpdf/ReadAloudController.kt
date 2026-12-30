package com.cloudnx.lectorpdf

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

data class ReadAloudState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val page: Int = 0,
    val totalPages: Int = 0,
    val rate: Float = 1.0f
)

/**
 * Pure helper that splits extracted PDF page text into natural speech chunks
 * bounded by [maxChars] so Android TextToSpeech starts promptly and never exceeds input limits.
 */
internal fun splitSpeechChunks(text: String, maxChars: Int = 360): List<String> {
    val clean = text.replace(Regex("[\\t\\u00A0]+"), " ")
        .replace(Regex(" *\\r?\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
    if (clean.isEmpty()) return emptyList()

    val limit = maxChars.coerceAtLeast(40)
    val result = mutableListOf<String>()
    val paragraphs = clean.split(Regex("\\n+")).map(String::trim).filter(String::isNotEmpty)

    for (paragraph in paragraphs) {
        if (paragraph.length <= limit) {
            result.add(paragraph)
            continue
        }
        val sentences = paragraph.split(Regex("(?<=[.!?;:])\\s+")).map(String::trim).filter(String::isNotEmpty)
        val buffer = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > limit) {
                if (buffer.isNotEmpty()) {
                    result.add(buffer.toString())
                    buffer.clear()
                }
                var start = 0
                while (start < sentence.length) {
                    val end = minOf(start + limit, sentence.length)
                    val cut = if (end < sentence.length) {
                        val lastSpace = sentence.lastIndexOf(' ', end)
                        if (lastSpace > start + limit / 3) lastSpace else end
                    } else end
                    val piece = sentence.substring(start, cut).trim()
                    if (piece.isNotEmpty()) result.add(piece)
                    start = if (cut > start) cut else end
                }
            } else if (buffer.isEmpty()) {
                buffer.append(sentence)
            } else if (buffer.length + 1 + sentence.length <= limit) {
                buffer.append(' ').append(sentence)
            } else {
                result.add(buffer.toString())
                buffer.clear()
                buffer.append(sentence)
            }
        }
        if (buffer.isNotEmpty()) result.add(buffer.toString())
    }
    return result
}

internal class ReadAloudController(
    context: Context,
    private val scope: CoroutineScope,
    private val totalPages: Int,
    private val loadPageText: suspend (Int) -> String,
    private val onPageChanged: (Int) -> Unit,
    private val onNotice: (Int) -> Unit
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(ReadAloudState(totalPages = totalPages))
    val state: StateFlow<ReadAloudState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ready = false
    private var released = false
    private var loadJob: Job? = null
    private var chunks: List<String> = emptyList()
    private var chunkIndex = 0
    private var currentPage = 0
    private var pendingStartPage: Int? = null
    private var activeUtteranceId: String? = null

    private fun ensureEngine(startPage: Int) {
        if (released) return
        if (tts != null && ready) {
            beginPage(startPage)
            return
        }
        pendingStartPage = startPage
        _state.value = _state.value.copy(active = true, loading = true, playing = false, page = startPage)
        if (tts == null) {
            tts = TextToSpeech(appContext) { status ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (released) return@launch
                    if (status == TextToSpeech.SUCCESS) {
                        val engine = tts ?: return@launch
                        val localeResult = engine.setLanguage(Locale.forLanguageTag("es"))
                        if (localeResult == TextToSpeech.LANG_MISSING_DATA || localeResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engine.language = Locale.getDefault()
                        }
                        engine.setSpeechRate(_state.value.rate)
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit
                            override fun onDone(utteranceId: String?) {
                                scope.launch(Dispatchers.Main.immediate) {
                                    if (!released && utteranceId == activeUtteranceId && _state.value.playing) {
                                        chunkIndex++
                                        speakNextOrAdvance()
                                    }
                                }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                scope.launch(Dispatchers.Main.immediate) {
                                    if (!released && utteranceId == activeUtteranceId) {
                                        stop()
                                        onNotice(R.string.tts_unavailable)
                                    }
                                }
                            }
                        })
                        ready = true
                        val target = pendingStartPage
                        pendingStartPage = null
                        if (target != null && _state.value.active) beginPage(target)
                    } else {
                        stop()
                        onNotice(R.string.tts_unavailable)
                    }
                }
            }
        }
    }

    fun startFrom(page: Int) {
        val target = page.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        ensureEngine(target)
    }

    fun togglePlayPause() {
        val current = _state.value
        if (!current.active) {
            startFrom(current.page)
            return
        }
        if (current.playing) {
            tts?.stop()
            activeUtteranceId = null
            _state.value = current.copy(playing = false, loading = false)
        } else {
            if (!ready) {
                ensureEngine(current.page)
            } else if (chunkIndex in chunks.indices) {
                _state.value = current.copy(playing = true)
                speakCurrentChunk()
            } else {
                beginPage(current.page)
            }
        }
    }

    fun stepPage(delta: Int) {
        if (!_state.value.active) return
        val next = (currentPage + delta).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        beginPage(next)
    }

    fun cycleSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val current = _state.value.rate
        val next = speeds.firstOrNull { it > current + 0.05f } ?: speeds.first()
        _state.value = _state.value.copy(rate = next)
        tts?.setSpeechRate(next)
        if (_state.value.playing && chunkIndex in chunks.indices) {
            tts?.stop()
            speakCurrentChunk()
        }
    }

    fun stop() {
        loadJob?.cancel()
        loadJob = null
        pendingStartPage = null
        activeUtteranceId = null
        chunks = emptyList()
        chunkIndex = 0
        tts?.stop()
        _state.value = _state.value.copy(active = false, playing = false, loading = false)
    }

    fun release() {
        released = true
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private fun beginPage(startPage: Int) {
        loadJob?.cancel()
        tts?.stop()
        activeUtteranceId = null
        currentPage = startPage
        _state.value = _state.value.copy(active = true, loading = true, playing = false, page = startPage)
        loadJob = scope.launch {
            var candidate = startPage
            var found: List<String> = emptyList()
            while (candidate < totalPages) {
                val extracted = runCatching { withContext(Dispatchers.IO) { loadPageText(candidate) } }.getOrDefault("")
                val parsed = splitSpeechChunks(extracted)
                if (parsed.isNotEmpty()) {
                    found = parsed
                    break
                }
                candidate++
            }
            if (released || !_state.value.active) return@launch
            if (found.isEmpty()) {
                stop()
                onNotice(R.string.tts_no_text)
                return@launch
            }
            currentPage = candidate
            chunks = found
            chunkIndex = 0
            onPageChanged(candidate)
            _state.value = _state.value.copy(active = true, loading = false, playing = true, page = candidate)
            speakCurrentChunk()
        }
    }

    private fun speakNextOrAdvance() {
        if (chunkIndex in chunks.indices) {
            speakCurrentChunk()
        } else if (currentPage + 1 < totalPages) {
            beginPage(currentPage + 1)
        } else {
            stop()
        }
    }

    private fun speakCurrentChunk() {
        val engine = tts ?: return
        val piece = chunks.getOrNull(chunkIndex) ?: return
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        engine.setSpeechRate(_state.value.rate)
        engine.speak(piece, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }
}

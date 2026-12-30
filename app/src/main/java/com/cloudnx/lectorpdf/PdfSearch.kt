package com.cloudnx.lectorpdf

import java.text.Normalizer
import java.util.Locale

internal class FoldedText(
    val text: String,
    val startMap: IntArray,
    val endMap: IntArray
)

/**
 * Accent- and case-insensitive search matcher that preserves exact character spans
 * in the original PDF text so highlight boxes never drift on NFC or NFD diacritics
 * (including Spanish `ñ` / `Ñ` matching `n`).
 */
internal object PdfSearch {
    fun fold(original: String): FoldedText {
        if (original.isEmpty()) return FoldedText("", IntArray(0), IntArray(0))
        val folded = StringBuilder(original.length)
        val starts = IntArray(original.length * 2)
        val ends = IntArray(original.length * 2)
        var size = 0

        var sBuf = starts
        var eBuf = ends
        var index = 0
        while (index < original.length) {
            val codePoint = Character.codePointAt(original, index)
            val charCount = Character.charCount(codePoint)
            val nextIndex = index + charCount
            val slice = original.substring(index, nextIndex)
            val normalized = stripCombiningMarks(
                stripCombiningMarks(Normalizer.normalize(slice, Normalizer.Form.NFD))
                    .lowercase(Locale.ROOT)
            )
            if (normalized.isEmpty()) {
                if (size > 0) eBuf[size - 1] = nextIndex
            } else {
                if (size + normalized.length > sBuf.size) {
                    val newCap = maxOf(sBuf.size * 2, size + normalized.length)
                    sBuf = sBuf.copyOf(newCap)
                    eBuf = eBuf.copyOf(newCap)
                }
                for (c in normalized) {
                    folded.append(c)
                    sBuf[size] = index
                    eBuf[size] = nextIndex
                    size++
                }
            }
            index = nextIndex
        }
        return FoldedText(folded.toString(), sBuf.copyOf(size), eBuf.copyOf(size))
    }

    fun compilePattern(needle: String): Regex? {
        val foldedQuery = fold(needle).text.trim()
        if (foldedQuery.isEmpty()) return null
        val expression = foldedQuery.split(Regex("\\s+")).joinToString("\\s+", transform = Regex::escape)
        return Regex(expression)
    }

    fun findMatches(page: Int, pageText: PageText, pattern: Regex): List<Selection> {
        val folded = fold(pageText.text)
        if (folded.text.isEmpty()) return emptyList()
        val hits = mutableListOf<Selection>()
        for (match in pattern.findAll(folded.text)) {
            val origStart = folded.startMap[match.range.first]
            val origEnd = folded.endMap[match.range.last]
            pageText.select(page, origStart, origEnd)?.let(hits::add)
        }
        return hits
    }

    private fun stripCombiningMarks(value: String): String {
        var hasCombining = false
        for (ch in value) {
            if (isCombiningMark(ch)) {
                hasCombining = true
                break
            }
        }
        if (!hasCombining) return value
        return buildString(value.length) {
            for (ch in value) {
                if (!isCombiningMark(ch)) append(ch)
            }
        }
    }

    private fun isCombiningMark(ch: Char): Boolean = when (Character.getType(ch)) {
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }
}

package com.cloudnx.lectorpdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudChunkTest {
    @Test
    fun blankTextReturnsEmptyList() {
        assertTrue(splitSpeechChunks("   \n\t \n ").isEmpty())
    }

    @Test
    fun shortParagraphsStayIntact() {
        val chunks = splitSpeechChunks("Primera línea.\n\nSegunda línea con acentos: España y México.")
        assertEquals(2, chunks.size)
        assertEquals("Primera línea.", chunks[0])
        assertEquals("Segunda línea con acentos: España y México.", chunks[1])
    }

    @Test
    fun longParagraphSplitsBySentenceWithinMaxChars() {
        val text = "Esta es la primera oración del documento. Aquí viene la segunda oración para probar el corte. " +
            "La tercera oración continúa el texto sin perder palabras. Finalmente la cuarta oración cierra el bloque."
        val chunks = splitSpeechChunks(text, maxChars = 95)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.isNotBlank() && it.length <= 95 })
        assertTrue(chunks.joinToString(" ").contains("cuarta oración cierra el bloque."))
    }

    @Test
    fun singleLongSentenceWithoutPunctuationStillRespectsMaxChars() {
        val words = (1..30).joinToString(" ") { "palabra$it" }
        val chunks = splitSpeechChunks(words, maxChars = 60)
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.isNotBlank() && it.length <= 60 })
        assertEquals(words, chunks.joinToString(" "))
    }
}

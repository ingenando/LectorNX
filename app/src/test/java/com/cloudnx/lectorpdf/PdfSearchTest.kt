package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfSearchTest {

    private fun buildPageText(text: String): PageText {
        var x = 0.05f
        val glyphs = mutableListOf<Glyph>()
        var line = 0
        for (index in text.indices) {
            val ch = text[index]
            if (ch == '\n') {
                line++
                x = 0.05f
                continue
            }
            val box = Box(x, 0.1f + line * 0.05f, x + 0.01f, 0.13f + line * 0.05f)
            glyphs.add(Glyph(index, index + 1, line, box))
            x += 0.01f
        }
        return PageText(text, glyphs)
    }

    @Test
    fun ignoresAccentsAndSpanishEnyeWithoutDriftingHighlight() {
        val text = "Esta página de España tiene pingüino, árbol y canción."
        val pageText = buildPageText(text)

        val pagina = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("pagina")!!)
        assertEquals(1, pagina.size)
        assertEquals("página", pagina.single().text)
        assertEquals(text.indexOf("página"), pagina.single().start)
        assertEquals(text.indexOf("página") + "página".length, pagina.single().end)
        val expectedBox = pageText.select(0, text.indexOf("página"), text.indexOf("página") + "página".length)!!.bounds
        assertEquals(expectedBox, pagina.single().bounds)

        val espana = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("espana")!!)
        assertEquals(1, espana.size)
        assertEquals("España", espana.single().text)
        assertEquals(text.indexOf("España"), espana.single().start)
        assertEquals(text.indexOf("España") + "España".length, espana.single().end)

        val pinguino = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("pinguino")!!)
        assertEquals(1, pinguino.size)
        assertEquals("pingüino", pinguino.single().text)

        val cancion = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("CANCION")!!)
        assertEquals(1, cancion.size)
        assertEquals("canción", cancion.single().text)
    }

    @Test
    fun alignsHighlightExactlyOnDecomposedNfdText() {
        // Simulates PDFs whose extracted text already uses NFD combining marks: "pa\u0301gina" and "Espan\u0303a"
        val decomposed = "La pa\u0301gina de Espan\u0303a final."
        val pageText = buildPageText(decomposed)

        val pagina = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("pagina")!!)
        assertEquals(1, pagina.size)
        assertEquals("pa\u0301gina", pagina.single().text)
        val expectedStart = decomposed.indexOf("pa\u0301gina")
        val expectedEnd = expectedStart + "pa\u0301gina".length
        assertEquals(expectedStart, pagina.single().start)
        assertEquals(expectedEnd, pagina.single().end)
        assertEquals(pageText.select(0, expectedStart, expectedEnd)!!.bounds, pagina.single().bounds)

        val espana = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("espana")!!)
        assertEquals(1, espana.size)
        assertEquals("Espan\u0303a", espana.single().text)
        val espanaStart = decomposed.indexOf("Espan\u0303a")
        assertEquals(espanaStart, espana.single().start)
        assertEquals(espanaStart + "Espan\u0303a".length, espana.single().end)

        // Trailing word after decomposed accents must also keep exact coordinates without offset drift
        val finalWord = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("final")!!)
        assertEquals(1, finalWord.size)
        assertEquals("final", finalWord.single().text)
        assertEquals(decomposed.indexOf("final"), finalWord.single().start)
    }

    @Test
    fun matchesAccentedQueryAcrossLineBreak() {
        val text = "Resumen de\npágina principal"
        val pageText = buildPageText(text)
        val hits = PdfSearch.findMatches(0, pageText, PdfSearch.compilePattern("de pagina")!!)
        assertEquals(1, hits.size)
        assertEquals("de\npágina", hits.single().text)
        assertEquals(2, hits.single().rectangles().size)
    }

    @Test
    fun pdfEngineSearchStreamsMatchesAndSupportsCancellation() = runTest {
        val fontFile = locateOcrFont()
        val tempPdf = File.createTempFile("search-stream-", ".pdf")
        try {
            PDDocument().use { doc ->
                val font = PDType0Font.load(doc, fontFile)
                for (index in 1..6) {
                    val page = PDPage()
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.beginText()
                        cs.setFont(font, 12f)
                        cs.newLineAtOffset(72f, 700f)
                        cs.showText("Página $index de España con información.")
                        cs.endText()
                    }
                }
                doc.save(tempPdf)
            }

            // 1. Streaming without accents finds all 6 pages progressively
            val streamedBatches = mutableListOf<Int>()
            val allPagina = PdfEngine.search(tempPdf, "pagina") { pageHits ->
                streamedBatches.add(pageHits.first().page)
            }
            assertEquals(6, allPagina.size)
            assertEquals(listOf(0, 1, 2, 3, 4, 5), streamedBatches)
            assertTrue(allPagina.all { it.bounds.valid() })

            val allEspana = PdfEngine.search(tempPdf, "espana")
            assertEquals(6, allEspana.size)
            assertEquals("España", allEspana.first().text)

            // 2. Cancelling mid-search stops scanning remaining pages while keeping earlier hits
            val partial = mutableListOf<Selection>()
            var wasCancelled = false
            val job = launch {
                try {
                    PdfEngine.search(tempPdf, "informacion") { pageHits ->
                        partial.addAll(pageHits)
                        if (partial.size >= 2) this@launch.cancel()
                    }
                } catch (_: CancellationException) {
                    wasCancelled = true
                }
            }
            job.join()
            assertTrue("Expected search coroutine to be cancelled mid-document", wasCancelled)
            assertEquals(2, partial.size)
            assertEquals(listOf(0, 1), partial.map(Selection::page))
        } finally {
            tempPdf.delete()
        }
    }

    private fun locateOcrFont(): File {
        val candidates = listOf(
            File("src/main/assets/ocr/DejaVuSans.ttf"),
            File("app/src/main/assets/ocr/DejaVuSans.ttf")
        )
        return candidates.firstOrNull(File::isFile).also {
            assertNotNull("DejaVuSans.ttf asset must exist for PDFBox Unicode tests", it)
        }!!
    }
}

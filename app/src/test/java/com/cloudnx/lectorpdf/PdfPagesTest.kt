package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class PdfPagesTest {

    private fun createDocWithDistinctPageSizes(pageCount: Int): PDDocument = PDDocument().apply {
        for (index in 0 until pageCount) {
            val width = 200f + index * 50f
            val height = 300f + index * 40f
            val page = PDPage(PDRectangle(width, height))
            page.rotation = (index * 90) % 360
            addPage(page)
        }
    }

    @Test
    fun copyExtractsSelectedPagesPreservingDimensionsAndRotation() = runTest {
        val output = File.createTempFile("copy-pages-", ".pdf")
        try {
            createDocWithDistinctPageSizes(4).use { source ->
                val count = PdfPages.copy(source, listOf(1, 3), output)
                assertEquals(2, count)
            }
            PDDocument.load(output).use { result ->
                assertEquals(2, result.numberOfPages)
                assertEquals(250f, result.getPage(0).mediaBox.width, 0.1f)
                assertEquals(90, result.getPage(0).rotation)
                assertEquals(350f, result.getPage(1).mediaBox.width, 0.1f)
                assertEquals(270, result.getPage(1).rotation)
            }
        } finally {
            output.delete()
        }
    }

    @Test
    fun deleteRemovesChosenPagesAndRejectsDeletingAll() {
        createDocWithDistinctPageSizes(4).use { doc ->
            PdfPages.delete(doc, setOf(0, 2))
            assertEquals(2, doc.numberOfPages)
            assertEquals(250f, doc.getPage(0).mediaBox.width, 0.1f)
            assertEquals(350f, doc.getPage(1).mediaBox.width, 0.1f)

            assertThrows(IllegalArgumentException::class.java) {
                PdfPages.delete(doc, setOf(0, 1))
            }
            assertThrows(IllegalArgumentException::class.java) {
                PdfPages.delete(doc, emptySet())
            }
        }
    }

    @Test
    fun reorderRearrangesPagesAndRejectsInvalidPermutations() {
        createDocWithDistinctPageSizes(3).use { doc ->
            PdfPages.reorder(doc, listOf(2, 0, 1))
            assertEquals(3, doc.numberOfPages)
            assertEquals(300f, doc.getPage(0).mediaBox.width, 0.1f)
            assertEquals(200f, doc.getPage(1).mediaBox.width, 0.1f)
            assertEquals(250f, doc.getPage(2).mediaBox.width, 0.1f)

            assertThrows(IllegalArgumentException::class.java) {
                PdfPages.reorder(doc, listOf(0, 0, 1))
            }
            assertThrows(IllegalArgumentException::class.java) {
                PdfPages.reorder(doc, listOf(0, 1))
            }
        }
    }

    @Test
    fun splitCreatesZipWithExpectedPartsAndPageCounts() = runTest {
        val archive = File.createTempFile("split-pages-", ".zip")
        try {
            createDocWithDistinctPageSizes(5).use { source ->
                val parts = PdfPages.split(source, archive, pagesPerPart = 2)
                assertEquals(3, parts)

                assertThrows(IllegalArgumentException::class.java) {
                    kotlinx.coroutines.runBlocking { PdfPages.split(source, archive, pagesPerPart = 5) }
                }
            }
            ZipFile(archive).use { zip ->
                val entries = zip.entries().toList().sortedBy { it.name }
                assertEquals(
                    listOf("Páginas 1 a 2.pdf", "Páginas 3 a 4.pdf", "Páginas 5 a 5.pdf"),
                    entries.map { it.name }
                )
                val expectedCounts = listOf(2, 2, 1)
                entries.zip(expectedCounts).forEach { (entry, expectedCount) ->
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    assertTrue(bytes.isNotEmpty())
                    PDDocument.load(bytes).use { partDoc ->
                        assertEquals(expectedCount, partDoc.numberOfPages)
                    }
                }
            }
        } finally {
            archive.delete()
        }
    }
}

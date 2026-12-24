package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object PdfPages {
    suspend fun copy(source: PDDocument, indices: Iterable<Int>, output: File): Int {
        require(source.currentAccessPermission.canExtractContent()) { "El PDF restringe extraer sus páginas." }
        return PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { result ->
            for (index in indices) {
                currentCoroutineContext().ensureActive()
                val page = source.getPage(index)
                val imported = result.importPage(page)
                imported.resources = page.resources
                imported.mediaBox = page.mediaBox
                imported.cropBox = page.cropBox
                imported.rotation = page.rotation
            }
            result.save(output)
            result.numberOfPages
        }
    }

    suspend fun split(source: PDDocument, output: File, pagesPerPart: Int): Int {
        val pageCount = source.numberOfPages
        require(pagesPerPart in 1 until pageCount) { "Usa una cantidad de páginas menor al total del PDF." }
        val temp = File.createTempFile("parte-", ".pdf", output.parentFile)
        var parts = 0
        try {
            ZipOutputStream(output.outputStream().buffered()).use { archive ->
                for (first in 0 until pageCount step pagesPerPart) {
                    val last = first + minOf(pagesPerPart, pageCount - first)
                    copy(source, first until last, temp)
                    archive.putNextEntry(ZipEntry("Páginas ${first + 1} a $last.pdf"))
                    temp.inputStream().use { it.copyTo(archive) }
                    archive.closeEntry()
                    parts++
                }
            }
        } finally { temp.delete() }
        return parts
    }
}

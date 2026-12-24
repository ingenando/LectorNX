package com.cloudnx.lectorpdf

import android.content.res.AssetManager
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Writer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot

internal object PdfOcr {
    suspend fun recognize(
        source: File, output: File, pages: Set<Int>, assets: AssetManager, progress: (Int, Int) -> Unit
    ): Int = PdfEngine.open(source).use { document ->
        require(document.currentAccessPermission.canModify() && document.currentAccessPermission.canExtractContent()) {
            "El PDF restringe añadir texto a una copia."
        }
        require(pages.isNotEmpty() && pages.all { it in 0 until document.numberOfPages }) { "Selecciona al menos una página." }
        val pending = pagesWithoutText(document, pages)
        var updated = 0
        if (pending.isNotEmpty()) {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val font = assets.open("ocr/DejaVuSans.ttf").use { PDType0Font.load(document, it) }
            try {
                PdfEngine.renderForOcr(source, pending) { index, page, bitmap ->
                    progress(index + 1, pending.size)
                    // ML Kit may still be reading the bitmap when the calling coroutine is cancelled.
                    val text = withContext(NonCancellable) {
                        suspendCancellableCoroutine { result ->
                            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                                .addOnSuccessListener { result.resume(it) }
                                .addOnFailureListener { result.resumeWithException(it) }
                                .addOnCanceledListener { result.cancel() }
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    if (append(document, document.getPage(page), font, bitmap, text)) updated++
                }
            } finally { recognizer.close() }
        }
        if (updated > 0) document.save(output) else source.copyTo(output, overwrite = true)
        updated
    }

    private suspend fun pagesWithoutText(document: PDDocument, selected: Set<Int>): List<Int> {
        val context = currentCoroutineContext()
        val present = mutableSetOf<Int>()
        val stripper = object : PDFTextStripper() {
            override fun startPage(page: PDPage) {
                context.ensureActive()
                super.startPage(page)
            }

            override fun processTextPosition(position: TextPosition) {
                val index = currentPageNo - 1
                if (index in selected && position.unicode.any(Char::isLetter)) present.add(index)
            }
        }
        stripper.startPage = selected.min() + 1
        stripper.endPage = selected.max() + 1
        stripper.writeText(document, object : Writer() {
            override fun write(buffer: CharArray, offset: Int, length: Int) = Unit
            override fun flush() = Unit
            override fun close() = Unit
        })
        return (selected - present).sorted()
    }

    private fun append(document: PDDocument, page: PDPage, font: PDType0Font, bitmap: Bitmap, result: Text): Boolean {
        val lines = result.textBlocks.flatMap { it.lines }.filter { !it.text.isBlank() && it.cornerPoints?.size == 4 }
        if (lines.isEmpty()) return false
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { output ->
            output.beginText()
            output.setRenderingMode(RenderingMode.NEITHER)
            for (line in lines) {
                val bounds = line.cornerPoints ?: continue
                val start = PdfEngine.pdfPoint(page, bounds[3].x.toFloat() / bitmap.width, bounds[3].y.toFloat() / bitmap.height)
                val end = PdfEngine.pdfPoint(page, bounds[2].x.toFloat() / bitmap.width, bounds[2].y.toFloat() / bitmap.height)
                val top = PdfEngine.pdfPoint(page, bounds[0].x.toFloat() / bitmap.width, bounds[0].y.toFloat() / bitmap.height)
                val dx = end.x - start.x
                val dy = end.y - start.y
                val width = hypot(dx, dy)
                val size = hypot(top.x - start.x, top.y - start.y)
                if (width < 1f || size < 1f) continue
                val text = encodable(font, line.text)
                val glyphWidth = font.getStringWidth(text) * size / 1000f
                if (glyphWidth < .1f) continue
                output.setFont(font, size)
                output.setHorizontalScaling(100f * width / glyphWidth)
                output.setTextMatrix(Matrix(dx / width, dy / width, -dy / width, dx / width, start.x, start.y))
                output.showText(text)
            }
            output.endText()
        }
        return true
    }

    private fun encodable(font: PDType0Font, text: String): String = try {
        font.getStringWidth(text)
        text
    } catch (_: IllegalArgumentException) {
        text.map { char ->
            try { font.getStringWidth(char.toString()); char } catch (_: IllegalArgumentException) { ' ' }
        }.joinToString("")
    }
}

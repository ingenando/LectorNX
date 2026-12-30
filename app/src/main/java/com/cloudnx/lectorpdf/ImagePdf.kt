package com.cloudnx.lectorpdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import kotlin.math.ceil

internal object ImagePdf {
    fun validate(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("No se pudo abrir la imagen seleccionada.")
    }

    suspend fun create(images: List<Source>, output: File) {
        require(images.isNotEmpty()) { "Elige al menos una imagen." }
        PDDocument(MemoryUsageSetting.setupMixed(24L * 1024 * 1024)).use { pdf ->
            for (source in images) {
                currentCoroutineContext().ensureActive()
                val bitmap = decode(source.file)
                try {
                    val scale = minOf(1f, 842f / maxOf(bitmap.width, bitmap.height))
                    val width = (bitmap.width * scale).coerceAtLeast(1f)
                    val height = (bitmap.height * scale).coerceAtLeast(1f)
                    val page = PDPage(PDRectangle(width, height))
                    pdf.addPage(page)
                    val opaque = if (bitmap.hasAlpha()) Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                        .apply { Canvas(this).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) } } else bitmap
                    try {
                        val image = JPEGFactory.createFromImage(pdf, opaque, .94f)
                        PDPageContentStream(pdf, page).use { it.drawImage(image, 0f, 0f, width, height) }
                    } finally {
                        if (opaque !== bitmap) opaque.recycle()
                    }
                } finally { bitmap.recycle() }
            }
            pdf.save(output)
        }
    }

    suspend fun createFromScans(scans: List<ScannedPage>, output: File) {
        require(scans.isNotEmpty()) { "Captura al menos una página." }
        PDDocument(MemoryUsageSetting.setupMixed(24L * 1024 * 1024)).use { pdf ->
            for (scan in scans) {
                currentCoroutineContext().ensureActive()
                val bitmap = decodeAndCrop(scan, maxSide = 2400)
                try {
                    val scale = minOf(1f, 842f / maxOf(bitmap.width, bitmap.height))
                    val width = (bitmap.width * scale).coerceAtLeast(1f)
                    val height = (bitmap.height * scale).coerceAtLeast(1f)
                    val page = PDPage(PDRectangle(width, height))
                    pdf.addPage(page)
                    val opaque = if (bitmap.hasAlpha()) Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                        .apply { Canvas(this).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) } } else bitmap
                    try {
                        val image = JPEGFactory.createFromImage(pdf, opaque, .92f)
                        PDPageContentStream(pdf, page).use { it.drawImage(image, 0f, 0f, width, height) }
                    } finally {
                        if (opaque !== bitmap) opaque.recycle()
                    }
                } finally { bitmap.recycle() }
            }
            pdf.save(output)
        }
    }

    fun decodeForPreview(file: File, maxSide: Int = 1200): Bitmap = decode(file, maxSide)

    fun decodeCroppedPreview(scan: ScannedPage, maxSide: Int = 360): Bitmap = decodeAndCrop(scan, maxSide)

    private fun decodeAndCrop(scan: ScannedPage, maxSide: Int): Bitmap {
        val decoded = decode(scan.file, maxSide)
        val rotated = if (scan.rotation == 0) decoded else {
            val matrix = Matrix().apply { postRotate(scan.rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { if (it !== decoded) decoded.recycle() }
        }
        if (scan.crop.isFullImage()) return rotated
        val rect = scan.crop.toPixelRect(rotated.width, rotated.height)
        return Bitmap.createBitmap(rotated, rect[0], rect[1], rect[2], rect[3])
            .also { if (it !== rotated) rotated.recycle() }
    }

    private fun decode(file: File, maxDimension: Int = 2400): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = maxOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize(ceil(maxSide / maxDimension.toDouble()).toInt().coerceAtLeast(1))
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > maxDimension) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("No se pudo decodificar la imagen.")
        val orientation = runCatching {
            file.inputStream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(-90f)
            }
        }
        if (transform.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }
}

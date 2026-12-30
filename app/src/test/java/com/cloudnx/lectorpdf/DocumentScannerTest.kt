package com.cloudnx.lectorpdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentScannerTest {
    @Test
    fun normalizedClampsOutOfRangeAndEnforcesMinSpan() {
        val bad = CropBounds(left = -0.3f, top = 0.95f, right = 0.02f, bottom = 1.4f).normalized(minSpan = 0.15f)
        assertEquals(0f, bad.left, 0.0001f)
        assertTrue(bad.right - bad.left >= 0.15f - 0.0001f)
        assertTrue(bad.top <= 0.85f + 0.0001f)
        assertEquals(1f, bad.bottom, 0.0001f)
    }

    @Test
    fun toPixelRectProducesValidNonEmptyBounds() {
        val crop = CropBounds(left = 0.1f, top = 0.2f, right = 0.9f, bottom = 0.7f)
        assertArrayEquals(intArrayOf(100, 400, 800, 1000), crop.toPixelRect(width = 1000, height = 2000))
        assertFalse(crop.isFullImage())
        assertTrue(CropBounds(0f, 0f, 1f, 1f).isFullImage())
    }

    @Test
    fun adjustCropCornerClampsAllCornersWithoutInverting() {
        val start = CropBounds(0.2f, 0.2f, 0.8f, 0.8f)

        val tl = adjustCropCorner(start, CropCorner.TOP_LEFT, dx = 0.9f, dy = 0.9f, minSpan = 0.12f)
        assertEquals(0.68f, tl.left, 0.001f)
        assertEquals(0.68f, tl.top, 0.001f)

        val tr = adjustCropCorner(start, CropCorner.TOP_RIGHT, dx = -0.9f, dy = -0.5f, minSpan = 0.12f)
        assertEquals(0.32f, tr.right, 0.001f)
        assertEquals(0f, tr.top, 0.001f)

        val bl = adjustCropCorner(start, CropCorner.BOTTOM_LEFT, dx = -0.5f, dy = -0.9f, minSpan = 0.12f)
        assertEquals(0f, bl.left, 0.001f)
        assertEquals(0.32f, bl.bottom, 0.001f)

        val br = adjustCropCorner(start, CropCorner.BOTTOM_RIGHT, dx = 0.5f, dy = 0.5f, minSpan = 0.12f)
        assertEquals(1f, br.right, 0.001f)
        assertEquals(1f, br.bottom, 0.001f)
    }

    @Test
    fun detectDocumentFormatRecognizesPdfAndRejectsUnknown() {
        assertEquals(DocumentFormat.PDF, detectDocumentFormat("application/pdf", null))
        assertEquals(DocumentFormat.PDF, detectDocumentFormat(null, "manual.PDF"))
        assertEquals(DocumentFormat.PDF, detectDocumentFormat("application/octet-stream", "contrato.pdf"))
        assertNull(detectDocumentFormat("application/epub+zip", "libro.epub"))
        assertNull(detectDocumentFormat(null, "sin_extension"))
    }
}

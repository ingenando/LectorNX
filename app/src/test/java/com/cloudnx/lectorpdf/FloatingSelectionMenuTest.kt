package com.cloudnx.lectorpdf

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingSelectionMenuTest {

    private val viewport = IntSize(1080, 2200)
    private val menu = IntSize(600, 120)
    private val topInset = 180f
    private val bottomInset = 80f
    private val margin = 24f

    @Test
    fun placesAboveSelectionWithoutOverlappingWhenRoomExists() {
        val selection = Rect(left = 200f, top = 700f, right = 880f, bottom = 780f)
        val offset = computeFloatingMenuOffset(selection, menu, viewport, topInset, bottomInset, margin)

        // Bottom of menu must be above selection top
        assertTrue("Menu bottom (${offset.y + menu.height}) overlapped selection top (${selection.top})",
            offset.y + menu.height <= selection.top)
        // Must stay inside horizontal bounds
        assertTrue(offset.x >= margin.toInt())
        assertTrue(offset.x + menu.width <= viewport.width - margin.toInt())
    }

    @Test
    fun flipsBelowSelectionNearTopBarWithoutClipping() {
        val selection = Rect(left = 240f, top = 210f, right = 840f, bottom = 270f)
        val offset = computeFloatingMenuOffset(selection, menu, viewport, topInset, bottomInset, margin)

        // Top of menu must be below selection bottom
        assertTrue("Menu top (${offset.y}) overlapped selection bottom (${selection.bottom})",
            offset.y >= selection.bottom)
        assertTrue(offset.y + menu.height <= viewport.height - bottomInset)
    }

    @Test
    fun clampsHorizontallyAtLeftAndRightEdges() {
        val leftSelection = Rect(left = 0f, top = 900f, right = 80f, bottom = 950f)
        val leftOffset = computeFloatingMenuOffset(leftSelection, menu, viewport, topInset, bottomInset, margin)
        assertTrue(leftOffset.x >= margin.toInt())
        assertTrue(leftOffset.x + menu.width <= viewport.width - margin.toInt())

        val rightSelection = Rect(left = 1000f, top = 900f, right = 1080f, bottom = 950f)
        val rightOffset = computeFloatingMenuOffset(rightSelection, menu, viewport, topInset, bottomInset, margin)
        assertTrue(rightOffset.x >= margin.toInt())
        assertTrue(rightOffset.x + menu.width <= viewport.width - margin.toInt())
    }

    @Test
    fun keepsMenuInsideSafeBoundsForFullScreenSelection() {
        val hugeSelection = Rect(left = 40f, top = 120f, right = 1040f, bottom = 2150f)
        val offset = computeFloatingMenuOffset(hugeSelection, menu, viewport, topInset, bottomInset, margin)

        assertTrue(offset.y >= (topInset + margin).toInt())
        assertTrue(offset.y + menu.height <= (viewport.height - bottomInset - margin).toInt())
        assertTrue(offset.x >= margin.toInt())
        assertTrue(offset.x + menu.width <= viewport.width - margin.toInt())
    }
}

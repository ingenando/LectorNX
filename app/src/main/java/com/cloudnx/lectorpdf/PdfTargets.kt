package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import java.net.URI

data class PdfLocation(val page: Int, val vertical: Float = 0f, val horizontal: Float? = null)
sealed interface PdfTarget {
    data class Internal(val location: PdfLocation) : PdfTarget
    data class Web(val url: String) : PdfTarget
}
data class PdfLink(val areas: List<Box>, val target: PdfTarget)

internal class PdfTargets(private val pdf: PDDocument) {
    private val catalog = pdf.documentCatalog
    private val pages = pdf.pages.toList()
    private val numbers = pages.mapIndexed { index, page -> page.cosObject to index }.toMap()

    fun location(destination: PDDestination?): PdfLocation? {
        val dest = when (destination) {
            is PDPageDestination -> destination
            is PDNamedDestination -> catalog.findNamedDestinationPage(destination)
            else -> null
        } ?: return null
        val index = dest.page?.cosObject?.let(numbers::get) ?: dest.pageNumber
        val page = pages.getOrNull(index) ?: return null
        val crop = page.cropBox
        val values = dest.cosObject
        fun coordinate(slot: Int) = if (slot < values.size()) (values.getObject(slot) as? COSNumber)?.floatValue() else null
        val mode = values.getName(1)
        val left = when (mode) {
            "XYZ", "FitV", "FitBV", "FitR" -> coordinate(2)
            else -> null
        }?.takeIf(Float::isFinite)
        val top = when (mode) {
            "XYZ" -> coordinate(3)
            "FitH", "FitBH" -> coordinate(2)
            "FitR" -> coordinate(5)
            else -> null
        }?.takeIf(Float::isFinite)
        val rotation = Math.floorMod(page.rotation, 360)
        val point = PdfEngine.displayed(page,
            (left ?: if (rotation == 180 || rotation == 270) crop.upperRightX else crop.lowerLeftX) - crop.lowerLeftX,
            (top ?: if (rotation == 180 || rotation == 270) crop.lowerLeftY else crop.upperRightY) - crop.lowerLeftY)
        val specifiesHorizontal = if (rotation % 180 == 0) left != null else top != null
        return PdfLocation(index, point.y.coerceIn(0f, 1f), point.x.coerceIn(0f, 1f).takeIf { specifiesHorizontal })
    }

    fun links(): Map<Int, List<PdfLink>> = buildMap {
        pages.forEachIndexed { index, page ->
            val links = runCatching { page.annotations }.getOrDefault(emptyList())
                .filterIsInstance<PDAnnotationLink>()
                .mapNotNull { annotation -> runCatching { link(page, annotation) }.getOrNull() }
            if (links.isNotEmpty()) put(index, links)
        }
    }

    private fun link(page: PDPage, annotation: PDAnnotationLink): PdfLink? {
        val action = annotation.action
        val target = when (action) {
            is PDActionURI -> webAddress(action.uri.orEmpty())?.let(PdfTarget::Web)
            is PDActionGoTo -> location(action.destination)?.let(PdfTarget::Internal)
            null -> location(annotation.destination)?.let(PdfTarget::Internal)
            else -> null
        } ?: return null
        val crop = page.cropBox
        fun area(values: List<Float>): Box? {
            val points = values.chunked(2).map { (x, y) ->
                PdfEngine.displayed(page, x - crop.lowerLeftX, y - crop.lowerLeftY)
            }
            return Box(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
                .takeIf(Box::valid)
        }
        val areas = annotation.quadPoints?.toList()?.chunked(8)?.filter { it.size == 8 }?.mapNotNull(::area).orEmpty()
            .ifEmpty {
                val rect = annotation.rectangle ?: return null
                listOfNotNull(area(listOf(rect.lowerLeftX, rect.lowerLeftY, rect.upperRightX, rect.upperRightY)))
            }
        return areas.takeIf { it.isNotEmpty() }?.let { PdfLink(it, target) }
    }

    private fun webAddress(value: String): String? {
        if (value.isBlank()) return null
        val url = URI(if (value.startsWith("www.", true)) "https://$value" else value.trim().replace(" ", "%20"))
        val resolved = if (url.isAbsolute) url else catalog.uri?.base?.let { URI(it).resolve(url) } ?: return null
        return resolved.toString().takeIf {
            resolved.rawAuthority != null && (resolved.scheme.equals("https", true) || resolved.scheme.equals("http", true))
        }
    }
}

package com.cloudnx.lectorpdf

import androidx.compose.ui.geometry.Offset
import kotlin.math.hypot

internal enum class InkMode { DRAW, ERASE }

internal fun encodeStrokes(strokes: List<List<Offset>>) =
    strokes.joinToString("|") { stroke -> stroke.joinToString(";") { "${it.x},${it.y}" } }

internal fun decodeStrokes(encoded: String): List<List<Offset>> = encoded.split('|').mapNotNull { stroke ->
    stroke.split(';').mapNotNull point@{ point ->
        val parts = point.split(',')
        if (parts.size != 2) return@point null
        val x = parts[0].toFloatOrNull() ?: return@point null
        val y = parts[1].toFloatOrNull() ?: return@point null
        Offset(x, y).takeIf { x.isFinite() && y.isFinite() }
    }.takeIf { it.size >= 2 }
}

internal fun Annotation.strokes(): List<List<Offset>> = decodeStrokes(geometry)

internal fun strokeBounds(strokes: List<List<Offset>>, paddingX: Float, paddingY: Float): Box {
    val points = strokes.flatten()
    return Box(points.minOf { it.x } - paddingX, points.minOf { it.y } - paddingY,
        points.maxOf { it.x } + paddingX, points.maxOf { it.y } + paddingY)
}

internal fun Annotation.hitForErase(point: Offset, radius: Float): Boolean {
    if (kind != "ink" && kind != "signature") {
        return boxes().any { it.distance(point.x, point.y) <= radius }
    }
    return strokes().any { stroke ->
        stroke.zipWithNext().any { (start, end) ->
            val segment = end - start
            val length = segment.getDistanceSquared()
            val projected = if (length == 0f) 0f else
                (((point.x - start.x) * segment.x + (point.y - start.y) * segment.y) / length).coerceIn(0f, 1f)
            val near = start + segment * projected
            hypot(point.x - near.x, point.y - near.y) <= radius
        }
    }
}

package com.cloudnx.lectorpdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.roundToInt

internal fun annotationColor(color: Int, night: Boolean): Int {
    if (!night || maxOf(Color.red(color), Color.green(color), Color.blue(color)) >= 125) return color
    return Color.rgb((Color.red(color) + 255) / 2, (Color.green(color) + 255) / 2, (Color.blue(color) + 255) / 2)
}

fun Canvas.drawAnnotations(notes: List<Annotation>, dimensions: PageSize, left: Float, width: Float, height: Float, night: Boolean = false) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    for (mark in notes) {
        if (mark.kind == "ink" || mark.kind == "signature") {
            paint.color = annotationColor(mark.color, night)
            paint.strokeWidth = (mark.size * width / dimensions.width).coerceAtLeast(1f)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            for (stroke in mark.strokes()) {
                val path = Path()
                path.moveTo(left + stroke.first().x * width, stroke.first().y * height)
                for (point in stroke.drop(1)) path.lineTo(left + point.x * width, point.y * height)
                drawPath(path, paint)
            }
            paint.style = Paint.Style.FILL
            continue
        }
        for (box in mark.boxes()) {
            if (!box.valid()) continue
            val x = left + box.left * width
            val y = box.top * height
            val w = box.width * width
            val h = box.height * height
            paint.color = annotationColor(mark.color, night)
            when (mark.kind) {
                "underline", "strike" -> {
                    val underline = mark.kind == "underline"
                    val baseline = y + h * if (underline) .92f else .48f
                    paint.strokeWidth = (h * .10f).coerceAtLeast(1.6f)
                    drawLine(x, baseline, x + w, baseline, paint)
                }
                "note" -> {
                    val radius = (w * .47f).coerceAtLeast(7f)
                    val cx = x + radius
                    val cy = y + radius
                    drawCircle(cx, cy, radius, paint)
                    paint.color = Color.rgb(37, 48, 61)
                    paint.strokeWidth = (radius * .13f).coerceAtLeast(1f)
                    drawLine(cx - radius * .44f, cy - radius * .19f, cx + radius * .44f, cy - radius * .19f, paint)
                    drawLine(cx - radius * .44f, cy + radius * .22f, cx + radius * .23f, cy + radius * .22f, paint)
                }
                "text" -> drawFreeText(mark.text, mark.size, paint.color, dimensions, box, left, width, height)
                else -> {
                    paint.alpha = 92
                    drawRect(x, y, x + w, y + h, paint)
                }
            }
        }
    }
}

fun Canvas.drawFreeText(value: String, size: Float, color: Int, dimensions: PageSize, box: Box,
                        left: Float, width: Float, height: Float) {
    if (value.isEmpty()) return
    val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size * width / dimensions.width }
    val layout = StaticLayout.Builder.obtain(value, 0, value.length, text, (box.width * width).roundToInt().coerceAtLeast(1))
        .setIncludePad(false).build()
    val count = save()
    translate(left + box.left * width, box.top * height)
    clipRect(0f, 0f, box.width * width, box.height * height + 1f)
    layout.draw(this)
    restoreToCount(count)
}

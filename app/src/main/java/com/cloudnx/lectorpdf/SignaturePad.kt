package com.cloudnx.lectorpdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val PAD_RATIO = 2.6f

@Composable
internal fun SignaturePad(close: () -> Unit, place: (List<List<Offset>>) -> Unit) {
    val completed = remember { mutableStateListOf<List<Offset>>() }
    val active = remember { mutableStateListOf<Offset>() }
    val ink = MaterialTheme.colorScheme.onSurface
    val areaDescription = stringResource(R.string.signature_area_cd)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.signature_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(PAD_RATIO)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .semantics { contentDescription = areaDescription }
                    .pointerInput(Unit) {
                        fun normalized(point: Offset) = Offset(
                            (point.x / size.width).coerceIn(0f, 1f), (point.y / size.height).coerceIn(0f, 1f)
                        )
                        detectDragGestures(
                            onDragStart = { active.clear(); active.add(normalized(it)) },
                            onDragEnd = { if (active.size > 1) completed.add(active.toList()); active.clear() },
                            onDragCancel = { active.clear() }
                        ) { change, _ ->
                            change.consume()
                            active.add(normalized(change.position))
                        }
                    }
            ) {
                for (stroke in completed + listOf(active)) {
                    for (index in 1 until stroke.size) {
                        val first = stroke[index - 1]
                        val last = stroke[index]
                        drawLine(
                            ink,
                            Offset(first.x * size.width, first.y * size.height),
                            Offset(last.x * size.width, last.y * size.height),
                            2.dp.toPx(),
                            StrokeCap.Round
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { place(completed.toList()) }, enabled = completed.isNotEmpty()) {
                Text(stringResource(R.string.signature_place))
            }
        },
        dismissButton = {
            TextButton(onClick = { completed.clear(); active.clear() }, enabled = completed.isNotEmpty()) {
                Text(stringResource(R.string.signature_clear))
            }
        }
    )
}

internal fun placeSignature(strokes: List<List<Offset>>, point: Offset, page: PageSize): List<List<Offset>> {
    val bounds = strokeBounds(strokes, 0f, 0f)
    val actualWidth = bounds.width.coerceAtLeast(.02f)
    val actualHeight = bounds.height.coerceAtLeast(.02f)
    val scale = minOf(.36f / actualWidth, .22f * PAD_RATIO / (actualHeight * page.ratio))
    val width = scale * actualWidth
    val height = scale * actualHeight * page.ratio / PAD_RATIO
    val left = point.x.coerceIn(0f, 1f - width)
    val top = point.y.coerceIn(0f, 1f - height)
    return strokes.map { stroke ->
        stroke.map { Offset(left + (it.x - bounds.left) * scale, top + (it.y - bounds.top) * scale * page.ratio / PAD_RATIO) }
    }
}

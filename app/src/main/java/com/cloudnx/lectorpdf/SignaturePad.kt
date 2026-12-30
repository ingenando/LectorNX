@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

private const val PAD_RATIO = 2.6f

@Composable
internal fun SignaturePad(
    close: () -> Unit,
    defaultName: String,
    place: (strokes: List<List<Offset>>, saveForReuse: Boolean, name: String) -> Unit
) {
    val completed = remember { mutableStateListOf<List<Offset>>() }
    val active = remember { mutableStateListOf<Offset>() }
    var saveForReuse by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("") }
    val ink = MaterialTheme.colorScheme.onSurface
    val areaDescription = stringResource(R.string.signature_area_cd)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.signature_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = LectorSpacing.minTouchTarget)
                        .clickable { saveForReuse = !saveForReuse },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = saveForReuse, onCheckedChange = { saveForReuse = it })
                    Text(
                        text = stringResource(R.string.signature_save_toggle),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (saveForReuse) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.signature_name_label)) },
                        placeholder = { Text(defaultName) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { place(completed.toList(), saveForReuse, name.ifBlank { defaultName }) },
                enabled = completed.isNotEmpty()
            ) {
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

@Composable
internal fun SavedSignaturesSheet(
    signatures: List<SavedSignature>,
    onDismiss: () -> Unit,
    onNewSignature: () -> Unit,
    onSelect: (SavedSignature) -> Unit,
    onDelete: (SavedSignature) -> Unit
) {
    val ink = MaterialTheme.colorScheme.onSurface
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, bottom = LectorSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.signature_saved_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmallEmphasized
                )
                FilledTonalButton(onClick = onNewSignature) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(LectorSpacing.xs))
                    Text(stringResource(R.string.reader_sign_new))
                }
            }
            if (signatures.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Text(
                        text = stringResource(R.string.signature_saved_empty),
                        modifier = Modifier.padding(LectorSpacing.xl),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    itemsIndexed(signatures, key = { _, item -> item.id }) { index, item ->
                        SegmentedListItem(
                            onClick = { onSelect(item) },
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = signatures.size),
                            colors = ListItemDefaults.segmentedColors(),
                            leadingContent = {
                                Canvas(
                                    modifier = Modifier
                                        .width(84.dp)
                                        .height(40.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    for (stroke in item.strokes) {
                                        for (i in 1 until stroke.size) {
                                            val a = stroke[i - 1]
                                            val b = stroke[i]
                                            drawLine(
                                                color = ink,
                                                start = Offset(a.x * size.width, a.y * size.height),
                                                end = Offset(b.x * size.width, b.y * size.height),
                                                strokeWidth = 1.6.dp.toPx(),
                                                cap = StrokeCap.Round
                                            )
                                        }
                                    }
                                }
                            },
                            supportingContent = {
                                Text(readableDate(item.createdAt), style = MaterialTheme.typography.bodySmall)
                            },
                            trailingContent = {
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(Icons.Default.DeleteOutline, stringResource(R.string.signature_delete_cd))
                                }
                            }
                        ) {
                            Text(item.name, style = MaterialTheme.typography.titleSmallEmphasized)
                        }
                    }
                }
            }
        }
    }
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

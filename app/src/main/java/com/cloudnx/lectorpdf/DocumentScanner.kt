@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Normalized crop rectangle in [0f, 1f] image coordinates.
 */
data class CropBounds(
    val left: Float = 0.04f,
    val top: Float = 0.04f,
    val right: Float = 0.96f,
    val bottom: Float = 0.96f
) {
    fun normalized(minSpan: Float = 0.12f): CropBounds {
        val span = minSpan.coerceIn(0.05f, 0.5f)
        val l = left.coerceIn(0f, 1f - span)
        val t = top.coerceIn(0f, 1f - span)
        val r = right.coerceIn(l + span, 1f)
        val b = bottom.coerceIn(t + span, 1f)
        return CropBounds(l, t, r, b)
    }

    fun isFullImage(): Boolean = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f

    fun toPixelRect(width: Int, height: Int): IntArray {
        val clean = normalized()
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val x = (clean.left * w).roundToInt().coerceIn(0, w - 1)
        val y = (clean.top * h).roundToInt().coerceIn(0, h - 1)
        val rightPx = (clean.right * w).roundToInt().coerceIn(x + 1, w)
        val bottomPx = (clean.bottom * h).roundToInt().coerceIn(y + 1, h)
        return intArrayOf(x, y, rightPx - x, bottomPx - y)
    }
}

enum class CropCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

internal fun adjustCropCorner(
    bounds: CropBounds,
    corner: CropCorner,
    dx: Float,
    dy: Float,
    minSpan: Float = 0.12f
): CropBounds {
    val span = minSpan.coerceIn(0.05f, 0.5f)
    return when (corner) {
        CropCorner.TOP_LEFT -> bounds.copy(
            left = (bounds.left + dx).coerceIn(0f, bounds.right - span),
            top = (bounds.top + dy).coerceIn(0f, bounds.bottom - span)
        )
        CropCorner.TOP_RIGHT -> bounds.copy(
            right = (bounds.right + dx).coerceIn(bounds.left + span, 1f),
            top = (bounds.top + dy).coerceIn(0f, bounds.bottom - span)
        )
        CropCorner.BOTTOM_LEFT -> bounds.copy(
            left = (bounds.left + dx).coerceIn(0f, bounds.right - span),
            bottom = (bounds.bottom + dy).coerceIn(bounds.top + span, 1f)
        )
        CropCorner.BOTTOM_RIGHT -> bounds.copy(
            right = (bounds.right + dx).coerceIn(bounds.left + span, 1f),
            bottom = (bounds.bottom + dy).coerceIn(bounds.top + span, 1f)
        )
    }
}

data class ScannedPage(
    val id: String,
    val file: File,
    val crop: CropBounds = CropBounds(),
    val rotation: Int = 0
)

@Composable
internal fun ColumnScope.ScanToPdfTool(
    model: LectorViewModel,
    state: ToolState,
    onCreatePdf: (applyOcr: Boolean) -> Unit
) {
    val resources = LocalResources.current
    var applyOcr by rememberSaveable { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var pendingCapture by remember { mutableStateOf<Pair<File, Uri>?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val current = pendingCapture
        pendingCapture = null
        if (captured && current != null && current.first.exists() && current.first.length() > 0L) {
            model.addScannedCapture(current.first)
            editingIndex = state.scans.size
        } else {
            current?.first?.delete()
        }
    }

    fun launchCamera() {
        val prepared = runCatching { model.repository.newScanCapture() }.getOrElse {
            model.notice(pdfError(it))
            return
        }
        pendingCapture = prepared
        try {
            cameraLauncher.launch(prepared.second)
        } catch (_: ActivityNotFoundException) {
            prepared.first.delete()
            pendingCapture = null
            model.notice(resources.getString(R.string.scan_camera_unavailable))
        }
    }

    Column(
        modifier = Modifier.padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
        verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
    ) {
        SectionLabel(stringResource(R.string.tools_step_choose))
        FilledTonalButton(onClick = ::launchCamera) {
            Icon(Icons.Default.PhotoCamera, null, Modifier.size(LectorSpacing.iconSizeSm))
            Spacer(Modifier.width(LectorSpacing.sm))
            Text(stringResource(if (state.scans.isEmpty()) R.string.scan_take_photo else R.string.scan_add_photo))
        }
        if (state.scans.isEmpty()) {
            Text(
                text = stringResource(R.string.scan_empty_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }

    LazyColumn(
        modifier = Modifier.weight(1f).padding(horizontal = LectorSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        itemsIndexed(state.scans, key = { _, page -> page.id }) { index, scan ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = state.scans.size),
                colors = ListItemDefaults.segmentedColors(),
                leadingContent = {
                    Thumbnail(Triple(scan.id, scan.rotation, scan.crop), Modifier.width(44.dp).height(58.dp)) {
                        withContext(Dispatchers.IO) { ImagePdf.decodeCroppedPreview(scan, maxSide = 320) }
                    }
                },
                supportingContent = {
                    Text(
                        text = if (scan.rotation != 0) "${scan.rotation}°" else stringResource(R.string.scan_crop_action),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { editingIndex = index }) {
                            Icon(Icons.Default.Crop, stringResource(R.string.scan_crop_action))
                        }
                        IconButton(onClick = { model.rotateScanPage(index) }) {
                            Icon(Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.scan_rotate_cd))
                        }
                        IconButton(onClick = { model.removeScanPage(index) }) {
                            Icon(Icons.Default.Close, stringResource(R.string.scan_remove_cd))
                        }
                    }
                },
                onClick = { editingIndex = index }
            ) {
                Text(
                    text = stringResource(R.string.common_page_number, index + 1),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (state.scans.isNotEmpty()) {
            item(key = "ocr_option") {
                Spacer(Modifier.height(LectorSpacing.md))
                SegmentedListItem(
                    onClick = { applyOcr = !applyOcr },
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    colors = ListItemDefaults.segmentedColors(),
                    leadingContent = { IconBadge(Icons.Default.DocumentScanner, round = true) },
                    supportingContent = { Text(stringResource(R.string.scan_ocr_toggle_desc)) },
                    trailingContent = { Switch(checked = applyOcr, onCheckedChange = { applyOcr = it }) }
                ) {
                    Text(stringResource(R.string.scan_ocr_toggle), style = MaterialTheme.typography.titleSmallEmphasized)
                }
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
        ) {
            Text(
                text = if (state.scans.size == 1) stringResource(R.string.common_page_count_one)
                else stringResource(R.string.common_page_count_other, state.scans.size),
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            Button(
                onClick = { onCreatePdf(applyOcr) },
                enabled = state.scans.isNotEmpty()
            ) {
                Icon(Icons.Default.PictureAsPdf, null, Modifier.size(LectorSpacing.iconSizeSm))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(stringResource(R.string.scan_save_pdf))
            }
        }
    }

    val currentIndex = editingIndex
    val editingPage = currentIndex?.let { state.scans.getOrNull(it) }
    if (currentIndex != null && editingPage != null) {
        CropPageDialog(
            page = editingPage,
            onDismiss = { editingIndex = null },
            onApply = { crop, rotation ->
                model.updateScanPage(currentIndex, crop, rotation)
                editingIndex = null
            }
        )
    }
}

@Composable
private fun CropPageDialog(
    page: ScannedPage,
    onDismiss: () -> Unit,
    onApply: (CropBounds, Int) -> Unit
) {
    var bounds by remember(page.id) { mutableStateOf(page.crop) }
    var rotation by remember(page.id) { mutableIntStateOf(page.rotation) }
    val preview by produceState<Bitmap?>(null, page.file, rotation) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                val base = ImagePdf.decodeForPreview(page.file, maxSide = 1200)
                if (rotation == 0) base else {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
                        .also { if (it !== base) base.recycle() }
                }
            }
        }.getOrNull()
    }
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(LectorSpacing.lg),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.scan_crop_title),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLargeEmphasized
                    )
                    IconButton(onClick = { rotation = (rotation + 90) % 360 }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.scan_rotate_cd))
                    }
                    TextButton(onClick = { bounds = CropBounds(0f, 0f, 1f, 1f) }) {
                        Text(stringResource(R.string.scan_crop_reset))
                    }
                }
                Text(
                    text = stringResource(R.string.scan_crop_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black, MaterialTheme.shapes.large),
                    contentAlignment = Alignment.Center
                ) {
                    val bitmap = preview
                    if (bitmap == null) {
                        LectorLoadingIndicator(Modifier.size(40.dp))
                    } else {
                        val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(LectorSpacing.sm),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(ratio, matchHeightConstraintsFirst = false)
                                    .fillMaxSize()
                            ) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.FillBounds
                                )
                                var activeCorner by remember { mutableStateOf<CropCorner?>(null) }
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                                    val corners = listOf(
                                                        CropCorner.TOP_LEFT to Offset(bounds.left * w, bounds.top * h),
                                                        CropCorner.TOP_RIGHT to Offset(bounds.right * w, bounds.top * h),
                                                        CropCorner.BOTTOM_LEFT to Offset(bounds.left * w, bounds.bottom * h),
                                                        CropCorner.BOTTOM_RIGHT to Offset(bounds.right * w, bounds.bottom * h)
                                                    )
                                                    activeCorner = corners.minByOrNull { (_, pt) -> (pt - start).getDistance() }?.first
                                                },
                                                onDragEnd = { activeCorner = null },
                                                onDragCancel = { activeCorner = null }
                                            ) { change, drag ->
                                                change.consume()
                                                val corner = activeCorner ?: return@detectDragGestures
                                                val dx = drag.x / size.width.toFloat().coerceAtLeast(1f)
                                                val dy = drag.y / size.height.toFloat().coerceAtLeast(1f)
                                                bounds = adjustCropCorner(bounds, corner, dx, dy)
                                            }
                                        }
                                ) {
                                    val l = bounds.left * size.width
                                    val t = bounds.top * size.height
                                    val r = bounds.right * size.width
                                    val b = bounds.bottom * size.height
                                    val scrim = Color.Black.copy(alpha = 0.52f)
                                    drawRect(scrim, Offset.Zero, Size(size.width, t))
                                    drawRect(scrim, Offset(0f, b), Size(size.width, size.height - b))
                                    drawRect(scrim, Offset(0f, t), Size(l, b - t))
                                    drawRect(scrim, Offset(r, t), Size(size.width - r, b - t))
                                    // Rule-of-thirds grid
                                    val gridColor = Color.White.copy(alpha = 0.4f)
                                    val thirdW = (r - l) / 3f
                                    val thirdH = (b - t) / 3f
                                    for (i in 1..2) {
                                        drawLine(gridColor, Offset(l + thirdW * i, t), Offset(l + thirdW * i, b), 1.dp.toPx())
                                        drawLine(gridColor, Offset(l, t + thirdH * i), Offset(r, t + thirdH * i), 1.dp.toPx())
                                    }
                                    drawRect(primary, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 2.5.dp.toPx()))
                                    val handleRadius = 11.dp.toPx()
                                    for (pt in listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))) {
                                        drawCircle(primary, handleRadius, pt)
                                        drawCircle(onPrimary, handleRadius * 0.45f, pt)
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    Button(onClick = { onApply(bounds.normalized(), rotation) }) {
                        Text(stringResource(R.string.common_accept))
                    }
                }
            }
        }
    }
}

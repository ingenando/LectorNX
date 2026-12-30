package com.cloudnx.lectorpdf

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import kotlin.math.abs

internal fun ToolMode.icon(): ImageVector = when (this) {
    ToolMode.MERGE -> Icons.AutoMirrored.Filled.MergeType
    ToolMode.EXTRACT -> Icons.AutoMirrored.Filled.CallSplit
    ToolMode.ROTATE -> Icons.AutoMirrored.Filled.RotateRight
    ToolMode.DELETE -> Icons.Default.DeleteOutline
    ToolMode.REORDER -> Icons.Default.Reorder
    ToolMode.SPLIT -> Icons.Default.ContentCut
    ToolMode.OCR -> Icons.Default.DocumentScanner
    ToolMode.PRINT -> Icons.Default.Print
    ToolMode.COMPRESS -> Icons.Default.Compress
    ToolMode.PDF_TO_IMAGE -> Icons.Default.Image
    ToolMode.IMAGE_TO_PDF -> Icons.Default.PictureAsPdf
    ToolMode.SCAN -> Icons.Default.PhotoCamera
    ToolMode.PROTECT -> Icons.Default.Lock
    ToolMode.UNPROTECT -> Icons.Default.LockOpen
}

private fun ToolMode.detailRes(): Int = when (this) {
    ToolMode.MERGE -> R.string.tool_merge_detail
    ToolMode.EXTRACT -> R.string.tool_extract_detail
    ToolMode.ROTATE -> R.string.tool_rotate_detail
    ToolMode.DELETE -> R.string.tool_delete_detail
    ToolMode.REORDER -> R.string.tool_reorder_detail
    ToolMode.SPLIT -> R.string.tool_split_detail
    ToolMode.OCR -> R.string.tool_ocr_detail
    ToolMode.PRINT -> R.string.tool_print_detail
    ToolMode.COMPRESS -> R.string.tool_compress_detail
    ToolMode.PDF_TO_IMAGE -> R.string.tool_pdf_to_image_detail
    ToolMode.IMAGE_TO_PDF -> R.string.tool_image_to_pdf_detail
    ToolMode.SCAN -> R.string.tool_scan_detail
    ToolMode.PROTECT -> R.string.tool_protect_detail
    ToolMode.UNPROTECT -> R.string.tool_unprotect_detail
}

private data class ToolGroup(val titleRes: Int, val modes: List<ToolMode>)

private val toolGroups = listOf(
    ToolGroup(
        R.string.tools_group_organize,
        listOf(ToolMode.MERGE, ToolMode.SPLIT, ToolMode.EXTRACT, ToolMode.DELETE, ToolMode.REORDER, ToolMode.ROTATE)
    ),
    ToolGroup(
        R.string.tools_group_convert,
        listOf(ToolMode.SCAN, ToolMode.IMAGE_TO_PDF, ToolMode.PDF_TO_IMAGE, ToolMode.OCR)
    ),
    ToolGroup(
        R.string.tools_group_security,
        listOf(ToolMode.PROTECT, ToolMode.UNPROTECT)
    ),
    ToolGroup(
        R.string.tools_group_optimize,
        listOf(ToolMode.COMPRESS, ToolMode.PRINT)
    )
)

@Composable
fun ToolActions(open: (ToolMode) -> Unit) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val columns = if (config.screenWidthDp >= 600) 3 else 2
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.xl)) {
        for (group in toolGroups) {
            Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                SectionLabel(stringResource(group.titleRes))
                val rows = group.modes.chunked(columns)
                Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
                    for (row in rows) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                        ) {
                            for (mode in row) {
                                ToolGridTile(mode = mode, modifier = Modifier.weight(1f)) { open(mode) }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolGridTile(mode: ToolMode, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.heightIn(min = 124.dp).clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            IconBadge(mode.icon())
            Text(
                text = stringResource(mode.labelRes),
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(mode.detailRes()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ToolsScreen(model: LectorViewModel) {
    val context = LocalContext.current
    val state by model.tool.collectAsStateWithLifecycle()
    val mode = state.mode
    var range by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) model.inputs(getUris(data), data.flags)
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.runTool(uri)
    }

    var pendingScanOcr by remember { mutableStateOf(false) }
    val createScan = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.createScanPdf(uri, pendingScanOcr)
    }

    var pendingPassword by remember { mutableStateOf("") }
    val createProtected = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val secret = pendingPassword
        pendingPassword = ""
        if (uri != null && secret.isNotEmpty()) model.protectPdf(uri, secret)
    }
    val createUnprotected = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val secret = pendingPassword
        pendingPassword = ""
        if (uri != null && secret.isNotEmpty()) model.unprotectPdf(uri, secret)
    }

    var partLength by remember(mode, state.files) { mutableStateOf("1") }
    val latestPartLength by rememberUpdatedState(partLength.toIntOrNull())
    val archive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) latestPartLength?.let { model.splitPdf(uri, it) }
    }

    Column(Modifier.fillMaxSize()) {
        TopHeading(
            title = if (mode == null) stringResource(R.string.tools_title) else stringResource(mode.labelRes),
            back = if (mode == null) null else model::back
        )
        if (mode == null) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.sm, bottom = LectorSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.lg)
            ) {
                ToolActions(model::changeTool)
            }
        } else if (mode == ToolMode.SCAN) {
            ScanToPdfTool(model, state) { applyOcr ->
                pendingScanOcr = applyOcr
                createScan.launch(mode.filename)
            }
        } else if (mode == ToolMode.PROTECT) {
            ProtectPdfTool(state, { open.launch(pdfPicker()) }) { password ->
                pendingPassword = password
                createProtected.launch(mode.filename)
            }
        } else if (mode == ToolMode.UNPROTECT) {
            UnprotectPdfTool(state, { open.launch(pdfPicker()) }) { currentPassword ->
                pendingPassword = currentPassword
                createUnprotected.launch(mode.filename)
            }
        } else if (mode == ToolMode.PRINT) {
            SimplePdfTool(state, { open.launch(pdfPicker()) }, stringResource(R.string.tool_print_label)) {
                model.preparePrint { printPdf(context, model, it) }
            }
        } else if (mode == ToolMode.COMPRESS) {
            SimplePdfTool(state, { open.launch(pdfPicker()) }, stringResource(R.string.tool_save_compressed)) { create.launch(mode.filename) }
        } else if (mode == ToolMode.SPLIT) {
            val count = state.files.singleOrNull()?.sizes?.size ?: 0
            val length = if (count > 1) partLength.toIntOrNull()?.takeIf { it in 1 until count } else null
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                SectionLabel(stringResource(R.string.tools_step_choose))
                FilledTonalButton(onClick = { open.launch(pdfPicker()) }) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
                    Spacer(Modifier.width(LectorSpacing.sm))
                    Text(stringResource(if (count == 0) R.string.tool_choose_pdf else R.string.tool_change_pdf))
                }
                state.files.singleOrNull()?.let {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                        ) {
                            IconBadge(Icons.Default.PictureAsPdf)
                            Column(Modifier.weight(1f)) {
                                Text(it.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                                Text(stringResource(R.string.common_page_count_other, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (count > 1) {
                    SectionLabel(stringResource(R.string.tools_step_configure))
                    OutlinedTextField(
                        value = partLength,
                        onValueChange = { partLength = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.tool_split_pages_per_file)) },
                        supportingText = {
                            Text(
                                length?.let { stringResource(R.string.tool_split_zip_count, 1 + (count - 1) / it) }
                                    ?: stringResource(R.string.tool_split_range_hint, count - 1)
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = length == null
                    )
                } else if (count == 1) {
                    Text(stringResource(R.string.tool_split_min_pages), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(onClick = { archive.launch(mode.filename) }, enabled = length != null) {
                        Icon(Icons.Default.SaveAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(LectorSpacing.sm))
                        Text(stringResource(R.string.tool_save_zip))
                    }
                }
            }
        } else if (mode == ToolMode.PDF_TO_IMAGE) {
            PdfToImages(model, state) { open.launch(pdfPicker()) }
        } else if (mode == ToolMode.IMAGE_TO_PDF) {
            ImagesToPdf(model, state) { create.launch(mode.filename) }
        } else {
            val merged = mode == ToolMode.MERGE
            val pages = state.files.sumOf { it.sizes.size }
            val ready = when (mode) {
                ToolMode.MERGE -> state.files.size >= 2
                ToolMode.EXTRACT, ToolMode.OCR -> state.selected.isNotEmpty()
                ToolMode.ROTATE -> state.rotations.isNotEmpty()
                ToolMode.DELETE -> state.selected.isNotEmpty() && state.selected.size < pages
                ToolMode.REORDER -> state.order.withIndex().any { (index, page) -> page != index }
                ToolMode.SPLIT, ToolMode.PRINT, ToolMode.COMPRESS, ToolMode.PDF_TO_IMAGE,
                ToolMode.IMAGE_TO_PDF, ToolMode.SCAN, ToolMode.PROTECT, ToolMode.UNPROTECT -> false
            }
            val outputPages = when (mode) {
                ToolMode.EXTRACT -> state.selected.size
                ToolMode.DELETE -> pages - state.selected.size
                else -> pages
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                FilledTonalButton(onClick = { open.launch(pdfPicker(merged)) }) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
                    Spacer(Modifier.width(LectorSpacing.sm))
                    Text(
                        stringResource(
                            when {
                                merged && state.files.isNotEmpty() -> R.string.tool_add_pdf
                                merged || pages == 0 -> R.string.tool_choose_pdf
                                else -> R.string.tool_change_pdf
                            }
                        )
                    )
                }
                if (pages > 0) {
                    Text(
                        text = if (merged) stringResource(R.string.common_page_count_total, pages)
                        else stringResource(R.string.common_page_count_other, pages),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (state.files.isEmpty()) {
                Column(Modifier.weight(1f).padding(LectorSpacing.lg), verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                    Text(stringResource(if (merged) R.string.tool_merge_empty else R.string.tool_single_empty))
                }
            } else if (merged) {
                Text(
                    text = stringResource(R.string.tool_merge_drag_hint),
                    modifier = Modifier.padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                ) {
                    itemsIndexed(state.files, key = { _, file -> file.source.uri }) { index, file ->
                        MergeRow(model, file, index, state.files.size)
                    }
                }
            } else if (mode == ToolMode.REORDER) {
                val input = state.files.single()
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(LectorSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                ) {
                    itemsIndexed(state.order, key = { _, page -> page }) { index, page ->
                        SectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(LectorSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                            ) {
                                Thumbnail(input.source.file.path to page, Modifier.width(44.dp).height(56.dp)) {
                                    model.repository.toolThumb(input, page)
                                }
                                Text(stringResource(R.string.common_page_number, page + 1), Modifier.weight(1f))
                                IconButton(onClick = { model.moveToolPage(index, index - 1) }, enabled = index > 0) {
                                    Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.tool_move_page_up_cd, page + 1))
                                }
                                IconButton(onClick = { model.moveToolPage(index, index + 1) }, enabled = index < state.order.lastIndex) {
                                    Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.tool_move_page_down_cd, page + 1))
                                }
                            }
                        }
                    }
                }
            } else {
                val input = state.files.single()
                Text(
                    text = input.source.name,
                    modifier = Modifier.padding(horizontal = LectorSpacing.lg),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMediumEmphasized
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                ) {
                    AssistChip(
                        onClick = { model.selectPages((0 until pages).toSet()) },
                        label = { Text(stringResource(R.string.tool_select_all)) },
                        leadingIcon = { Icon(Icons.Default.SelectAll, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { model.selectPages(emptySet()) },
                        label = { Text(stringResource(R.string.tool_select_none)) }
                    )
                    if (mode in setOf(ToolMode.EXTRACT, ToolMode.DELETE, ToolMode.OCR)) {
                        AssistChip(
                            onClick = { range = true },
                            label = { Text(stringResource(R.string.tool_enter_range)) },
                            leadingIcon = { Icon(Icons.Default.Numbers, null, Modifier.size(18.dp)) }
                        )
                    }
                }
                if (mode == ToolMode.ROTATE) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = LectorSpacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                    ) {
                        for ((angle, icon, labelRes) in listOf(
                            Triple(-90, Icons.AutoMirrored.Filled.RotateLeft, R.string.tool_rotate_minus_90),
                            Triple(90, Icons.AutoMirrored.Filled.RotateRight, R.string.tool_rotate_plus_90),
                            Triple(180, Icons.Default.Sync, R.string.tool_rotate_180)
                        )) {
                            OutlinedButton(onClick = { model.rotatePages(angle) }, enabled = state.selected.isNotEmpty()) {
                                Icon(icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(LectorSpacing.xs))
                                Text(stringResource(labelRes))
                            }
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(LectorSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                ) {
                    items(pages) { page ->
                        val chosen = page in state.selected
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable {
                                model.selectPages(if (chosen) state.selected - page else state.selected + page)
                            }
                        ) {
                            Column(Modifier.padding(LectorSpacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                                Thumbnail(input.source.file.path to page, Modifier.fillMaxWidth().height(108.dp), state.rotations[page] ?: 0) {
                                    model.repository.toolThumb(input, page)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)) {
                                    if (chosen) Icon(
                                        Icons.Default.CheckCircle,
                                        stringResource(R.string.tool_page_selected_cd),
                                        Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.common_page_number, page + 1),
                                        modifier = Modifier.padding(vertical = LectorSpacing.xs),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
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
                        text = if (mode == ToolMode.ROTATE) stringResource(R.string.tool_rotated_count, state.rotations.size)
                        else stringResource(R.string.common_page_count_other, outputPages),
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(onClick = { create.launch(mode.filename) }, enabled = ready) {
                        Icon(Icons.Default.SaveAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(LectorSpacing.sm))
                        Text(stringResource(if (mode == ToolMode.OCR) R.string.tool_ocr_run else R.string.tool_save_pdf))
                    }
                }
            }
            if (range) {
                InputDialog(
                    title = stringResource(R.string.tool_range_title),
                    field = stringResource(R.string.tool_range_example),
                    initial = "",
                    dismiss = { range = false },
                    submit = { parseRange(it, pages)?.let(model::selectPages) },
                    keyboard = KeyboardType.Text,
                    valid = { parseRange(it, pages) != null },
                    error = stringResource(R.string.tool_range_error, pages),
                    action = stringResource(R.string.tool_range_action)
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SimplePdfTool(state: ToolState, choose: () -> Unit, label: String, run: () -> Unit) {
    val input = state.files.singleOrNull()
    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(LectorSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
    ) {
        SectionLabel(stringResource(R.string.tools_step_choose))
        FilledTonalButton(onClick = choose) {
            Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
            Spacer(Modifier.width(LectorSpacing.sm))
            Text(stringResource(if (input == null) R.string.tool_choose_pdf else R.string.tool_change_pdf))
        }
        if (input != null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                ) {
                    IconBadge(Icons.Default.PictureAsPdf)
                    Column(Modifier.weight(1f)) {
                        Text(input.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            text = stringResource(R.string.common_page_count_other, input.sizes.size),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            horizontalArrangement = Arrangement.End
        ) {
            Button(onClick = run, enabled = input != null) { Text(label) }
        }
    }
}

@Composable
private fun ColumnScope.ProtectPdfTool(state: ToolState, choose: () -> Unit, onProtect: (String) -> Unit) {
    val input = state.files.singleOrNull()
    var password by remember(input?.source?.uri) { mutableStateOf("") }
    var confirm by remember(input?.source?.uri) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val mismatch = confirm.isNotEmpty() && password != confirm
    val ready = input != null && password.isNotBlank() && password == confirm

    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(LectorSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
    ) {
        SectionLabel(stringResource(R.string.tools_step_choose))
        FilledTonalButton(onClick = choose) {
            Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
            Spacer(Modifier.width(LectorSpacing.sm))
            Text(stringResource(if (input == null) R.string.tool_choose_pdf else R.string.tool_change_pdf))
        }
        if (input != null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                ) {
                    IconBadge(Icons.Default.PictureAsPdf)
                    Column(Modifier.weight(1f)) {
                        Text(input.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            text = stringResource(R.string.common_page_count_other, input.sizes.size),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            SectionLabel(stringResource(R.string.tools_step_configure))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.security_new_password)) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(R.string.security_show_password_cd)
                        )
                    }
                }
            )
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.security_confirm_password)) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = mismatch,
                supportingText = if (mismatch) ({ Text(stringResource(R.string.security_password_mismatch)) }) else null
            )
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            horizontalArrangement = Arrangement.End
        ) {
            Button(onClick = { onProtect(password) }, enabled = ready) {
                Icon(Icons.Default.Lock, null, Modifier.size(18.dp))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(stringResource(R.string.security_save_protected))
            }
        }
    }
}

@Composable
private fun ColumnScope.UnprotectPdfTool(state: ToolState, choose: () -> Unit, onUnprotect: (String) -> Unit) {
    val input = state.files.singleOrNull()
    var currentPassword by remember(input?.source?.uri) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(LectorSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
    ) {
        SectionLabel(stringResource(R.string.tools_step_choose))
        FilledTonalButton(onClick = choose) {
            Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
            Spacer(Modifier.width(LectorSpacing.sm))
            Text(stringResource(if (input == null) R.string.tool_choose_pdf else R.string.tool_change_pdf))
        }
        if (input != null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                ) {
                    IconBadge(Icons.Default.Lock)
                    Column(Modifier.weight(1f)) {
                        Text(input.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(
                            text = readableBytes(input.source.bytes),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            SectionLabel(stringResource(R.string.tools_step_configure))
            OutlinedTextField(
                value = currentPassword,
                onValueChange = { currentPassword = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.security_current_password)) },
                supportingText = { Text(stringResource(R.string.security_current_password_hint)) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(R.string.security_show_password_cd)
                        )
                    }
                }
            )
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            horizontalArrangement = Arrangement.End
        ) {
            Button(onClick = { onUnprotect(currentPassword) }, enabled = input != null && currentPassword.isNotEmpty()) {
                Icon(Icons.Default.LockOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(stringResource(R.string.security_save_unprotected))
            }
        }
    }
}

@Composable
private fun MergeRow(model: LectorViewModel, file: ToolFile, index: Int, total: Int) {
    val currentIndex by rememberUpdatedState(index)
    val currentTotal by rememberUpdatedState(total)
    var size by remember { mutableIntStateOf(78) }
    var dragging by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth().onSizeChanged { size = it.height }.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(LectorSpacing.minTouchTarget)
                    .pointerInput(file.source.uri) {
                        var delta = 0f
                        var at = 0
                        detectDragGesturesAfterLongPress(onDragStart = {
                            dragging = true
                            at = currentIndex
                            delta = 0f
                        }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { change, drag ->
                            change.consume()
                            delta += drag.y
                            val threshold = size * .75f
                            if (abs(delta) > threshold) {
                                val direction = if (delta > 0) 1 else -1
                                val to = (at + direction).coerceIn(0, currentTotal - 1)
                                if (to != at) model.moveToolFile(at, to)
                                at = to
                                delta = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = stringResource(R.string.tool_drag_handle_cd),
                    tint = if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Thumbnail(file.source.file.path, Modifier.width(40.dp).height(56.dp)) { model.repository.toolThumb(file, 0) }
            Column(Modifier.weight(1f)) {
                Text(file.source.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                Text(
                    text = stringResource(R.string.common_page_count_other, file.sizes.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.tool_order_options_cd)) }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tool_move_up)) },
                        enabled = index > 0,
                        onClick = { menu = false; model.moveToolFile(index, index - 1) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tool_move_down)) },
                        enabled = index < total - 1,
                        onClick = { menu = false; model.moveToolFile(index, index + 1) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tool_remove)) },
                        onClick = { menu = false; model.removeToolFile(index) }
                    )
                }
            }
        }
    }
}

private fun parseRange(value: String, pages: Int): Set<Int>? {
    if (value.isBlank()) return null
    val selected = linkedSetOf<Int>()
    for (segment in value.split(',')) {
        val ends = segment.trim().split('-').map { it.trim().toIntOrNull() ?: return null }
        if (ends.size !in 1..2) return null
        val from = ends.first()
        val to = ends.last()
        if (from !in 1..pages || to !in from..pages) return null
        for (page in from..to) selected.add(page - 1)
    }
    return selected
}

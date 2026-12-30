@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

private enum class LibraryFilter { RECENT, FAVORITES, ALL }

@Composable
fun LibraryScreen(model: LectorViewModel) {
    val documents by model.library.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val config = LocalConfiguration.current
    val gridColumns = when {
        config.screenWidthDp >= 840 -> 4
        config.screenWidthDp >= 600 -> 3
        else -> 2
    }

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.RECENT) }
    var alphabetic by rememberSaveable { mutableStateOf(false) }
    var gridView by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Document?>(null) }
    var details by remember { mutableStateOf<Document?>(null) }
    var share by remember { mutableStateOf<Document?>(null) }
    var options by remember { mutableStateOf<Document?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            getUris(data).firstOrNull()?.let { model.open(it, data.flags) }
        }
    }
    val openPicker = { picker.launch(pdfPicker()) }

    val trimmedQuery = query.trim()
    val filtered = remember(documents, filter, trimmedQuery, alphabetic) {
        val base = documents.filter { doc ->
            val matchesFilter = when (filter) {
                LibraryFilter.RECENT -> doc.recent
                LibraryFilter.FAVORITES -> doc.favorite
                LibraryFilter.ALL -> true
            }
            val matchesQuery = trimmedQuery.isEmpty() || doc.name.contains(trimmedQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
        if (alphabetic) base.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Document::name)) else base
    }

    val continueDocument = remember(documents, filter, trimmedQuery) {
        if (trimmedQuery.isNotEmpty() || filter == LibraryFilter.FAVORITES) null
        else (documents.firstOrNull(Document::recent) ?: documents.firstOrNull())
            ?.takeUnless { it.pages <= 1 || it.page >= it.pages - 1 }
    }

    val listState = rememberLazyListState()
    val fabExpanded by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 40
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LectorSpacing.lg,
                top = LectorSpacing.md,
                end = LectorSpacing.lg,
                bottom = LectorSpacing.navClearance
            ),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.library_title),
                                style = MaterialTheme.typography.headlineLargeEmphasized
                            )
                            Text(
                                text = stringResource(R.string.library_subtitle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (documents.isNotEmpty()) {
                            RoundAction(
                                icon = if (gridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                label = stringResource(if (gridView) R.string.library_view_list_cd else R.string.library_view_grid_cd),
                                click = { gridView = !gridView }
                            )
                            RoundAction(
                                icon = Icons.Default.SwapVert,
                                label = stringResource(R.string.library_sort_cd),
                                click = { menu = true }
                            )
                        }
                    }
                    if (documents.isNotEmpty()) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = LectorShapes.Pill,
                            placeholder = { Text(stringResource(R.string.library_search_placeholder)) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = if (query.isNotEmpty()) ({
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Close, stringResource(R.string.library_clear_search_cd))
                                }
                            }) else null,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                        ) {
                            FilterChip(
                                selected = filter == LibraryFilter.RECENT,
                                onClick = { filter = LibraryFilter.RECENT },
                                label = { Text(stringResource(R.string.library_recent)) },
                                leadingIcon = {
                                    Icon(
                                        if (filter == LibraryFilter.RECENT) Icons.Default.Check else Icons.Default.Schedule,
                                        null,
                                        Modifier.size(18.dp)
                                    )
                                }
                            )
                            FilterChip(
                                selected = filter == LibraryFilter.FAVORITES,
                                onClick = { filter = LibraryFilter.FAVORITES },
                                label = { Text(stringResource(R.string.library_favorites)) },
                                leadingIcon = {
                                    Icon(
                                        if (filter == LibraryFilter.FAVORITES) Icons.Default.Star else Icons.Default.StarBorder,
                                        null,
                                        Modifier.size(18.dp)
                                    )
                                }
                            )
                            FilterChip(
                                selected = filter == LibraryFilter.ALL,
                                onClick = { filter = LibraryFilter.ALL },
                                label = { Text(stringResource(R.string.library_filter_all)) },
                                leadingIcon = {
                                    Icon(
                                        if (filter == LibraryFilter.ALL) Icons.Default.Check else Icons.Default.FolderCopy,
                                        null,
                                        Modifier.size(18.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            if (continueDocument != null) {
                item(key = "continue") {
                    Column(
                        modifier = Modifier.padding(top = LectorSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                    ) {
                        SectionLabel(stringResource(R.string.library_continue_label))
                        ContinueReadingCard(continueDocument, model)
                    }
                }
            }

            if (documents.isEmpty()) {
                item(key = "empty") {
                    EmptyLibraryCard(
                        onOpen = openPicker,
                        modifier = Modifier.padding(top = LectorSpacing.xl)
                    )
                }
            } else if (filtered.isEmpty()) {
                item(key = "no_matches") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.lg),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = when {
                                trimmedQuery.isNotEmpty() -> stringResource(R.string.library_no_search_results)
                                filter == LibraryFilter.FAVORITES -> stringResource(R.string.library_no_favorites)
                                else -> stringResource(R.string.library_no_recent)
                            },
                            modifier = Modifier.padding(LectorSpacing.xl),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            } else {
                item(key = "section_heading") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.lg),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                trimmedQuery.isNotEmpty() -> stringResource(R.string.library_results)
                                filter == LibraryFilter.RECENT -> stringResource(R.string.library_recent)
                                filter == LibraryFilter.FAVORITES -> stringResource(R.string.library_favorites)
                                else -> stringResource(R.string.library_all_pdfs)
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLargeEmphasized
                        )
                        Text(
                            text = if (alphabetic) stringResource(R.string.library_sort_name_short)
                            else stringResource(R.string.library_recent),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLargeEmphasized
                        )
                    }
                }

                if (gridView) {
                    val rows = filtered.chunked(gridColumns)
                    itemsIndexed(rows, key = { idx, row -> "grid_${idx}_${row.first().uri}" }) { _, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                        ) {
                            for (document in row) {
                                DocumentGridCard(
                                    document = document,
                                    model = model,
                                    modifier = Modifier.weight(1f),
                                    onToggleFavorite = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        model.toggleFavorite(document)
                                    },
                                    onOptions = { options = document }
                                )
                            }
                            repeat(gridColumns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    itemsIndexed(filtered, key = { _, doc -> doc.uri }) { index, document ->
                        DocumentSegmentedRow(
                            document = document,
                            index = index,
                            count = filtered.size,
                            model = model,
                            onToggleFavorite = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                model.toggleFavorite(document)
                            },
                            onOptions = { options = document }
                        )
                    }
                }
            }
        }

        if (documents.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = openPicker,
                expanded = fabExpanded,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(LectorSpacing.lg),
                icon = { Icon(Icons.Default.Add, stringResource(R.string.library_open_pdf)) },
                text = {
                    Text(
                        text = stringResource(R.string.library_open_pdf),
                        style = MaterialTheme.typography.labelLargeEmphasized
                    )
                }
            )
        }
    }

    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, bottom = LectorSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            Text(
                text = stringResource(R.string.library_section_order),
                modifier = Modifier.padding(horizontal = LectorSpacing.xs, vertical = LectorSpacing.sm),
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
            SegmentedActionRow(
                index = 0,
                count = 2,
                icon = Icons.Default.Schedule,
                title = stringResource(R.string.library_sort_recent),
                trailing = { if (!alphabetic) Icon(Icons.Default.Check, stringResource(R.string.common_selected), tint = MaterialTheme.colorScheme.primary) },
                onClick = { menu = false; alphabetic = false }
            )
            SegmentedActionRow(
                index = 1,
                count = 2,
                icon = Icons.Default.SortByAlpha,
                title = stringResource(R.string.library_sort_name),
                trailing = { if (alphabetic) Icon(Icons.Default.Check, stringResource(R.string.common_selected), tint = MaterialTheme.colorScheme.primary) },
                onClick = { menu = false; alphabetic = true }
            )
        }
    }

    options?.let { document ->
        ModalBottomSheet(onDismissRequest = { options = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, bottom = LectorSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                Text(
                    text = document.name,
                    modifier = Modifier.padding(horizontal = LectorSpacing.xs),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    SectionLabel(stringResource(R.string.library_section_file))
                    SegmentedActionRow(0, 2, Icons.Default.FolderOpen, stringResource(R.string.common_open)) {
                        options = null
                        model.open(document.uri.toUri())
                    }
                    SegmentedActionRow(1, 2, Icons.Default.Share, stringResource(R.string.common_share)) {
                        options = null
                        share = document
                    }
                }
                val directTools = remember {
                    listOf(
                        ToolMode.MERGE,
                        ToolMode.SPLIT,
                        ToolMode.EXTRACT,
                        ToolMode.ROTATE,
                        ToolMode.DELETE,
                        ToolMode.REORDER,
                        ToolMode.COMPRESS,
                        ToolMode.OCR,
                        ToolMode.PDF_TO_IMAGE,
                        ToolMode.PROTECT,
                        ToolMode.UNPROTECT
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                    SectionLabel(stringResource(R.string.library_tools_heading))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                    ) {
                        for (toolMode in directTools) {
                            AssistChip(
                                onClick = {
                                    options = null
                                    model.openToolFromLibrary(document, toolMode)
                                },
                                label = { Text(stringResource(toolMode.labelRes)) },
                                leadingIcon = {
                                    Icon(toolMode.icon(), null, Modifier.size(18.dp))
                                }
                            )
                        }
                    }
                }
                val libraryActionsCount = if (document.recent) 3 else 2
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    SectionLabel(stringResource(R.string.library_sheet_title))
                    SegmentedActionRow(0, libraryActionsCount, Icons.Default.Edit, stringResource(R.string.library_rename_in_app)) {
                        options = null
                        rename = document
                    }
                    SegmentedActionRow(1, libraryActionsCount, Icons.Default.Info, stringResource(R.string.library_view_details)) {
                        options = null
                        details = document
                    }
                    if (document.recent) {
                        SegmentedActionRow(2, libraryActionsCount, Icons.Default.RemoveCircleOutline, stringResource(R.string.library_remove_recent)) {
                            options = null
                            model.hide(document)
                        }
                    }
                }
            }
        }
    }

    rename?.let { document ->
        InputDialog(
            title = stringResource(R.string.library_rename_title),
            field = stringResource(R.string.library_rename_field),
            initial = document.name,
            dismiss = { rename = null },
            submit = { model.rename(document, it) },
            valid = { it.isNotBlank() && it.length <= 160 },
            action = stringResource(R.string.common_save)
        )
    }

    details?.let { document ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(stringResource(R.string.library_details_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                    Text(document.name, style = MaterialTheme.typography.titleSmallEmphasized)
                    if (document.originalName != document.name) {
                        Text(stringResource(R.string.library_details_original, document.originalName))
                    }
                    Text(stringResource(R.string.library_details_size_pages, pageCountLabel(document.pages), readableBytes(document.bytes)))
                    Text(stringResource(R.string.library_details_last_opened, readableDate(document.opened)))
                    Text(stringResource(R.string.common_page_of_total, document.page + 1, document.pages))
                }
            },
            confirmButton = { TextButton(onClick = { details = null }) { Text(stringResource(R.string.common_close)) } }
        )
    }

    share?.let { ShareSheet(model, it, null, 0, { share = null }) }
}

@Composable
private fun ContinueReadingCard(document: Document, model: LectorViewModel) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    val open = { model.open(document.uri.toUri()) }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = open),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.lg)
        ) {
            Thumbnail(document.uri to document.bytes, Modifier.width(88.dp).height(124.dp)) {
                model.repository.thumbnail(document)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.common_page_of_total, document.page + 1, document.pages),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.library_percent_read, (progress * 100).toInt()),
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Button(onClick = open) {
                        Text(
                            text = stringResource(R.string.library_continue_button),
                            style = MaterialTheme.typography.labelLargeEmphasized
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentSegmentedRow(
    document: Document,
    index: Int,
    count: Int,
    model: LectorViewModel,
    onToggleFavorite: () -> Unit,
    onOptions: () -> Unit
) {
    val open = { model.open(document.uri.toUri()) }
    SegmentedListItem(
        onClick = open,
        onLongClick = onOptions,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(),
        leadingContent = {
            Thumbnail(document.uri to document.bytes, Modifier.width(40.dp).height(56.dp)) {
                model.repository.thumbnail(document)
            }
        },
        supportingContent = {
            Text(
                text = stringResource(R.string.library_row_meta, pageCountLabel(document.pages), readableBytes(document.bytes), document.page + 1),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (document.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = stringResource(if (document.favorite) R.string.library_unfavorite_cd else R.string.library_favorite_cd),
                        tint = if (document.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOptions) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.library_options_cd, document.name))
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = document.name,
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DocumentGridCard(
    document: Document,
    model: LectorViewModel,
    modifier: Modifier = Modifier,
    onToggleFavorite: () -> Unit,
    onOptions: () -> Unit
) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    val open = { model.open(document.uri.toUri()) }
    Surface(
        modifier = modifier.combinedClickable(onClick = open, onLongClick = onOptions),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(LectorSpacing.md),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            Box(Modifier.fillMaxWidth()) {
                Thumbnail(document.uri to document.bytes, Modifier.fillMaxWidth().height(152.dp)) {
                    model.repository.thumbnail(document)
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Surface(
                        shape = LectorShapes.Pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f)
                    ) {
                        Box(Modifier.padding(LectorSpacing.xs)) {
                            Icon(
                                imageVector = if (document.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = stringResource(if (document.favorite) R.string.library_unfavorite_cd else R.string.library_favorite_cd),
                                modifier = Modifier.size(18.dp),
                                tint = if (document.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Text(
                text = document.name,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                drawStopIndicator = {}
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.common_page_of_total, document.page + 1, document.pages),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onOptions) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.library_options_cd, document.name))
                }
            }
        }
    }
}

@Composable
private fun pageCountLabel(count: Int) = if (count == 1) {
    stringResource(R.string.common_page_count_one)
} else {
    stringResource(R.string.common_page_count_other, count)
}

@Composable
private fun EmptyLibraryCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHighest
    val outline = MaterialTheme.colorScheme.outlineVariant

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.xl, vertical = LectorSpacing.xxxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
        ) {
            Canvas(Modifier.size(120.dp)) {
                val w = size.width
                val h = size.height
                // Soft backdrop circle
                drawCircle(
                    color = primaryContainer.copy(alpha = 0.55f),
                    radius = w * 0.44f,
                    center = Offset(w * 0.5f, h * 0.52f)
                )
                // Back sheet
                drawRoundRect(
                    color = surfaceHigh,
                    topLeft = Offset(w * 0.24f, h * 0.20f),
                    size = Size(w * 0.50f, h * 0.62f),
                    cornerRadius = CornerRadius(12.dp.toPx())
                )
                // Front PDF page
                val pageLeft = w * 0.30f
                val pageTop = h * 0.14f
                val pageW = w * 0.48f
                val pageH = h * 0.66f
                drawRoundRect(
                    color = primaryContainer,
                    topLeft = Offset(pageLeft, pageTop),
                    size = Size(pageW, pageH),
                    cornerRadius = CornerRadius(12.dp.toPx())
                )
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(pageLeft, pageTop),
                    size = Size(pageW, pageH),
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx())
                )
                // Bookmark ribbon
                val ribbon = Path().apply {
                    moveTo(pageLeft + pageW * 0.66f, pageTop)
                    lineTo(pageLeft + pageW * 0.84f, pageTop)
                    lineTo(pageLeft + pageW * 0.84f, pageTop + pageH * 0.30f)
                    lineTo(pageLeft + pageW * 0.75f, pageTop + pageH * 0.22f)
                    lineTo(pageLeft + pageW * 0.66f, pageTop + pageH * 0.30f)
                    close()
                }
                drawPath(ribbon, color = tertiary)
                // Simulated text lines
                val lineLeft = pageLeft + pageW * 0.16f
                for (i in 0..3) {
                    val y = pageTop + pageH * (0.36f + i * 0.13f)
                    val lineW = pageW * if (i == 3) 0.42f else 0.66f
                    drawRoundRect(
                        color = primary.copy(alpha = if (i == 0) 0.85f else 0.40f),
                        topLeft = Offset(lineLeft, y),
                        size = Size(lineW, 4.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx())
                    )
                }
            }
            Text(
                text = stringResource(R.string.library_empty_title),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
            Text(
                text = stringResource(R.string.library_empty_body),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            Button(
                onClick = onOpen,
                modifier = Modifier.padding(top = LectorSpacing.sm)
            ) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(
                    text = stringResource(R.string.library_empty_action),
                    style = MaterialTheme.typography.labelLargeEmphasized
                )
            }
        }
    }
}

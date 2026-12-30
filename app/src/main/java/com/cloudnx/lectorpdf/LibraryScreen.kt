@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

@Composable
fun LibraryScreen(model: LectorViewModel) {
    val documents by model.library.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var alphabetic by rememberSaveable { mutableStateOf(false) }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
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
    val visible = documents.filter { (!onlyFavorites || it.favorite) && it.name.contains(query.trim(), ignoreCase = true) }
    val recent = visible.filter(Document::recent)
    val sorted = if (alphabetic) visible.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Document::name)) else visible

    val continueDocument = (recent.firstOrNull() ?: sorted.firstOrNull())?.takeUnless { it.pages <= 1 || it.page >= it.pages - 1 }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = LectorSpacing.xl, top = LectorSpacing.lg, end = LectorSpacing.xl, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                RoundAction(Icons.Default.MoreHoriz, stringResource(R.string.library_menu_cd), { menu = true })
            }
            Text(
                text = stringResource(R.string.library_title),
                modifier = Modifier.padding(top = LectorSpacing.md),
                style = MaterialTheme.typography.displaySmallEmphasized
            )
            Text(
                text = stringResource(R.string.library_subtitle),
                modifier = Modifier.padding(top = LectorSpacing.sm, bottom = LectorSpacing.xl),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge
            )
            if (documents.isNotEmpty()) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    placeholder = { Text(stringResource(R.string.library_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) ({
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, stringResource(R.string.library_clear_search_cd))
                        }
                    }) else null,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    )
                )
                FilterChip(
                    selected = onlyFavorites,
                    onClick = { onlyFavorites = !onlyFavorites },
                    label = { Text(stringResource(R.string.library_favorites)) },
                    modifier = Modifier.padding(top = LectorSpacing.md),
                    leadingIcon = { Icon(if (onlyFavorites) Icons.Default.Star else Icons.Default.StarBorder, null) }
                )
            }
            Text(
                text = stringResource(R.string.library_quick_heading),
                modifier = Modifier.padding(top = LectorSpacing.xxl, bottom = LectorSpacing.md),
                style = MaterialTheme.typography.titleLargeEmphasized
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
                QuickAction(Icons.Default.FolderOpen, stringResource(R.string.library_open_pdf), Modifier.weight(1f), openPicker)
                QuickAction(Icons.Default.Star, stringResource(R.string.library_favorites), Modifier.weight(1f)) { onlyFavorites = true }
                QuickAction(Icons.Default.Schedule, stringResource(R.string.library_recent), Modifier.weight(1f)) { onlyFavorites = false; alphabetic = false }
                QuickAction(Icons.Default.SortByAlpha, stringResource(R.string.library_by_name), Modifier.weight(1f)) { onlyFavorites = false; alphabetic = true }
            }
        }
        if (!onlyFavorites && query.isBlank() && continueDocument != null) {
            item {
                Text(
                    text = stringResource(R.string.library_continue_label),
                    modifier = Modifier.padding(top = LectorSpacing.xxxl, bottom = LectorSpacing.md),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLargeEmphasized
                )
                ContinueReading(continueDocument, model)
            }
        }
        if (!onlyFavorites && query.isBlank() && recent.size > 1 && !alphabetic) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.xxxl, bottom = LectorSpacing.lg),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = stringResource(R.string.library_recent),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                    Text(
                        text = stringResource(R.string.library_see_all),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMediumEmphasized
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
                    recent.drop(1).take(3).forEach { document ->
                        RecentCover(document, model, Modifier.weight(1f))
                    }
                    repeat((3 - recent.drop(1).take(3).size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (documents.isEmpty()) {
            item { EmptyLibraryCard(Modifier.padding(top = LectorSpacing.xxl)) }
        }
        if (sorted.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.xxxl, bottom = LectorSpacing.sm),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = when {
                            query.isNotBlank() -> stringResource(R.string.library_results)
                            onlyFavorites -> stringResource(R.string.library_favorites)
                            else -> stringResource(R.string.library_all_pdfs)
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                    Text(
                        text = if (alphabetic) stringResource(R.string.library_sort_name_short) else stringResource(R.string.library_recent),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMediumEmphasized
                    )
                }
            }
            items(sorted, key = { it.uri }) { document ->
                DocumentRow(document, model) { options = document }
            }
        } else if (query.isNotBlank() || onlyFavorites && documents.isNotEmpty()) {
            item {
                Text(
                    text = if (query.isNotBlank()) stringResource(R.string.library_no_search_results)
                    else stringResource(R.string.library_no_favorites),
                    modifier = Modifier.padding(vertical = LectorSpacing.xxl)
                )
            }
        }
    }

    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
        Text(
            text = stringResource(R.string.library_sheet_title),
            modifier = Modifier.padding(start = LectorSpacing.xxl, bottom = LectorSpacing.sm),
            style = MaterialTheme.typography.headlineSmallEmphasized
        )
        SectionLabel(stringResource(R.string.library_section_order), Modifier.padding(start = LectorSpacing.xl, top = LectorSpacing.sm))
        ActionRow(Icons.Default.Schedule, stringResource(R.string.library_sort_recent)) { menu = false; alphabetic = false }
        ActionRow(Icons.Default.SortByAlpha, stringResource(R.string.library_sort_name)) { menu = false; alphabetic = true }
        Spacer(Modifier.height(LectorSpacing.xxl))
    }
    options?.let { document ->
        ModalBottomSheet(onDismissRequest = { options = null }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = document.name,
                    modifier = Modifier.padding(start = LectorSpacing.xxl, end = LectorSpacing.xxl, bottom = LectorSpacing.sm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLargeEmphasized
                )
                SectionLabel(stringResource(R.string.library_section_file), Modifier.padding(start = LectorSpacing.xl, top = LectorSpacing.sm))
                ActionRow(Icons.Default.FolderOpen, stringResource(R.string.common_open)) { options = null; model.open(android.net.Uri.parse(document.uri)) }
                ActionRow(Icons.Default.Share, stringResource(R.string.common_share)) { options = null; share = document }
                SectionLabel(stringResource(R.string.library_sheet_title), Modifier.padding(start = LectorSpacing.xl, top = LectorSpacing.md))
                ActionRow(Icons.Default.Edit, stringResource(R.string.library_rename_in_app)) { options = null; rename = document }
                ActionRow(Icons.Default.Info, stringResource(R.string.library_view_details)) { options = null; details = document }
                if (document.recent) {
                    ActionRow(Icons.Default.RemoveCircleOutline, stringResource(R.string.library_remove_recent)) { options = null; model.hide(document) }
                }
                Spacer(Modifier.height(LectorSpacing.xxl))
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
private fun ContinueReading(document: Document, model: LectorViewModel) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    Row(
        modifier = Modifier.fillMaxWidth().clickable { model.open(android.net.Uri.parse(document.uri)) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.lg)
    ) {
        Thumbnail(document.uri to document.bytes, Modifier.width(96.dp).height(136.dp)) { model.repository.thumbnail(document) }
        Column(Modifier.weight(1f)) {
            Text(
                text = document.name,
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.common_page_of_total, document.page + 1, document.pages),
                modifier = Modifier.padding(top = LectorSpacing.sm),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.md).height(4.dp),
                drawStopIndicator = {}
            )
            Text(
                text = stringResource(R.string.library_percent_read, (progress * 100).toInt()),
                modifier = Modifier.padding(top = LectorSpacing.sm),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            Surface(
                modifier = Modifier.padding(top = LectorSpacing.md),
                shape = LectorShapes.Pill,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Text(
                    text = stringResource(R.string.library_continue_button),
                    modifier = Modifier.padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
                    style = MaterialTheme.typography.labelLargeEmphasized
                )
            }
        }
    }
}

@Composable
private fun RecentCover(document: Document, model: LectorViewModel, modifier: Modifier = Modifier) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    Column(modifier.clickable { model.open(android.net.Uri.parse(document.uri)) }) {
        Thumbnail(document.uri to document.bytes, Modifier.fillMaxWidth().height(148.dp)) { model.repository.thumbnail(document) }
        Text(
            text = document.name,
            modifier = Modifier.padding(top = LectorSpacing.sm),
            style = MaterialTheme.typography.bodyMediumEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.library_recent_meta, readableDate(document.opened), (progress * 100).toInt()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1
        )
    }
}

@Composable
private fun DocumentRow(document: Document, model: LectorViewModel, options: () -> Unit) {
    val open = { model.open(android.net.Uri.parse(document.uri)) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LectorSpacing.minTouchTarget)
                .combinedClickable(onClick = open, onLongClick = options)
                .padding(vertical = LectorSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
        ) {
            Thumbnail(document.uri to document.bytes, Modifier.width(40.dp).height(56.dp)) { model.repository.thumbnail(document) }
            Column(Modifier.weight(1f)) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.library_row_meta, pageCountLabel(document.pages), readableBytes(document.bytes), document.page + 1),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
            }
            IconButton(onClick = { model.toggleFavorite(document) }) {
                Icon(
                    imageVector = if (document.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = stringResource(if (document.favorite) R.string.library_unfavorite_cd else R.string.library_favorite_cd)
                )
            }
            IconButton(onClick = options) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.library_options_cd, document.name))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
    }
}

@Composable
private fun pageCountLabel(count: Int) = if (count == 1) {
    stringResource(R.string.common_page_count_one)
} else {
    stringResource(R.string.common_page_count_other, count)
}

@Composable
private fun EmptyLibraryCard(modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                val inset = 1.dp.toPx()
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    cornerRadius = CornerRadius(32.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 4.dp.toPx())))
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.xl, vertical = LectorSpacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                IconBadge(Icons.Default.UploadFile, modifier = Modifier.padding(bottom = LectorSpacing.xs))
                Text(
                    text = stringResource(R.string.library_empty_title),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMediumEmphasized
                )
                Text(
                    text = stringResource(R.string.library_empty_body),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier, click: () -> Unit) {
    Column(
        modifier = modifier.heightIn(min = LectorSpacing.minTouchTarget).clickable(onClick = click),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(72.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(28.dp)) }
        }
        Text(
            text = label,
            modifier = Modifier.padding(top = LectorSpacing.sm),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

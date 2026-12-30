@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorMotion
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

data class PageJump(val page: Int, val anchor: Float = 0f, val token: Long = System.nanoTime())
data class TextDraft(val page: Int, val position: Offset, val text: String, val color: Int, val size: Float) {
    fun bounds(dimensions: PageSize): Box {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = size }
        val desired = android.text.Layout.getDesiredWidth(text, paint).coerceAtLeast(size * 2f)
        val width = desired.coerceAtMost(dimensions.width * .92f).coerceAtLeast(1f)
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setIncludePad(false).build()
        val height = layout.height / dimensions.height
        val w = width / dimensions.width
        val h = height.coerceIn(.015f, .98f)
        val left = position.x.coerceIn(0f, 1f - w)
        val top = position.y.coerceIn(0f, 1f - h)
        return Box(left, top, left + w, top + h)
    }
}
private data class Entry(val page: Int, val position: Offset, val existing: Annotation? = null, val textMode: Boolean = false)
private data class ExportRequest(val form: Boolean, val flatten: Boolean, val name: String)

private enum class ReaderAction(@get:StringRes val labelRes: Int, val icon: ImageVector, val markup: String? = null) {
    HIGHLIGHT(R.string.reader_tool_highlight, Icons.Default.BorderColor, "highlight"),
    UNDERLINE(R.string.reader_tool_underline, Icons.Default.FormatUnderlined, "underline"),
    STRIKE(R.string.reader_tool_strike, Icons.Default.FormatStrikethrough, "strike"),
    NOTE(R.string.reader_tool_note, Icons.Default.AddComment),
    FREE_TEXT(R.string.reader_tool_free_text, Icons.Default.Title),
    NIGHT(R.string.reader_tool_night, Icons.Default.DarkMode),
    DRAW(R.string.reader_tool_draw, Icons.Default.Draw),
    ERASE(R.string.reader_tool_erase, Icons.Default.AutoFixOff),
    SIGN(R.string.reader_tool_sign, Icons.Default.Gesture);

    val placesAnnotation: Boolean get() = this == NOTE || this == FREE_TEXT
}

@Composable
fun ReaderScreen(model: LectorViewModel, data: ReaderData, prefs: Preferences) {
    val session = data.session
    val document = session.document
    val total = session.info.sizes.size
    val columns = if (prefs.twoPagesLandscape && LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) 2 else 1
    val search by model.search.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val history by model.annotationHistory.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var page by rememberSaveable { mutableIntStateOf(document.page) }
    var zoom by rememberSaveable { mutableFloatStateOf(document.zoom.coerceIn(1f, 4f)) }
    var horizontal by rememberSaveable { mutableFloatStateOf(document.horizontal.coerceIn(0f, 1f)) }
    var bars by rememberSaveable { mutableStateOf(true) }
    var toolbarVisible by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<PageJump?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var hit by rememberSaveable { mutableIntStateOf(0) }
    var jumpedSearchToken by rememberSaveable { mutableLongStateOf(-1L) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf<ReaderAction?>(null) }
    var colorPicker by rememberSaveable { mutableStateOf<ReaderAction?>(null) }
    var markupColor by rememberSaveable { mutableStateOf<Int?>(null) }
    var previousReading by rememberSaveable { mutableStateOf(Reading.DAY) }
    var selection by remember { mutableStateOf(emptyList<Selection>()) }
    var selectionMenu by remember { mutableStateOf(false) }
    var signature by remember { mutableStateOf<List<List<Offset>>?>(null) }
    var entry by remember { mutableStateOf<Entry?>(null) }
    var draft by remember { mutableStateOf<TextDraft?>(null) }
    var lastImagePages by rememberSaveable { mutableStateOf(intArrayOf()) }
    var latestProgress by remember { mutableStateOf(Progress(document.uri, page, document.scroll, zoom, horizontal)) }
    val currentProgress by rememberUpdatedState(latestProgress)

    var exportForm by rememberSaveable { mutableStateOf(false) }
    var exportFlatten by rememberSaveable { mutableStateOf(false) }
    var exportName by rememberSaveable { mutableStateOf("") }
    val creator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.export(uri, exportName, exportFlatten, exportForm)
    }
    val linkHistory = remember { mutableStateListOf<Progress>() }

    fun go(index: Int, anchor: Float = 0f) {
        target = PageJump(index.coerceIn(0, total - 1), anchor.coerceIn(0f, .999f))
        selection = emptyList()
    }
    fun follow(location: PdfLocation) {
        val left = location.horizontal
        if (left != null && zoom > 1.001f) horizontal = (left * zoom / (zoom - 1f)).coerceIn(0f, 1f)
        go(location.page, location.vertical)
    }
    fun returnFromLink() {
        val previous = linkHistory.removeLastOrNull() ?: return
        horizontal = previous.horizontal
        zoom = previous.zoom
        go(previous.page, previous.scroll)
    }
    fun openLink(link: PdfTarget) {
        when (link) {
            is PdfTarget.Internal -> {
                if (linkHistory.size >= 30) linkHistory.removeAt(0)
                linkHistory.add(latestProgress)
                follow(link.location)
            }
            is PdfTarget.Web -> {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) {
                    model.notice(resources.getString(R.string.notice_no_browser))
                } catch (_: SecurityException) {
                    model.notice(resources.getString(R.string.notice_link_failed))
                }
            }
        }
    }
    fun stepHit(amount: Int) {
        if (search.results.isEmpty()) return
        hit = Math.floorMod(hit + amount, search.results.size)
        val current = search.results[hit]
        go(current.page, (current.bounds.top - .08f).coerceAtLeast(0f))
    }
    fun leave() {
        if (data.hasUnsavedAnnotations) {
            confirmLeave = true
        } else {
            model.progress(latestProgress)
            model.flushFormDraft()
            model.back()
        }
    }
    fun export(request: ExportRequest) {
        exportForm = request.form
        exportFlatten = request.flatten
        exportName = request.name
        panel = null
        creator.launch(request.name)
    }
    fun clearSelection() {
        selection = emptyList()
        selectionMenu = false
        signature = null
        tool = null
        markupColor = null
    }
    fun mark(kind: String, color: Int) {
        for (selected in selection) model.annotate(selected.page, kind, selected.rectangles(), color)
        clearSelection()
    }
    fun markOrArm(action: ReaderAction, color: Int) {
        if (!session.info.rights.annotate) { model.notice(resources.getString(R.string.notice_pdf_restricts_annotations)); return }
        val kind = action.markup ?: return
        if (selection.isNotEmpty()) mark(kind, color)
        else {
            tool = action
            markupColor = color
            model.notice(resources.getString(R.string.notice_select_text_hint))
        }
    }
    fun selectDocument() {
        clearSelection()
        colorPicker = null
        model.selectAll {
            selection = it
            bars = true
            toolbarVisible = true
        }
    }
    fun selectionText() = selection.joinToString("\n\n", transform = Selection::text)
    fun copySelection() {
        try {
            clipboard.setText(AnnotatedString(selectionText()))
            clearSelection()
            model.notice(resources.getString(R.string.notice_text_copied))
        } catch (_: RuntimeException) {
            model.notice(resources.getString(R.string.notice_copy_too_large))
        }
    }
    fun findSelection() {
        val query = selectionText().trim().take(240).trim()
        clearSelection()
        searching = true
        model.search(query)
    }
    fun shareSelection() {
        val text = selectionText()
        try {
            val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
            context.startActivity(Intent.createChooser(intent, resources.getString(R.string.share_text_title)))
        } catch (_: ActivityNotFoundException) {
            model.notice(resources.getString(R.string.notice_no_share_app))
        } catch (_: RuntimeException) {
            model.notice(resources.getString(R.string.notice_share_too_large))
        }
    }
    fun placeNoteOrText(action: ReaderAction) {
        if (!session.info.rights.annotate) { model.notice(resources.getString(R.string.notice_pdf_restricts_annotations)); return }
        val selected = selection.firstOrNull { it.page == page } ?: selection.firstOrNull()
        if (action == ReaderAction.NOTE && selected != null) {
            entry = Entry(selected.page, Offset(selected.bounds.left, selected.bounds.top))
            clearSelection()
        } else {
            val active = tool == action
            clearSelection()
            if (!active) {
                tool = action
                model.notice(
                    resources.getString(
                        if (action == ReaderAction.NOTE) R.string.notice_tap_page_note else R.string.notice_tap_page_text
                    )
                )
            }
        }
    }
    fun toggleSearch() {
        searching = !searching
        if (!searching) model.search("")
    }
    fun toggleNight() {
        val current = prefs.reading
        val next = if (current == Reading.NIGHT) previousReading else Reading.NIGHT
        if (current != Reading.NIGHT) previousReading = current
        model.update { it.copy(reading = next) }
    }

    LaunchedEffect(document.uri) {
        snapshotFlow { latestProgress }.collectLatest {
            delay(200)
            model.progress(it)
        }
    }
    DisposableEffect(document.uri, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                model.progress(currentProgress)
                model.flushFormDraft()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            model.progress(currentProgress)
            model.flushFormDraft()
        }
    }
    LaunchedEffect(search.token, search.results) {
        if (search.results.isEmpty()) {
            hit = 0
        } else if (searching && jumpedSearchToken != search.token) {
            jumpedSearchToken = search.token
            hit = 0
            val first = search.results.first()
            go(first.page, (first.bounds.top - .08f).coerceAtLeast(0f))
        } else if (hit > search.results.lastIndex) {
            hit = search.results.lastIndex
        }
    }
    BackHandler(busy == null) {
        when {
            confirmLeave -> confirmLeave = false
            panel != null -> panel = null
            entry != null -> entry = null
            colorPicker != null -> colorPicker = null
            draft != null -> draft = null
            selection.isNotEmpty() || tool != null -> clearSelection()
            searching -> { searching = false; model.search("") }
            linkHistory.isNotEmpty() -> returnFromLink()
            else -> leave()
        }
    }

    val showBars = bars || searching || selection.isNotEmpty() || draft != null || tool != null
    val byPage = remember(data.annotations) { data.annotations.groupBy(Annotation::page) }
    val hitsByPage = remember(search.results) { search.results.groupBy(Selection::page) }
    val selectedHit = search.results.getOrNull(hit)
    val selectedPages = remember(selection) { selection.associateBy(Selection::page) }

    Box(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.fillMaxSize()) {
            PageViewport(
                model = model, session = session, single = prefs.single, columns = columns, restore = latestProgress,
                reading = prefs.reading, zoom = zoom, horizontal = horizontal,
                target = target, notes = byPage, search = hitsByPage, activeHit = selectedHit, selection = selectedPages,
                firstSelectedPage = selection.firstOrNull()?.page, lastSelectedPage = selection.lastOrNull()?.page, draft = draft,
                canSelect = session.info.rights.copy && tool?.placesAnnotation != true && draft == null,
                inkMode = when (tool) {
                    ReaderAction.DRAW -> InkMode.DRAW
                    ReaderAction.ERASE -> InkMode.ERASE
                    else -> null
                },
                onStroke = { index, mode, points ->
                    if (mode == InkMode.DRAW) model.addStroke(index, "ink", listOf(points))
                    else model.eraseAt(index, points)
                },
                onProgress = { progress -> latestProgress = progress; page = progress.page },
                onJumpConsumed = { token -> if (target?.token == token) target = null },
                onTransform = { amount, dx, focalX ->
                    val next = (zoom * amount).coerceIn(1f, 4f)
                    val offset = horizontal * (zoom - 1f)
                    val newOffset = (offset + focalX) * (next / zoom) - focalX + dx
                    horizontal = if (next <= 1.001f) .5f else (newOffset / (next - 1f)).coerceIn(0f, 1f)
                    zoom = next
                },
                onDouble = { focal ->
                    toolbarVisible = true
                    val wasZoomed = zoom > 1.05f
                    zoom = if (wasZoomed) 1f else 2f
                    horizontal = if (wasZoomed) .5f else focal.x.coerceIn(0f, 1f)
                },
                onSelect = {
                    if (it != null && selection.isEmpty()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    selection = listOfNotNull(it)
                    if (it != null) { bars = true; toolbarVisible = true }
                },
                onSelectionFinished = { selected ->
                    selection = listOfNotNull(selected)
                    if (selected != null) {
                        bars = true
                        toolbarVisible = true
                        val kind = tool?.markup
                        val color = markupColor
                        if (kind != null && color != null) mark(kind, color)
                    }
                },
                onAdjustSelection = { changed ->
                    selectionMenu = false
                    selection = selection.map { if (it.page == changed.page) changed else it }
                },
                onReveal = { toolbarVisible = true; bars = true },
                onScrollDirection = { towardsStart -> toolbarVisible = towardsStart; bars = towardsStart },
                onMoveText = { at -> draft = draft?.copy(position = at) },
                onAccessibleLink = ::openLink,
                onTap = { index, point ->
                    val wasHidden = !toolbarVisible
                    toolbarVisible = true
                    val note = byPage[index]?.lastOrNull { annotation ->
                        annotation.kind in setOf("note", "text") && annotation.boxes().any { it.distance(point.x, point.y) < .015f }
                    }
                    val link = session.info.links[index]?.firstOrNull { candidate ->
                        candidate.areas.any { it.distance(point.x, point.y) == 0f }
                    }
                    when {
                        draft != null -> draft = draft?.copy(page = index, position = point)
                        tool?.placesAnnotation == true -> {
                            entry = Entry(index, point, textMode = tool == ReaderAction.FREE_TEXT)
                            tool = null
                        }
                        colorPicker != null -> Unit
                        tool == ReaderAction.ERASE -> model.eraseAt(index, listOf(point))
                        tool == ReaderAction.DRAW -> Unit
                        tool == ReaderAction.SIGN -> {
                            signature?.let { model.addStroke(index, "signature", placeSignature(it, point, session.info.sizes[index])) }
                            clearSelection()
                        }
                        note != null -> entry = Entry(index, point, existing = note, textMode = note.kind == "text")
                        link != null -> openLink(link.target)
                        selection.isNotEmpty() -> selection = emptyList()
                        else -> bars = wasHidden || !bars
                    }
                }
            )
            if (linkHistory.isNotEmpty()) {
                FilledTonalIconButton(
                    onClick = ::returnFromLink,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = LectorSpacing.md, bottom = LectorSpacing.navClearance)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_return_link_cd))
                }
            }
            if (prefs.indicator && !showBars) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(LectorSpacing.md),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .93f)
                ) {
                    Text(
                        text = stringResource(R.string.reader_page_indicator_compact, page + 1, total),
                        modifier = Modifier.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                        style = MaterialTheme.typography.labelMediumEmphasized
                    )
                }
            }
        }

        if (showBars) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.md)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f), MaterialTheme.shapes.largeIncreased)
                        .padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back_cd)) }
                    Column(Modifier.weight(1f).padding(end = LectorSpacing.xs)) {
                        Text(
                            text = document.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMediumEmphasized
                        )
                        if (prefs.indicator) {
                            Text(
                                text = if (columns == 2 && page + 1 < total) {
                                    stringResource(R.string.common_pages_range_of_total, page + 1, page + 2, total)
                                } else {
                                    stringResource(R.string.common_page_of_total, page + 1, total)
                                },
                                modifier = Modifier.clickable { panel = "jump" }.padding(vertical = LectorSpacing.xs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { panel = "share" }) { Icon(Icons.Default.Share, stringResource(R.string.reader_share_cd)) }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.reader_more_cd)) }
                }
                if (menu) ReaderList(stringResource(R.string.reader_menu_title), { menu = false }) {
                    item { SectionLabel(stringResource(R.string.reader_section_read), Modifier.padding(start = LectorSpacing.xxl, top = LectorSpacing.sm, bottom = LectorSpacing.xs)) }
                    item {
                        ActionRow(Icons.Default.Search, stringResource(R.string.reader_action_search), stringResource(R.string.reader_action_search_detail)) {
                            menu = false; if (!searching) toggleSearch()
                        }
                    }
                    item {
                        ActionRow(Icons.Default.Bookmarks, stringResource(R.string.reader_action_bookmarks), stringResource(R.string.reader_action_bookmarks_detail)) {
                            menu = false; panel = "bookmarks"
                        }
                    }
                    item {
                        ActionRow(Icons.AutoMirrored.Filled.List, stringResource(R.string.reader_action_index), stringResource(R.string.reader_action_index_detail)) {
                            menu = false; panel = "outline"
                        }
                    }
                    item {
                        ActionRow(Icons.Default.Numbers, stringResource(R.string.reader_action_jump), stringResource(R.string.common_page_of_total, page + 1, total)) {
                            menu = false; panel = "jump"
                        }
                    }
                    item { SectionLabel(stringResource(R.string.reader_section_annotate), Modifier.padding(start = LectorSpacing.xxl, top = LectorSpacing.md, bottom = LectorSpacing.xs)) }
                    item {
                        ActionRow(Icons.AutoMirrored.Filled.StickyNote2, stringResource(R.string.reader_action_notes), stringResource(R.string.reader_action_notes_detail)) {
                            menu = false; panel = "notes"
                        }
                    }
                    if (history.canUndo) item {
                        ActionRow(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.reader_action_undo)) { menu = false; model.undoAnnotation() }
                    }
                    if (history.canRedo) item {
                        ActionRow(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.reader_action_redo)) { menu = false; model.redoAnnotation() }
                    }
                    if (session.info.rights.fill && session.info.fields.isNotEmpty()) item {
                        ActionRow(Icons.Default.EditNote, stringResource(R.string.reader_action_form), stringResource(R.string.reader_action_form_detail)) {
                            menu = false; panel = "form"
                        }
                    }
                    item { SectionLabel(stringResource(R.string.reader_section_document), Modifier.padding(start = LectorSpacing.xxl, top = LectorSpacing.md, bottom = LectorSpacing.xs)) }
                    item {
                        ActionRow(Icons.Default.SaveAlt, stringResource(R.string.reader_action_export_annotated), stringResource(R.string.reader_action_export_annotated_detail)) {
                            menu = false; panel = "annotatedExport"
                        }
                    }
                    if (session.info.rights.print) item {
                        ActionRow(Icons.Default.Print, stringResource(R.string.reader_action_print)) {
                            menu = false; model.printReader { printPdf(context, model, it) }
                        }
                    }
                    item {
                        ActionRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.reader_action_open_with), stringResource(R.string.reader_action_open_with_detail)) {
                            menu = false; model.sharePdf(document) { openPdfWith(context, model, it) }
                        }
                    }
                    item {
                        ActionRow(Icons.Default.Tune, stringResource(R.string.reader_action_controls), stringResource(R.string.reader_action_controls_detail)) {
                            menu = false; panel = "controls"
                        }
                    }
                }
                if (searching) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = LectorSpacing.sm)
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f), MaterialTheme.shapes.large)
                            .padding(start = LectorSpacing.md, end = LectorSpacing.xs, top = LectorSpacing.xs, bottom = LectorSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = search.query,
                            onValueChange = model::search,
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.reader_search_placeholder)) },
                            shape = MaterialTheme.shapes.medium
                        )
                        if (search.running) {
                            CircularProgressIndicator(Modifier.padding(start = LectorSpacing.sm, end = LectorSpacing.xs).size(20.dp), strokeWidth = 2.dp)
                        }
                        if (search.results.isNotEmpty() || !search.running) {
                            val safeHit = if (search.results.isEmpty()) 0 else hit.coerceIn(0, search.results.lastIndex)
                            val counterText = if (search.results.isEmpty()) stringResource(R.string.reader_search_zero)
                            else stringResource(R.string.reader_search_counter, safeHit + 1, search.results.size)
                            val counterState = if (search.results.isEmpty()) stringResource(R.string.reader_search_no_matches)
                            else stringResource(R.string.reader_search_match_state, safeHit + 1, search.results.size)
                            Text(
                                text = counterText,
                                modifier = Modifier.padding(start = LectorSpacing.sm).semantics {
                                    liveRegion = LiveRegionMode.Polite
                                    stateDescription = counterState
                                },
                                style = MaterialTheme.typography.labelSmallEmphasized
                            )
                        }
                        if (search.running) {
                            IconButton(onClick = model::cancelSearch) {
                                Icon(Icons.Default.StopCircle, stringResource(R.string.reader_search_cancel_cd))
                            }
                        }
                        IconButton(onClick = { stepHit(-1) }, enabled = search.results.isNotEmpty()) {
                            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.reader_search_prev_cd))
                        }
                        IconButton(onClick = { stepHit(1) }, enabled = search.results.isNotEmpty()) {
                            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.reader_search_next_cd))
                        }
                        IconButton(onClick = ::toggleSearch) {
                            Icon(Icons.Default.Close, stringResource(R.string.reader_search_close_cd))
                        }
                    }
                }
                if (session.info.rights.fill && session.info.fields.isNotEmpty() && !searching) {
                    Surface(
                        modifier = Modifier.padding(top = LectorSpacing.sm),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .94f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = LectorSpacing.md, end = LectorSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.EditNote, null, Modifier.size(LectorSpacing.iconSizeSm))
                            Text(
                                text = stringResource(R.string.reader_form_banner),
                                modifier = Modifier.weight(1f).padding(horizontal = LectorSpacing.sm),
                                style = MaterialTheme.typography.labelMediumEmphasized
                            )
                            TextButton(onClick = { panel = "form" }) { Text(stringResource(R.string.reader_form_fill)) }
                        }
                    }
                }
            }
        }

        val editing = draft
        val palette = colorPicker
        AnimatedVisibility(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            visible = toolbarVisible || palette != null || editing != null,
            enter = LectorMotion.toolbarEnter(),
            exit = LectorMotion.toolbarExit()
        ) {
            ReaderBar {
                if (selection.isNotEmpty() && palette == null && editing == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionAction(Icons.Default.ContentCopy, stringResource(R.string.reader_selection_copy)) { copySelection() }
                        SelectionAction(Icons.Default.Highlight, stringResource(R.string.reader_tool_highlight)) { mark("highlight", prefs.highlight.argb) }
                        SelectionAction(Icons.Default.FormatUnderlined, stringResource(R.string.reader_tool_underline)) { mark("underline", prefs.underline.argb) }
                        SelectionAction(Icons.Default.StrikethroughS, stringResource(R.string.reader_tool_strike)) { mark("strike", prefs.underline.argb) }
                        SelectionAction(Icons.AutoMirrored.Filled.Comment, stringResource(R.string.reader_tool_note)) { placeNoteOrText(ReaderAction.NOTE) }
                        SelectionAction(Icons.Default.SelectAll, stringResource(R.string.reader_selection_all)) { selectDocument() }
                        SelectionAction(Icons.Default.Search, stringResource(R.string.reader_action_search)) { findSelection() }
                        SelectionAction(Icons.Default.Share, stringResource(R.string.common_share)) { shareSelection() }
                    }
                }
                if (selection.isEmpty() && palette == null && editing == null && total > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.xl),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${page + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(
                            value = page.toFloat(),
                            onValueChange = { go(it.roundToInt()) },
                            valueRange = 0f..(total - 1).toFloat(),
                            modifier = Modifier.weight(1f).padding(horizontal = LectorSpacing.md),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                        Text("$total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                when {
                    editing != null -> Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { draft = null }) {
                            Icon(Icons.Default.Close, stringResource(R.string.reader_free_text_cancel_cd))
                        }
                        Text(stringResource(R.string.reader_free_text_hint), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = {
                            model.annotate(
                                editing.page,
                                "text",
                                listOf(editing.bounds(session.info.sizes[editing.page])),
                                editing.color,
                                editing.text,
                                editing.size
                            )
                            draft = null
                            toolbarVisible = true
                        }) { Icon(Icons.Default.Check, stringResource(R.string.reader_free_text_place_cd)) }
                    }
                    palette != null -> ReaderColors(
                        palette,
                        if (palette == ReaderAction.UNDERLINE) prefs.underline else prefs.highlight,
                        close = { colorPicker = null; toolbarVisible = true }
                    ) { color ->
                        colorPicker = null
                        toolbarVisible = true
                        markOrArm(palette, color.argb)
                    }
                    selection.isNotEmpty() -> Spacer(Modifier.height(LectorSpacing.xs))
                    else -> ReaderTools(tool, prefs.reading == Reading.NIGHT) { action ->
                        when (action) {
                            ReaderAction.HIGHLIGHT, ReaderAction.UNDERLINE -> {
                                tool = null
                                markupColor = null
                                colorPicker = action
                            }
                            ReaderAction.STRIKE -> if (tool == action && selection.isEmpty()) clearSelection()
                            else markOrArm(action, prefs.underline.argb)
                            ReaderAction.NOTE, ReaderAction.FREE_TEXT -> placeNoteOrText(action)
                            ReaderAction.NIGHT -> toggleNight()
                            ReaderAction.SIGN -> {
                                val wasPlacing = tool == ReaderAction.SIGN
                                clearSelection()
                                if (!wasPlacing && session.info.rights.annotate) panel = "signature"
                                else if (!session.info.rights.annotate) model.notice(resources.getString(R.string.notice_pdf_restricts_annotations))
                            }
                            ReaderAction.DRAW, ReaderAction.ERASE -> {
                                if (session.info.rights.annotate) {
                                    val next = action.takeUnless { tool == it }
                                    clearSelection()
                                    tool = next
                                } else model.notice(resources.getString(R.string.notice_pdf_restricts_annotations))
                            }
                        }
                    }
                }
            }
        }
    }

    val close = { panel = null }
    when (panel) {
        "jump" -> InputDialog(
            title = stringResource(R.string.reader_action_jump),
            field = stringResource(R.string.reader_jump_field, total),
            initial = (page + 1).toString(),
            dismiss = close,
            submit = { value -> go(value.toInt() - 1) },
            keyboard = KeyboardType.Number,
            valid = { (it.toIntOrNull() ?: 0) in 1..total },
            error = stringResource(R.string.reader_jump_error, total),
            action = stringResource(R.string.common_go)
        )
        "share" -> ShareSheet(model, document, session, page, close, lastImagePages) { lastImagePages = it }
        "controls" -> ReaderControls(model, prefs, zoom, { zoom = it }, close)
        "signature" -> SignaturePad(close) {
            signature = it
            tool = ReaderAction.SIGN
            toolbarVisible = true
            close()
            model.notice(resources.getString(R.string.notice_tap_page_signature))
        }
        "outline" -> ReaderIndex(model, session, page, close) { location -> follow(location); close() }
        "annotatedExport" -> ReaderList(stringResource(R.string.reader_export_sheet_title), close) {
            item {
                ActionRow(Icons.Default.SaveAlt, stringResource(R.string.reader_export_save_copy), stringResource(R.string.reader_export_save_copy_detail)) {
                    export(ExportRequest(false, false, baseName(document.originalName) + " - anotado.pdf"))
                }
                ActionRow(Icons.Default.Share, stringResource(R.string.reader_export_share_copy), stringResource(R.string.reader_export_share_copy_detail)) {
                    close()
                    model.shareAnnotated { launchShare(context, model, it) }
                }
            }
        }
        "bookmarks" -> ReaderList(stringResource(R.string.reader_action_bookmarks), close) {
            item {
                ActionRow(
                    if (page in data.bookmarks) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd,
                    stringResource(if (page in data.bookmarks) R.string.reader_bookmark_remove_current else R.string.reader_bookmark_add_current),
                    stringResource(R.string.common_page_number, page + 1)
                ) { model.toggleBookmark(page) }
            }
            itemsIndexed(data.bookmarks.sorted(), key = { _, value -> value }) { _, bookmarked ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ActionRow(Icons.Default.Bookmark, stringResource(R.string.common_page_number, bookmarked + 1)) { go(bookmarked); close() }
                    }
                    IconButton(onClick = { model.toggleBookmark(bookmarked) }) {
                        Icon(Icons.Default.DeleteOutline, stringResource(R.string.reader_bookmark_remove_cd))
                    }
                }
            }
        }
        "notes" -> ReaderList(stringResource(R.string.reader_action_notes), close) {
            if (data.annotations.isEmpty()) item {
                Text(stringResource(R.string.reader_notes_empty), Modifier.padding(LectorSpacing.lg))
            }
            itemsIndexed(data.annotations.sortedBy(Annotation::page), key = { _, value -> value.id }) { _, note ->
                val label = stringResource(
                    when (note.kind) {
                        "note" -> R.string.reader_note_kind_note
                        "text" -> R.string.reader_note_kind_text
                        "ink" -> R.string.reader_note_kind_ink
                        "signature" -> R.string.reader_note_kind_signature
                        "underline" -> R.string.reader_note_kind_underline
                        "strike" -> R.string.reader_note_kind_strike
                        else -> R.string.reader_note_kind_highlight
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ActionRow(
                            if (note.kind == "text") Icons.Default.Title else Icons.Default.EditNote,
                            note.text.ifBlank { label }.take(120),
                            stringResource(R.string.reader_note_meta, note.page + 1, label)
                        ) {
                            go(note.page, note.boxes().firstOrNull()?.top ?: 0f)
                            close()
                        }
                    }
                    if (note.kind == "note" || note.kind == "text") {
                        IconButton(onClick = {
                            val box = note.boxes().firstOrNull() ?: return@IconButton
                            entry = Entry(note.page, Offset(box.left, box.top), note, note.kind == "text")
                            close()
                        }) { Icon(Icons.Default.Edit, stringResource(R.string.reader_note_edit_cd)) }
                    }
                    IconButton(onClick = { model.removeAnnotation(note) }) {
                        Icon(Icons.Default.DeleteOutline, stringResource(R.string.reader_note_delete_cd))
                    }
                }
            }
        }
        "form" -> FormSheet(session.info.fields, data.form, model::changeField, close) { panel = "saveForm" }
        "saveForm" -> ReaderList(stringResource(R.string.form_save_sheet_title), close) {
            item {
                ActionRow(Icons.Default.EditNote, stringResource(R.string.form_save_editable), stringResource(R.string.form_save_editable_detail)) {
                    export(ExportRequest(true, false, baseName(document.originalName) + " - formulario.pdf"))
                }
                ActionRow(Icons.Default.Lock, stringResource(R.string.form_save_flattened), stringResource(R.string.form_save_flattened_detail)) {
                    export(ExportRequest(true, true, baseName(document.originalName) + " - aplanado.pdf"))
                }
            }
        }
    }

    entry?.let { current ->
        NoteDialog(
            entry = current,
            prefs = prefs,
            dismiss = { entry = null },
            save = { text, color, size ->
                val previous = current.existing
                if (previous != null) model.changeAnnotation(previous.copy(text = text, color = color, size = size))
                else if (current.textMode) draft = TextDraft(current.page, current.position, text, color, size)
                else {
                    val left = current.position.x.coerceIn(0f, .956f)
                    val top = current.position.y.coerceIn(0f, .956f)
                    model.annotate(current.page, "note", listOf(Box(left, top, left + .044f, top + .044f)), color, text)
                }
                entry = null
            },
            delete = {
                current.existing?.let(model::removeAnnotation)
                entry = null
            }
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.reader_unsaved_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
            text = { Text(stringResource(R.string.reader_unsaved_message)) },
            confirmButton = {
                Button(onClick = {
                    confirmLeave = false
                    model.progress(latestProgress)
                    model.commitAnnotationDraftsAndBack()
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        confirmLeave = false
                        model.progress(latestProgress)
                        model.discardAnnotationDraftsAndBack()
                    }) { Text(stringResource(R.string.common_discard)) }
                    TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        )
    }
}

private fun baseName(file: String) = if (file.endsWith(".pdf", true)) file.dropLast(4) else file

@Composable
private fun ReaderBar(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .92f),
        shadowElevation = 8.dp
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = LectorSpacing.xs)) { content() }
    }
}

@Composable
private fun ReaderTools(tool: ReaderAction?, night: Boolean, choose: (ReaderAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (action in ReaderAction.entries) {
            val active = action == tool || action == ReaderAction.NIGHT && night
            val label = stringResource(action.labelRes)
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .heightIn(min = LectorSpacing.minTouchTarget)
                    .clickable { choose(action) }
                    .padding(vertical = LectorSpacing.xs)
                    .semantics { selected = active },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (active) colors.primaryContainer else Color.Transparent,
                    contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
                ) {
                    Icon(action.icon, label, Modifier.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs).size(LectorSpacing.iconSizeSm))
                }
                Text(
                    text = label,
                    color = if (active) colors.primary else colors.onSurfaceVariant,
                    style = if (active) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ReaderColors(action: ReaderAction, preferred: MarkColor, close: () -> Unit, pick: (MarkColor) -> Unit) {
    val actionLabel = stringResource(action.labelRes)
    ReaderIconRow {
        for (color in MarkColor.entries) {
            val colorLabel = stringResource(color.labelRes)
            val description = stringResource(R.string.reader_color_pick_cd, actionLabel, colorLabel.lowercase())
            IconButton(
                onClick = { pick(color) },
                modifier = Modifier.size(LectorSpacing.minTouchTarget).semantics {
                    contentDescription = description
                    selected = color == preferred
                }
            ) {
                Box(Modifier.size(28.dp).background(Color(color.argb), LectorShapes.Pill), contentAlignment = Alignment.Center) {
                    if (color == preferred) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.Black)
                }
            }
        }
        IconButton(onClick = close, modifier = Modifier.size(LectorSpacing.minTouchTarget)) {
            Icon(Icons.Default.Close, stringResource(R.string.reader_color_close_cd))
        }
    }
}

@Composable
private fun ReaderIconRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun ReaderList(title: String, dismiss: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Text(
            text = title,
            modifier = Modifier.padding(start = LectorSpacing.xxl, bottom = LectorSpacing.sm),
            style = MaterialTheme.typography.headlineSmallEmphasized
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            contentPadding = PaddingValues(bottom = LectorSpacing.xxl),
            content = content
        )
    }
}

@Composable
private fun ReaderControls(model: LectorViewModel, prefs: Preferences, zoom: Float, changeZoom: (Float) -> Unit, dismiss: () -> Unit) {
    ReaderList(stringResource(R.string.reader_action_controls), dismiss) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = LectorSpacing.lg, end = LectorSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.reader_controls_zoom, (zoom * 100).roundToInt()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMediumEmphasized
                )
                IconButton(onClick = { changeZoom((zoom / 1.35f).coerceAtLeast(1f)) }, enabled = zoom > 1f) {
                    Icon(Icons.Default.ZoomOut, stringResource(R.string.reader_controls_zoom_out_cd))
                }
                IconButton(onClick = { changeZoom((zoom * 1.35f).coerceAtMost(4f)) }, enabled = zoom < 4f) {
                    Icon(Icons.Default.ZoomIn, stringResource(R.string.reader_controls_zoom_in_cd))
                }
            }
            ActionRow(
                Icons.Default.Fullscreen,
                stringResource(R.string.reader_controls_fullscreen),
                stringResource(if (prefs.fullscreen) R.string.common_enabled_f else R.string.common_disabled_f)
            ) { model.update { it.copy(fullscreen = !it.fullscreen) } }
            ActionRow(
                Icons.Default.ScreenRotation,
                stringResource(R.string.reader_controls_lock_rotation),
                stringResource(if (prefs.lockRotation) R.string.common_enabled else R.string.common_disabled)
            ) { model.update { it.copy(lockRotation = !it.lockRotation) } }
            ActionRow(
                Icons.Default.BrightnessMedium,
                stringResource(R.string.reader_controls_own_brightness),
                stringResource(if (prefs.ownBrightness) R.string.common_enabled else R.string.common_disabled)
            ) { model.update { it.copy(ownBrightness = !it.ownBrightness) } }
            if (prefs.ownBrightness) {
                var brightness by remember(prefs.brightness) { mutableFloatStateOf(prefs.brightness) }
                Slider(
                    value = brightness,
                    onValueChange = { brightness = it },
                    modifier = Modifier.padding(horizontal = LectorSpacing.xl),
                    valueRange = .05f..1f,
                    onValueChangeFinished = { model.update { it.copy(brightness = brightness) } }
                )
            }
            ActionRow(
                Icons.Default.StayCurrentPortrait,
                stringResource(R.string.reader_controls_keep_on),
                stringResource(if (prefs.keepOn) R.string.common_enabled else R.string.common_disabled)
            ) { model.update { it.copy(keepOn = !it.keepOn) } }
        }
    }
}

@Composable
private fun NoteDialog(
    entry: Entry,
    prefs: Preferences,
    dismiss: () -> Unit,
    save: (String, Int, Float) -> Unit,
    delete: () -> Unit
) {
    var value by rememberSaveable { mutableStateOf(entry.existing?.text.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(entry.existing?.color ?: if (entry.textMode) 0xFF193650.toInt() else prefs.highlight.argb) }
    var size by rememberSaveable { mutableFloatStateOf(entry.existing?.size ?: 14f) }
    val inkLabel = stringResource(R.string.reader_note_ink_color)
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                text = stringResource(if (entry.textMode) R.string.reader_tool_free_text else R.string.reader_tool_note),
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                    label = { Text(stringResource(R.string.reader_note_content_label)) }
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                ) {
                    val colors = listOf(inkLabel to 0xFF193650.toInt()) + MarkColor.entries.map { stringResource(it.labelRes) to it.argb }
                    for ((label, argb) in colors) {
                        IconButton(
                            onClick = { color = argb },
                            modifier = Modifier.size(LectorSpacing.minTouchTarget).semantics {
                                contentDescription = label
                                selected = color == argb
                            }
                        ) {
                            Box(
                                modifier = Modifier.size(32.dp).background(Color(argb), LectorShapes.Pill),
                                contentAlignment = Alignment.Center
                            ) {
                                if (color == argb) {
                                    Icon(
                                        Icons.Default.Check,
                                        null,
                                        Modifier.size(18.dp),
                                        tint = if (argb == 0xFF193650.toInt()) Color.White else Color.Black
                                    )
                                }
                            }
                        }
                    }
                }
                if (entry.textMode) {
                    Text(stringResource(R.string.reader_note_size_pt, size.toInt()), style = MaterialTheme.typography.labelMediumEmphasized)
                    Slider(size, { size = it }, valueRange = 8f..40f)
                }
            }
        },
        confirmButton = {
            Button(onClick = { save(value.trim(), color, size) }, enabled = value.isNotBlank()) {
                Text(stringResource(if (entry.textMode && entry.existing == null) R.string.reader_note_move_and_place else R.string.common_save))
            }
        },
        dismissButton = {
            Row {
                if (entry.existing != null) TextButton(onClick = delete) { Text(stringResource(R.string.common_delete)) }
                TextButton(onClick = dismiss) { Text(stringResource(R.string.common_cancel)) }
            }
        }
    )
}

@Composable
private fun SelectionAction(icon: ImageVector, label: String, click: () -> Unit) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .heightIn(min = LectorSpacing.minTouchTarget)
            .clickable(onClick = click)
            .padding(vertical = LectorSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, label, Modifier.size(LectorSpacing.iconSizeSm), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, Modifier.padding(top = LectorSpacing.xs), style = MaterialTheme.typography.labelSmall)
    }
}

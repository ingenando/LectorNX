@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorMotion
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private var jumpCounter = 0L
internal data class PageJump(val page: Int, val anchor: Float = 0f, val token: Long = ++jumpCounter)
internal data class TextDraft(val page: Int, val position: Offset, val text: String, val color: Int, val size: Float) {
    fun bounds(pageSize: PageSize): Box {
        val longest = text.split('\n').maxOfOrNull(String::length)?.coerceAtLeast(1) ?: 1
        val lines = text.count { it == '\n' } + 1
        val width = (longest * size * .62f + 10f) / pageSize.width.coerceAtLeast(1f)
        val height = (lines * size * 1.35f + 6f) / pageSize.height.coerceAtLeast(1f)
        val w = width.coerceIn(.03f, .98f)
        val h = height.coerceIn(.015f, .98f)
        val left = position.x.coerceIn(0f, 1f - w)
        val top = position.y.coerceIn(0f, 1f - h)
        return Box(left, top, left + w, top + h)
    }
}

private data class Entry(val page: Int, val position: Offset, val existing: Annotation? = null, val textMode: Boolean = false)
private data class ExportRequest(val form: Boolean, val flatten: Boolean, val name: String)

private enum class ToolbarGroup(@get:StringRes val labelRes: Int, val icon: ImageVector) {
    MARK(R.string.reader_group_mark, Icons.Default.BorderColor),
    WRITE(R.string.reader_group_write, Icons.Default.EditNote),
    DRAW(R.string.reader_group_draw, Icons.Default.Draw),
    SIGN(R.string.reader_group_sign, Icons.Default.Gesture)
}

private enum class ReaderAction(@get:StringRes val labelRes: Int, val icon: ImageVector, val markup: String? = null) {
    HIGHLIGHT(R.string.reader_tool_highlight, Icons.Default.BorderColor, "highlight"),
    UNDERLINE(R.string.reader_tool_underline, Icons.Default.FormatUnderlined, "underline"),
    STRIKE(R.string.reader_tool_strike, Icons.Default.FormatStrikethrough, "strike"),
    NOTE(R.string.reader_tool_note, Icons.Default.AddComment),
    FREE_TEXT(R.string.reader_tool_free_text, Icons.Default.Title),
    DRAW(R.string.reader_tool_draw, Icons.Default.Draw),
    ERASE(R.string.reader_tool_erase, Icons.Default.AutoFixOff),
    SIGN(R.string.reader_tool_sign, Icons.Default.Gesture);

    val placesAnnotation: Boolean get() = this == NOTE || this == FREE_TEXT
}

private data class InkStrokePreset(@get:StringRes val labelRes: Int, val width: Float, val dotDp: Int)
private val inkPresets = listOf(
    InkStrokePreset(R.string.reader_ink_width_thin, 1.5f, 6),
    InkStrokePreset(R.string.reader_ink_width_medium, 2.5f, 10),
    InkStrokePreset(R.string.reader_ink_width_thick, 4.2f, 14)
)

/**
 * Pure layout calculation for the contextual floating selection menu.
 * Places the menu above the selected text by default, flips cleanly below when near the top,
 * and clamps strictly within viewport margins so it never covers the text or gets clipped.
 */
internal fun computeFloatingMenuOffset(
    selectionRect: Rect,
    menuSize: IntSize,
    viewportSize: IntSize,
    topInsetPx: Float,
    bottomInsetPx: Float,
    marginPx: Float
): IntOffset {
    val maxX = max(marginPx, viewportSize.width - menuSize.width - marginPx)
    val centeredX = ((selectionRect.left + selectionRect.right) / 2f) - (menuSize.width / 2f)
    val x = centeredX.coerceIn(marginPx, maxX)

    val minY = topInsetPx + marginPx
    val maxY = max(minY, viewportSize.height - bottomInsetPx - menuSize.height - marginPx)
    val aboveY = selectionRect.top - menuSize.height - marginPx
    val belowY = selectionRect.bottom + marginPx

    val y = when {
        aboveY in minY..maxY -> aboveY
        belowY in minY..maxY -> belowY
        else -> {
            val spaceAbove = selectionRect.top - minY
            val spaceBelow = (viewportSize.height - bottomInsetPx - marginPx) - selectionRect.bottom
            if (spaceAbove >= spaceBelow) minY else maxY
        }
    }
    return IntOffset(x.roundToInt(), y.roundToInt())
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
    val savedSignatures by model.savedSignatures.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var page by rememberSaveable { mutableIntStateOf(document.page) }
    var zoom by rememberSaveable { mutableFloatStateOf(document.zoom.coerceIn(1f, 4f)) }
    var horizontal by rememberSaveable { mutableFloatStateOf(document.horizontal.coerceIn(0f, 1f)) }
    var bars by rememberSaveable { mutableStateOf(true) }
    var activeGroup by rememberSaveable { mutableStateOf<ToolbarGroup?>(null) }
    var markSubTool by rememberSaveable { mutableStateOf(ReaderAction.HIGHLIGHT) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<PageJump?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var hit by rememberSaveable { mutableIntStateOf(0) }
    var jumpedSearchToken by rememberSaveable { mutableLongStateOf(-1L) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf<ReaderAction?>(null) }
    var markupColor by rememberSaveable { mutableStateOf<Int?>(null) }
    var selection by remember { mutableStateOf(emptyList<Selection>()) }
    var selectionRect by remember { mutableStateOf<Rect?>(null) }
    var selectionMoreOpen by remember { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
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

    fun markColorFor(action: ReaderAction): MarkColor = when (action) {
        ReaderAction.UNDERLINE -> prefs.underline
        ReaderAction.STRIKE -> prefs.strike
        else -> prefs.highlight
    }

    fun go(index: Int, anchor: Float = 0f) {
        target = PageJump(index.coerceIn(0, total - 1), anchor.coerceIn(0f, .999f))
        selection = emptyList()
        selectionRect = null
        selectionMoreOpen = false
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
                    context.startActivity(Intent(Intent.ACTION_VIEW, link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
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
    fun clearSelectionOnly() {
        selection = emptyList()
        selectionRect = null
        selectionMoreOpen = false
    }
    fun finishGroup() {
        activeGroup = null
        tool = null
        markupColor = null
        signature = null
    }
    fun clearSelection() {
        clearSelectionOnly()
        signature = null
        tool = null
        markupColor = null
    }
    fun mark(kind: String, color: Int) {
        for (selected in selection) model.annotate(selected.page, kind, selected.rectangles(), color)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        clearSelectionOnly()
    }
    fun markOrArm(action: ReaderAction, color: Int) {
        if (!session.info.rights.annotate) { model.notice(resources.getString(R.string.notice_pdf_restricts_annotations)); return }
        val kind = action.markup ?: return
        markSubTool = action
        if (selection.isNotEmpty()) mark(kind, color)
        else {
            tool = action
            markupColor = color
            model.notice(resources.getString(R.string.notice_select_text_hint))
        }
    }
    fun selectDocument() {
        clearSelection()
        model.selectAll {
            selection = it
            bars = true
        }
    }
    fun selectionText() = selection.joinToString("\n\n", transform = Selection::text)
    fun copySelection() {
        try {
            clipboard.setText(AnnotatedString(selectionText()))
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            clearSelectionOnly()
            model.notice(resources.getString(R.string.notice_text_copied))
        } catch (_: RuntimeException) {
            model.notice(resources.getString(R.string.notice_copy_too_large))
        }
    }
    fun findSelection() {
        val query = selectionText().trim().take(240).trim()
        clearSelectionOnly()
        searching = true
        model.search(query)
    }
    fun shareSelection() {
        val text = selectionText()
        try {
            val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
            context.startActivity(Intent.createChooser(intent, resources.getString(R.string.share_text_title)))
            clearSelectionOnly()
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
            clearSelectionOnly()
        } else {
            val active = tool == action
            clearSelectionOnly()
            tool = if (active) null else action
            if (!active) {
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
        else bars = true
    }

    val readAloud = remember(document.uri) {
        ReadAloudController(
            context = context,
            scope = coroutineScope,
            totalPages = total,
            loadPageText = { idx -> model.text(session, idx).text },
            onPageChanged = { targetPage -> if (targetPage != page) go(targetPage) },
            onNotice = { resId -> model.notice(resources.getString(resId)) }
        )
    }
    val readAloudState by readAloud.state.collectAsStateWithLifecycle()

    val showBars = bars || searching || draft != null || activeGroup != null

    LaunchedEffect(showBars, prefs.fullscreen) {
        model.setReaderImmersive(!showBars || prefs.fullscreen)
    }
    DisposableEffect(Unit) {
        onDispose { model.setReaderImmersive(false) }
    }

    LaunchedEffect(document.uri) {
        snapshotFlow { latestProgress }.collectLatest {
            delay(200)
            model.progress(it)
        }
    }
    LaunchedEffect(search.token, search.results.size) {
        if (search.results.isEmpty()) {
            hit = 0
        } else if (jumpedSearchToken != search.token) {
            jumpedSearchToken = search.token
            hit = 0
            val first = search.results.first()
            go(first.page, (first.bounds.top - .08f).coerceAtLeast(0f))
        } else if (hit > search.results.lastIndex) {
            hit = search.results.lastIndex
        }
    }
    DisposableEffect(lifecycle, document.uri, readAloud) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                readAloud.stop()
                model.progress(currentProgress)
                model.flushFormDraft()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            readAloud.release()
            model.progress(currentProgress)
            model.flushFormDraft()
        }
    }

    BackHandler(enabled = busy == null) {
        when {
            menu -> menu = false
            panel != null -> panel = null
            searching -> toggleSearch()
            draft != null -> draft = null
            selection.isNotEmpty() -> clearSelectionOnly()
            activeGroup != null -> finishGroup()
            tool != null -> clearSelection()
            readAloudState.active -> readAloud.stop()
            else -> leave()
        }
    }

    val byPage = remember(data.annotations) { data.annotations.groupBy(Annotation::page) }
    val searchByPage = remember(search.results) { search.results.groupBy(Selection::page) }
    val selectedByPage = remember(selection) { selection.associateBy(Selection::page) }
    val activeHit = search.results.getOrNull(hit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
    ) {
        PageViewport(
            model = model,
            session = session,
            single = prefs.single,
            columns = columns,
            restore = Progress(document.uri, document.page, document.scroll, document.zoom, document.horizontal),
            reading = prefs.reading,
            zoom = zoom,
            horizontal = horizontal,
            target = target,
            notes = byPage,
            search = searchByPage,
            activeHit = activeHit,
            selection = selectedByPage,
            firstSelectedPage = selection.firstOrNull()?.page,
            lastSelectedPage = selection.lastOrNull()?.page,
            draft = draft,
            canSelect = session.info.rights.copy && draft == null,
            inkMode = when (tool) {
                ReaderAction.DRAW -> InkMode.DRAW
                ReaderAction.ERASE -> InkMode.ERASE
                else -> null
            },
            inkColor = prefs.ink.argb,
            inkWidth = prefs.inkWidth,
            onStroke = { index, mode, points ->
                if (mode == InkMode.DRAW) model.addStroke(index, "ink", listOf(points), prefs.ink.argb, prefs.inkWidth)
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
                val wasZoomed = zoom > 1.05f
                zoom = if (wasZoomed) 1f else 2f
                horizontal = if (wasZoomed) .5f else focal.x.coerceIn(0f, 1f)
            },
            onSelect = {
                if (it != null && selection.isEmpty()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                selection = listOfNotNull(it)
                if (it == null) selectionRect = null
            },
            onSelectionFinished = { selected ->
                selection = listOfNotNull(selected)
                if (selected != null) {
                    val kind = tool?.markup
                    val color = markupColor
                    if (kind != null && color != null) mark(kind, color)
                } else {
                    selectionRect = null
                }
            },
            onAdjustSelection = { changed ->
                selectionMoreOpen = false
                selection = selection.map { if (it.page == changed.page) changed else it }
            },
            onSelectionBounds = { rect ->
                if (selection.isNotEmpty()) selectionRect = rect
            },
            onReveal = { bars = true },
            onScrollDirection = { towardsStart ->
                if (activeGroup == null && draft == null && selection.isEmpty() && !searching) {
                    bars = towardsStart
                }
            },
            onMoveText = { at -> draft = draft?.copy(position = at) },
            onAccessibleLink = ::openLink,
            onTap = { index, point ->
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
                    tool == ReaderAction.ERASE -> model.eraseAt(index, listOf(point))
                    tool == ReaderAction.DRAW -> Unit
                    tool == ReaderAction.SIGN -> {
                        signature?.let {
                            model.addStroke(index, "signature", placeSignature(it, point, session.info.sizes[index]))
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        tool = null
                    }
                    note != null -> entry = Entry(index, point, existing = note, textMode = note.kind == "text")
                    link != null -> openLink(link.target)
                    selection.isNotEmpty() -> clearSelectionOnly()
                    else -> bars = !bars
                }
            }
        )

        if (linkHistory.isNotEmpty()) {
            FilledTonalIconButton(
                onClick = ::returnFromLink,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = LectorSpacing.md, bottom = LectorSpacing.navClearance)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_return_link_cd))
            }
        }

        if (prefs.indicator && !showBars) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(LectorSpacing.md),
                shape = LectorShapes.Pill,
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .93f),
                tonalElevation = 2.dp
            ) {
                Text(
                    text = stringResource(R.string.reader_page_indicator_compact, page + 1, total),
                    modifier = Modifier.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                    style = MaterialTheme.typography.labelMediumEmphasized
                )
            }
        }

        // Integrated full-width top bar: Back, Document name, Current page, Search, Menu
        AnimatedVisibility(
            visible = showBars,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
            enter = LectorMotion.toolbarEnter(),
            exit = LectorMotion.toolbarExit()
        ) {
            Column(Modifier.fillMaxWidth()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .96f),
                    tonalElevation = 2.dp,
                    shadowElevation = 3.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = LectorSpacing.xs, vertical = LectorSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = ::leave) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back_cd))
                            }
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
                                        modifier = Modifier.clickable { panel = "jump" }.padding(vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmallEmphasized,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(onClick = ::toggleSearch) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = stringResource(R.string.reader_action_search),
                                    tint = if (searching) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Default.MoreVert, stringResource(R.string.reader_more_cd))
                            }
                        }

                        if (searching) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = LectorSpacing.md, end = LectorSpacing.xs, bottom = LectorSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = search.query,
                                    onValueChange = model::search,
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    placeholder = { Text(stringResource(R.string.reader_search_placeholder)) },
                                    shape = MaterialTheme.shapes.large
                                )
                                if (search.running) {
                                    LectorLoadingIndicator(Modifier.padding(start = LectorSpacing.sm, end = LectorSpacing.xs).size(24.dp))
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
                    }
                }

                if (session.info.rights.fill && session.info.fields.isNotEmpty() && !searching) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .95f),
                        shadowElevation = 2.dp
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

        // Contextual floating selection menu right beside selected text
        val anchorRect = selectionRect
        if (selection.isNotEmpty() && draft == null && viewportSize.width > 0 && viewportSize.height > 0) {
            val fallbackRect = Rect(
                left = viewportSize.width * 0.25f,
                top = viewportSize.height * 0.35f,
                right = viewportSize.width * 0.75f,
                bottom = viewportSize.height * 0.45f
            )
            val effectiveRect = anchorRect ?: fallbackRect
            var menuSize by remember { mutableStateOf(IntSize(with(density) { 296.dp.roundToPx() }, with(density) { 56.dp.roundToPx() })) }
            val topSafePx = with(density) {
                WindowInsets.statusBars.getTop(this).toFloat() + if (showBars) 64.dp.toPx() else 8.dp.toPx()
            }
            val bottomSafePx = with(density) {
                WindowInsets.navigationBars.getBottom(this).toFloat() + 20.dp.toPx()
            }
            val marginPx = with(density) { 12.dp.toPx() }
            val offset = computeFloatingMenuOffset(
                selectionRect = effectiveRect,
                menuSize = menuSize,
                viewportSize = viewportSize,
                topInsetPx = topSafePx,
                bottomInsetPx = bottomSafePx,
                marginPx = marginPx
            )
            FloatingSelectionMenu(
                modifier = Modifier
                    .offset { offset }
                    .onSizeChanged { menuSize = it },
                moreExpanded = selectionMoreOpen,
                onToggleMore = { selectionMoreOpen = it },
                onCopy = ::copySelection,
                onHighlight = { mark("highlight", prefs.highlight.argb) },
                onUnderline = { mark("underline", prefs.underline.argb) },
                onStrike = { selectionMoreOpen = false; mark("strike", prefs.strike.argb) },
                onNote = { selectionMoreOpen = false; placeNoteOrText(ReaderAction.NOTE) },
                onSearch = { selectionMoreOpen = false; findSelection() },
                onShare = { selectionMoreOpen = false; shareSelection() },
                onSelectAll = { selectionMoreOpen = false; selectDocument() },
                onClear = { clearSelectionOnly() }
            )
        }

        // Bottom M3E HorizontalFloatingToolbar (4 groups -> morphs into group controls + Done)
        val editing = draft
        AnimatedVisibility(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.md),
            visible = (showBars || editing != null || readAloudState.active) && selection.isEmpty(),
            enter = LectorMotion.toolbarEnter(),
            exit = LectorMotion.toolbarExit()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                if (readAloudState.active) {
                    ReadAloudBar(
                        state = readAloudState,
                        onPrev = { readAloud.stepPage(-1) },
                        onTogglePlay = readAloud::togglePlayPause,
                        onNext = { readAloud.stepPage(1) },
                        onCycleSpeed = readAloud::cycleSpeed,
                        onStop = readAloud::stop
                    )
                }

                if (showBars && editing == null && activeGroup == null && total > 1) {
                    Surface(
                        shape = LectorShapes.Pill,
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f),
                        shadowElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .widthIn(max = 420.dp)
                                .fillMaxWidth()
                                .padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${page + 1}", style = MaterialTheme.typography.labelSmallEmphasized, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = page.toFloat(),
                                onValueChange = { go(it.roundToInt()) },
                                valueRange = 0f..(total - 1).toFloat(),
                                modifier = Modifier.weight(1f).padding(horizontal = LectorSpacing.md)
                            )
                            Text("$total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Visible Undo / Redo pill while annotating
                if (activeGroup != null && (history.canUndo || history.canRedo)) {
                    Surface(
                        shape = LectorShapes.Pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = LectorSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.undoAnnotation()
                                },
                                enabled = history.canUndo
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.reader_action_undo))
                            }
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.redoAnnotation()
                                },
                                enabled = history.canRedo
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.reader_action_redo))
                            }
                        }
                    }
                }

                if (editing != null) {
                    HorizontalFloatingToolbar(
                        expanded = true,
                        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
                    ) {
                        IconButton(onClick = { draft = null }) {
                            Icon(Icons.Default.Close, stringResource(R.string.reader_free_text_cancel_cd))
                        }
                        Text(
                            text = stringResource(R.string.reader_free_text_hint),
                            modifier = Modifier.padding(horizontal = LectorSpacing.sm),
                            style = MaterialTheme.typography.labelMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        FilledIconButton(onClick = {
                            model.annotate(
                                editing.page,
                                "text",
                                listOf(editing.bounds(session.info.sizes[editing.page])),
                                editing.color,
                                editing.text,
                                editing.size
                            )
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            draft = null
                        }) {
                            Icon(Icons.Default.Check, stringResource(R.string.reader_free_text_place_cd))
                        }
                    }
                } else if (showBars) {
                    val enterTransition = LectorMotion.toolbarEnter()
                    val exitTransition = LectorMotion.toolbarExit()
                    AnimatedContent(
                        targetState = activeGroup,
                        transitionSpec = { enterTransition togetherWith exitTransition },
                        label = "reader_floating_toolbar"
                    ) { group ->
                        if (group == null) {
                            HorizontalFloatingToolbar(
                                expanded = true,
                                colors = FloatingToolbarDefaults.standardFloatingToolbarColors()
                            ) {
                                for (item in ToolbarGroup.entries) {
                                    ToolbarGroupButton(
                                        icon = item.icon,
                                        label = stringResource(item.labelRes),
                                        onClick = {
                                            if (!session.info.rights.annotate) {
                                                model.notice(resources.getString(R.string.notice_pdf_restricts_annotations))
                                                return@ToolbarGroupButton
                                            }
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            activeGroup = item
                                            when (item) {
                                                ToolbarGroup.MARK -> {
                                                    val color = markColorFor(markSubTool)
                                                    tool = markSubTool
                                                    markupColor = color.argb
                                                }
                                                ToolbarGroup.WRITE -> {
                                                    tool = null
                                                }
                                                ToolbarGroup.DRAW -> {
                                                    tool = ReaderAction.DRAW
                                                }
                                                ToolbarGroup.SIGN -> {
                                                    if (signature != null) {
                                                        tool = ReaderAction.SIGN
                                                    } else if (savedSignatures.isNotEmpty()) {
                                                        panel = "savedSignatures"
                                                    } else {
                                                        panel = "signature"
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        } else {
                            HorizontalFloatingToolbar(
                                expanded = true,
                                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
                            ) {
                                when (group) {
                                    ToolbarGroup.MARK -> {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                                        ) {
                                            for (sub in listOf(ReaderAction.HIGHLIGHT, ReaderAction.UNDERLINE, ReaderAction.STRIKE)) {
                                                val selected = markSubTool == sub
                                                IconToggleButton(
                                                    checked = selected,
                                                    onCheckedChange = {
                                                        markSubTool = sub
                                                        markOrArm(sub, markColorFor(sub).argb)
                                                    }
                                                ) {
                                                    Icon(sub.icon, stringResource(sub.labelRes))
                                                }
                                            }
                                            val activeColor = markColorFor(markSubTool)
                                            for (color in MarkColor.entries) {
                                                ColorDotButton(
                                                    argb = color.argb,
                                                    selected = color == activeColor,
                                                    contentDescription = stringResource(
                                                        R.string.reader_color_pick_cd,
                                                        stringResource(markSubTool.labelRes),
                                                        stringResource(color.labelRes).lowercase()
                                                    ),
                                                    onClick = {
                                                        model.update { old ->
                                                            when (markSubTool) {
                                                                ReaderAction.UNDERLINE -> old.copy(underline = color)
                                                                ReaderAction.STRIKE -> old.copy(strike = color)
                                                                else -> old.copy(highlight = color)
                                                            }
                                                        }
                                                        markOrArm(markSubTool, color.argb)
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    ToolbarGroup.WRITE -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                                        ) {
                                            FilterChip(
                                                selected = tool == ReaderAction.NOTE,
                                                onClick = { placeNoteOrText(ReaderAction.NOTE) },
                                                label = { Text(stringResource(R.string.reader_tool_note)) },
                                                leadingIcon = { Icon(Icons.Default.AddComment, null, Modifier.size(18.dp)) }
                                            )
                                            FilterChip(
                                                selected = tool == ReaderAction.FREE_TEXT,
                                                onClick = { placeNoteOrText(ReaderAction.FREE_TEXT) },
                                                label = { Text(stringResource(R.string.reader_tool_free_text)) },
                                                leadingIcon = { Icon(Icons.Default.Title, null, Modifier.size(18.dp)) }
                                            )
                                        }
                                    }

                                    ToolbarGroup.DRAW -> {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                                        ) {
                                            IconToggleButton(
                                                checked = tool == ReaderAction.DRAW,
                                                onCheckedChange = { tool = ReaderAction.DRAW }
                                            ) {
                                                Icon(Icons.Default.Draw, stringResource(R.string.reader_tool_draw))
                                            }
                                            IconToggleButton(
                                                checked = tool == ReaderAction.ERASE,
                                                onCheckedChange = { tool = ReaderAction.ERASE }
                                            ) {
                                                Icon(Icons.Default.AutoFixOff, stringResource(R.string.reader_tool_erase))
                                            }
                                            for (color in MarkColor.entries) {
                                                ColorDotButton(
                                                    argb = color.argb,
                                                    selected = color == prefs.ink,
                                                    contentDescription = stringResource(
                                                        R.string.reader_color_pick_cd,
                                                        stringResource(R.string.reader_tool_draw),
                                                        stringResource(color.labelRes).lowercase()
                                                    ),
                                                    onClick = {
                                                        tool = ReaderAction.DRAW
                                                        model.update { it.copy(ink = color) }
                                                    }
                                                )
                                            }
                                            for (preset in inkPresets) {
                                                val isChosen = abs(prefs.inkWidth - preset.width) < 0.4f
                                                IconButton(
                                                    onClick = {
                                                        tool = ReaderAction.DRAW
                                                        model.update { it.copy(inkWidth = preset.width) }
                                                    },
                                                    modifier = Modifier.size(LectorSpacing.minTouchTarget).semantics {
                                                        selected = isChosen
                                                    }
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(preset.dotDp.dp)
                                                            .background(
                                                                if (isChosen) MaterialTheme.colorScheme.primary
                                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                LectorShapes.Pill
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    ToolbarGroup.SIGN -> {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                                        ) {
                                            FilledTonalButton(onClick = { panel = "savedSignatures" }) {
                                                Icon(Icons.Default.Bookmarks, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(LectorSpacing.xs))
                                                Text(stringResource(R.string.signature_saved_button))
                                            }
                                            FilledTonalButton(onClick = { panel = "signature" }) {
                                                Icon(Icons.Default.Gesture, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(LectorSpacing.xs))
                                                Text(stringResource(R.string.reader_sign_new))
                                            }
                                            if (signature != null) {
                                                FilterChip(
                                                    selected = tool == ReaderAction.SIGN,
                                                    onClick = {
                                                        tool = ReaderAction.SIGN
                                                        model.notice(resources.getString(R.string.notice_tap_page_signature))
                                                    },
                                                    label = { Text(stringResource(R.string.reader_sign_place)) }
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.width(LectorSpacing.xs))
                                FilledIconButton(onClick = ::finishGroup) {
                                    Icon(Icons.Default.Check, stringResource(R.string.common_done))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Reader Menu Sheet (segmented lists: Navegar, Documento + Tools with current PDF, Lectura)
    if (menu) {
        ModalBottomSheet(onDismissRequest = { menu = false }) {
            val canForm = session.info.rights.fill && session.info.fields.isNotEmpty()
            val canPrint = session.info.rights.print
            val docRows = buildList<Triple<ImageVector, Int, Pair<Int?, () -> Unit>>> {
                add(Triple(Icons.Default.Share, R.string.common_share, null to { menu = false; panel = "share" }))
                add(Triple(Icons.Default.SaveAlt, R.string.reader_action_export_annotated, R.string.reader_action_export_annotated_detail to { menu = false; panel = "annotatedExport" }))
                if (canForm) add(Triple(Icons.Default.EditNote, R.string.reader_action_form, R.string.reader_action_form_detail to { menu = false; panel = "form" }))
                if (canPrint) add(Triple(Icons.Default.Print, R.string.reader_action_print, null to { menu = false; model.printReader { printPdf(context, model, it) } }))
                add(Triple(Icons.AutoMirrored.Filled.OpenInNew, R.string.reader_action_open_with, R.string.reader_action_open_with_detail to { menu = false; model.sharePdf(document) { openPdfWith(context, model, it) } }))
            }
            val directTools = listOf(
                ToolMode.EXTRACT to Icons.AutoMirrored.Filled.CallSplit,
                ToolMode.ROTATE to Icons.AutoMirrored.Filled.RotateRight,
                ToolMode.DELETE to Icons.Default.DeleteOutline,
                ToolMode.REORDER to Icons.Default.Reorder,
                ToolMode.SPLIT to Icons.Default.ContentCut,
                ToolMode.COMPRESS to Icons.Default.Compress,
                ToolMode.OCR to Icons.Default.DocumentScanner,
                ToolMode.PDF_TO_IMAGE to Icons.Default.Image,
                ToolMode.PROTECT to Icons.Default.Lock,
                ToolMode.UNPROTECT to Icons.Default.LockOpen
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                contentPadding = PaddingValues(start = LectorSpacing.lg, end = LectorSpacing.lg, bottom = LectorSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.reader_menu_title),
                        modifier = Modifier.padding(horizontal = LectorSpacing.xs),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                }

                // Group 1: Navegar
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionLabel(stringResource(R.string.reader_menu_section_navigate))
                        SegmentedActionRow(
                            index = 0,
                            count = 4,
                            icon = Icons.Default.Numbers,
                            title = stringResource(R.string.reader_action_jump),
                            detail = stringResource(R.string.common_page_of_total, page + 1, total),
                            onClick = { menu = false; panel = "jump" }
                        )
                        SegmentedActionRow(
                            index = 1,
                            count = 4,
                            icon = Icons.AutoMirrored.Filled.List,
                            title = stringResource(R.string.reader_action_index),
                            detail = stringResource(R.string.reader_action_index_detail),
                            onClick = { menu = false; panel = "outline" }
                        )
                        val bookmarkedNow = page in data.bookmarks
                        SegmentedActionRow(
                            index = 2,
                            count = 4,
                            icon = Icons.Default.Bookmarks,
                            title = stringResource(R.string.reader_action_bookmarks),
                            detail = stringResource(R.string.reader_action_bookmarks_detail),
                            trailing = {
                                IconButton(onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.toggleBookmark(page)
                                }) {
                                    Icon(
                                        imageVector = if (bookmarkedNow) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                        contentDescription = stringResource(R.string.reader_bookmark_toggle),
                                        tint = if (bookmarkedNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            onClick = { menu = false; panel = "bookmarks" }
                        )
                        SegmentedActionRow(
                            index = 3,
                            count = 4,
                            icon = Icons.AutoMirrored.Filled.StickyNote2,
                            title = stringResource(R.string.reader_action_notes),
                            detail = stringResource(R.string.reader_action_notes_detail),
                            onClick = { menu = false; panel = "notes" }
                        )
                    }
                }

                // Group 2: Documento + direct tools preloaded with current PDF
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionLabel(stringResource(R.string.reader_menu_section_document))
                        docRows.forEachIndexed { idx, (icon, titleRes, detailAndAction) ->
                            SegmentedActionRow(
                                index = idx,
                                count = docRows.size,
                                icon = icon,
                                title = stringResource(titleRes),
                                detail = detailAndAction.first?.let { stringResource(it) },
                                onClick = detailAndAction.second
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                        SectionLabel(stringResource(R.string.reader_menu_tools_heading))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                        ) {
                            for ((toolMode, icon) in directTools) {
                                AssistChip(
                                    onClick = {
                                        menu = false
                                        model.openToolFromReader(toolMode)
                                    },
                                    label = { Text(stringResource(toolMode.labelRes)) },
                                    leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) }
                                )
                            }
                        }
                    }
                }

                // Group 3: Lectura
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionLabel(stringResource(R.string.reader_menu_section_reading))
                        SegmentedActionRow(
                            index = 0,
                            count = 2,
                            icon = Icons.Default.RecordVoiceOver,
                            title = stringResource(R.string.reader_action_read_aloud),
                            detail = stringResource(R.string.reader_action_read_aloud_detail),
                            onClick = {
                                menu = false
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                readAloud.startFrom(page)
                            }
                        )
                        SegmentedActionRow(
                            index = 1,
                            count = 2,
                            icon = Icons.Default.Tune,
                            title = stringResource(R.string.reader_action_controls),
                            detail = stringResource(R.string.reader_action_controls_detail),
                            onClick = { menu = false; panel = "controls" }
                        )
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
        "savedSignatures" -> SavedSignaturesSheet(
            signatures = savedSignatures,
            onDismiss = close,
            onNewSignature = { panel = "signature" },
            onSelect = { saved ->
                signature = saved.strokes
                activeGroup = ToolbarGroup.SIGN
                tool = ReaderAction.SIGN
                close()
                model.notice(resources.getString(R.string.notice_tap_page_signature))
            },
            onDelete = { saved ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                model.deleteSignature(saved.id)
            }
        )
        "signature" -> SignaturePad(
            close = close,
            defaultName = stringResource(R.string.signature_default_name, savedSignatures.size + 1)
        ) { strokes, saveForReuse, name ->
            if (saveForReuse) model.saveSignature(strokes, name)
            signature = strokes
            activeGroup = ToolbarGroup.SIGN
            tool = ReaderAction.SIGN
            close()
            model.notice(resources.getString(R.string.notice_tap_page_signature))
        }
        "outline" -> ReaderIndex(model, session, page, close) { location -> follow(location); close() }
        "annotatedExport" -> ReaderList(stringResource(R.string.reader_export_sheet_title), close) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = LectorSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    SegmentedActionRow(
                        0, 2, Icons.Default.SaveAlt,
                        stringResource(R.string.reader_export_save_copy),
                        stringResource(R.string.reader_export_save_copy_detail)
                    ) {
                        export(ExportRequest(false, false, baseName(document.originalName) + " - anotado.pdf"))
                    }
                    SegmentedActionRow(
                        1, 2, Icons.Default.Share,
                        stringResource(R.string.reader_export_share_copy),
                        stringResource(R.string.reader_export_share_copy_detail)
                    ) {
                        close()
                        model.shareAnnotated { launchShare(context, model, it) }
                    }
                }
            }
        }
        "bookmarks" -> ReaderList(stringResource(R.string.reader_action_bookmarks), close) {
            item {
                ActionRow(
                    if (page in data.bookmarks) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd,
                    stringResource(if (page in data.bookmarks) R.string.reader_bookmark_remove_current else R.string.reader_bookmark_add_current),
                    stringResource(R.string.common_page_number, page + 1)
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    model.toggleBookmark(page)
                }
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
                Column(
                    modifier = Modifier.padding(horizontal = LectorSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    SegmentedActionRow(
                        0, 2, Icons.Default.EditNote,
                        stringResource(R.string.form_save_editable),
                        stringResource(R.string.form_save_editable_detail)
                    ) {
                        export(ExportRequest(true, false, baseName(document.originalName) + " - formulario.pdf"))
                    }
                    SegmentedActionRow(
                        1, 2, Icons.Default.Lock,
                        stringResource(R.string.form_save_flattened),
                        stringResource(R.string.form_save_flattened_detail)
                    ) {
                        export(ExportRequest(true, true, baseName(document.originalName) + " - aplanado.pdf"))
                    }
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
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
private fun FloatingSelectionMenu(
    modifier: Modifier,
    moreExpanded: Boolean,
    onToggleMore: (Boolean) -> Unit,
    onCopy: () -> Unit,
    onHighlight: () -> Unit,
    onUnderline: () -> Unit,
    onStrike: () -> Unit,
    onNote: () -> Unit,
    onSearch: () -> Unit,
    onShare: () -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = LectorShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = LectorSpacing.xs, vertical = LectorSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionChipButton(Icons.Default.ContentCopy, stringResource(R.string.reader_selection_copy), onCopy)
            SelectionChipButton(Icons.Default.Highlight, stringResource(R.string.reader_tool_highlight), onHighlight)
            SelectionChipButton(Icons.Default.FormatUnderlined, stringResource(R.string.reader_tool_underline), onUnderline)
            Box {
                SelectionChipButton(Icons.Default.MoreVert, stringResource(R.string.reader_selection_more)) {
                    onToggleMore(true)
                }
                DropdownMenu(
                    expanded = moreExpanded,
                    onDismissRequest = { onToggleMore(false) },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    shadowElevation = 8.dp
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reader_tool_strike)) },
                        leadingIcon = { Icon(Icons.Default.StrikethroughS, null) },
                        onClick = onStrike
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reader_tool_note)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Comment, null) },
                        onClick = onNote
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reader_action_search)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        onClick = onSearch
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_share)) },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = onShare
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reader_selection_all)) },
                        leadingIcon = { Icon(Icons.Default.SelectAll, null) },
                        onClick = onSelectAll
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_close)) },
                        leadingIcon = { Icon(Icons.Default.Close, null) },
                        onClick = onClear
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionChipButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
        modifier = Modifier.heightIn(min = LectorSpacing.minTouchTarget)
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(LectorSpacing.xs))
        Text(label, style = MaterialTheme.typography.labelMediumEmphasized, maxLines = 1)
    }
}

@Composable
private fun ToolbarGroupButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(min = 68.dp)
            .heightIn(min = LectorSpacing.minTouchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, label, Modifier.size(LectorSpacing.iconSizeSm))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmallEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ColorDotButton(
    argb: Int,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(LectorSpacing.minTouchTarget).semantics {
            this.contentDescription = contentDescription
            this.selected = selected
        }
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(Color(argb), LectorShapes.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.Black)
        }
    }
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
    val haptics = LocalHapticFeedback.current
    ReaderList(stringResource(R.string.reader_action_controls), dismiss) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
                    SectionLabel(stringResource(R.string.reader_controls_theme))
                    val themes = Reading.entries
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { index, theme ->
                            SegmentedButton(
                                selected = prefs.reading == theme,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.update { it.copy(reading = theme) }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                                icon = {
                                    Icon(
                                        imageVector = when (theme) {
                                            Reading.DAY -> Icons.Default.LightMode
                                            Reading.SEPIA -> Icons.Default.WbTwilight
                                            Reading.NIGHT -> Icons.Default.DarkMode
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            ) {
                                Text(stringResource(theme.labelRes), maxLines = 1)
                            }
                        }
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = LectorSpacing.lg, end = LectorSpacing.sm, top = LectorSpacing.xs, bottom = LectorSpacing.xs),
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
                }

                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    SegmentedActionRow(
                        index = 0,
                        count = 4,
                        icon = Icons.Default.Fullscreen,
                        title = stringResource(R.string.reader_controls_fullscreen),
                        detail = stringResource(if (prefs.fullscreen) R.string.common_enabled_f else R.string.common_disabled_f),
                        trailing = {
                            Switch(
                                checked = prefs.fullscreen,
                                onCheckedChange = { enabled ->
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.update { it.copy(fullscreen = enabled) }
                                }
                            )
                        },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            model.update { it.copy(fullscreen = !it.fullscreen) }
                        }
                    )
                    SegmentedActionRow(
                        index = 1,
                        count = 4,
                        icon = Icons.Default.ScreenRotation,
                        title = stringResource(R.string.reader_controls_lock_rotation),
                        detail = stringResource(if (prefs.lockRotation) R.string.common_enabled else R.string.common_disabled),
                        trailing = {
                            Switch(
                                checked = prefs.lockRotation,
                                onCheckedChange = { enabled -> model.update { it.copy(lockRotation = enabled) } }
                            )
                        },
                        onClick = { model.update { it.copy(lockRotation = !it.lockRotation) } }
                    )
                    SegmentedActionRow(
                        index = 2,
                        count = 4,
                        icon = Icons.Default.BrightnessMedium,
                        title = stringResource(R.string.reader_controls_own_brightness),
                        detail = stringResource(if (prefs.ownBrightness) R.string.common_enabled else R.string.common_disabled),
                        trailing = {
                            Switch(
                                checked = prefs.ownBrightness,
                                onCheckedChange = { enabled -> model.update { it.copy(ownBrightness = enabled) } }
                            )
                        },
                        onClick = { model.update { it.copy(ownBrightness = !it.ownBrightness) } }
                    )
                    SegmentedActionRow(
                        index = 3,
                        count = 4,
                        icon = Icons.Default.StayCurrentPortrait,
                        title = stringResource(R.string.reader_controls_keep_on),
                        detail = stringResource(if (prefs.keepOn) R.string.common_enabled else R.string.common_disabled),
                        trailing = {
                            Switch(
                                checked = prefs.keepOn,
                                onCheckedChange = { enabled -> model.update { it.copy(keepOn = enabled) } }
                            )
                        },
                        onClick = { model.update { it.copy(keepOn = !it.keepOn) } }
                    )
                }

                if (prefs.ownBrightness) {
                    var brightness by remember(prefs.brightness) { mutableFloatStateOf(prefs.brightness) }
                    Slider(
                        value = brightness,
                        onValueChange = { brightness = it },
                        modifier = Modifier.padding(horizontal = LectorSpacing.sm),
                        valueRange = .05f..1f,
                        onValueChangeFinished = { model.update { it.copy(brightness = brightness) } }
                    )
                }
            }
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
private fun ReadAloudBar(
    state: ReadAloudState,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onCycleSpeed: () -> Unit,
    onStop: () -> Unit
) {
    val speedFormatted = when {
        state.rate == 1.0f -> "1"
        state.rate == 2.0f -> "2"
        state.rate == 1.5f -> "1.5"
        else -> "%.2f".format(Locale.US, state.rate)
    }
    val statusText = when {
        state.loading -> stringResource(R.string.tts_loading)
        state.playing -> stringResource(R.string.tts_reading_page, state.page + 1, state.totalPages.coerceAtLeast(1))
        else -> stringResource(R.string.tts_paused_page, state.page + 1, state.totalPages.coerceAtLeast(1))
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                if (state.loading) {
                    LectorLoadingIndicator(Modifier.size(20.dp))
                } else {
                    Icon(
                        imageVector = Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = statusText,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLargeEmphasized
                )
                TextButton(
                    onClick = onCycleSpeed,
                    contentPadding = PaddingValues(horizontal = LectorSpacing.sm, vertical = 0.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tts_speed_label, speedFormatted),
                        style = MaterialTheme.typography.labelMediumEmphasized
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, stringResource(R.string.tts_stop_cd))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrev, enabled = state.page > 0) {
                    Icon(Icons.Default.SkipPrevious, stringResource(R.string.tts_prev_page_cd))
                }
                FilledIconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(if (state.playing) R.string.tts_pause_cd else R.string.tts_play_cd)
                    )
                }
                IconButton(onClick = onNext, enabled = state.page + 1 < state.totalPages) {
                    Icon(Icons.Default.SkipNext, stringResource(R.string.tts_next_page_cd))
                }
            }
        }
    }
}


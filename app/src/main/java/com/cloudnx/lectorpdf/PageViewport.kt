package com.cloudnx.lectorpdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Reading.paperBackground() = when (this) {
    Reading.DAY -> Color(0xFF747474)
    Reading.SEPIA -> Color(0xFF6F6152)
    Reading.NIGHT -> Color(0xFF0C0D0F)
}

private fun Reading.filter(): ColorFilter? = when (this) {
    Reading.DAY -> null
    Reading.SEPIA -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        .79f, .17f, .04f, 0f, 14f,
        .13f, .76f, .06f, 0f, 12f,
        .10f, .17f, .64f, 0f, 6f,
        0f, 0f, 0f, 1f, 0f
    )))
    Reading.NIGHT -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        -.95f, 0f, 0f, 0f, 242.25f,
        0f, -.95f, 0f, 0f, 242.25f,
        0f, 0f, -.95f, 0f, 242.25f,
        0f, 0f, 0f, 1f, 0f
    )))
}

@Composable
internal fun PageViewport(
    model: LectorViewModel, session: ReaderSession, single: Boolean, columns: Int, restore: Progress,
    reading: Reading, zoom: Float, horizontal: Float,
    target: PageJump?, notes: Map<Int, List<Annotation>>, search: Map<Int, List<Selection>>,
    activeHit: Selection?, selection: Map<Int, Selection>, firstSelectedPage: Int?, lastSelectedPage: Int?,
    draft: TextDraft?, canSelect: Boolean, inkMode: InkMode?, inkColor: Int, inkWidth: Float,
    onStroke: (Int, InkMode, List<Offset>) -> Unit,
    onProgress: (Progress) -> Unit, onJumpConsumed: (Long) -> Unit, onTransform: (scale: Float, horizontalDelta: Float, focalX: Float) -> Unit, onDouble: (Offset) -> Unit,
    onSelect: (Selection?) -> Unit, onSelectionFinished: (Selection?) -> Unit, onAdjustSelection: (Selection) -> Unit,
    onSelectionBounds: (Rect?) -> Unit,
    onMoveText: (Offset) -> Unit, onAccessibleLink: (PdfTarget) -> Unit,
    onTap: (Int, Offset) -> Unit, onReveal: () -> Unit, onScrollDirection: (towardsStart: Boolean) -> Unit
) {
    val transform by rememberUpdatedState(onTransform)
    val report by rememberUpdatedState(onProgress)
    val jumpConsumed by rememberUpdatedState(onJumpConsumed)
    val currentZoom by rememberUpdatedState(zoom)
    val currentHorizontal by rememberUpdatedState(horizontal)
    val reveal by rememberUpdatedState(onReveal)
    val scrollDirection by rememberUpdatedState(onScrollDirection)
    val density = LocalDensity.current
    var verticalScroll by remember { mutableStateOf<ScrollableState?>(null) }
    var viewportRootOffset by remember { mutableStateOf(Offset.Zero) }
    fun panVertically(delta: Float) {
        if (delta != 0f && delta.isFinite()) verticalScroll?.dispatchRawDelta(-delta)
    }
    val hideThreshold = with(density) { 8.dp.toPx() }
    val scrollEvents = remember(single, hideThreshold) {
        object : NestedScrollConnection {
            private var forwardDistance = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val delta = if (single && abs(consumed.x) > abs(consumed.y)) consumed.x else consumed.y
                if (delta > 0f || (delta == 0f && available.y > 0f)) {
                    forwardDistance = 0f
                    scrollDirection(true)
                } else if (delta < 0f) {
                    forwardDistance -= delta
                    if (forwardDistance >= hideThreshold) {
                        scrollDirection(false)
                        forwardDistance = 0f
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                forwardDistance = 0f
                return Velocity.Zero
            }
        }
    }
    val sizes = session.info.sizes
    val document = session.document

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { viewportRootOffset = it.positionInRoot() }
            .background(reading.paperBackground()).clipToBounds().nestedScroll(scrollEvents)
            .pointerInput(session.document.uri) { detectTapGestures(onTap = { reveal() }) }
            .pointerInput(session.document.uri, draft != null) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var multiple = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2 && draft == null) {
                            multiple = true
                            val scale = event.calculateZoom()
                            val drag = event.calculatePan()
                            val focalX = event.calculateCentroid(useCurrent = false).x
                            val viewWidth = size.width.coerceAtLeast(1)
                            if (scale.isFinite() && focalX.isFinite()) {
                                transform(scale, -drag.x / viewWidth, (focalX / viewWidth).coerceIn(0f, 1f))
                            }
                            panVertically(drag.y)
                            event.changes.forEach { it.consume() }
                        } else if (multiple && pressed > 0) {
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val viewportWidth = maxWidth
        val viewportHeight = maxHeight
        val gutter = if (columns > 1) 8.dp else 0.dp
        val pageWidth = ((viewportWidth - gutter) / columns).coerceAtLeast(1.dp)
        val groups = (sizes.size + columns - 1) / columns
        fun pagesOf(group: Int) = (group * columns) until minOf((group + 1) * columns, sizes.size)
        fun pageHeight(index: Int) = pageWidth / sizes[index].ratio * zoom
        fun groupHeight(group: Int) = pagesOf(group).maxOf(::pageHeight)

        @Composable
        fun PageGroup(group: Int) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                for (index in pagesOf(group)) key(index) {
                    PageSurface(model, session, index, Modifier.width(pageWidth).height(pageHeight(index)),
                        drawnWidth = with(density) { (pageWidth * zoom).toPx() },
                        viewportRootOffset = viewportRootOffset,
                        reading = reading, horizontal = horizontal, zoom = zoom,
                        notes = notes[index].orEmpty(), matches = search[index].orEmpty(),
                        active = activeHit?.takeIf { it.page == index }, selection = selection[index],
                        startHandle = index == firstSelectedPage, endHandle = index == lastSelectedPage,
                        draft = draft?.takeIf { it.page == index }, canSelect = canSelect && inkMode == null,
                        inkMode = inkMode, inkColor = inkColor, inkWidth = inkWidth,
                        onStroke = { mode, points -> onStroke(index, mode, points) }, onTap = { onTap(index, it) },
                        onDouble = onDouble, onAccessibleLink = onAccessibleLink, onReveal = onReveal, onSelect = onSelect, onSelectionFinished = onSelectionFinished,
                        onAdjustSelection = onAdjustSelection, onSelectionBounds = onSelectionBounds, onMoveText = onMoveText,
                        onPan = { dx, dy -> transform(1f, dx, .5f); panVertically(dy) })
                }
            }
        }

        key(columns, single) {
            val initialGroup = remember { (restore.page / columns).coerceIn(0, groups - 1) }
            val initialScroll = remember { restore.scroll }
            if (!single) {
                val initialOffset = with(density) { (groupHeight(initialGroup).toPx() * initialScroll).roundToInt() }.coerceAtLeast(0)
                val list = rememberLazyListState(initialGroup, initialOffset)
                SideEffect { verticalScroll = list }
                LaunchedEffect(target) {
                    val jump = target ?: return@LaunchedEffect
                    val offset = with(density) { (pageHeight(jump.page).toPx() * jump.anchor).roundToInt() }
                    list.scrollToItem(jump.page / columns, offset)
                    jumpConsumed(jump.token)
                }
                LaunchedEffect(list, viewportWidth, zoom, horizontal) {
                    snapshotFlow {
                        val group = list.firstVisibleItemIndex.coerceIn(0, groups - 1)
                        val height = with(density) { groupHeight(group).toPx() }.coerceAtLeast(1f)
                        Progress(document.uri, group * columns, (list.firstVisibleItemScrollOffset / height).coerceIn(0f, .999f), zoom, horizontal)
                    }.collect { report(it) }
                }
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(groups, key = { it }) { group ->
                        PageGroup(group)
                        Spacer(Modifier.height(12.dp))
                    }
                    val tail = (viewportHeight - groupHeight(groups - 1) - 24.dp).coerceAtLeast(0.dp)
                    if (tail > 0.dp) item(key = "margen") { Spacer(Modifier.height(tail)) }
                }
            } else {
                val pager = rememberPagerState(initialPage = initialGroup, pageCount = { groups })
                var scrollTarget by remember { mutableStateOf<PageJump?>(null) }
                LaunchedEffect(target) {
                    val jump = target ?: return@LaunchedEffect
                    pager.scrollToPage(jump.page / columns)
                    scrollTarget = jump
                    jumpConsumed(jump.token)
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = zoom <= 1.001f && draft == null) { group ->
                    val height = groupHeight(group)
                    val startOffset = if (group == initialGroup) with(density) { (height.toPx() * initialScroll).roundToInt() } else 0
                    val scroll = rememberScrollState(initial = startOffset.coerceAtLeast(0))
                    if (pager.currentPage == group) SideEffect { verticalScroll = scroll }
                    LaunchedEffect(scrollTarget, group) {
                        val jump = scrollTarget ?: return@LaunchedEffect
                        if (jump.page / columns == group) scroll.scrollTo(with(density) { (pageHeight(jump.page).toPx() * jump.anchor).roundToInt() })
                    }
                    LaunchedEffect(scroll, group, height, viewportWidth) {
                        snapshotFlow {
                            if (pager.currentPage == group) with(density) {
                                val fraction = scroll.value / height.toPx().coerceAtLeast(1f)
                                Progress(document.uri, group * columns, fraction, currentZoom, currentHorizontal)
                            } else null
                        }.collect { if (it != null) report(it) }
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.Center) {
                        PageGroup(group)
                    }
                }
            }
        }
    }
}

private data class RenderedPage(val image: ImageBitmap? = null, val failure: String? = null)
private data class DetailRegion(val fullWidth: Int, val offset: Int, val width: Int)
private data class RenderedDetail(val region: DetailRegion, val image: ImageBitmap)
private val detailRenderer = Dispatchers.IO.limitedParallelism(1)

@Composable
private fun PageSurface(
    model: LectorViewModel, session: ReaderSession, index: Int, modifier: Modifier, drawnWidth: Float,
    viewportRootOffset: Offset,
    reading: Reading, horizontal: Float, zoom: Float, notes: List<Annotation>, matches: List<Selection>, active: Selection?,
    selection: Selection?, startHandle: Boolean, endHandle: Boolean, draft: TextDraft?,
    canSelect: Boolean, inkMode: InkMode?, inkColor: Int, inkWidth: Float,
    onStroke: (InkMode, List<Offset>) -> Unit,
    onTap: (Offset) -> Unit, onDouble: (Offset) -> Unit, onAccessibleLink: (PdfTarget) -> Unit, onReveal: () -> Unit,
    onSelect: (Selection?) -> Unit, onSelectionFinished: (Selection?) -> Unit, onAdjustSelection: (Selection) -> Unit,
    onSelectionBounds: (Rect?) -> Unit,
    onMoveText: (Offset) -> Unit, onPan: (Float, Float) -> Unit
) {
    val targetWidth = ((drawnWidth / 220f).roundToInt() * 220).coerceIn(660, 2400)
    val dimensions = session.info.sizes[index]
    val render by produceState(RenderedPage(), session.source.file, index, targetWidth) {
        try {
            val image = withContext(Dispatchers.IO) { PdfEngine.render(session.source.file, index, targetWidth).asImageBitmap() }
            value = RenderedPage(image)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { value = RenderedPage(failure = pdfError(failure)) }
    }
    val region = if (drawnWidth > 2400f && zoom > 1.12f) {
        val full = ((drawnWidth / 96f).roundToInt() * 96).coerceAtLeast(1)
        val visible = (full / zoom).roundToInt().coerceAtLeast(1)
        val step = (visible / 4).coerceAtLeast(1)
        val offset = (((full - visible) * horizontal).toInt() / step * step - step).coerceAtLeast(0)
        DetailRegion(full, offset, minOf(visible + 3 * step, full - offset))
    } else null
    val detail by produceState<RenderedDetail?>(null, session.source.file, index, region) {
        if (region == null) {
            value = null
        } else {
            try {
                delay(85)
                val image = withContext(detailRenderer) {
                    PdfEngine.renderDetail(session.source.file, index, region.fullWidth, region.offset, region.width).asImageBitmap()
                }
                value = RenderedDetail(region, image)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
            catch (_: OutOfMemoryError) { value = null }
        }
    }
    val width by rememberUpdatedState(drawnWidth)
    val horizontalState by rememberUpdatedState(horizontal)
    val tap by rememberUpdatedState(onTap)
    val doubleTap by rememberUpdatedState(onDouble)
    val select by rememberUpdatedState(onSelect)
    val finishSelection by rememberUpdatedState(onSelectionFinished)
    val activeSelection by rememberUpdatedState(selection)
    val hasStartHandle by rememberUpdatedState(startHandle)
    val hasEndHandle by rememberUpdatedState(endHandle)
    val adjustSelection by rememberUpdatedState(onAdjustSelection)
    val reportSelectionBounds by rememberUpdatedState(onSelectionBounds)
    val pan by rememberUpdatedState(onPan)
    val moveText by rememberUpdatedState(onMoveText)
    val textDraft by rememberUpdatedState(draft)
    val finishStroke by rememberUpdatedState(onStroke)
    val stroke = remember(index, inkMode) { mutableStateListOf<Offset>() }
    var pageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val resources = androidx.compose.ui.platform.LocalResources.current
    val pageDescription = androidx.compose.ui.res.stringResource(R.string.reader_page_cd, index + 1)
    val showControlsLabel = androidx.compose.ui.res.stringResource(R.string.reader_show_controls_action)
    val noSelectableTextMessage = androidx.compose.ui.res.stringResource(R.string.notice_no_selectable_text_page)

    fun origin(container: Float, page: Float, position: Float): Float =
        if (container >= page) (container - page) / 2f else (container - page) * position

    fun publishSelectionBounds(coords: LayoutCoordinates?) {
        val current = selection ?: return
        if (!startHandle || coords == null || !coords.isAttached) return
        val pagePos = coords.positionInRoot() - viewportRootOffset
        val containerW = coords.size.width.toFloat()
        val pageH = coords.size.height.toFloat().coerceAtLeast(1f)
        val leftOffset = origin(containerW, drawnWidth, horizontal)
        val bounds = current.bounds
        reportSelectionBounds(
            Rect(
                left = pagePos.x + leftOffset + bounds.left * drawnWidth,
                top = pagePos.y + bounds.top * pageH,
                right = pagePos.x + leftOffset + bounds.right * drawnWidth,
                bottom = pagePos.y + bounds.bottom * pageH
            )
        )
    }

    LaunchedEffect(selection, startHandle, drawnWidth, horizontal, viewportRootOffset, pageCoords) {
        if (selection != null && startHandle) publishSelectionBounds(pageCoords)
    }

    Box(modifier
        .onGloballyPositioned { coords ->
            pageCoords = coords
            if (selection != null && startHandle) publishSelectionBounds(coords)
        }
        .semantics {
            contentDescription = pageDescription
            onClick(label = showControlsLabel) { onReveal(); true }
            customActions = session.info.links[index].orEmpty().map { link ->
                val label = when (val target = link.target) {
                    is PdfTarget.Internal -> resources.getString(R.string.reader_go_to_page_action, target.location.page + 1)
                    is PdfTarget.Web -> resources.getString(R.string.reader_open_link_action, target.url.toUri().host.orEmpty())
                }
                CustomAccessibilityAction(label) { onAccessibleLink(link.target); true }
            }
        }.clipToBounds()
        .pointerInput(index) {
            fun point(at: Offset): Offset {
                val left = origin(size.width.toFloat(), width, horizontalState)
                return Offset((at.x - left) / width.coerceAtLeast(1f), at.y / size.height.toFloat().coerceAtLeast(1f))
            }
            detectTapGestures(onTap = { at ->
                val relative = point(at)
                if (relative.x in 0f..1f && relative.y in 0f..1f) tap(relative)
            }, onDoubleTap = { doubleTap(point(it)) })
        }
        .pointerInput(session.source.file, index, canSelect) {
            if (!canSelect) return@pointerInput
            var anchor = Offset.Zero
            var position = Offset.Zero
            var text: PageText? = null
            var released = false
            var loading: Job? = null
            fun point(at: Offset): Offset {
                val left = origin(size.width.toFloat(), width, horizontalState)
                return Offset((at.x - left) / width.coerceAtLeast(1f), at.y / size.height.toFloat().coerceAtLeast(1f))
            }
            fun publishSelection() {
                val pageText = text ?: return
                val first = pageText.nearest(anchor.x, anchor.y)
                val selected = when {
                    first == null || first.box.distance(anchor.x, anchor.y) > .055f -> null
                    (position - anchor).getDistance() < .007f -> pageText.word(index, first)
                    else -> {
                        val last = pageText.nearest(position.x, position.y) ?: first
                        pageText.select(index, minOf(first.start, last.start), maxOf(first.end, last.end), first.box.union(last.box))
                    }
                }
                if (released) finishSelection(selected) else select(selected)
            }
            coroutineScope {
                detectDragGesturesAfterLongPress(onDragStart = { at ->
                    loading?.cancel()
                    anchor = point(at)
                    position = anchor
                    text = null
                    released = false
                    select(null)
                    loading = launch {
                        try {
                            val loaded = model.text(session, index)
                            text = loaded
                            if (loaded.glyphs.isEmpty()) model.notice(noSelectableTextMessage)
                            else publishSelection()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { model.notice(pdfError(failure)) }
                    }
                }, onDragEnd = {
                    released = true
                    publishSelection()
                }, onDragCancel = {
                    loading?.cancel()
                    select(null)
                }) { change, _ ->
                    change.consume()
                    position = point(change.position)
                    publishSelection()
                }
            }
        }
        .pointerInput(index, zoom > 1.001f, draft != null) {
            if (zoom <= 1.001f && draft == null) return@pointerInput
            var movedText = Offset.Zero
            var textLimit = Offset.Zero
            detectDragGestures(orientationLock = if (draft != null) null else Orientation.Horizontal,
                onDragStart = { _, _, _ ->
                    textDraft?.bounds(dimensions)?.let { bounds ->
                        movedText = Offset(bounds.left, bounds.top)
                        textLimit = Offset(1f - bounds.width, 1f - bounds.height)
                    }
                }, onDragEnd = {}, onDragCancel = {},
                shouldAwaitTouchSlop = { true }, onDrag = { change, amount ->
                    change.consume()
                    if (draft != null) {
                        movedText = Offset((movedText.x + amount.x / width).coerceIn(0f, textLimit.x),
                            (movedText.y + amount.y / size.height).coerceIn(0f, textLimit.y))
                        moveText(movedText)
                    } else pan(-amount.x / size.width.coerceAtLeast(1), amount.y)
                })
        }
        .pointerInput(session.source.file, index, canSelect) {
            if (!canSelect) return@pointerInput
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val initial = activeSelection ?: return@awaitEachGesture
                    val left = origin(size.width.toFloat(), width, horizontalState)
                    val handleDrop = 8.dp.toPx()
                    val start = Offset(left + initial.firstBox.left * width, initial.firstBox.bottom * size.height + handleDrop)
                    val end = Offset(left + initial.lastBox.right * width, initial.lastBox.bottom * size.height + handleDrop)
                    val startDistance = if (hasStartHandle) (down.position - start).getDistance() else Float.POSITIVE_INFINITY
                    val endDistance = if (hasEndHandle) (down.position - end).getDistance() else Float.POSITIVE_INFINITY
                    if (minOf(startDistance, endDistance) > 24.dp.toPx()) return@awaitEachGesture
                    val movingStart = startDistance <= endDistance
                    down.consume()
                    val grabOffset = down.position - if (movingStart) start else end
                    var point = down.position - grabOffset
                    var moved = false
                    var pageText: PageText? = null
                    fun changeRange() {
                        if (!moved) return
                        val text = pageText ?: return
                        val glyph = text.nearest((point.x - left) / width, (point.y - handleDrop) / size.height) ?: return
                        val from = if (movingStart) glyph.start else initial.start
                        val to = if (movingStart) initial.end else glyph.end
                        if (from < to) text.select(index, from, to)?.let(adjustSelection)
                    }
                    val load = launch {
                        try {
                            pageText = model.text(session, index)
                            changeRange()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { model.notice(pdfError(failure)) }
                    }
                    drag(down.id) { change ->
                        change.consume()
                        moved = true
                        point = change.position - grabOffset
                        changeRange()
                    }
                    if (!moved) load.cancel()
                }
            }
        }
        .pointerInput(index, inkMode) {
            if (inkMode == null) return@pointerInput
            fun normalized(at: Offset): Offset {
                val left = origin(size.width.toFloat(), width, horizontalState)
                return Offset(((at.x - left) / width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
            }
            detectDragGestures(
                onDragStart = { pointer -> stroke.clear(); stroke.add(normalized(pointer)) },
                onDragEnd = { if (stroke.size > 1) finishStroke(inkMode, stroke.toList()); stroke.clear() },
                onDragCancel = { stroke.clear() }
            ) { change, _ ->
                change.consume()
                val point = normalized(change.position)
                if (stroke.lastOrNull()?.let { (it - point).getDistance() > .0004f } != false) stroke.add(point)
            }
        }) {
        val filtered = remember(reading) { reading.filter() }
        val focusColor = MaterialTheme.colorScheme.primary
        val image = render.image
        Canvas(Modifier.fillMaxSize()) {
            val left = origin(size.width, drawnWidth, horizontal)
            val height = size.height
            val pageWidth = drawnWidth.roundToInt().coerceAtLeast(1)
            if (image != null && height > 0) {
                drawImage(image, dstOffset = IntOffset(left.roundToInt(), 0), dstSize = IntSize(pageWidth, height.roundToInt().coerceAtLeast(1)),
                    colorFilter = filtered, filterQuality = FilterQuality.Medium)
            } else {
                drawRect(if (reading == Reading.NIGHT) Color(0xFF242424) else Color(0xFFFEFEFE), Offset(left, 0f), Size(drawnWidth, height))
            }
            if (region != null && height > 0) detail?.let { tile ->
                val scale = drawnWidth / tile.region.fullWidth
                drawImage(tile.image, dstOffset = IntOffset((left + tile.region.offset * scale).roundToInt(), 0),
                    dstSize = IntSize((tile.region.width * scale).roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
                    colorFilter = filtered, filterQuality = FilterQuality.Medium)
            }
            drawIntoCanvas { it.nativeCanvas.drawAnnotations(notes, dimensions, left, drawnWidth, height, night = reading == Reading.NIGHT) }
            for (match in matches) for (box in match.rectangles()) {
                paintBox(box, left, drawnWidth, height, if (match == active) Color(0xBEEF8E27) else Color(0x70FFCE39))
            }
            selection?.rectangles()?.forEach { paintBox(it, left, drawnWidth, height, Color(0x884779CE)) }
            selection?.let {
                fun handle(x: Float, bottom: Float) {
                    val tip = Offset(left + x * drawnWidth, bottom * height)
                    val center = tip + Offset(0f, 8.dp.toPx())
                    drawLine(focusColor, tip, center, 2.dp.toPx())
                    drawCircle(focusColor, 6.dp.toPx(), center)
                }
                if (startHandle) handle(it.firstBox.left, it.firstBox.bottom)
                if (endHandle) handle(it.lastBox.right, it.lastBox.bottom)
            }
            if (stroke.isNotEmpty()) {
                val tint = if (inkMode == InkMode.ERASE) focusColor.copy(alpha = .45f)
                    else Color(annotationColor(inkColor, reading == Reading.NIGHT))
                val lineWidth = if (inkMode == InkMode.ERASE) 12.dp.toPx() else inkWidth.dp.toPx()
                for (index in 1 until stroke.size) {
                    val from = stroke[index - 1]
                    val to = stroke[index]
                    drawLine(
                        color = tint,
                        start = Offset(left + from.x * drawnWidth, from.y * height),
                        end = Offset(left + to.x * drawnWidth, to.y * height),
                        strokeWidth = lineWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
            if (draft != null) {
                val box = draft.bounds(dimensions)
                drawIntoCanvas { it.nativeCanvas.drawFreeText(draft.text, draft.size, annotationColor(draft.color, reading == Reading.NIGHT), dimensions, box, left, drawnWidth, height) }
                drawRect(focusColor, Offset(left + box.left * drawnWidth, box.top * height),
                    Size(box.width * drawnWidth, box.height * height), style = Stroke(width = 2.dp.toPx()))
            }
        }
        if (image == null && render.failure == null) LectorLoadingIndicator(Modifier.align(Alignment.Center).size(32.dp))
        render.failure?.let { Text(it, Modifier.align(Alignment.Center).padding(16.dp), color = if (reading == Reading.NIGHT) Color.White else Color.Black) }
    }
}

private fun DrawScope.paintBox(box: Box, left: Float, width: Float, height: Float, color: Color) {
    drawRect(color, Offset(left + box.left * width, box.top * height), Size(box.width * width, box.height * height))
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

private enum class ReaderAction(val label: String, val icon: ImageVector, val markup: String? = null) {
    HIGHLIGHT("Resaltar", Icons.Default.BorderColor, "highlight"),
    UNDERLINE("Subrayar", Icons.Default.FormatUnderlined, "underline"),
    STRIKE("Tachar", Icons.Default.FormatStrikethrough, "strike"),
    NOTE("Nota", Icons.Default.AddComment),
    FREE_TEXT("Texto libre", Icons.Default.Title),
    NIGHT("Noche", Icons.Default.DarkMode),
    DRAW("Dibujo", Icons.Default.Draw),
    ERASE("Borrador", Icons.Default.AutoFixOff),
    SIGN("Firma", Icons.Default.Gesture);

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
    val haptics = LocalHapticFeedback.current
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
                    model.notice("No hay un navegador disponible para abrir el vínculo.")
                } catch (_: SecurityException) {
                    model.notice("No se pudo abrir el vínculo en el navegador.")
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
        if (!session.info.rights.annotate) { model.notice("El PDF restringe las anotaciones."); return }
        val kind = action.markup ?: return
        if (selection.isNotEmpty()) mark(kind, color)
        else {
            tool = action
            markupColor = color
            model.notice("Mantén pulsado el texto y arrastra para seleccionarlo.")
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
            model.notice("Texto copiado.")
        } catch (_: RuntimeException) {
            model.notice("No se pudo copiar tanto texto de una vez. Selecciona un fragmento más corto.")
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
            context.startActivity(Intent.createChooser(intent, "Compartir texto"))
        } catch (_: ActivityNotFoundException) {
            model.notice("No hay una aplicación disponible para compartir.")
        } catch (_: RuntimeException) {
            model.notice("Selecciona un fragmento más corto para compartirlo.")
        }
    }
    fun placeNoteOrText(action: ReaderAction) {
        if (!session.info.rights.annotate) { model.notice("El PDF restringe las anotaciones."); return }
        val selected = selection.firstOrNull { it.page == page } ?: selection.firstOrNull()
        if (action == ReaderAction.NOTE && selected != null) {
            entry = Entry(selected.page, Offset(selected.bounds.left, selected.bounds.top))
            clearSelection()
        } else {
            val active = tool == action
            clearSelection()
            if (!active) {
                tool = action
                model.notice(if (action == ReaderAction.NOTE) "Toca la página para añadir la nota." else "Toca la página donde quieras escribir.")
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
                        else Unit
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
                FilledTonalIconButton(onClick = ::returnFromLink, modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 96.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver al punto anterior del PDF")
                }
            }
            if (prefs.indicator && !showBars) Surface(
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp), shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .93f)
            ) {
                Text("${page + 1} / $total", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }


        if (showBars) {
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f), RoundedCornerShape(28.dp)).padding(horizontal = 7.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver a la biblioteca") }
                Column(Modifier.weight(1f).padding(end = 4.dp)) {
                    Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (prefs.indicator) Text(if (columns == 2 && page + 1 < total) "Páginas ${page + 1}–${page + 2} de $total" else "Página ${page + 1} de $total",
                        modifier = Modifier.clickable { panel = "jump" }.padding(vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { panel = "share" }) { Icon(Icons.Default.Share, "Compartir página o PDF") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Más opciones de lectura") }
            }
            if (menu) ReaderList("Opciones de lectura", { menu = false }) {
                item { SectionLabel("Leer", Modifier.padding(start = 22.dp, top = 6.dp, bottom = 4.dp)) }
                item { ActionRow(Icons.Default.Search, "Buscar", "Encuentra texto en este PDF") { menu = false; if (!searching) toggleSearch() } }
                item { ActionRow(Icons.Default.Bookmarks, "Marcadores", "Páginas que guardaste") { menu = false; panel = "bookmarks" } }
                item { ActionRow(Icons.Default.List, "Índice y miniaturas", "Explora la estructura del documento") { menu = false; panel = "outline" } }
                item { ActionRow(Icons.Default.Numbers, "Ir a una página", "Página ${page + 1} de $total") { menu = false; panel = "jump" } }
                item { SectionLabel("Anotar", Modifier.padding(start = 22.dp, top = 14.dp, bottom = 4.dp)) }
                item { ActionRow(Icons.Default.StickyNote2, "Anotaciones", "Revisa tus notas y marcas") { menu = false; panel = "notes" } }
                if (history.canUndo) item { ActionRow(Icons.Default.Undo, "Deshacer anotación") { menu = false; model.undoAnnotation() } }
                if (history.canRedo) item { ActionRow(Icons.Default.Redo, "Rehacer anotación") { menu = false; model.redoAnnotation() } }
                if (session.info.rights.fill && session.info.fields.isNotEmpty()) item {
                    ActionRow(Icons.Default.EditNote, "Modo formulario", "Rellena los campos del PDF") { menu = false; panel = "form" }
                }
                item { SectionLabel("Documento", Modifier.padding(start = 22.dp, top = 14.dp, bottom = 4.dp)) }
                item { ActionRow(Icons.Default.SaveAlt, "Exportar copia con anotaciones", "Crea un PDF nuevo con tus marcas") { menu = false; panel = "annotatedExport" } }
                if (session.info.rights.print) item { ActionRow(Icons.Default.Print, "Imprimir") { menu = false; model.printReader { printPdf(context, model, it) } } }
                item { ActionRow(Icons.Default.OpenInNew, "Abrir con…", "Elige otra aplicación") { menu = false; model.sharePdf(document) { openPdfWith(context, model, it) } } }
                item { ActionRow(Icons.Default.Tune, "Controles de lectura", "Zoom, rotación y pantalla") { menu = false; panel = "controls" } }
            }
            if (searching) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f), RoundedCornerShape(24.dp)).padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(search.query, model::search, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("Buscar en este PDF") }, shape = MaterialTheme.shapes.medium)
                    if (search.running) {
                        CircularProgressIndicator(Modifier.padding(start = 8.dp, end = 4.dp).size(18.dp), strokeWidth = 2.dp)
                    }
                    if (search.results.isNotEmpty() || !search.running) {
                        val safeHit = if (search.results.isEmpty()) 0 else hit.coerceIn(0, search.results.lastIndex)
                        Text(
                            if (search.results.isEmpty()) "0" else "${safeHit + 1} de ${search.results.size}",
                            Modifier.padding(start = 6.dp).semantics {
                                liveRegion = LiveRegionMode.Polite
                                stateDescription = if (search.results.isEmpty()) "Sin coincidencias"
                                else "Coincidencia ${safeHit + 1} de ${search.results.size}"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (search.running) {
                        IconButton(onClick = model::cancelSearch) {
                            Icon(Icons.Default.StopCircle, "Cancelar búsqueda")
                        }
                    }
                    IconButton(onClick = { stepHit(-1) }, enabled = search.results.isNotEmpty()) { Icon(Icons.Default.KeyboardArrowUp, "Coincidencia anterior") }
                    IconButton(onClick = { stepHit(1) }, enabled = search.results.isNotEmpty()) { Icon(Icons.Default.KeyboardArrowDown, "Coincidencia siguiente") }
                    IconButton(onClick = ::toggleSearch) { Icon(Icons.Default.Close, "Cerrar búsqueda") }
                }
            }
            if (session.info.rights.fill && session.info.fields.isNotEmpty() && !searching) {
                Surface(Modifier.padding(top = 8.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .94f)) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.EditNote, null, Modifier.size(20.dp))
                        Text("Este PDF tiene campos para rellenar", Modifier.weight(1f).padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { panel = "form" }) { Text("Rellenar") }
                    }
                }
            }
            }
        }

        val editing = draft
        val palette = colorPicker
        val animate = ValueAnimator.areAnimatorsEnabled()
        AnimatedVisibility(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            visible = toolbarVisible || palette != null || editing != null,
            enter = if (animate) fadeIn(tween(100)) + slideInVertically(spring(stiffness = 750f)) { it / 4 } else EnterTransition.None,
            exit = if (animate) fadeOut(tween(100)) + slideOutVertically(spring(stiffness = 750f)) { it / 4 } else ExitTransition.None
        ) {
            ReaderBar {
                if (selection.isNotEmpty() && palette == null && editing == null) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        SelectionAction(Icons.Default.ContentCopy, "Copiar") { copySelection() }
                        SelectionAction(Icons.Default.Highlight, "Resaltar") { mark("highlight", prefs.highlight.argb) }
                        SelectionAction(Icons.Default.FormatUnderlined, "Subrayar") { mark("underline", prefs.underline.argb) }
                        SelectionAction(Icons.Default.StrikethroughS, "Tachar") { mark("strike", prefs.underline.argb) }
                        SelectionAction(Icons.Default.Comment, "Nota") { placeNoteOrText(ReaderAction.NOTE) }
                        SelectionAction(Icons.Default.SelectAll, "Todo") { selectDocument() }
                        SelectionAction(Icons.Default.Search, "Buscar") { findSelection() }
                        SelectionAction(Icons.Default.Share, "Compartir") { shareSelection() }
                    }
                }
                if (selection.isEmpty() && palette == null && editing == null && total > 1) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${page + 1}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(value = page.toFloat(), onValueChange = { go(it.roundToInt()) },
                            valueRange = 0f..(total - 1).toFloat(), modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary, inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant))
                        Text("$total", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                when {
                    editing != null -> Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { draft = null }) { Icon(Icons.Default.Close, "Cancelar texto libre") }
                        Text("Arrastra el texto para colocarlo.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = {
                            model.annotate(editing.page, "text", listOf(editing.bounds(session.info.sizes[editing.page])),
                                editing.color, editing.text, editing.size)
                            draft = null
                            toolbarVisible = true
                        }) { Icon(Icons.Default.Check, "Colocar texto libre") }
                    }
                    palette != null -> ReaderColors(
                        palette, if (palette == ReaderAction.UNDERLINE) prefs.underline else prefs.highlight,
                        close = { colorPicker = null; toolbarVisible = true }
                    ) { color ->
                        colorPicker = null
                        toolbarVisible = true
                        markOrArm(palette, color.argb)
                    }
                    selection.isNotEmpty() -> Spacer(Modifier.height(2.dp))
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
                                else if (!session.info.rights.annotate) model.notice("El PDF restringe las anotaciones.")
                            }
                            ReaderAction.DRAW, ReaderAction.ERASE -> {
                                if (session.info.rights.annotate) {
                                    val next = action.takeUnless { tool == it }
                                    clearSelection()
                                    tool = next
                                } else model.notice("El PDF restringe las anotaciones.")
                            }
                        }
                    }
                }
            }
        }
    }

    val close = { panel = null }
    when (panel) {
        "jump" -> InputDialog("Ir a una página", "Página de 1 a $total", (page + 1).toString(), close,
            { value -> go(value.toInt() - 1) }, KeyboardType.Number, { (it.toIntOrNull() ?: 0) in 1..total },
            error = "La página debe estar entre 1 y $total.", action = "Ir")
        "share" -> ShareSheet(model, document, session, page, close, lastImagePages) { lastImagePages = it }
        "controls" -> ReaderControls(model, prefs, zoom, { zoom = it }, close)
        "signature" -> SignaturePad(close) {
            signature = it
            tool = ReaderAction.SIGN
            toolbarVisible = true
            close()
            model.notice("Toca la página donde quieres colocar la firma.")
        }
        "outline" -> ReaderIndex(model, session, page, close) { location -> follow(location); close() }
        "annotatedExport" -> ReaderList("Copia con anotaciones", close) {
            item {
                ActionRow(Icons.Default.SaveAlt, "Guardar copia", "Elige dónde guardar el nuevo PDF.") {
                    export(ExportRequest(false, false, baseName(document.originalName) + " - anotado.pdf"))
                }
                ActionRow(Icons.Default.Share, "Compartir copia", "Crea un PDF con las anotaciones y elige una aplicación.") {
                    close()
                    model.shareAnnotated { launchShare(context, model, it) }
                }
            }
        }
        "bookmarks" -> ReaderList("Marcadores", close) {
            item {
                ActionRow(if (page in data.bookmarks) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd,
                    if (page in data.bookmarks) "Quitar marcador de esta página" else "Marcar la página actual", "Página ${page + 1}") {
                    model.toggleBookmark(page)
                }
            }
            itemsIndexed(data.bookmarks.sorted(), key = { _, value -> value }) { _, bookmarked ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ActionRow(Icons.Default.Bookmark, "Página ${bookmarked + 1}") { go(bookmarked); close() }
                    }
                    IconButton(onClick = { model.toggleBookmark(bookmarked) }) { Icon(Icons.Default.DeleteOutline, "Quitar marcador") }
                }
            }
        }
        "notes" -> ReaderList("Anotaciones", close) {
            if (data.annotations.isEmpty()) item { Text("Todavía no hay anotaciones.", Modifier.padding(15.dp)) }
            itemsIndexed(data.annotations.sortedBy(Annotation::page), key = { _, value -> value.id }) { _, note ->
                val label = when (note.kind) {
                    "note" -> "Nota"
                    "text" -> "Texto"
                    "ink" -> "Dibujo"
                    "signature" -> "Firma manuscrita"
                    "underline" -> "Subrayado"
                    "strike" -> "Tachado"
                    else -> "Resaltado"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ActionRow(if (note.kind == "text") Icons.Default.Title else Icons.Default.EditNote,
                            note.text.ifBlank { label }.take(120), "Página ${note.page + 1} · $label") {
                            go(note.page, note.boxes().firstOrNull()?.top ?: 0f)
                            close()
                        }
                    }
                    if (note.kind == "note" || note.kind == "text") IconButton(onClick = {
                        val box = note.boxes().firstOrNull() ?: return@IconButton
                        entry = Entry(note.page, Offset(box.left, box.top), note, note.kind == "text")
                        close()
                    }) { Icon(Icons.Default.Edit, "Editar anotación") }
                    IconButton(onClick = { model.removeAnnotation(note) }) { Icon(Icons.Default.DeleteOutline, "Borrar anotación") }
                }
            }
        }
        "form" -> FormSheet(session.info.fields, data.form, model::changeField, close) { panel = "saveForm" }
        "saveForm" -> ReaderList("Guardar formulario", close) {
            item {
                ActionRow(Icons.Default.EditNote, "Copia editable", "Conserva los campos rellenables.") {
                    export(ExportRequest(true, false, baseName(document.originalName) + " - formulario.pdf"))
                }
                ActionRow(Icons.Default.Lock, "Copia aplanada", "Los valores quedan fijos en las páginas.") {
                    export(ExportRequest(true, true, baseName(document.originalName) + " - aplanado.pdf"))
                }
            }
        }

    }

    entry?.let { current ->
        NoteDialog(current, prefs, { entry = null }, { text, color, size ->
            val previous = current.existing
            if (previous != null) model.changeAnnotation(previous.copy(text = text, color = color, size = size))
            else if (current.textMode) draft = TextDraft(current.page, current.position, text, color, size)
            else {
                val left = current.position.x.coerceIn(0f, .956f)
                val top = current.position.y.coerceIn(0f, .956f)
                model.annotate(current.page, "note", listOf(Box(left, top, left + .044f, top + .044f)), color, text)
            }
            entry = null
        }, {
            current.existing?.let(model::removeAnnotation)
            entry = null
        })
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Anotaciones sin guardar") },
            text = { Text("Tienes cambios en las anotaciones sin guardar. ¿Qué deseas hacer antes de salir?") },
            confirmButton = {
                Button(onClick = {
                    confirmLeave = false
                    model.progress(latestProgress)
                    model.commitAnnotationDraftsAndBack()
                }) { Text("Guardar") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        confirmLeave = false
                        model.progress(latestProgress)
                        model.discardAnnotationDraftsAndBack()
                    }) { Text("Descartar") }
                    TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") }
                }
            }
        )
    }
}

private fun baseName(file: String) = if (file.endsWith(".pdf", true)) file.dropLast(4) else file

@Composable
private fun ReaderBar(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), shape = RoundedCornerShape(36.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .92f), shadowElevation = 10.dp) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun ReaderTools(tool: ReaderAction?, night: Boolean, choose: (ReaderAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (action in ReaderAction.entries) {
            val active = action == tool || action == ReaderAction.NIGHT && night
            Column(Modifier.width(64.dp).clickable { choose(action) }.padding(vertical = 4.dp)
                .semantics { selected = active }, horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(shape = RoundedCornerShape(18.dp),
                    color = if (active) colors.primaryContainer else Color.Transparent,
                    contentColor = if (active) colors.primary else colors.onSurfaceVariant) {
                    Icon(action.icon, action.label, Modifier.padding(horizontal = 13.dp, vertical = 6.dp).size(22.dp))
                }
                Text(action.label, color = if (active) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ReaderColors(action: ReaderAction, preferred: MarkColor, close: () -> Unit, pick: (MarkColor) -> Unit) {
    ReaderIconRow {
        for (color in MarkColor.entries) {
            IconButton(onClick = { pick(color) }, modifier = Modifier.size(48.dp).semantics {
                contentDescription = "${action.label} en ${color.label.lowercase()}"
                selected = color == preferred
            }) {
                Box(Modifier.size(25.dp).background(Color(color.argb), CircleShape), contentAlignment = Alignment.Center) {
                    if (color == preferred) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.Black)
                }
            }
        }
        IconButton(onClick = close, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Close, "Cerrar selector de colores")
        }
    }
}

@Composable
private fun ReaderIconRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun ReaderList(title: String, dismiss: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Text(title, Modifier.padding(start = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 22.dp), content = content)
    }
}

@Composable
private fun ReaderControls(model: LectorViewModel, prefs: Preferences, zoom: Float, changeZoom: (Float) -> Unit, dismiss: () -> Unit) {
    ReaderList("Controles de lectura", dismiss) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Zoom · ${(zoom * 100).roundToInt()} %", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { changeZoom((zoom / 1.35f).coerceAtLeast(1f)) }, enabled = zoom > 1f) {
                    Icon(Icons.Default.ZoomOut, "Alejar")
                }
                IconButton(onClick = { changeZoom((zoom * 1.35f).coerceAtMost(4f)) }, enabled = zoom < 4f) {
                    Icon(Icons.Default.ZoomIn, "Acercar")
                }
            }
            ActionRow(Icons.Default.Fullscreen, "Pantalla completa", if (prefs.fullscreen) "Activada" else "Desactivada") {
                model.update { it.copy(fullscreen = !it.fullscreen) }
            }
            ActionRow(Icons.Default.ScreenRotation, "Bloquear rotación", if (prefs.lockRotation) "Activado" else "Desactivado") {
                model.update { it.copy(lockRotation = !it.lockRotation) }
            }
            ActionRow(Icons.Default.BrightnessMedium, "Brillo propio", if (prefs.ownBrightness) "Activado" else "Desactivado") {
                model.update { it.copy(ownBrightness = !it.ownBrightness) }
            }
            if (prefs.ownBrightness) {
                var brightness by remember(prefs.brightness) { mutableFloatStateOf(prefs.brightness) }
                Slider(brightness, { brightness = it }, Modifier.padding(horizontal = 18.dp), valueRange = .05f..1f,
                    onValueChangeFinished = { model.update { it.copy(brightness = brightness) } })
            }
            ActionRow(Icons.Default.StayCurrentPortrait, "Mantener pantalla encendida", if (prefs.keepOn) "Activado" else "Desactivado") {
                model.update { it.copy(keepOn = !it.keepOn) }
            }
        }
    }
}

@Composable
private fun NoteDialog(entry: Entry, prefs: Preferences, dismiss: () -> Unit,
                       save: (String, Int, Float) -> Unit, delete: () -> Unit) {
    var value by rememberSaveable { mutableStateOf(entry.existing?.text.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(entry.existing?.color ?: if (entry.textMode) 0xFF193650.toInt() else prefs.highlight.argb) }
    var size by rememberSaveable { mutableFloatStateOf(entry.existing?.size ?: 14f) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (entry.textMode) "Texto libre" else "Nota") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, label = { Text("Contenido") })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    val colors = listOf("Tinta" to 0xFF193650.toInt()) + MarkColor.entries.map { it.label to it.argb }
                    for ((label, argb) in colors) {
                        FilledTonalIconButton(onClick = { color = argb }, modifier = Modifier.size(36.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color(argb), contentColor = Color.Black)) {
                            if (color == argb) Icon(Icons.Default.Check, label, Modifier.size(19.dp))
                            else Icon(Icons.Default.Circle, label, Modifier.size(1.dp), tint = Color.Transparent)
                        }
                    }
                }
                if (entry.textMode) {
                    Text("Tamaño · ${size.toInt()} pt", style = MaterialTheme.typography.labelMedium)
                    Slider(size, { size = it }, valueRange = 8f..40f)
                }
            }
        }, confirmButton = {
            Button(onClick = { save(value.trim(), color, size) }, enabled = value.isNotBlank()) {
                Text(if (entry.textMode && entry.existing == null) "Mover y colocar" else "Guardar")
            }
        }, dismissButton = {
            Row {
                if (entry.existing != null) TextButton(onClick = delete) { Text("Borrar") }
                TextButton(onClick = dismiss) { Text("Cancelar") }
            }
        })
}

@Composable
private fun SelectionAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, click: () -> Unit) {
    Column(Modifier.width(64.dp).clickable(onClick = click).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

package com.cloudnx.lectorpdf

import android.app.Application
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Screen { LIBRARY, READER, SETTINGS, TOOLS }
data class ReaderData(
    val session: ReaderSession,
    val annotations: List<Annotation> = emptyList(),
    val bookmarks: Set<Int> = emptySet(),
    val form: Map<String, List<String>> = emptyMap()
)
data class Progress(val uri: String, val page: Int, val scroll: Float, val zoom: Float, val horizontal: Float)
data class ToolState(
    val mode: ToolMode? = null,
    val files: List<ToolFile> = emptyList(),
    val selected: Set<Int> = emptySet(),
    val rotations: Map<Int, Int> = emptyMap(),
    val images: List<Source> = emptyList(),
    val order: List<Int> = emptyList()
)
data class Notice(val message: String, val image: Uri? = null)
data class AnnotationHistoryState(val canUndo: Boolean = false, val canRedo: Boolean = false)
private data class AnnotationEdit(val before: List<Annotation>, val after: List<Annotation>)
private class AnnotationHistory {
    val undo = ArrayDeque<AnnotationEdit>()
    val redo = ArrayDeque<AnnotationEdit>()
}
data class PdfPasswordRequest(val uri: Uri, val flags: Int, val rejected: Boolean)
data class SearchState(val query: String = "", val results: List<Selection> = emptyList(), val running: Boolean = false)

class LectorViewModel(app: Application) : AndroidViewModel(app) {
    val repository = PdfRepository(app)
    private val started = SharingStarted.WhileSubscribed(5000)
    val library = repository.dao.library().stateIn(viewModelScope, started, emptyList())
    val preferences = repository.settings.values.stateIn(viewModelScope, SharingStarted.Eagerly, Preferences())
    val screen = MutableStateFlow(Screen.LIBRARY)
    val busy = MutableStateFlow<String?>(null)
    val reader = MutableStateFlow<ReaderData?>(null)
    val tool = MutableStateFlow(ToolState())
    val search = MutableStateFlow(SearchState())
    val cache = MutableStateFlow(0L)
    val passwordRequest = MutableStateFlow<PdfPasswordRequest?>(null)
    val annotationHistory = MutableStateFlow(AnnotationHistoryState())
    private val histories = mutableMapOf<String, AnnotationHistory>()
    private val pendingNotes = mutableMapOf<String, MutableMap<String, Annotation?>>()
    private val noticeQueue = Channel<Notice>(Channel.UNLIMITED)
    val notices = noticeQueue.receiveAsFlow()
    private var readerObserver: Job? = null
    private var searchJob: Job? = null
    private val pageText = LruCache<Int, PageText>(12)
    private val progressQueue = Channel<Progress>(Channel.UNLIMITED)
    private val returnedTo = ArrayDeque<Screen>()
    private val drafts = mutableMapOf<String, LinkedHashMap<String, Annotation>>()
    private val lastPosition = mutableMapOf<String, Progress>()

    init {
        viewModelScope.launch {
            for (progress in progressQueue) {
                repository.dao.progress(progress.uri, progress.page, progress.scroll, progress.zoom, progress.horizontal)
            }
        }
    }

    fun notice(text: String, image: Uri? = null) { noticeQueue.trySend(Notice(text, image)) }

    private fun action(label: String, block: suspend () -> Unit) {
        if (busy.value != null) return
        busy.value = label
        viewModelScope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice(pdfError(error)) }
            finally { busy.value = null }
        }
    }

    fun navigate(destination: Screen) {
        if (screen.value != destination) returnedTo.addLast(screen.value)
        screen.value = destination
        if (destination == Screen.SETTINGS) refreshCache()
    }

    fun selectTab(destination: Screen) {
        if (busy.value != null || screen.value == Screen.READER || destination == Screen.READER) return
        returnedTo.clear()
        screen.value = destination
        if (destination == Screen.SETTINGS) refreshCache()
    }

    fun back() {
        if (busy.value != null) return
        if (screen.value == Screen.READER) {
            searchJob?.cancel()
            readerObserver?.cancel()
            pageText.evictAll()
            reader.value?.session?.source?.let(repository::release)
            reader.value = null
            annotationHistory.value = AnnotationHistoryState()
            search.value = SearchState()
        }
        if (screen.value == Screen.TOOLS) {
            if (tool.value.mode != null) {
                changeTool(null)
                return
            }
            changeTool(null)
        }
        screen.value = returnedTo.removeLastOrNull() ?: Screen.LIBRARY
    }

    fun open(uri: Uri, flags: Int = 0) = openDocument(uri, flags, "")
    fun dismissPassword() { passwordRequest.value = null }
    fun submitPassword(password: String) {
        val request = passwordRequest.value ?: return
        openDocument(request.uri, request.flags, password)
    }

    private fun openDocument(uri: Uri, flags: Int, password: String) = action("Abriendo PDF…") {
        passwordRequest.value = null
        val session = try { repository.open(uri, flags, password) }
        catch (_: InvalidPasswordException) {
            passwordRequest.value = PdfPasswordRequest(uri, flags, rejected = password.isNotEmpty())
            return@action
        }
        val previous = reader.value
        val progress = lastPosition[session.document.uri]
        val restored = if (progress == null) session else session.copy(document = session.document.copy(
            page = progress.page.coerceIn(session.info.sizes.indices), scroll = progress.scroll,
            zoom = progress.zoom, horizontal = progress.horizontal
        ))
        readerObserver?.cancel()
        searchJob?.cancel()
        pageText.evictAll()
        previous?.session?.source?.let(repository::release)
        val initial = ReaderData(restored, form = repository.readForm(restored.document),
            annotations = draftAnnotations(restored.document.uri))
        reader.value = initial
        reportHistory(restored.document.uri)
        search.value = SearchState()
        navigate(Screen.READER)
        readerObserver = viewModelScope.launch {
            val id = restored.document.uri
            combine(repository.dao.annotations(id), repository.dao.bookmarks(id)) { notes, marks -> notes to marks }
                .collect { (notes, bookmarks) ->
                    reader.update { current ->
                        if (current?.session?.document?.uri == id) {
                            current.copy(annotations = visibleAnnotations(id, notes),
                                bookmarks = bookmarks.map(Bookmark::page).toSet())
                        } else current
                    }
                }
        }
    }

    fun progress(value: Progress) {
        if (lastPosition[value.uri] == value) return
        lastPosition[value.uri] = value
        progressQueue.trySend(value)
    }
    fun rename(document: Document, name: String) = viewModelScope.launch {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) repository.dao.rename(document.uri, trimmed)
    }
    fun hide(document: Document) = viewModelScope.launch { repository.dao.hide(document.uri) }
    fun toggleFavorite(document: Document) = viewModelScope.launch { repository.dao.toggleFavorite(document.uri) }
    fun update(change: (Preferences) -> Preferences) = viewModelScope.launch { repository.settings.update(change) }
    fun reset() = viewModelScope.launch { repository.settings.reset() }
    fun refreshCache() = viewModelScope.launch { cache.value = repository.cacheSize() }
    fun clearCache() = action("Borrando miniaturas…") {
        repository.clearThumbnails()
        cache.value = repository.cacheSize()
        notice("Caché de miniaturas borrada.")
    }

    fun toggleBookmark(page: Int) {
        val current = reader.value ?: return
        viewModelScope.launch {
            val id = current.session.document.uri
            if (page in current.bookmarks) repository.dao.unbookmark(id, page)
            else repository.dao.bookmark(Bookmark(id, page))
        }
    }

    suspend fun text(session: ReaderSession, page: Int): PageText {
        pageText.get(page)?.let { return it }
        return withContext(Dispatchers.IO) { PdfEngine.text(session.source.file, page) }.also {
            if (reader.value?.session == session) pageText.put(page, it)
        }
    }

    fun selectAll(ready: (List<Selection>) -> Unit) = action("Seleccionando texto…") {
        val current = reader.value ?: return@action
        if (!current.session.info.rights.copy) { notice("El PDF restringe copiar texto."); return@action }
        val selection = withContext(Dispatchers.IO) { PdfEngine.selectAll(current.session.source.file) }
        if (selection.isEmpty()) notice("Este PDF no tiene texto seleccionable.")
        else ready(selection)
    }

    fun search(query: String) {
        val current = reader.value ?: return
        searchJob?.cancel()
        search.value = SearchState(query, running = query.isNotBlank())
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(250)
            try {
                val results = withContext(Dispatchers.IO) { PdfEngine.search(current.session.source.file, query) }
                search.value = SearchState(query, results)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                search.value = SearchState(query)
                notice(pdfError(error))
            }
        }
    }

    private fun draftAnnotations(id: String) = drafts[id]?.values?.toList().orEmpty()
    fun annotate(page: Int, kind: String, boxes: List<Box>, color: Int, note: String = "", size: Float = 14f) {
        val session = reader.value?.session ?: return
        if (!session.info.rights.annotate) { notice("El PDF restringe las anotaciones."); return }
        val id = session.document.uri
        val geometry = boxes.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }
        val annotation = Annotation(UUID.randomUUID().toString(), id, page, kind, color, geometry, note, size, preferences.value.autoSave)
        changeAnnotation(annotation)
    }

    fun addStroke(page: Int, kind: String, strokes: List<List<Offset>>) {
        val session = reader.value?.session ?: return
        if (!session.info.rights.annotate || strokes.none { it.size >= 2 }) return
        val color = if (kind == "signature") 0xff223c78.toInt() else preferences.value.underline.argb
        changeAnnotation(Annotation(UUID.randomUUID().toString(), session.document.uri, page, kind, color,
            encodeStrokes(strokes), size = if (kind == "signature") 2.4f else 2.0f, auto = preferences.value.autoSave))
    }
    fun eraseAt(page: Int, points: List<Offset>) {
        val current = reader.value ?: return
        if (!current.session.info.rights.annotate) return
        val erased = current.annotations.filter { it.page == page && points.any { point -> it.hitForErase(point, .014f) } }
        removeAnnotations(erased)
    }

    fun changeAnnotation(value: Annotation) {
        val current = reader.value ?: return
        if (current.session.document.uri != value.uri || !current.session.info.rights.annotate) return
        recordEdit(listOfNotNull(current.annotations.find { it.id == value.id }), listOf(value))
    }

    fun removeAnnotation(value: Annotation) = removeAnnotations(listOf(value))

    private fun removeAnnotations(values: List<Annotation>) {
        val current = reader.value ?: return
        if (!current.session.info.rights.annotate) return
        val ids = values.map(Annotation::id).toSet()
        recordEdit(current.annotations.filter { it.id in ids }, emptyList())
    }

    private fun recordEdit(before: List<Annotation>, after: List<Annotation>) {
        if (before == after) return
        val id = reader.value?.session?.document?.uri ?: return
        val history = histories.getOrPut(id, ::AnnotationHistory)
        history.undo.addLast(AnnotationEdit(before, after))
        if (history.undo.size > 80) history.undo.removeFirst()
        history.redo.clear()
        applyEdit(id, before, after)
        reportHistory(id)
    }

    fun undoAnnotation() {
        val id = reader.value?.session?.document?.uri ?: return
        val history = histories[id] ?: return
        val edit = history.undo.removeLastOrNull() ?: return
        history.redo.addLast(edit)
        applyEdit(id, edit.after, edit.before)
        reportHistory(id)
    }

    fun redoAnnotation() {
        val id = reader.value?.session?.document?.uri ?: return
        val history = histories[id] ?: return
        val edit = history.redo.removeLastOrNull() ?: return
        history.undo.addLast(edit)
        applyEdit(id, edit.before, edit.after)
        reportHistory(id)
    }

    private fun reportHistory(id: String) {
        val history = histories[id]
        annotationHistory.value = AnnotationHistoryState(
            history?.undo?.isNotEmpty() == true, history?.redo?.isNotEmpty() == true
        )
    }

    private fun visibleAnnotations(id: String, saved: List<Annotation>): List<Annotation> {
        val stored = saved.associateByTo(linkedMapOf(), Annotation::id)
        pendingNotes[id]?.let { pending ->
            pending.entries.removeAll { (key, value) -> stored[key] == value }
            for ((key, value) in pending) {
                if (value == null) stored.remove(key) else stored[key] = value
            }
            if (pending.isEmpty()) pendingNotes.remove(id)
        }
        for (draft in draftAnnotations(id)) stored[draft.id] = draft
        return stored.values.sortedBy(Annotation::page)
    }

    private fun applyEdit(id: String, before: List<Annotation>, after: List<Annotation>) {
        val keys = (before + after).map(Annotation::id).toSet()
        val current = reader.value ?: return
        val changed = after.filter(Annotation::auto)
        val changedIds = changed.map(Annotation::id).toSet()
        val removed = current.annotations.filter { it.auto && it.id in keys && it.id !in changedIds }.map(Annotation::id)
        val local = drafts.getOrPut(id, ::linkedMapOf)
        for (key in keys) local.remove(key)
        for (value in after.filterNot(Annotation::auto)) local[value.id] = value
        if (local.isEmpty()) drafts.remove(id)
        reader.update { value ->
            value?.copy(annotations = (value.annotations.filterNot { it.id in keys } + after).sortedBy(Annotation::page))
        }
        if (removed.isEmpty() && changed.isEmpty()) return
        val pending = pendingNotes.getOrPut(id, ::linkedMapOf)
        for (key in removed) pending[key] = null
        for (value in changed) pending[value.id] = value
        viewModelScope.launch {
            try { repository.dao.applyAnnotations(removed, changed) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                pendingNotes[id]?.keys?.removeAll(keys)
                val saved = repository.dao.annotations(id).first()
                reader.update { value ->
                    if (value?.session?.document?.uri == id) value.copy(annotations = visibleAnnotations(id, saved))
                    else value
                }
                notice(pdfError(failure))
            }
        }
    }

    fun changeField(name: String, values: List<String>) {
        reader.update { current ->
            if (current?.session?.info?.rights?.fill == true) current.copy(form = current.form + (name to values)) else current
        }
    }

    fun export(destination: Uri, name: String, flatten: Boolean, form: Boolean) {
        val current = reader.value ?: return
        action(if (form) "Guardando formulario…" else "Guardando anotaciones…") {
            repository.export(current.session, destination, name, current.annotations, current.form, flatten)
            val id = current.session.document.uri
            val unsaved = draftAnnotations(id)
            for (note in unsaved) repository.dao.annotate(note.copy(auto = true))
            drafts.remove(id)
            reader.update { value -> value?.copy(annotations = value.annotations.map { it.copy(auto = true) }) }
            notice(if (form) "Formulario guardado." else "Copia con anotaciones guardada.")
        }
    }

    fun shareAnnotated(ready: (PreparedShare) -> Unit) = action("Preparando copia con anotaciones…") {
        val current = reader.value ?: return@action
        ready(repository.shareAnnotated(current.session, current.annotations, current.form))
    }

    fun sharePdf(document: Document, ready: (PreparedShare) -> Unit) = action("Preparando archivo PDF…") {
        ready(repository.shareDocument(document))
    }
    fun shareImages(session: ReaderSession, pages: List<Int>, ready: (PreparedShare) -> Unit) =
        action(if (pages.size == 1) "Generando imagen…" else "Generando ${pages.size} imágenes…") {
            if (!session.info.rights.copy) { notice("El PDF restringe copiar páginas como imagen."); return@action }
            ready(repository.shareImages(session, pages, preferences.value.dpi, pageAnnotations(session)))
        }

    private fun pageAnnotations(session: ReaderSession) =
        reader.value?.takeIf { it.session == session }?.annotations.orEmpty().groupBy(Annotation::page)

    fun saveImages(session: ReaderSession, pages: List<Int>) =
        action(if (pages.size == 1) "Guardando imagen…" else "Guardando ${pages.size} imágenes…") {
            if (!session.info.rights.copy) { notice("El PDF restringe copiar páginas como imagen."); return@action }
            val notes = pageAnnotations(session)
            val dpi = preferences.value.dpi
            val saved = pages.distinct().sorted().map { page ->
                repository.saveImage(session, page, dpi, notes[page].orEmpty())
            }
            if (saved.isNotEmpty()) {
                val message = if (saved.size == 1) "Imagen guardada en Imágenes/Lector NX"
                    else "${saved.size} imágenes guardadas en Imágenes/Lector NX"
                notice(message, saved.first())
            }
        }

    fun changeTool(mode: ToolMode?) {
        tool.value.files.forEach { repository.release(it.source) }
        tool.value.images.forEach(repository::release)
        tool.value = ToolState(mode)
    }
    fun inputs(uris: List<Uri>, flags: Int) = action("Preparando vista previa…") {
        val current = tool.value
        val mode = current.mode ?: return@action
        val results = current.files.toMutableList()
        for (uri in uris.distinct()) {
            try {
                if (mode == ToolMode.MERGE && results.any { it.source.uri == uri }) continue
                val file = repository.toolInput(uri, flags)
                if (mode != ToolMode.MERGE) {
                    results.forEach { repository.release(it.source) }
                    results.clear()
                }
                results.add(file)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice(pdfError(error)) }
        }
        val initial = if (mode == ToolMode.PDF_TO_IMAGE || mode == ToolMode.OCR) results.firstOrNull()?.sizes?.indices?.toSet().orEmpty() else emptySet()
        val order = if (mode == ToolMode.REORDER) results.singleOrNull()?.sizes?.indices?.toList().orEmpty() else emptyList()
        tool.value = current.copy(files = results, selected = initial, rotations = emptyMap(), order = order)
    }
    fun imageInputs(uris: List<Uri>, flags: Int) = action("Abriendo imágenes…") {
        val current = tool.value
        if (current.mode != ToolMode.IMAGE_TO_PDF) return@action
        val images = current.images.toMutableList()
        for (uri in uris.distinct()) {
            if (images.any { it.uri == uri }) continue
            try { images.add(repository.imageInput(uri, flags)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice(pdfError(error)) }
        }
        tool.value = current.copy(images = images)
    }

    fun removeToolImage(index: Int) {
        val current = tool.value
        val image = current.images.getOrNull(index) ?: return
        repository.release(image)
        tool.value = current.copy(images = current.images.filterIndexed { i, _ -> i != index })
    }

    fun convertToImages(format: ImageFormat, send: ((PreparedShare) -> Unit)? = null) = action("Convirtiendo páginas…") {
        val current = tool.value
        val input = current.files.singleOrNull() ?: return@action
        val pages = current.selected.sorted()
        val dpi = preferences.value.dpi
        if (pages.isEmpty()) return@action
        if (send != null) send(repository.shareConvertedPages(input, pages, dpi, format))
        else {
            val saved = pages.map { repository.saveConvertedPage(input, it, dpi, format) }
            notice(if (saved.size == 1) "Imagen guardada en Imágenes/Lector NX" else "${saved.size} imágenes guardadas en Imágenes/Lector NX", saved.first())
        }
    }

    fun shareConvertedPdf(send: (PreparedShare) -> Unit) = action("Creando PDF…") {
        send(repository.shareImagesAsPdf(tool.value.images))
    }

    fun moveToolPage(from: Int, to: Int) {
        tool.update { state ->
            if (from !in state.order.indices || to !in state.order.indices || from == to) state
            else state.copy(order = state.order.toMutableList().apply { add(to, removeAt(from)) })
        }
    }

    fun moveToolFile(from: Int, to: Int) {
        tool.update { state ->
            if (from !in state.files.indices || to !in state.files.indices || from == to) state
            else state.copy(files = state.files.toMutableList().apply { add(to, removeAt(from)) })
        }
    }
    fun removeToolFile(index: Int) {
        tool.update { state ->
            val removed = state.files.getOrNull(index) ?: return@update state
            repository.release(removed.source)
            state.copy(files = state.files.filterIndexed { i, _ -> i != index })
        }
    }
    fun selectPages(pages: Set<Int>) { tool.update { it.copy(selected = pages) } }
    fun rotatePages(amount: Int) {
        tool.update { current ->
            val rotations = current.rotations.toMutableMap()
            for (page in current.selected) rotations[page] = Math.floorMod((rotations[page] ?: 0) + amount, 360)
            current.copy(rotations = rotations.filterValues { it != 0 })
        }
    }
    internal fun preparePrint(ready: (PrintablePdf) -> Unit) = action("Preparando impresión…") {
        val input = tool.value.files.singleOrNull() ?: return@action
        ready(repository.printable(input.source, input.sizes.size))
    }

    internal fun printReader(ready: (PrintablePdf) -> Unit) = action("Preparando impresión…") {
        val current = reader.value ?: return@action
        val session = current.session
        ready(repository.printable(session.source, session.info.sizes.size, session.info.rights,
            session.document.uri, current.annotations, current.form))
    }

    fun splitPdf(destination: Uri, pagesPerPart: Int) = action("Dividiendo el PDF…") {
        val input = tool.value.files.singleOrNull() ?: return@action
        val count = repository.splitPdf(input, destination, pagesPerPart)
        notice("ZIP guardado · $count archivos PDF")
    }

    fun runTool(destination: Uri) = action("Creando el PDF…") {
        val current = tool.value
        val mode = current.mode ?: return@action
        if (mode == ToolMode.IMAGE_TO_PDF) {
            repository.convertImagesToPdf(current.images, destination)
            notice("PDF guardado · ${current.images.size} páginas")
            return@action
        }
        if (mode == ToolMode.OCR) {
            val input = current.files.singleOrNull() ?: return@action
            val count = repository.recognizePdf(input, destination, current.selected) { page, total ->
                busy.value = "Reconociendo texto · $page de $total"
            }
            notice(when (count) {
                0 -> "Copia guardada · no se añadió texto"
                1 -> "Texto añadido a 1 página"
                else -> "Texto añadido a $count páginas"
            })
            return@action
        }
        if (mode == ToolMode.COMPRESS) {
            val input = current.files.singleOrNull() ?: return@action
            val saved = repository.compressPdf(input, destination)
            val formatted = android.text.format.Formatter.formatFileSize(getApplication(), saved)
            notice(if (saved > 0) "PDF guardado · reducción de $formatted" else "Copia guardada · el tamaño se mantuvo")
            return@action
        }
        val pages = repository.executeTool(current.files, destination, current.selected, current.rotations, current.order, mode)
        notice(if (pages == 1) "PDF guardado · 1 página" else "PDF guardado · $pages páginas")
    }

    override fun onCleared() {
        reader.value?.session?.source?.let(repository::release)
        tool.value.files.forEach { repository.release(it.source) }
        tool.value.images.forEach(repository::release)
        super.onCleared()
    }
}

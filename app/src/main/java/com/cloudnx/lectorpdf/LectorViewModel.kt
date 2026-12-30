package com.cloudnx.lectorpdf

import android.app.Application
import android.net.Uri
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
    val form: Map<String, List<String>> = emptyMap(),
    val hasUnsavedAnnotations: Boolean = false
)
data class Progress(val uri: String, val page: Int, val scroll: Float, val zoom: Float, val horizontal: Float)
data class ToolState(
    val mode: ToolMode? = null,
    val files: List<ToolFile> = emptyList(),
    val selected: Set<Int> = emptySet(),
    val rotations: Map<Int, Int> = emptyMap(),
    val images: List<Source> = emptyList(),
    val order: List<Int> = emptyList(),
    val scans: List<ScannedPage> = emptyList()
)
data class BusyState(
    val label: String,
    val progress: Float? = null,
    val cancellable: Boolean = false
)
data class Notice(
    val message: String,
    val image: Uri? = null,
    val retry: (() -> Unit)? = null
)
data class AnnotationHistoryState(val canUndo: Boolean = false, val canRedo: Boolean = false)
private data class AnnotationEdit(val before: List<Annotation>, val after: List<Annotation>)
private class AnnotationHistory {
    val undo = ArrayDeque<AnnotationEdit>()
    val redo = ArrayDeque<AnnotationEdit>()
}
data class PdfPasswordRequest(val uri: Uri, val flags: Int, val rejected: Boolean)
data class SearchState(
    val query: String = "",
    val results: List<Selection> = emptyList(),
    val running: Boolean = false,
    val token: Long = 0L,
    val cancelled: Boolean = false
)

private sealed interface DraftWriteOp {
    data class Save(val uri: String, val overlay: AnnotationDraftOverlay) : DraftWriteOp
    data class Clear(val uri: String, val ack: kotlinx.coroutines.CompletableDeferred<Unit>) : DraftWriteOp
    data class Flush(val ack: kotlinx.coroutines.CompletableDeferred<Unit>) : DraftWriteOp
}

class LectorViewModel(app: Application) : AndroidViewModel(app) {
    val repository = PdfRepository(app)
    private val started = SharingStarted.WhileSubscribed(5000)
    val library = repository.dao.library().stateIn(viewModelScope, started, emptyList())
    val preferences = repository.settings.values.stateIn(viewModelScope, SharingStarted.Eagerly, Preferences())
    val screen = MutableStateFlow(Screen.LIBRARY)
    val busy = MutableStateFlow<BusyState?>(null)
    val readerImmersive = MutableStateFlow(false)
    val inSettingsSubscreen = MutableStateFlow(false)
    val reader = MutableStateFlow<ReaderData?>(null)
    val tool = MutableStateFlow(ToolState())
    val search = MutableStateFlow(SearchState())
    val cache = MutableStateFlow(0L)
    val passwordRequest = MutableStateFlow<PdfPasswordRequest?>(null)
    val annotationHistory = MutableStateFlow(AnnotationHistoryState())
    val savedSignatures = MutableStateFlow<List<SavedSignature>>(emptyList())
    private val histories = mutableMapOf<String, AnnotationHistory>()
    private val pendingNotes = mutableMapOf<String, MutableMap<String, Annotation?>>()
    private val committedAnnotations = mutableMapOf<String, Map<String, Annotation>>()
    private val draftOverlays = mutableMapOf<String, AnnotationDraftOverlay>()
    private val draftSaveQueue = Channel<DraftWriteOp>(Channel.UNLIMITED)
    private val noticeQueue = Channel<Notice>(Channel.UNLIMITED)
    val notices = noticeQueue.receiveAsFlow()
    private var readerObserver: Job? = null
    private var searchJob: Job? = null
    private var activeActionJob: Job? = null
    private var searchToken = 0L
    private val pageText = LruCache<Int, PageText>(12)
    private val progressQueue = Channel<Progress>(Channel.UNLIMITED)
    private val returnedTo = ArrayDeque<Screen>()
    private val lastPosition = mutableMapOf<String, Progress>()
    private val formDraftSaver = FormDraftSaver(viewModelScope, debounceMs = 400L) { uri, formData ->
        repository.saveFormDraft(uri, formData)
    }

    init {
        viewModelScope.launch {
            for (progress in progressQueue) {
                repository.dao.progress(progress.uri, progress.page, progress.scroll, progress.zoom, progress.horizontal)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            savedSignatures.value = repository.signatures.loadAll()
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (op in draftSaveQueue) {
                when (op) {
                    is DraftWriteOp.Save -> repository.annotationDrafts.save(op.uri, op.overlay)
                    is DraftWriteOp.Clear -> {
                        repository.annotationDrafts.clear(op.uri)
                        op.ack.complete(Unit)
                    }
                    is DraftWriteOp.Flush -> op.ack.complete(Unit)
                }
            }
        }
    }

    private fun str(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) getApplication<Application>().getString(id)
        else getApplication<Application>().getString(id, *args)

    private suspend fun clearDraftStore(uri: String) {
        val ack = kotlinx.coroutines.CompletableDeferred<Unit>()
        draftSaveQueue.send(DraftWriteOp.Clear(uri, ack))
        ack.await()
    }

    private suspend fun flushDraftStore() {
        val ack = kotlinx.coroutines.CompletableDeferred<Unit>()
        draftSaveQueue.send(DraftWriteOp.Flush(ack))
        ack.await()
    }

    fun notice(text: String, image: Uri? = null, retry: (() -> Unit)? = null) {
        noticeQueue.trySend(Notice(text, image, retry))
    }

    fun setReaderImmersive(immersive: Boolean) {
        readerImmersive.value = immersive
    }

    fun setSettingsSubscreen(active: Boolean) {
        inSettingsSubscreen.value = active
    }

    fun cancelActiveTask() {
        if (busy.value?.cancellable != true) return
        activeActionJob?.cancel()
        activeActionJob = null
        busy.value = null
        notice(str(R.string.busy_task_cancelled))
    }

    private fun action(
        label: String,
        cancellable: Boolean = false,
        retry: (() -> Unit)? = null,
        block: suspend () -> Unit
    ) {
        if (busy.value != null) return
        busy.value = BusyState(label = label, progress = null, cancellable = cancellable)
        val job = viewModelScope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice(pdfError(error), retry = retry) }
            finally {
                busy.value = null
                activeActionJob = null
            }
        }
        activeActionJob = job
    }

    fun navigate(destination: Screen) {
        if (screen.value != destination) returnedTo.addLast(screen.value)
        if (destination != Screen.SETTINGS) inSettingsSubscreen.value = false
        if (destination != Screen.READER) readerImmersive.value = false
        screen.value = destination
        if (destination == Screen.SETTINGS) refreshCache()
    }

    fun selectTab(destination: Screen) {
        if (busy.value != null || screen.value == Screen.READER || destination == Screen.READER) return
        returnedTo.clear()
        inSettingsSubscreen.value = false
        readerImmersive.value = false
        screen.value = destination
        if (destination == Screen.SETTINGS) refreshCache()
    }

    private fun closeReaderState() {
        searchJob?.cancel()
        searchJob = null
        readerObserver?.cancel()
        readerObserver = null
        readerImmersive.value = false
        pageText.evictAll()
        reader.value?.session?.source?.let(repository::release)
        reader.value = null
        annotationHistory.value = AnnotationHistoryState()
        search.value = SearchState(token = ++searchToken)
        screen.value = returnedTo.removeLastOrNull() ?: Screen.LIBRARY
    }

    fun back() {
        if (busy.value != null) return
        if (screen.value == Screen.READER) {
            flushFormDraft()
            closeReaderState()
            return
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

    fun commitAnnotationDraftsAndBack() {
        val current = reader.value ?: return
        val id = current.session.document.uri
        val overlay = draftOverlays[id]
        if (overlay == null || overlay.isEmpty) {
            back()
            return
        }
        action(str(R.string.busy_saving_annotations)) {
            formDraftSaver.flush(id)
            val (removed, changed) = overlay.toCommitBatch()
            repository.dao.applyAnnotations(removed, changed)
            draftOverlays.remove(id)
            pendingNotes.remove(id)
            clearDraftStore(id)
            histories.remove(id)
            closeReaderState()
        }
    }

    fun discardAnnotationDraftsAndBack() {
        val current = reader.value ?: return
        val id = current.session.document.uri
        action(str(R.string.busy_discarding_draft)) {
            formDraftSaver.flush(id)
            draftOverlays.remove(id)
            pendingNotes.remove(id)
            clearDraftStore(id)
            histories.remove(id)
            closeReaderState()
        }
    }

    fun open(uri: Uri, flags: Int = 0) = openDocument(uri, flags, "")
    fun dismissPassword() { passwordRequest.value = null }
    fun submitPassword(password: String) {
        val request = passwordRequest.value ?: return
        openDocument(request.uri, request.flags, password)
    }

    private fun openDocument(uri: Uri, flags: Int, password: String): Unit = action(
        label = str(R.string.busy_opening_pdf),
        retry = { openDocument(uri, flags, password) }
    ) {
        passwordRequest.value = null
        reader.value?.session?.document?.uri?.let { formDraftSaver.flush(it) }
        formDraftSaver.flush(uri.toString())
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
        val id = restored.document.uri
        val savedNotes = repository.dao.annotations(id).first()
        val savedById = savedNotes.associateBy(Annotation::id)
        committedAnnotations[id] = savedById
        flushDraftStore()
        val diskOverlay = withContext(Dispatchers.IO) { repository.annotationDrafts.load(id) }
        val normalizedOverlay = diskOverlay.normalizedAgainst(savedById)
        if (normalizedOverlay.isEmpty) draftOverlays.remove(id) else draftOverlays[id] = normalizedOverlay
        if (normalizedOverlay != diskOverlay) {
            withContext(Dispatchers.IO) { repository.annotationDrafts.save(id, normalizedOverlay) }
        }
        val initial = ReaderData(
            session = restored,
            annotations = visibleAnnotations(id, savedNotes),
            form = repository.readForm(restored.document),
            hasUnsavedAnnotations = !normalizedOverlay.isEmpty
        )
        reader.value = initial
        reportHistory(id)
        search.value = SearchState(token = ++searchToken)
        navigate(Screen.READER)
        readerObserver = viewModelScope.launch {
            combine(repository.dao.annotations(id), repository.dao.bookmarks(id)) { notes, marks -> notes to marks }
                .collect { (notes, bookmarks) ->
                    val nextSavedById = notes.associateBy(Annotation::id)
                    committedAnnotations[id] = nextSavedById
                    val currentOverlay = draftOverlays[id]?.normalizedAgainst(nextSavedById)
                    if (currentOverlay == null || currentOverlay.isEmpty) draftOverlays.remove(id)
                    else draftOverlays[id] = currentOverlay
                    reader.update { current ->
                        if (current?.session?.document?.uri == id) {
                            current.copy(
                                annotations = visibleAnnotations(id, notes),
                                bookmarks = bookmarks.map(Bookmark::page).toSet(),
                                hasUnsavedAnnotations = draftOverlays[id]?.isEmpty == false
                            )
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
    fun clearCache() = action(str(R.string.busy_clearing_cache)) {
        repository.clearThumbnails()
        cache.value = repository.cacheSize()
        notice(str(R.string.notice_cache_cleared))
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

    fun selectAll(ready: (List<Selection>) -> Unit) = action(str(R.string.busy_selecting_text)) {
        val current = reader.value ?: return@action
        if (!current.session.info.rights.copy) { notice(str(R.string.notice_pdf_restricts_copy)); return@action }
        val selection = withContext(Dispatchers.IO) { PdfEngine.selectAll(current.session.source.file) }
        if (selection.isEmpty()) notice(str(R.string.notice_pdf_no_selectable_text))
        else ready(selection)
    }

    fun search(query: String) {
        val current = reader.value ?: return
        searchJob?.cancel()
        val token = ++searchToken
        search.value = SearchState(query = query, running = query.isNotBlank(), token = token)
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(250)
            val accumulated = ArrayList<Selection>()
            try {
                withContext(Dispatchers.IO) {
                    PdfEngine.search(current.session.source.file, query) { pageHits ->
                        accumulated.addAll(pageHits)
                        if (search.value.token == token) {
                            search.value = SearchState(
                                query = query,
                                results = accumulated.toList(),
                                running = true,
                                token = token
                            )
                        }
                    }
                }
                if (search.value.token == token) {
                    search.value = SearchState(
                        query = query,
                        results = accumulated.toList(),
                        running = false,
                        token = token
                    )
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (search.value.token == token) search.value = SearchState(query = query, token = token)
                notice(pdfError(error), retry = { search(query) })
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        search.update { current ->
            if (current.running) current.copy(running = false, cancelled = true) else current
        }
    }

    fun annotate(page: Int, kind: String, boxes: List<Box>, color: Int, note: String = "", size: Float = 14f) {
        val session = reader.value?.session ?: return
        if (!session.info.rights.annotate) { notice(str(R.string.notice_pdf_restricts_annotations)); return }
        val id = session.document.uri
        val geometry = boxes.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }
        val annotation = Annotation(UUID.randomUUID().toString(), id, page, kind, color, geometry, note, size, preferences.value.autoSave)
        changeAnnotation(annotation)
    }

    fun addStroke(
        page: Int,
        kind: String,
        strokes: List<List<Offset>>,
        color: Int = if (kind == "signature") 0xff223c78.toInt() else preferences.value.ink.argb,
        width: Float = if (kind == "signature") 2.4f else preferences.value.inkWidth
    ) {
        val session = reader.value?.session ?: return
        if (!session.info.rights.annotate || strokes.none { it.size >= 2 }) return
        changeAnnotation(Annotation(UUID.randomUUID().toString(), session.document.uri, page, kind, color,
            encodeStrokes(strokes), size = width, auto = preferences.value.autoSave))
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
        val overlay = draftOverlays[id] ?: return stored.values.sortedBy(Annotation::page)
        return overlay.applyTo(stored.values.toList())
    }

    private fun applyEdit(id: String, before: List<Annotation>, after: List<Annotation>) {
        val keys = (before + after).map(Annotation::id).toSet()
        if (keys.isEmpty()) return
        val autoSave = preferences.value.autoSave
        if (!autoSave) {
            val savedById = committedAnnotations[id].orEmpty()
            val nextOverlay = (draftOverlays[id] ?: AnnotationDraftOverlay()).recordEdit(savedById, before, after)
            if (nextOverlay.isEmpty) draftOverlays.remove(id) else draftOverlays[id] = nextOverlay
            draftSaveQueue.trySend(DraftWriteOp.Save(id, nextOverlay))
            val savedList = savedById.values.toList()
            reader.update { value ->
                if (value?.session?.document?.uri == id) {
                    value.copy(
                        annotations = visibleAnnotations(id, savedList),
                        hasUnsavedAnnotations = !nextOverlay.isEmpty
                    )
                } else value
            }
            return
        }

        val current = reader.value ?: return
        val changed = after.map { it.copy(auto = true) }
        val changedIds = changed.map(Annotation::id).toSet()
        val removed = keys.filter { it !in changedIds && (committedAnnotations[id]?.containsKey(it) == true || current.annotations.any { note -> note.id == it }) }
        val remainingOverlay = draftOverlays[id]?.withoutKeys(keys)
        if (remainingOverlay != null) {
            if (remainingOverlay.isEmpty) draftOverlays.remove(id) else draftOverlays[id] = remainingOverlay
            draftSaveQueue.trySend(DraftWriteOp.Save(id, remainingOverlay))
        }
        reader.update { value ->
            if (value?.session?.document?.uri == id) {
                value.copy(
                    annotations = (value.annotations.filterNot { it.id in keys } + changed).sortedBy(Annotation::page),
                    hasUnsavedAnnotations = draftOverlays[id]?.isEmpty == false
                )
            } else value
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
                    if (value?.session?.document?.uri == id) {
                        value.copy(
                            annotations = visibleAnnotations(id, saved),
                            hasUnsavedAnnotations = draftOverlays[id]?.isEmpty == false
                        )
                    } else value
                }
                notice(pdfError(failure))
            }
        }
    }

    fun changeField(name: String, values: List<String>) {
        var updated: Pair<String, Map<String, List<String>>>? = null
        reader.update { current ->
            if (current?.session?.info?.rights?.fill == true) {
                val nextForm = current.form + (name to values)
                updated = current.session.document.uri to nextForm
                current.copy(form = nextForm)
            } else current
        }
        updated?.let { (uri, form) -> formDraftSaver.schedule(uri, form) }
    }

    fun flushFormDraft() {
        formDraftSaver.flushAsync(reader.value?.session?.document?.uri)
    }

    fun export(destination: Uri, name: String, flatten: Boolean, form: Boolean) {
        val current = reader.value ?: return
        action(str(if (form) R.string.busy_saving_form else R.string.busy_saving_annotations)) {
            val id = current.session.document.uri
            formDraftSaver.cancelPending(id)
            repository.export(current.session, destination, name, current.annotations, current.form, flatten)
            if (!form) {
                val overlay = draftOverlays.remove(id)
                if (overlay != null && !overlay.isEmpty) {
                    val (removed, changed) = overlay.toCommitBatch()
                    repository.dao.applyAnnotations(removed, changed)
                    clearDraftStore(id)
                }
                reader.update { value ->
                    if (value?.session?.document?.uri == id) {
                        value.copy(
                            annotations = value.annotations.map { it.copy(auto = true) },
                            hasUnsavedAnnotations = false
                        )
                    } else value
                }
            }
            notice(str(if (form) R.string.notice_form_saved else R.string.notice_annotated_copy_saved))
        }
    }

    fun shareAnnotated(ready: (PreparedShare) -> Unit) = action(str(R.string.busy_preparing_annotated_copy)) {
        val current = reader.value ?: return@action
        ready(repository.shareAnnotated(current.session, current.annotations, current.form))
    }

    fun sharePdf(document: Document, ready: (PreparedShare) -> Unit) = action(str(R.string.busy_preparing_pdf)) {
        ready(repository.shareDocument(document))
    }
    fun shareImages(session: ReaderSession, pages: List<Int>, ready: (PreparedShare) -> Unit) =
        action(
            if (pages.size == 1) str(R.string.busy_generating_image_one)
            else str(R.string.busy_generating_image_many, pages.size)
        ) {
            if (!session.info.rights.copy) { notice(str(R.string.notice_pdf_restricts_copy_images)); return@action }
            ready(repository.shareImages(session, pages, preferences.value.dpi, pageAnnotations(session)))
        }

    private fun pageAnnotations(session: ReaderSession) =
        reader.value?.takeIf { it.session == session }?.annotations.orEmpty().groupBy(Annotation::page)

    fun saveImages(session: ReaderSession, pages: List<Int>): Unit =
        action(
            label = if (pages.size == 1) str(R.string.busy_saving_image_one)
            else str(R.string.busy_saving_image_many, pages.size),
            cancellable = pages.size > 1,
            retry = { saveImages(session, pages) }
        ) {
            if (!session.info.rights.copy) { notice(str(R.string.notice_pdf_restricts_copy_images)); return@action }
            val notes = pageAnnotations(session)
            val dpi = preferences.value.dpi
            val ordered = pages.distinct().sorted()
            val saved = ordered.mapIndexed { index, page ->
                if (ordered.size > 1) {
                    busy.value = BusyState(
                        label = str(R.string.busy_saving_image_many, ordered.size),
                        progress = index.toFloat() / ordered.size,
                        cancellable = true
                    )
                }
                repository.saveImage(session, page, dpi, notes[page].orEmpty())
            }
            if (saved.isNotEmpty()) {
                val message = if (saved.size == 1) str(R.string.notice_image_saved_one)
                    else str(R.string.notice_image_saved_many, saved.size)
                notice(message, saved.first())
            }
        }

    fun saveSignature(strokes: List<List<Offset>>, name: String) {
        if (strokes.none { it.size >= 2 }) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                repository.signatures.save(name, strokes)
                savedSignatures.value = repository.signatures.loadAll()
            }.onSuccess {
                notice(str(R.string.signature_saved_notice))
            }
        }
    }

    fun deleteSignature(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            savedSignatures.value = repository.signatures.delete(id)
            notice(str(R.string.signature_deleted_notice))
        }
    }

    fun changeTool(mode: ToolMode?) {
        tool.value.files.forEach { repository.release(it.source) }
        tool.value.images.forEach(repository::release)
        tool.value.scans.forEach { it.file.delete() }
        tool.value = ToolState(mode)
    }

    fun openToolFromReader(mode: ToolMode) {
        val currentDoc = reader.value?.session?.document ?: return
        flushFormDraft()
        openToolFromLibrary(currentDoc, mode)
    }

    fun openToolFromLibrary(document: Document, mode: ToolMode) {
        changeTool(mode)
        navigate(Screen.TOOLS)
        if (mode != ToolMode.IMAGE_TO_PDF && mode != ToolMode.SCAN) {
            inputs(
                uris = listOf(Uri.parse(document.uri)),
                flags = 0,
                durable = true,
                originalName = document.originalName
            )
        }
    }

    fun inputs(
        uris: List<Uri>,
        flags: Int,
        durable: Boolean = false,
        originalName: String? = null
    ): Unit = action(str(R.string.busy_preparing_preview)) {
        val current = tool.value
        val mode = current.mode ?: return@action
        val results = current.files.toMutableList()
        for (uri in uris.distinct()) {
            try {
                if (mode == ToolMode.MERGE && results.any { it.source.uri == uri }) continue
                val file = if (mode == ToolMode.UNPROTECT) {
                    repository.rawPdfInput(uri, flags, durable = durable, originalName = originalName)
                } else {
                    repository.toolInput(uri, flags, durable = durable, originalName = originalName)
                }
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

    fun addScannedCapture(file: java.io.File) {
        tool.update { state ->
            if (state.mode != ToolMode.SCAN) state
            else state.copy(scans = state.scans + ScannedPage(id = UUID.randomUUID().toString(), file = file))
        }
    }

    fun updateScanPage(index: Int, crop: CropBounds, rotation: Int) {
        tool.update { state ->
            val current = state.scans.getOrNull(index) ?: return@update state
            val updated = state.scans.toMutableList().apply {
                this[index] = current.copy(crop = crop.normalized(), rotation = Math.floorMod(rotation, 360))
            }
            state.copy(scans = updated)
        }
    }

    fun rotateScanPage(index: Int) {
        tool.update { state ->
            val current = state.scans.getOrNull(index) ?: return@update state
            val updated = state.scans.toMutableList().apply {
                this[index] = current.copy(rotation = (current.rotation + 90) % 360)
            }
            state.copy(scans = updated)
        }
    }

    fun removeScanPage(index: Int) {
        tool.update { state ->
            val removed = state.scans.getOrNull(index) ?: return@update state
            removed.file.delete()
            state.copy(scans = state.scans.filterIndexed { i, _ -> i != index })
        }
    }
    fun imageInputs(uris: List<Uri>, flags: Int) = action(str(R.string.busy_opening_images)) {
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

    fun convertToImages(format: ImageFormat, send: ((PreparedShare) -> Unit)? = null): Unit = action(
        label = str(R.string.busy_converting_pages),
        cancellable = true,
        retry = { convertToImages(format, send) }
    ) {
        val current = tool.value
        val input = current.files.singleOrNull() ?: return@action
        val pages = current.selected.sorted()
        val dpi = preferences.value.dpi
        if (pages.isEmpty()) return@action
        if (send != null) send(repository.shareConvertedPages(input, pages, dpi, format))
        else {
            val saved = pages.mapIndexed { index, page ->
                if (pages.size > 1) {
                    busy.value = BusyState(
                        label = str(R.string.busy_converting_pages),
                        progress = index.toFloat() / pages.size,
                        cancellable = true
                    )
                }
                repository.saveConvertedPage(input, page, dpi, format)
            }
            notice(
                if (saved.size == 1) str(R.string.notice_image_saved_one)
                else str(R.string.notice_image_saved_many, saved.size),
                saved.first()
            )
        }
    }

    fun shareConvertedPdf(send: (PreparedShare) -> Unit): Unit = action(
        label = str(R.string.busy_creating_pdf),
        retry = { shareConvertedPdf(send) }
    ) {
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
    internal fun preparePrint(ready: (PrintablePdf) -> Unit): Unit = action(
        label = str(R.string.busy_preparing_print),
        retry = { preparePrint(ready) }
    ) {
        val input = tool.value.files.singleOrNull() ?: return@action
        ready(repository.printable(input.source, input.sizes.size))
    }

    internal fun printReader(ready: (PrintablePdf) -> Unit): Unit = action(
        label = str(R.string.busy_preparing_print),
        retry = { printReader(ready) }
    ) {
        val current = reader.value ?: return@action
        val session = current.session
        ready(repository.printable(session.source, session.info.sizes.size, session.info.rights,
            session.document.uri, current.annotations, current.form))
    }

    fun splitPdf(destination: Uri, pagesPerPart: Int): Unit = action(
        label = str(R.string.busy_splitting_pdf),
        cancellable = true,
        retry = { splitPdf(destination, pagesPerPart) }
    ) {
        val input = tool.value.files.singleOrNull() ?: return@action
        val count = repository.splitPdf(input, destination, pagesPerPart)
        notice(str(R.string.notice_zip_saved, count))
    }

    fun runTool(destination: Uri): Unit = action(
        label = str(R.string.busy_creating_the_pdf),
        cancellable = tool.value.mode == ToolMode.OCR || tool.value.mode == ToolMode.COMPRESS,
        retry = { runTool(destination) }
    ) {
        val current = tool.value
        val mode = current.mode ?: return@action
        if (mode == ToolMode.IMAGE_TO_PDF) {
            repository.convertImagesToPdf(current.images, destination)
            notice(
                if (current.images.size == 1) str(R.string.notice_pdf_saved_one)
                else str(R.string.notice_pdf_saved_many, current.images.size)
            )
            return@action
        }
        if (mode == ToolMode.OCR) {
            val input = current.files.singleOrNull() ?: return@action
            val totalSelected = current.selected.size.coerceAtLeast(1)
            busy.value = BusyState(
                label = str(R.string.busy_ocr_progress, 0, totalSelected),
                progress = 0f,
                cancellable = true
            )
            val count = repository.recognizePdf(input, destination, current.selected) { page, total ->
                val denom = total.coerceAtLeast(1)
                busy.value = BusyState(
                    label = str(R.string.busy_ocr_progress, page, denom),
                    progress = (page.toFloat() / denom).coerceIn(0f, 1f),
                    cancellable = true
                )
            }
            notice(when (count) {
                0 -> str(R.string.notice_ocr_none)
                1 -> str(R.string.notice_ocr_one)
                else -> str(R.string.notice_ocr_many, count)
            })
            return@action
        }
        if (mode == ToolMode.COMPRESS) {
            val input = current.files.singleOrNull() ?: return@action
            val saved = repository.compressPdf(input, destination)
            val formatted = android.text.format.Formatter.formatFileSize(getApplication(), saved)
            notice(if (saved > 0) str(R.string.notice_compressed_saved, formatted) else str(R.string.notice_compressed_same))
            return@action
        }
        val pages = repository.executeTool(current.files, destination, current.selected, current.rotations, current.order, mode)
        notice(if (pages == 1) str(R.string.notice_pdf_saved_one) else str(R.string.notice_pdf_saved_many, pages))
    }

    fun createScanPdf(destination: Uri, applyOcr: Boolean): Unit = action(
        label = str(R.string.busy_creating_scan_pdf),
        cancellable = true,
        retry = { createScanPdf(destination, applyOcr) }
    ) {
        val scans = tool.value.scans
        if (scans.isEmpty()) return@action
        val count = repository.createScanPdf(scans, destination, applyOcr) { page, total ->
            val denom = total.coerceAtLeast(1)
            busy.value = BusyState(
                label = str(R.string.busy_ocr_progress, page, denom),
                progress = (page.toFloat() / denom).coerceIn(0f, 1f),
                cancellable = true
            )
        }
        notice(if (count == 1) str(R.string.notice_pdf_saved_one) else str(R.string.notice_pdf_saved_many, count))
    }

    fun protectPdf(destination: Uri, password: String): Unit = action(
        label = str(R.string.busy_protecting_pdf),
        retry = { protectPdf(destination, password) }
    ) {
        val input = tool.value.files.singleOrNull() ?: return@action
        repository.protectPdf(input, destination, password)
        notice(str(R.string.notice_pdf_protected))
    }

    fun unprotectPdf(destination: Uri, currentPassword: String): Unit = action(
        label = str(R.string.busy_unprotecting_pdf),
        retry = { unprotectPdf(destination, currentPassword) }
    ) {
        val input = tool.value.files.singleOrNull() ?: return@action
        try {
            repository.unprotectPdf(input, destination, currentPassword)
            notice(str(R.string.notice_pdf_unprotected))
        } catch (_: InvalidPasswordException) {
            notice(str(R.string.notice_wrong_current_password))
        }
    }

    override fun onCleared() {
        if (formDraftSaver.hasPending()) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { formDraftSaver.flush() }
        }
        reader.value?.session?.source?.let(repository::release)
        tool.value.files.forEach { repository.release(it.source) }
        tool.value.images.forEach(repository::release)
        tool.value.scans.forEach { it.file.delete() }
        super.onCleared()
    }
}

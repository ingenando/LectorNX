package com.cloudnx.lectorpdf

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.room.Room
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

enum class ToolMode(@get:androidx.annotation.StringRes val labelRes: Int, val filename: String) {
    MERGE(R.string.tool_merge_label, "PDF unidos.pdf"),
    EXTRACT(R.string.tool_extract_label, "Páginas extraídas.pdf"),
    ROTATE(R.string.tool_rotate_label, "PDF rotado.pdf"),
    DELETE(R.string.tool_delete_label, "PDF sin páginas seleccionadas.pdf"),
    REORDER(R.string.tool_reorder_label, "PDF reordenado.pdf"),
    SPLIT(R.string.tool_split_label, "PDF dividido.zip"),
    OCR(R.string.tool_ocr_label, "PDF con texto reconocido.pdf"),
    PRINT(R.string.tool_print_label, ""),
    COMPRESS(R.string.tool_compress_label, "PDF comprimido.pdf"),
    PDF_TO_IMAGE(R.string.tool_pdf_to_image_label, ""),
    IMAGE_TO_PDF(R.string.tool_image_to_pdf_label, "Imágenes convertidas.pdf"),
    SCAN(R.string.tool_scan_label, "Documento escaneado.pdf"),
    PROTECT(R.string.tool_protect_label, "PDF protegido.pdf"),
    UNPROTECT(R.string.tool_unprotect_label, "PDF sin contraseña.pdf")
}

enum class ImageFormat(val extension: String, val mime: String, val compression: Bitmap.CompressFormat, val quality: Int) {
    PNG("png", "image/png", Bitmap.CompressFormat.PNG, 100),
    JPG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG, 95)
}

data class Source(val uri: Uri, val file: File, val name: String, val bytes: Long)
data class ToolFile(val source: Source, val sizes: List<PageSize>)
data class PreparedShare(val uris: List<Uri>, val type: String)
data class ReaderSession(val document: Document, val source: Source, val info: PdfInfo)

class PdfRepository(private val app: Application) {
    init { PDFBoxResourceLoader.init(app) }
    val dao = Room.databaseBuilder(app, LibraryDatabase::class.java, "lector.db")
        .addMigrations(addFavorites).build().library()
    val settings = SettingsRepository(app)
    private val resolver = app.contentResolver
    private val imports = File(app.filesDir, "documentos")
    private val copies = File(app.filesDir, "copias")
    private val thumbnails = File(app.cacheDir, "miniaturas")
    private val transient = File(app.cacheDir, "temporales")
    private val shareFolder = File(app.cacheDir, "compartir")
    private val scanFolder = File(app.cacheDir, "escaneo")
    internal val annotationDrafts = AnnotationDraftStore(File(app.filesDir, "borradores_anotaciones"))
    internal val signatures = SignatureStore(File(app.filesDir, "firmas"))
    private val importLock = Mutex()
    private val imageLock = Mutex()
    private val thumbLock = Mutex()

    private fun key(value: String) =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun retain(uri: Uri, flags: Int) {
        val permission = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (permission == 0) return
        runCatching { resolver.takePersistableUriPermission(uri, permission) }.onFailure {
            if (permission and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
                runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.takeIf(String::isNotBlank)

    private fun name(uri: Uri) = safeName(displayName(uri) ?: "Documento.pdf")

    fun safeName(name: String) =
        name.replace(Regex("[/\\\\:\\p{Cc}]"), "_").trim().trimStart('.').take(150).ifBlank { "Documento.pdf" }

    private fun input(uri: Uri) = resolver.openInputStream(uri) ?: throw IOException("No se pudo abrir el archivo.")
    private fun privateSnapshot(uri: Uri): File {
        imports.mkdirs()
        val target = File(imports, key(uri.toString()) + ".pdf")
        if (target.exists() && target.length() > 0) return target
        val temp = File.createTempFile("importar-", ".pdf", imports)
        try {
            input(uri).use { origin -> temp.outputStream().use(origin::copyTo) }
            if (!temp.renameTo(target)) throw IOException("No se pudo preparar el archivo.")
            return target
        } finally { temp.delete() }
    }

    private suspend fun source(uri: Uri, originalName: String? = null, durable: Boolean = false): Source = importLock.withLock {
        val knownName = originalName ?: name(uri)
        val persisted = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        val file = if (durable && !persisted) {
            privateSnapshot(uri)
        } else {
            val key = key(uri.toString())
            transient.mkdirs()
            val temp = File.createTempFile(key.take(12), ".pdf", transient)
            try {
                input(uri).use { origin -> temp.outputStream().use(origin::copyTo) }
                temp
            } catch (failure: Exception) {
                temp.delete()
                val fallback = File(imports, key + ".pdf")
                if (fallback.exists()) fallback else throw failure
            }
        }
        Source(uri, file, knownName, file.length())
    }

    suspend fun open(uri: Uri, flags: Int, password: String = ""): ReaderSession = withContext(Dispatchers.IO) {
        retain(uri, flags)
        val old = dao.find(uri.toString())
        val source = source(uri, old?.originalName, durable = true)
        var preview = source
        try {
            val (file, info) = PdfEngine.inspect(source.file, key(uri.toString()), password) {
                transient.mkdirs()
                File.createTempFile("lectura-", ".pdf", transient)
            }
            if (file != source.file) {
                preview = source.copy(file = file)
                release(source)
            }
            val time = System.currentTimeMillis()
            val document = if (old == null) {
                Document(uri.toString(), source.name, source.name, info.sizes.size, source.bytes, time)
            } else {
                old.copy(pages = info.sizes.size, bytes = source.bytes, opened = time, recent = true,
                    page = old.page.coerceIn(info.sizes.indices))
            }
            dao.put(document)
            runCatching { cachedThumb(preview.file, thumbKey(document), 0) }
            ReaderSession(document, preview, info)
        } catch (failure: Exception) {
            release(preview)
            throw failure
        }
    }

    suspend fun toolInput(
        uri: Uri,
        flags: Int,
        durable: Boolean = false,
        originalName: String? = null
    ): ToolFile = withContext(Dispatchers.IO) {
        retain(uri, flags)
        val source = source(uri, originalName, durable = durable)
        try { ToolFile(source, PdfEngine.pageSizes(source.file)) }
        catch (failure: Exception) { release(source); throw failure }
    }

    suspend fun rawPdfInput(
        uri: Uri,
        flags: Int,
        durable: Boolean = false,
        originalName: String? = null
    ): ToolFile = withContext(Dispatchers.IO) {
        retain(uri, flags)
        val source = source(uri, originalName, durable = durable)
        ToolFile(source, emptyList())
    }

    fun newScanCapture(): Pair<File, Uri> {
        scanFolder.mkdirs()
        val file = File(scanFolder, "captura-${UUID.randomUUID()}.jpg")
        return file to provider(file)
    }

    suspend fun imageInput(uri: Uri, flags: Int): Source = withContext(Dispatchers.IO) {
        retain(uri, flags)
        val source = source(uri)
        try {
            ImagePdf.validate(source.file)
            source
        } catch (failure: Exception) {
            release(source)
            throw failure
        }
    }

    fun release(source: Source) {
        if (source.file.parentFile == transient) source.file.delete()
    }

    private fun thumbKey(document: Document) = "${document.uri}:${document.bytes}:${document.pages}"
    suspend fun thumbnail(document: Document): Bitmap = withContext(Dispatchers.IO) {
        val cache = File(thumbnails, key(thumbKey(document)) + "-0.png")
        if (cache.isFile) BitmapFactory.decodeFile(cache.path)?.let { return@withContext it }
        val source = source(Uri.parse(document.uri), document.originalName, durable = true)
        try { cachedThumb(source.file, thumbKey(document), 0) } finally { release(source) }
    }

    suspend fun readerThumb(session: ReaderSession, page: Int): Bitmap = withContext(Dispatchers.IO) {
        cachedThumb(session.source.file, thumbKey(session.document), page)
    }

    suspend fun toolThumb(input: ToolFile, page: Int): Bitmap = withContext(Dispatchers.IO) {
        cachedThumb(input.source.file, input.source.file.name, page)
    }

    private suspend fun cachedThumb(source: File, id: String, page: Int): Bitmap = thumbLock.withLock {
        thumbnails.mkdirs()
        val target = File(thumbnails, key(id) + "-$page.png")
        if (target.isFile) BitmapFactory.decodeFile(target.path)?.let { return@withLock it }
        val bitmap = PdfEngine.render(source, page, 192)
        val temp = File.createTempFile("miniatura-", ".png", thumbnails)
        try {
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            temp.renameTo(target)
        } finally { temp.delete() }
        bitmap
    }

    suspend fun cacheSize() = withContext(Dispatchers.IO) { thumbnails.listFiles().orEmpty().sumOf(File::length) }
    suspend fun clearThumbnails() = withContext(Dispatchers.IO) {
        thumbLock.withLock { thumbnails.listFiles().orEmpty().forEach(File::delete) }
    }

    fun readForm(document: Document): Map<String, List<String>> = FormDraftCodec.decode(document.formData)

    suspend fun saveFormDraft(uri: String, formData: String) = withContext(Dispatchers.IO) {
        dao.saveForm(uri, formData)
    }

    suspend fun export(
        session: ReaderSession, destination: Uri, name: String, annotations: List<Annotation>,
        fields: Map<String, List<String>>, flatten: Boolean
    ) = withContext(Dispatchers.IO) {
        require(session.info.rights.export) { "El PDF restringe la exportación de copias editadas." }
        require(!sameDocument(destination, session.source.uri)) { "Elige un nombre nuevo para conservar el PDF original." }
        copies.mkdirs()
        val output = File.createTempFile("copia-", ".pdf", copies)
        val previous = dao.find(session.document.uri)?.savedCopy
        try {
            PdfEngine.edit(session.source.file, output, key(session.document.uri), annotations, fields, flatten)
            write(output, destination)
            dao.saveCopy(
                session.document.uri,
                JSONObject().put("file", output.name).put("name", safeName(displayName(destination) ?: name)).toString(),
                FormDraftCodec.encode(fields)
            )
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
        val oldFile = previous?.let { runCatching { JSONObject(it).getString("file") }.getOrNull() }
        if (oldFile != null) File(copies, oldFile).delete()
    }

    private fun sameDocument(first: Uri, second: Uri): Boolean {
        if (first == second) return true
        if (first.authority != second.authority) return false
        return runCatching { DocumentsContract.getDocumentId(first) == DocumentsContract.getDocumentId(second) }.getOrDefault(false)
    }

    suspend fun shareAnnotated(
        session: ReaderSession, annotations: List<Annotation>, fields: Map<String, List<String>>
    ): PreparedShare = withContext(Dispatchers.IO) {
        require(session.info.rights.export) { "El PDF restringe la exportación de copias editadas." }
        val folder = newShareFolder()
        val base = session.document.originalName.removeSuffix(".pdf").take(100)
        val output = File(folder, safeName("$base - anotado.pdf"))
        try {
            PdfEngine.edit(session.source.file, output, key(session.document.uri), annotations, fields, false)
            PreparedShare(listOf(provider(output)), "application/pdf")
        } catch (failure: Exception) {
            folder.deleteRecursively()
            throw failure
        }
    }

    private fun write(file: File, destination: Uri) {
        val out = resolver.openOutputStream(destination, "wt") ?: throw IOException("No se pudo escribir en la ubicación elegida.")
        out.use { result -> file.inputStream().use { it.copyTo(result) } }
    }

    suspend fun executeTool(files: List<ToolFile>, destination: Uri, selection: Set<Int>, rotations: Map<Int, Int>, order: List<Int>, mode: ToolMode) =
        withContext(Dispatchers.IO) {
            require(files.none { sameDocument(destination, it.source.uri) }) { "Elige un archivo nuevo para conservar el PDF original." }
            transient.mkdirs()
            val temp = File.createTempFile("resultado-", ".pdf", transient)
            try {
                val count = PdfEngine.tools(files.map { it.source.file }, temp, selection, rotations, order, mode)
                write(temp, destination)
                count
            } finally { temp.delete() }
        }

    internal suspend fun recognizePdf(
        input: ToolFile, destination: Uri, selected: Set<Int>, progress: (Int, Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        require(!sameDocument(destination, input.source.uri)) { "Elige un archivo nuevo para conservar el PDF original." }
        transient.mkdirs()
        val temp = File.createTempFile("reconocido-", ".pdf", transient)
        try {
            val pages = PdfOcr.recognize(input.source.file, temp, selected, app.assets, progress)
            write(temp, destination)
            pages
        } finally { temp.delete() }
    }

    internal suspend fun printable(
        source: Source, count: Int, rights: PdfRights? = null, document: String? = null,
        annotations: List<Annotation> = emptyList(), fields: Map<String, List<String>> = emptyMap()
    ): PrintablePdf = withContext(Dispatchers.IO) {
        val canPrint = rights?.print ?: PdfEngine.open(source.file).use { it.currentAccessPermission.canPrint() }
        require(canPrint) { "El PDF restringe la impresión." }
        val folder = newShareFolder()
        val staged = File(folder, "impresion.pdf")
        try {
            if (rights?.export == true && document != null && (annotations.isNotEmpty() || fields.isNotEmpty())) {
                PdfEngine.edit(source.file, staged, key(document), annotations, fields, false)
            } else if (rights == null) {
                PdfEngine.open(source.file).use {
                    if (it.isEncrypted) {
                        it.isAllSecurityToBeRemoved = true
                        it.save(staged)
                    } else source.file.copyTo(staged)
                }
            } else source.file.copyTo(staged)
            PrintablePdf(staged, source.name, count)
        } catch (failure: Exception) {
            folder.deleteRecursively()
            throw failure
        }
    }

    suspend fun compressPdf(input: ToolFile, destination: Uri): Long = withContext(Dispatchers.IO) {
        require(!sameDocument(destination, input.source.uri)) { "Elige un archivo nuevo para conservar el PDF original." }
        transient.mkdirs()
        val temp = File.createTempFile("comprimido-", ".pdf", transient)
        try {
            val difference = PdfCompression.compress(input.source.file, temp)
            write(temp, destination)
            difference
        } finally { temp.delete() }
    }

    suspend fun splitPdf(input: ToolFile, destination: Uri, pagesPerPart: Int): Int = withContext(Dispatchers.IO) {
        require(!sameDocument(destination, input.source.uri)) { "Elige un archivo nuevo para conservar el PDF original." }
        transient.mkdirs()
        val archive = File.createTempFile("partes-", ".zip", transient)
        try {
            val count = PdfEngine.open(input.source.file).use { PdfPages.split(it, archive, pagesPerPart) }
            write(archive, destination)
            count
        } finally { archive.delete() }
    }

    suspend fun convertImagesToPdf(images: List<Source>, destination: Uri) = withContext(Dispatchers.IO) {
        transient.mkdirs()
        val temp = File.createTempFile("conversion-", ".pdf", transient)
        try {
            ImagePdf.create(images, temp)
            write(temp, destination)
        } finally { temp.delete() }
    }

    internal suspend fun createScanPdf(
        scans: List<ScannedPage>,
        destination: Uri,
        applyOcr: Boolean,
        progress: (Int, Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        transient.mkdirs()
        val base = File.createTempFile("escaneo-", ".pdf", transient)
        val recognized = if (applyOcr) File.createTempFile("escaneo-ocr-", ".pdf", transient) else null
        try {
            ImagePdf.createFromScans(scans, base)
            if (applyOcr && recognized != null) {
                val pages = scans.indices.toSet()
                PdfOcr.recognize(base, recognized, pages, app.assets, progress)
                write(recognized, destination)
            } else {
                write(base, destination)
            }
            scans.size
        } finally {
            base.delete()
            recognized?.delete()
        }
    }

    suspend fun protectPdf(input: ToolFile, destination: Uri, password: String) = withContext(Dispatchers.IO) {
        require(!sameDocument(destination, input.source.uri)) { "Elige un archivo nuevo para conservar el PDF original." }
        transient.mkdirs()
        val temp = File.createTempFile("protegido-", ".pdf", transient)
        try {
            PdfSecurity.protect(input.source.file, temp, password)
            write(temp, destination)
        } finally { temp.delete() }
    }

    suspend fun unprotectPdf(input: ToolFile, destination: Uri, currentPassword: String) = withContext(Dispatchers.IO) {
        require(!sameDocument(destination, input.source.uri)) { "Elige un archivo nuevo para conservar el PDF original." }
        transient.mkdirs()
        val temp = File.createTempFile("desprotegido-", ".pdf", transient)
        try {
            PdfSecurity.unprotect(input.source.file, temp, currentPassword)
            write(temp, destination)
        } finally { temp.delete() }
    }

    suspend fun shareImagesAsPdf(images: List<Source>): PreparedShare = withContext(Dispatchers.IO) {
        val folder = newShareFolder()
        val output = File(folder, ToolMode.IMAGE_TO_PDF.filename)
        try {
            ImagePdf.create(images, output)
            PreparedShare(listOf(provider(output)), "application/pdf")
        } catch (failure: Exception) {
            folder.deleteRecursively()
            throw failure
        }
    }

    private fun newShareFolder(): File {
        val now = System.currentTimeMillis()
        shareFolder.listFiles().orEmpty().filter { now - it.lastModified() > 2 * 24 * 60 * 60 * 1000L }.forEach(File::deleteRecursively)
        return File(shareFolder, UUID.randomUUID().toString()).apply { mkdirs() }
    }

    private fun provider(file: File) = FileProvider.getUriForFile(app, "${app.packageName}.archivos", file)

    suspend fun shareDocument(document: Document): PreparedShare = withContext(Dispatchers.IO) {
        val stored = dao.find(document.uri) ?: document
        val copy = stored.savedCopy?.let { runCatching { JSONObject(it) }.getOrNull() }
        val saved = copy?.let { File(copies, it.getString("file")) }?.takeIf(File::exists)
        val output = File(newShareFolder(), safeName(if (saved != null) copy.getString("name") else stored.originalName))
        if (saved != null) saved.copyTo(output) else {
            val source = source(Uri.parse(stored.uri), stored.originalName, durable = true)
            try { source.file.copyTo(output) } finally { release(source) }
        }
        PreparedShare(listOf(provider(output)), "application/pdf")
    }

    private fun imageName(source: Source, page: Int, format: ImageFormat): String {
        val base = if (source.name.endsWith(".pdf", true)) source.name.dropLast(4) else source.name
        val suffix = "_pagina_${page + 1}.${format.extension}"
        val prefix = safeName(base).take(115)
        val name = buildString {
            var bytes = suffix.length
            for (codePoint in prefix.codePoints().toArray()) {
                val character = String(Character.toChars(codePoint))
                bytes += character.toByteArray(Charsets.UTF_8).size
                if (bytes > 240) break
                append(character)
            }
        }
        return name + suffix
    }

    private fun encodePage(
        source: Source, size: PageSize, page: Int, dpi: Int, notes: List<Annotation>,
        format: ImageFormat, output: java.io.OutputStream
    ) {
        val bitmap = PdfEngine.render(source.file, page, 1600, dpi)
        try {
            Canvas(bitmap).drawAnnotations(notes, size, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
            if (!bitmap.compress(format.compression, format.quality, output)) throw IOException("No se pudo convertir la página en imagen.")
        } finally { bitmap.recycle() }
    }

    suspend fun shareImages(session: ReaderSession, pages: List<Int>, dpi: Int, notes: Map<Int, List<Annotation>>) =
        sharePageImages(session.source.copy(name = session.document.originalName), session.info.sizes, pages, dpi, ImageFormat.PNG, notes)

    suspend fun shareConvertedPages(input: ToolFile, pages: List<Int>, dpi: Int, format: ImageFormat) =
        sharePageImages(input.source, input.sizes, pages, dpi, format, emptyMap())

    private suspend fun sharePageImages(
        source: Source, sizes: List<PageSize>, pages: List<Int>, dpi: Int, format: ImageFormat, notes: Map<Int, List<Annotation>>
    ): PreparedShare = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty() && pages.all { it in sizes.indices }) { "Selecciona páginas del PDF." }
        val folder = newShareFolder()
        try {
            val uris = pages.distinct().sorted().map { page ->
                ensureActive()
                val output = File(folder, imageName(source, page, format))
                output.outputStream().use { encodePage(source, sizes[page], page, dpi, notes[page].orEmpty(), format, it) }
                provider(output)
            }
            PreparedShare(uris, format.mime)
        } catch (failure: Exception) {
            folder.deleteRecursively()
            throw failure
        }
    }

    suspend fun saveImage(session: ReaderSession, page: Int, dpi: Int, notes: List<Annotation>) =
        savePageImage(session.source.copy(name = session.document.originalName), session.info.sizes[page], page, dpi, ImageFormat.PNG, notes)

    suspend fun saveConvertedPage(input: ToolFile, page: Int, dpi: Int, format: ImageFormat) =
        savePageImage(input.source, input.sizes[page], page, dpi, format, emptyList())

    private suspend fun savePageImage(
        source: Source, size: PageSize, page: Int, dpi: Int, format: ImageFormat, notes: List<Annotation>
    ): Uri = withContext(Dispatchers.IO) {
        imageLock.withLock {
            val initial = imageName(source, page, format)
            val extension = ".${format.extension}"
            fun unique(exists: (String) -> Boolean): String {
                var name = initial
                var sequence = 2
                while (exists(name)) name = "${initial.removeSuffix(extension)} (${sequence++})$extension"
                return name
            }
            val path = "${Environment.DIRECTORY_PICTURES}/Lector NX"
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            if (Build.VERSION.SDK_INT >= 29) {
                val filename = unique { candidate ->
                    resolver.query(collection, arrayOf("_id"),
                        "${MediaStore.Images.Media.RELATIVE_PATH} = ? AND ${MediaStore.Images.Media.DISPLAY_NAME} = ?",
                        arrayOf("$path/", candidate), null)?.use { it.moveToFirst() } == true
                }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, format.mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, path)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values) ?: throw IOException("No se pudo crear la imagen.")
                try {
                    val stream = resolver.openOutputStream(uri) ?: throw IOException("No se pudo escribir la imagen.")
                    stream.use { encodePage(source, size, page, dpi, notes, format, it) }
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                    uri
                } catch (failure: Exception) {
                    resolver.delete(uri, null, null)
                    throw failure
                }
            } else {
                @Suppress("DEPRECATION")
                val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Lector NX")
                folder.mkdirs()
                val file = File(folder, unique { File(folder, it).exists() })
                try { file.outputStream().use { encodePage(source, size, page, dpi, notes, format, it) } }
                catch (failure: Exception) { file.delete(); throw failure }
                kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                    MediaScannerConnection.scanFile(app, arrayOf(file.path), arrayOf(format.mime)) { _, uri ->
                        if (continuation.isActive) {
                            if (uri == null) continuation.resumeWith(Result.failure(IOException("No se pudo registrar la imagen en la galería.")))
                            else continuation.resumeWith(Result.success(uri))
                        }
                    }
                }
            }
        }
    }
}

fun pdfError(error: Throwable): String = when (error) {
    is InvalidPasswordException -> "Este PDF está protegido con contraseña."
    is SecurityException -> "No tienes permiso para acceder a este archivo o ubicación."
    is IllegalArgumentException -> error.message?.takeIf {
        it.startsWith("El ") || it.startsWith("Elige") || it.startsWith("Selecciona") ||
            it.startsWith("Escribe") || it.startsWith("Este PDF") || it.startsWith("Captura")
    } ?: "El PDF no es válido o está dañado."
    is IOException -> error.message?.takeIf { it.startsWith("No se pudo") } ?: "No se pudo leer o guardar el PDF. Puede estar dañado."
    else -> "No se pudo completar la operación con este PDF."
}

package com.cloudnx.lectorpdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun union(other: Box) = Box(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
    fun distance(x: Float, y: Float) = hypot(maxOf(left - x, 0f, x - right), maxOf(top - y, 0f, y - bottom))
    fun valid() = listOf(left, top, right, bottom).all(Float::isFinite) && width > 0 && height > 0
}
data class PageSize(val width: Float, val height: Float) { val ratio get() = width / height }
data class Outline(val title: String, val location: PdfLocation, val level: Int)
enum class FieldType { TEXT, MULTILINE, CHECK, RADIO, CHOICE, LIST, OTHER }
data class FieldOption(val value: String, val label: String)
data class FormField(
    val name: String, val label: String, val kind: FieldType, val values: List<String>,
    val options: List<FieldOption>, val readOnly: Boolean, val multiple: Boolean = false,
    val editableChoice: Boolean = false, val maxLength: Int = 0
)
data class PdfRights(
    val copy: Boolean = true, val annotate: Boolean = true, val fill: Boolean = true, val print: Boolean = true
) {
    val export: Boolean get() = copy && (annotate || fill)
}
data class PdfInfo(
    val sizes: List<PageSize>, val outline: List<Outline>, val fields: List<FormField>,
    val links: Map<Int, List<PdfLink>> = emptyMap(), val rights: PdfRights = PdfRights()
)
data class Glyph(val start: Int, val end: Int, val line: Int, val box: Box)
data class Selection(
    val page: Int, val text: String, val boxes: List<Box>, val bounds: Box,
    val start: Int, val end: Int, val firstBox: Box, val lastBox: Box
) {
    fun rectangles(): List<Box> = boxes.takeIf { it.isNotEmpty() && it.all(Box::valid) } ?: listOf(bounds)
}
data class PageText(val text: String, val glyphs: List<Glyph>) {
    fun select(page: Int, start: Int, end: Int, fallback: Box? = null): Selection? {
        val lo = start.coerceIn(0, text.length)
        val hi = end.coerceIn(lo, text.length)
        if (lo == hi) return null
        val touched = glyphs.filter { it.end > lo && it.start < hi }
        val lines = touched.groupBy { it.line }.values.map { line -> line.map { it.box }.reduce(Box::union) }
        val full = touched.map { it.box }.reduceOrNull(Box::union) ?: fallback ?: return null
        return Selection(page, text.substring(lo, hi), lines, full, lo, hi, touched.firstOrNull()?.box ?: full, touched.lastOrNull()?.box ?: full)
    }
    fun nearest(x: Float, y: Float) = glyphs.minByOrNull { it.box.distance(x, y) }
    fun word(page: Int, glyph: Glyph): Selection? {
        var start = glyph.start
        var end = glyph.end
        while (start > 0 && text[start - 1].isLetterOrDigit()) start--
        while (end < text.length && text[end].isLetterOrDigit()) end++
        return select(page, start, end, glyph.box)
    }
}

object PdfEngine {
    fun open(file: File, password: String = ""): PDDocument =
        PDDocument.load(file, password, MemoryUsageSetting.setupMixed(24L * 1024 * 1024))
    fun pageSizes(file: File): List<PageSize> = open(file).use { pdf ->
        require(pdf.numberOfPages > 0) { "El PDF no contiene páginas." }
        pdf.pages.map { size(it) }
    }
    private fun rotation(page: PDPage) = Math.floorMod(page.rotation, 360)
    private fun size(page: PDPage): PageSize {
        val crop = page.cropBox
        return if (rotation(page) % 180 == 0) PageSize(crop.width.coerceAtLeast(1f), crop.height.coerceAtLeast(1f))
        else PageSize(crop.height.coerceAtLeast(1f), crop.width.coerceAtLeast(1f))
    }

    private val annotationOwner = COSName.getPDFName("LectorNXOrigin")

    private fun removeOwnedAnnotations(pdf: PDDocument, owner: String): Boolean {
        var changed = false
        for (page in pdf.pages) {
            val annotations = page.annotations
            for (index in annotations.indices.reversed()) {
                if (annotations[index].cosObject.getString(annotationOwner) == owner) {
                    annotations.removeAt(index)
                    changed = true
                }
            }
        }
        return changed
    }

    fun inspect(file: File, owner: String, password: String = "", previewFile: () -> File): Pair<File, PdfInfo> = open(file, password).use { pdf ->
        require(pdf.numberOfPages > 0) { "El PDF no contiene páginas." }
        val targets = PdfTargets(pdf)
        val outline = mutableListOf<Outline>()
        fun walk(node: PDOutlineNode, depth: Int) {
            if (depth > 40) return
            for (item in node.children()) {
                val location = runCatching {
                    val action = item.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
                    targets.location(item.destination ?: action?.destination)
                }.getOrNull()
                if (location != null) outline.add(Outline(item.title.orEmpty(), location, depth))
                walk(item, depth + 1)
            }
        }
        pdf.documentCatalog.documentOutline?.let { walk(it, 0) }
        val fields = pdf.documentCatalog.acroForm?.fieldTree?.filterIsInstance<PDTerminalField>()?.map(::field).orEmpty()
        val rights = pdf.currentAccessPermission.let {
            PdfRights(it.canExtractContent(), it.canModifyAnnotations(), it.canFillInForm(), it.canPrint())
        }
        val info = PdfInfo(pdf.pages.map(::size), outline, fields, targets.links(), rights)
        val ownedAnnotationsRemoved = removeOwnedAnnotations(pdf, owner)
        val preview = if (pdf.isEncrypted || ownedAnnotationsRemoved) {
            val clean = previewFile()
            try {
                // PdfRenderer on older Android versions needs a private, readable session copy.
                if (pdf.isEncrypted) pdf.setAllSecurityToBeRemoved(true)
                pdf.save(clean)
                clean
            } catch (failure: Exception) {
                clean.delete()
                throw failure
            }
        } else file
        preview to info
    }

    private fun field(field: PDTerminalField): FormField {
        val name = field.fullyQualifiedName
        val label = field.alternateFieldName?.takeIf(String::isNotBlank) ?: name
        var readOnly = false
        var parent: PDField? = field
        while (parent != null) {
            readOnly = readOnly || parent.isReadOnly
            parent = parent.parent
        }
        val kind = when (field) {
            is PDTextField -> if (field.isMultiline) FieldType.MULTILINE else FieldType.TEXT
            is PDCheckBox -> FieldType.CHECK
            is PDRadioButton -> FieldType.RADIO
            is PDComboBox -> FieldType.CHOICE
            is PDListBox -> FieldType.LIST
            else -> FieldType.OTHER
        }
        val options = when (field) {
            is PDChoice -> field.optionsExportValues.mapIndexed { i, value ->
                FieldOption(value, field.optionsDisplayValues.getOrNull(i) ?: value)
            }
            is PDRadioButton -> field.exportValues.orEmpty().ifEmpty { field.onValues.toList() }.map { FieldOption(it, it) }
            else -> emptyList()
        }
        val values = if (field is PDChoice) field.value else listOf(field.valueAsString.orEmpty())
        return FormField(name, label, kind, values, options, readOnly || kind == FieldType.OTHER,
            field is PDChoice && field.isMultiSelect, field is PDComboBox && field.isEdit,
            (field as? PDTextField)?.maxLen ?: 0)
    }

    private inline fun <T> withRenderer(file: File, block: (PdfRenderer) -> T): T {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (failure: Throwable) {
            descriptor.close()
            throw failure
        }
        return renderer.use {
            require(renderer.pageCount > 0) { "El PDF no contiene páginas." }
            block(renderer)
        }
    }

    private inline fun <T> withPage(file: File, index: Int, block: (PdfRenderer.Page) -> T): T =
        withRenderer(file) { it.openPage(index).use(block) }

    internal suspend fun renderForOcr(file: File, pages: List<Int>, read: suspend (Int, Int, Bitmap) -> Unit) =
        withRenderer(file) { renderer ->
            for ((index, pageIndex) in pages.withIndex()) {
                currentCoroutineContext().ensureActive()
                val bitmap = renderer.openPage(pageIndex).use { page ->
                    val scale = minOf(2200f / maxOf(page.width, page.height), 3.25f)
                    renderBitmap(page, (page.width * scale).roundToInt().coerceAtLeast(1),
                        (page.height * scale).roundToInt().coerceAtLeast(1), null, false)
                }
                try { read(index, pageIndex, bitmap) } finally { bitmap.recycle() }
            }
        }

    fun render(file: File, index: Int, width: Int, exportDpi: Int? = null): Bitmap = withPage(file, index) { page ->
        val ratio = page.width.toFloat() / page.height
        val requested = if (exportDpi == null) width.toFloat() else max(1600f, page.width * exportDpi / 72f)
        val pixelLimit = if (exportDpi == null) 8_000_000.0 else 28_000_000.0
        val w = minOf(requested, sqrt(pixelLimit * ratio).toFloat()).roundToInt().coerceAtLeast(1)
        val h = (w / ratio).roundToInt().coerceAtLeast(1)
        renderBitmap(page, w, h, null, exportDpi != null)
    }

    internal fun renderDetail(file: File, index: Int, fullWidth: Int, offset: Int, regionWidth: Int): Bitmap =
        withPage(file, index) { page ->
            val fullHeight = fullWidth.toFloat() * page.height / page.width
            val sample = minOf(1f, sqrt(7_500_000.0 / (regionWidth * fullHeight)).toFloat())
            val matrix = android.graphics.Matrix().apply {
                val scale = fullWidth * sample / page.width
                setScale(scale, scale)
                postTranslate(-offset * sample, 0f)
            }
            renderBitmap(page, (regionWidth * sample).roundToInt().coerceAtLeast(1),
                (fullHeight * sample).roundToInt().coerceAtLeast(1), matrix, false)
        }

    private fun renderBitmap(
        page: PdfRenderer.Page, width: Int, height: Int, transform: android.graphics.Matrix?, export: Boolean
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        try {
            page.render(bitmap, null, transform, if (export) PdfRenderer.Page.RENDER_MODE_FOR_PRINT else PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    internal data class PdfPoint(val x: Float, val y: Float)

    internal fun displayed(page: PDPage, x: Float, y: Float): PdfPoint {
        val crop = page.cropBox
        return when (rotation(page)) {
            90 -> PdfPoint(y / crop.height, x / crop.width)
            180 -> PdfPoint(1f - x / crop.width, y / crop.height)
            270 -> PdfPoint(1f - y / crop.height, 1f - x / crop.width)
            else -> PdfPoint(x / crop.width, 1f - y / crop.height)
        }
    }
    internal fun pdfPoint(page: PDPage, x: Float, y: Float): PdfPoint {
        val crop = page.cropBox
        val local = when (rotation(page)) {
            90 -> PdfPoint(y * crop.width, x * crop.height)
            180 -> PdfPoint((1f - x) * crop.width, y * crop.height)
            270 -> PdfPoint((1f - y) * crop.width, (1f - x) * crop.height)
            else -> PdfPoint(x * crop.width, (1f - y) * crop.height)
        }
        return PdfPoint(local.x + crop.lowerLeftX, local.y + crop.lowerLeftY)
    }
    private fun glyphBox(page: PDPage, text: TextPosition): Box {
        val matrix = text.textMatrix
        val x = matrix.translateX
        val y = matrix.translateY
        val upX = matrix.shearX
        val upY = matrix.scaleY
        val length = hypot(upX, upY).coerceAtLeast(0.001f)
        val h = text.heightDir.coerceAtLeast(1f)
        val dx = upX / length * h
        val dy = upY / length * h
        var ex = text.endX
        var ey = text.endY
        if (hypot(ex - x, ey - y) < .1f) {
            val width = text.widthDirAdj.coerceAtLeast(1f)
            ex = x + upY / length * width
            ey = y - upX / length * width
        }
        val corners = listOf(
            displayed(page, x - dx * .12f, y - dy * .12f),
            displayed(page, ex - dx * .12f, ey - dy * .12f),
            displayed(page, x + dx, y + dy),
            displayed(page, ex + dx, ey + dy)
        )
        return Box(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
    }
    private class PositionStripper(
        private val beforePage: (() -> Unit)? = null,
        private val consume: ((Int, PageText) -> Unit)? = null
    ) : PDFTextStripper() {
        val results = linkedMapOf<Int, PageText>()
        private val content = StringBuilder()
        private val glyphs = arrayListOf<Glyph>()
        private lateinit var page: PDPage
        private var line = 0
        init { sortByPosition = true }
        override fun startPage(page: PDPage) {
            beforePage?.invoke()
            this.page = page
            content.clear()
            glyphs.clear()
            line = 0
        }
        override fun writeString(value: String, positions: MutableList<TextPosition>) {
            for (position in positions) {
                val start = content.length
                content.append(position.unicode)
                val box = glyphBox(page, position)
                if (box.valid() && start < content.length) glyphs.add(Glyph(start, content.length, line, box))
            }
        }
        override fun writeWordSeparator() { content.append(' ') }
        override fun writeLineSeparator() { content.append('\n'); line++ }
        override fun endPage(page: PDPage) {
            val index = currentPageNo - 1
            val pageText = PageText(content.toString(), glyphs.toList())
            if (consume == null) results[index] = pageText else consume.invoke(index, pageText)
        }
    }

    fun text(file: File, index: Int): PageText = open(file).use { text(it, index) }
    private fun text(pdf: PDDocument, index: Int): PageText {
        val stripper = PositionStripper()
        stripper.startPage = index + 1
        stripper.endPage = index + 1
        stripper.getText(pdf)
        return stripper.results[index] ?: PageText("", emptyList())
    }
    suspend fun search(
        file: File,
        needle: String,
        onPageHits: (List<Selection>) -> Unit = {}
    ): List<Selection> = open(file).use { pdf ->
        search(pdf, needle, onPageHits)
    }

    internal suspend fun search(
        pdf: PDDocument,
        needle: String,
        onPageHits: (List<Selection>) -> Unit = {}
    ): List<Selection> {
        val pattern = PdfSearch.compilePattern(needle) ?: return emptyList()
        val hits = mutableListOf<Selection>()
        val coroutine = currentCoroutineContext()
        val stripper = PositionStripper(beforePage = { coroutine.ensureActive() }) { index, pageText ->
            coroutine.ensureActive()
            val pageHits = PdfSearch.findMatches(index, pageText, pattern)
            if (pageHits.isNotEmpty()) {
                hits.addAll(pageHits)
                onPageHits(pageHits)
            }
        }
        stripper.getText(pdf)
        return hits
    }

    suspend fun selectAll(file: File): List<Selection> = open(file).use { pdf ->
        val coroutine = currentCoroutineContext()
        val result = mutableListOf<Selection>()
        val stripper = PositionStripper(beforePage = { coroutine.ensureActive() }) { index, pageText ->
            coroutine.ensureActive()
            pageText.select(index, 0, pageText.text.length)?.let(result::add)
        }
        stripper.getText(pdf)
        result
    }

    fun edit(source: File, destination: File, owner: String, annotations: List<Annotation>,
             fields: Map<String, List<String>>, flatten: Boolean) {
        open(source).use { pdf ->
            removeOwnedAnnotations(pdf, owner)
            val form = pdf.documentCatalog.acroForm
            if (form != null) {
                if (fields.isNotEmpty()) form.needAppearances = false
                for ((name, values) in fields) {
                    val field = form.getField(name) as? PDTerminalField ?: continue
                    if (field(field).readOnly) continue
                    val value = values.firstOrNull().orEmpty()
                    when (field) {
                        is PDCheckBox -> if (value == "Off" || value.isEmpty()) field.unCheck() else field.check()
                        is PDChoice -> if (field.isMultiSelect) field.setValue(values) else field.setValue(value)
                        is PDTextField, is PDRadioButton -> field.setValue(value)
                    }
                }
                if (flatten) form.flatten(form.fieldTree.filterIsInstance<PDTerminalField>(), true)
            }
            for (annotation in annotations) {
                if (annotation.page !in 0 until pdf.numberOfPages) continue
                val page = pdf.getPage(annotation.page)
                val boxes = annotation.boxes().filter(Box::valid)
                val strokes = if (annotation.kind == "ink" || annotation.kind == "signature") annotation.strokes() else emptyList()
                if (boxes.isEmpty() && strokes.isEmpty()) continue
                val rgb = floatArrayOf(Color.red(annotation.color) / 255f, Color.green(annotation.color) / 255f, Color.blue(annotation.color) / 255f)
                val pdfColor = PDColor(rgb, PDDeviceRGB.INSTANCE)
                val result = when (annotation.kind) {
                    "note" -> PDAnnotationText().apply {
                        name = PDAnnotationText.NAME_COMMENT
                        rectangle = rect(page, boxes.first())
                        color = pdfColor
                        contents = annotation.text
                        constructAppearances(pdf)
                    }
                    "text" -> freeText(pdf, page, boxes.first(), annotation)
                    "ink", "signature" -> PDAnnotationMarkup().apply {
                        val dimensions = size(page)
                        cosObject.setName(COSName.SUBTYPE, "Ink")
                        rectangle = rect(page, strokeBounds(strokes, annotation.size / dimensions.width, annotation.size / dimensions.height))
                        color = pdfColor
                        borderStyle = PDBorderStyleDictionary().apply { width = annotation.size }
                        inkList = strokes.map { stroke ->
                            stroke.flatMap { point -> pdfPoint(page, point.x, point.y).let { listOf(it.x, it.y) } }.toFloatArray()
                        }.toTypedArray()
                        contents = if (annotation.kind == "signature") "Firma manuscrita" else "Dibujo"
                        constructAppearances(pdf)
                    }
                    else -> {
                        val subtype = when (annotation.kind) {
                            "underline" -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
                            "strike" -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
                            else -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
                        }
                        PDAnnotationTextMarkup(subtype).apply {
                            quadPoints = boxes.flatMap { box ->
                                listOf(pdfPoint(page, box.left, box.top), pdfPoint(page, box.right, box.top),
                                    pdfPoint(page, box.left, box.bottom), pdfPoint(page, box.right, box.bottom))
                                    .flatMap { listOf(it.x, it.y) }
                            }.toFloatArray()
                            rectangle = rect(page, boxes.reduce(Box::union))
                            color = pdfColor
                            constantOpacity = if (annotation.kind == "highlight") .40f else 1f
                            constructAppearances(pdf)
                        }
                    }
                }
                result.cosObject.setString(annotationOwner, owner)
                result.annotationName = annotation.id
                result.isPrinted = true
                result.page = page
                page.annotations.add(result)
            }
            pdf.save(destination)
        }
    }

    private fun rect(page: PDPage, box: Box): PDRectangle {
        val first = pdfPoint(page, box.left, box.top)
        val last = pdfPoint(page, box.right, box.bottom)
        return PDRectangle(minOf(first.x, last.x), minOf(first.y, last.y), abs(first.x - last.x), abs(first.y - last.y))
    }

    private fun freeText(pdf: PDDocument, page: PDPage, box: Box, note: Annotation): PDAnnotationMarkup {
        val dimensions = size(page)
        val width = (box.width * dimensions.width).coerceAtLeast(1f)
        val height = (box.height * dimensions.height).coerceAtLeast(1f)
        val scale = 2f
        val bitmap = Bitmap.createBitmap(ceil(width * scale).toInt().coerceIn(1, 4096), ceil(height * scale).toInt().coerceIn(1, 4096), Bitmap.Config.ARGB_8888)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = note.color; textSize = note.size * scale }
        val layout = StaticLayout.Builder.obtain(note.text, 0, note.text.length, paint, bitmap.width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        layout.draw(Canvas(bitmap))
        val bounds = rect(page, box)
        val streamAppearance = PDAppearanceStream(pdf).apply {
            resources = PDResources()
            bBox = PDRectangle(bounds.width, bounds.height)
        }
        try {
            val img = LosslessFactory.createFromImage(pdf, bitmap)
            PDPageContentStream(pdf, streamAppearance).use { stream ->
                val matrix = when (rotation(page)) {
                    90 -> Matrix(0f, width, -height, 0f, height, 0f)
                    180 -> Matrix(-width, 0f, 0f, -height, width, height)
                    270 -> Matrix(0f, -width, height, 0f, 0f, width)
                    else -> Matrix(width, 0f, 0f, height, 0f, 0f)
                }
                stream.drawImage(img, matrix)
            }
        } finally {
            bitmap.recycle()
        }
        return PDAnnotationMarkup().apply {
            cosObject.setName(COSName.SUBTYPE, "FreeText")
            contents = note.text
            defaultAppearance = "/Helv ${note.size} Tf"
            rectangle = bounds
            this.appearance = PDAppearanceDictionary().apply { setNormalAppearance(streamAppearance) }
        }
    }

    suspend fun tools(files: List<File>, output: File, selected: Set<Int>, rotations: Map<Int, Int>, order: List<Int>, mode: ToolMode): Int {
        if (mode == ToolMode.MERGE) {
            require(files.size >= 2) { "Elige al menos dos PDF." }
            val merger = PDFMergerUtility()
            merger.destinationFileName = output.path
            for (file in files) {
                currentCoroutineContext().ensureActive()
                merger.addSource(file)
            }
            merger.mergeDocuments(MemoryUsageSetting.setupMixed(24L * 1024 * 1024))
            return open(output).use { it.numberOfPages }
        }
        return open(files.single()).use { pdf ->
            if (mode == ToolMode.EXTRACT) {
                require(selected.isNotEmpty()) { "Selecciona al menos una página." }
                PDDocument().use { extracted ->
                    for (index in selected.sorted()) {
                        currentCoroutineContext().ensureActive()
                        val page = pdf.getPage(index)
                        val imported = extracted.importPage(page)
                        imported.resources = page.resources
                    }
                    extracted.save(output)
                    extracted.numberOfPages
                }
            } else {
                if (mode == ToolMode.REORDER) PdfPages.reorder(pdf, order)
                if (mode == ToolMode.DELETE) PdfPages.delete(pdf, selected)
                for ((page, amount) in rotations) {
                    val target = pdf.getPage(page)
                    target.rotation = Math.floorMod(target.rotation + amount, 360)
                }
                pdf.save(output)
                pdf.numberOfPages
            }
        }
    }
}

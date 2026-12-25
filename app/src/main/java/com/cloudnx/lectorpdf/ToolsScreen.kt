package com.cloudnx.lectorpdf

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs

private fun ToolMode.icon(): ImageVector = when (this) {
    ToolMode.MERGE -> Icons.Default.MergeType
    ToolMode.EXTRACT -> Icons.Default.CallSplit
    ToolMode.ROTATE -> Icons.Default.RotateRight
    ToolMode.DELETE -> Icons.Default.DeleteOutline
    ToolMode.REORDER -> Icons.Default.Reorder
    ToolMode.SPLIT -> Icons.Default.ContentCut
    ToolMode.OCR -> Icons.Default.DocumentScanner
    ToolMode.PRINT -> Icons.Default.Print
    ToolMode.COMPRESS -> Icons.Default.Compress
    ToolMode.PDF_TO_IMAGE -> Icons.Default.Image
    ToolMode.IMAGE_TO_PDF -> Icons.Default.PictureAsPdf
}

@Composable
fun ToolActions(open: (ToolMode) -> Unit) {
    SectionCard {
        ToolMode.entries.forEachIndexed { index, mode ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val detail = when (mode) {
                ToolMode.MERGE -> "Combina documentos en el orden que elijas."
                ToolMode.EXTRACT -> "Crea un PDF con las páginas seleccionadas."
                ToolMode.ROTATE -> "Cambia la orientación de una o varias páginas."
                ToolMode.DELETE -> "Quita páginas seleccionadas de una copia."
                ToolMode.REORDER -> "Cambia el orden de las páginas con las flechas."
                ToolMode.SPLIT -> "Divide un documento en varios PDF dentro de un ZIP."
                ToolMode.OCR -> "Añade texto seleccionable a páginas escaneadas. Funciona sin conexión."
                ToolMode.PRINT -> "Envía el documento al servicio de impresión de Android."
                ToolMode.COMPRESS -> "Reduce imágenes en una copia y conserva el texto."
                ToolMode.PDF_TO_IMAGE -> "Convierte páginas a PNG o JPG."
                ToolMode.IMAGE_TO_PDF -> "Crea un PDF con una imagen por página."
            }
            ActionRow(mode.icon(), mode.label, detail) { open(mode) }
        }
    }
}

@Composable
fun ToolsScreen(model: LectorViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by model.tool.collectAsStateWithLifecycle()
    val mode = state.mode
    var range by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) model.inputs(getUris(data), data.flags)
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.runTool(uri)
    }

    var partLength by remember(mode, state.files) { mutableStateOf("1") }
    val latestPartLength by rememberUpdatedState(partLength.toIntOrNull())
    val archive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) latestPartLength?.let { model.splitPdf(uri, it) }
    }

    Column(Modifier.fillMaxSize()) {
        TopHeading(mode?.label ?: "Herramientas", model::back)
        if (mode == null) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionLabel("Editar PDF")
                ToolActions(model::changeTool)
            }
        } else if (mode == ToolMode.PRINT) {
            SimplePdfTool(state, { open.launch(pdfPicker()) }, "Imprimir") {
                model.preparePrint { printPdf(context, model, it) }
            }
        } else if (mode == ToolMode.COMPRESS) {
            SimplePdfTool(state, { open.launch(pdfPicker()) }, "Guardar copia comprimida") { create.launch(mode.filename) }
        } else if (mode == ToolMode.SPLIT) {
            val count = state.files.singleOrNull()?.sizes?.size ?: 0
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FilledTonalButton(onClick = { open.launch(pdfPicker()) }) { Text(if (count == 0) "Elegir PDF" else "Cambiar PDF") }
                state.files.singleOrNull()?.let { Text(it.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (count > 1) {
                    val length = partLength.toIntOrNull()?.takeIf { it in 1 until count }
                    OutlinedTextField(partLength, { partLength = it }, label = { Text("Páginas por archivo") },
                        supportingText = { Text(length?.let { "${1 + (count - 1) / it} archivos PDF en el ZIP" } ?: "Usa un número de 1 a ${count - 1}.") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, isError = length == null)
                    Button(onClick = { archive.launch(mode.filename) }, enabled = length != null) { Text("Guardar ZIP") }
                } else if (count == 1) Text("Elige un documento con al menos dos páginas.")
            }
        } else if (mode == ToolMode.PDF_TO_IMAGE) {
            PdfToImages(model, state) { open.launch(pdfPicker()) }
        } else if (mode == ToolMode.IMAGE_TO_PDF) {
            ImagesToPdf(model, state) { create.launch(mode.filename) }
        } else {
            val merged = mode == ToolMode.MERGE
            val pages = state.files.sumOf { it.sizes.size }
            val ready = when (mode) {
                ToolMode.MERGE -> state.files.size >= 2
                ToolMode.EXTRACT, ToolMode.OCR -> state.selected.isNotEmpty()
                ToolMode.ROTATE -> state.rotations.isNotEmpty()
                ToolMode.DELETE -> state.selected.isNotEmpty() && state.selected.size < pages
                ToolMode.REORDER -> state.order.withIndex().any { (index, page) -> page != index }
                else -> false
            }
            val outputPages = when (mode) {
                ToolMode.EXTRACT -> state.selected.size
                ToolMode.DELETE -> pages - state.selected.size
                else -> pages
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { open.launch(pdfPicker(merged)) }) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(if (merged && state.files.isNotEmpty()) "Añadir PDF" else if (merged) "Elegir PDF" else if (pages == 0) "Elegir PDF" else "Cambiar PDF")
                }
                if (pages > 0) Text(if (merged) "$pages páginas en total" else "$pages páginas",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (state.files.isEmpty()) {
                Column(Modifier.weight(1f).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (merged) "Elige dos o más documentos." else "Elige un documento para ver sus páginas.")
                }
            } else if (merged) {
                Text("Mantén pulsado el asa y arrastra para cambiar el orden.", Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(state.files, key = { _, file -> file.source.uri }) { index, file ->
                        MergeRow(model, file, index, state.files.size)
                    }
                }
            } else if (mode == ToolMode.REORDER) {
                val input = state.files.single()
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(state.order, key = { _, page -> page }) { index, page ->
                        SectionCard {
                            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Thumbnail(input.source.file.path to page, Modifier.width(44.dp).height(54.dp)) { model.repository.toolThumb(input, page) }
                                Text("Página ${page + 1}", Modifier.weight(1f))
                                IconButton(onClick = { model.moveToolPage(index, index - 1) }, enabled = index > 0) {
                                    Icon(Icons.Default.KeyboardArrowUp, "Mover página ${page + 1} arriba")
                                }
                                IconButton(onClick = { model.moveToolPage(index, index + 1) }, enabled = index < state.order.lastIndex) {
                                    Icon(Icons.Default.KeyboardArrowDown, "Mover página ${page + 1} abajo")
                                }
                            }
                        }
                    }
                }
            } else {
                val input = state.files.single()
                Text(input.source.name, Modifier.padding(horizontal = 18.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { model.selectPages((0 until pages).toSet()) }, label = { Text("Todas") },
                        leadingIcon = { Icon(Icons.Default.SelectAll, null, Modifier.size(17.dp)) })
                    AssistChip(onClick = { model.selectPages(emptySet()) }, label = { Text("Ninguna") })
                    if (mode in setOf(ToolMode.EXTRACT, ToolMode.DELETE, ToolMode.OCR)) AssistChip(onClick = { range = true }, label = { Text("Introducir rango") },
                        leadingIcon = { Icon(Icons.Default.Numbers, null, Modifier.size(17.dp)) })
                }
                if (mode == ToolMode.ROTATE) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((angle, icon, label) in listOf(Triple(-90, Icons.Default.RotateLeft, "−90°"),
                            Triple(90, Icons.Default.RotateRight, "+90°"), Triple(180, Icons.Default.Sync, "180°"))) {
                            OutlinedButton(onClick = { model.rotatePages(angle) }, enabled = state.selected.isNotEmpty()) {
                                Icon(icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(label)
                            }
                        }
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(105.dp), Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(pages) { page ->
                        val chosen = page in state.selected
                        Surface(shape = MaterialTheme.shapes.medium,
                            color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable {
                                model.selectPages(if (chosen) state.selected - page else state.selected + page)
                            }) {
                            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Thumbnail(input.source.file.path to page, Modifier.fillMaxWidth().height(108.dp), state.rotations[page] ?: 0) {
                                    model.repository.toolThumb(input, page)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (chosen) Icon(Icons.Default.CheckCircle, "Seleccionada", Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary)
                                    Text("Página ${page + 1}", Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (mode == ToolMode.ROTATE) "${state.rotations.size} giradas" else "$outputPages páginas",
                        Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { create.launch(mode.filename) }, enabled = ready) {
                        Icon(Icons.Default.SaveAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(if (mode == ToolMode.OCR) "Reconocer y guardar" else "Guardar PDF")
                    }
                }
            }
            if (range) {
                InputDialog("Seleccionar por rango", "Ejemplo 1-3,5", "", { range = false }, {
                    parseRange(it, pages)?.let(model::selectPages)
                }, KeyboardType.Text, { parseRange(it, pages) != null }, "Usa números de 1 a $pages.", "Seleccionar")
            }
        }
    }
}

@Composable
private fun SimplePdfTool(state: ToolState, choose: () -> Unit, label: String, run: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val input = state.files.singleOrNull()
        FilledTonalButton(onClick = choose) { Text(if (input == null) "Elegir PDF" else "Cambiar PDF") }
        if (input != null) {
            Text(input.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${input.sizes.size} páginas", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = run) { Text(label) }
        }
    }
}

@Composable
private fun MergeRow(model: LectorViewModel, file: ToolFile, index: Int, total: Int) {
    val currentIndex by rememberUpdatedState(index)
    val currentTotal by rememberUpdatedState(total)
    var size by remember { mutableIntStateOf(78) }
    var dragging by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    SectionCard {
        Row(Modifier.fillMaxWidth().onSizeChanged { size = it.height }.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.DragHandle, "Mantén pulsado para reordenar",
                Modifier.size(40.dp).pointerInput(file.source.uri) {
                    var delta = 0f
                    var at = 0
                    detectDragGesturesAfterLongPress(onDragStart = {
                        dragging = true
                        at = currentIndex
                        delta = 0f
                    }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { change, drag ->
                        change.consume()
                        delta += drag.y
                        val threshold = size * .75f
                        if (abs(delta) > threshold) {
                            val direction = if (delta > 0) 1 else -1
                            val to = (at + direction).coerceIn(0, currentTotal - 1)
                            if (to != at) model.moveToolFile(at, to)
                            at = to
                            delta = 0f
                        }
                    }
                }, tint = if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Thumbnail(file.source.file.path, Modifier.width(41.dp).height(54.dp)) { model.repository.toolThumb(file, 0) }
            Column(Modifier.weight(1f)) {
                Text(file.source.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text("${file.sizes.size} páginas", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opciones de orden") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Mover arriba") }, enabled = index > 0,
                        onClick = { menu = false; model.moveToolFile(index, index - 1) })
                    DropdownMenuItem(text = { Text("Mover abajo") }, enabled = index < total - 1,
                        onClick = { menu = false; model.moveToolFile(index, index + 1) })
                    DropdownMenuItem(text = { Text("Quitar") }, onClick = { menu = false; model.removeToolFile(index) })
                }
            }
        }
    }
}

private fun parseRange(value: String, pages: Int): Set<Int>? {
    if (value.isBlank()) return null
    val selected = linkedSetOf<Int>()
    for (segment in value.split(',')) {
        val ends = segment.trim().split('-').map { it.trim().toIntOrNull() ?: return null }
        if (ends.size !in 1..2) return null
        val from = ends.first()
        val to = ends.last()
        if (from !in 1..pages || to !in from..pages) return null
        for (page in from..to) selected.add(page - 1)
    }
    return selected
}

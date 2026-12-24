package com.cloudnx.lectorpdf

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
        contentPadding = PaddingValues(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                RoundAction(Icons.Default.MoreHoriz, "Menú de biblioteca", { menu = true })
            }
            Text("Tu biblioteca", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold)
            Text("Continúa justo donde ibas.", Modifier.padding(top = 6.dp, bottom = 22.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            if (documents.isNotEmpty()) {
                TextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    shape = RoundedCornerShape(14.dp), placeholder = { Text("Buscar en tus PDF") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, "Borrar búsqueda") } }) else null,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent))
                FilterChip(onlyFavorites, { onlyFavorites = !onlyFavorites }, { Text("Favoritos") },
                    Modifier.padding(top = 12.dp),
                    leadingIcon = { Icon(if (onlyFavorites) Icons.Default.Star else Icons.Default.StarBorder, null) })
            }
            Text("¿Qué deseas hacer?", Modifier.padding(top = 28.dp, bottom = 14.dp),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuickAction(Icons.Default.FolderOpen, "Abrir PDF", Modifier.weight(1f), openPicker)
                QuickAction(Icons.Default.Star, "Favoritos", Modifier.weight(1f)) { onlyFavorites = true }
                QuickAction(Icons.Default.Schedule, "Recientes", Modifier.weight(1f)) { onlyFavorites = false; alphabetic = false }
                QuickAction(Icons.Default.SortByAlpha, "Por nombre", Modifier.weight(1f)) { onlyFavorites = false; alphabetic = true }
            }
        }
        if (!onlyFavorites && query.isBlank() && continueDocument != null) {
            item {
                Text("CONTINUAR LEYENDO", Modifier.padding(top = 32.dp, bottom = 14.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold)
                ContinueReading(continueDocument, model)
            }
        }
        if (!onlyFavorites && query.isBlank() && recent.size > 1 && !alphabetic) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 16.dp), verticalAlignment = Alignment.Bottom) {
                    Text("Recientes", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    Text("Ver todo", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    recent.drop(1).take(3).forEach { document ->
                        RecentCover(document, model, Modifier.weight(1f))
                    }
                    repeat((3 - recent.drop(1).take(3).size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (documents.isEmpty()) {
            item { EmptyLibraryCard(Modifier.padding(top = 28.dp)) }
        }
        if (sorted.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                    Text(if (query.isNotBlank()) "Resultados" else if (onlyFavorites) "Favoritos" else "Todos tus PDF", Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(if (alphabetic) "Nombre" else "Recientes", color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(sorted, key = { it.uri }) { document ->
                DocumentRow(document, model) { options = document }
            }
        } else if (query.isNotBlank() || onlyFavorites && documents.isNotEmpty()) {
            item { Text(if (query.isNotBlank()) "No se encontraron PDF con ese nombre." else "Todavía no tienes PDF favoritos.",
                Modifier.padding(vertical = 24.dp)) }
        }
    }

    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }) {
        Text("Biblioteca", Modifier.padding(start = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        ActionRow(Icons.Default.Schedule, "Ordenar por reciente") { menu = false; alphabetic = false }
        ActionRow(Icons.Default.SortByAlpha, "Ordenar por nombre") { menu = false; alphabetic = true }
        Spacer(Modifier.height(22.dp))
    }
    options?.let { document ->
        ModalBottomSheet(onDismissRequest = { options = null }) {
            Text(document.name, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp), maxLines = 2,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            ActionRow(Icons.Default.FolderOpen, "Abrir") { options = null; model.open(android.net.Uri.parse(document.uri)) }
            ActionRow(Icons.Default.Share, "Compartir") { options = null; share = document }
            ActionRow(Icons.Default.Edit, "Renombrar en la app") { options = null; rename = document }
            ActionRow(Icons.Default.Info, "Ver detalles") { options = null; details = document }
            if (document.recent) ActionRow(Icons.Default.RemoveCircleOutline, "Quitar de recientes") { options = null; model.hide(document) }
            Spacer(Modifier.height(22.dp))
        }
    }
    rename?.let { document ->
        InputDialog("Renombrar en la biblioteca", "Nombre visible", document.name, { rename = null },
            { model.rename(document, it) }, valid = { it.isNotBlank() && it.length <= 160 }, action = "Guardar")
    }
    details?.let { document ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text("Detalles del PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(document.name, fontWeight = FontWeight.SemiBold)
                    if (document.originalName != document.name) Text("Archivo original · ${document.originalName}")
                    Text("${pageCount(document.pages)} · ${readableBytes(document.bytes)}")
                    Text("Última apertura · ${readableDate(document.opened)}")
                    Text("Página ${document.page + 1} de ${document.pages}")
                }
            }, confirmButton = { TextButton(onClick = { details = null }) { Text("Cerrar") } })
    }
    share?.let { ShareSheet(model, it, null, 0, { share = null }) }
}


@Composable
private fun ContinueReading(document: Document, model: LectorViewModel) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    Row(Modifier.fillMaxWidth().clickable { model.open(android.net.Uri.parse(document.uri)) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Thumbnail(document.uri to document.bytes, Modifier.width(96.dp).height(138.dp)) { model.repository.thumbnail(document) }
        Column(Modifier.weight(1f)) {
            Text(document.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Página ${document.page + 1} de ${document.pages}", Modifier.padding(top = 7.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(4.dp),
                drawStopIndicator = {})
            Text("${(progress * 100).toInt()} % leído", Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Surface(Modifier.padding(top = 12.dp), shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text("Continuar  ›", Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RecentCover(document: Document, model: LectorViewModel, modifier: Modifier = Modifier) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    Column(modifier.clickable { model.open(android.net.Uri.parse(document.uri)) }) {
        Thumbnail(document.uri to document.bytes, Modifier.fillMaxWidth().height(150.dp)) { model.repository.thumbnail(document) }
        Text(document.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${readableDate(document.opened)} · ${(progress * 100).toInt()} %",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun DocumentRow(document: Document, model: LectorViewModel, options: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val open = { model.open(android.net.Uri.parse(document.uri)) }
    Column {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = { menu = true })
            .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Thumbnail(document.uri to document.bytes, Modifier.width(40.dp).height(54.dp)) { model.repository.thumbnail(document) }
            Column(Modifier.weight(1f)) {
                Text(document.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${pageCount(document.pages)} · ${readableBytes(document.bytes)} · Página ${document.page + 1}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            IconButton(onClick = { model.toggleFavorite(document) }) {
                Icon(if (document.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                    if (document.favorite) "Quitar de favoritos" else "Marcar como favorito")
            }
            IconButton(onClick = options) { Icon(Icons.Default.MoreVert, "Opciones de ${document.name}") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
    }
}

private fun pageCount(count: Int) = if (count == 1) "1 página" else "$count páginas"

@Composable
private fun DocumentCard(document: Document, model: LectorViewModel, showMenu: Boolean,
                         rename: () -> Unit, details: () -> Unit, share: () -> Unit) {
    val progress = if (document.pages <= 1) 1f else (document.page + 1).toFloat() / document.pages
    val open = { model.open(android.net.Uri.parse(document.uri)) }
    SectionCard {
        Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 15.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Thumbnail(document.uri to document.bytes, Modifier.width(42.dp).height(52.dp)) { model.repository.thumbnail(document) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(document.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${pageCount(document.pages)} · ${readableBytes(document.bytes)} · ${(progress * 100).toInt()} %",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(readableDate(document.opened), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (showMenu) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opciones de ${document.name}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Abrir") }, leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                                onClick = { menu = false; open() })
                            DropdownMenuItem(text = { Text("Compartir") }, leadingIcon = { Icon(Icons.Default.Share, null) },
                                onClick = { menu = false; share() })
                            DropdownMenuItem(text = { Text("Renombrar en la app") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = { menu = false; rename() })
                            DropdownMenuItem(text = { Text("Ver detalles") }, leadingIcon = { Icon(Icons.Default.Info, null) },
                                onClick = { menu = false; details() })
                            DropdownMenuItem(text = { Text("Quitar de recientes") }, enabled = document.recent, leadingIcon = { Icon(Icons.Default.RemoveCircleOutline, null) },
                                onClick = { menu = false; model.hide(document) })
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(5.dp), drawStopIndicator = {})
        }
    }
}

@Composable
private fun EmptyLibraryCard(modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                val inset = 1.dp.toPx()
                drawRoundRect(outline, topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset), cornerRadius = CornerRadius(30.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                IconBadge(Icons.Default.UploadFile, modifier = Modifier.padding(bottom = 3.dp))
                Text("Añade tu primer PDF", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Toca Abrir PDF para elegir un archivo de tu dispositivo.", textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun QuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, click: () -> Unit) {
    Column(modifier.clickable(onClick = click), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(Modifier.fillMaxWidth().height(72.dp), shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.primary) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(30.dp)) }
        }
        Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center, maxLines = 2)
    }
}

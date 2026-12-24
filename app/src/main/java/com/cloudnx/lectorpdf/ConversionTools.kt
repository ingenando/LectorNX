package com.cloudnx.lectorpdf

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
internal fun ColumnScope.PdfToImages(model: LectorViewModel, state: ToolState, open: () -> Unit) {
    val context = LocalContext.current
    var format by rememberSaveable { mutableStateOf(ImageFormat.PNG) }
    val input = state.files.singleOrNull()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.convertToImages(format)
        else model.notice("Concede permiso para guardar las imágenes.")
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = open) { Text(if (input == null) "Elegir PDF" else "Cambiar PDF") }
        if (input != null) Text(input.source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (input == null) {
        Text("Elige el PDF que quieres convertir.", Modifier.padding(horizontal = 16.dp))
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        for (option in ImageFormat.entries) {
            FilterChip(format == option, { format = option }, label = { Text(option.name) })
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = {
            model.selectPages(if (state.selected.size == input.sizes.size) emptySet() else input.sizes.indices.toSet())
        }) { Text(if (state.selected.size == input.sizes.size) "Quitar todas" else "Marcar todas") }
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        items(input.sizes.size, key = { it }) { index ->
            val checked = index in state.selected
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).toggleable(checked, role = Role.Checkbox) {
                model.selectPages(if (it) state.selected + index else state.selected - index)
            }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, onCheckedChange = null)
                Text("Página ${index + 1}", Modifier.padding(start = 12.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
        OutlinedButton(enabled = state.selected.isNotEmpty(), onClick = {
            if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else model.convertToImages(format)
        }) { Text("Guardar") }
        Spacer(Modifier.width(8.dp))
        Button(enabled = state.selected.isNotEmpty(), onClick = {
            model.convertToImages(format) { launchShare(context, model, it) }
        }) { Text("Compartir") }
    }
}

@Composable
internal fun ColumnScope.ImagesToPdf(model: LectorViewModel, state: ToolState, save: () -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) model.imageInputs(getUris(data), data.flags)
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = {
            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            })
        }) {
            Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (state.images.isEmpty()) "Elegir imágenes" else "Añadir imágenes")
        }
        Text("Cada imagen se guarda en una página del PDF.")
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(state.images, key = { _, image -> image.uri }) { index, image ->
            SectionCard {
                ListItem(headlineContent = { Text(image.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("Página ${index + 1}") },
                    leadingContent = { IconBadge(Icons.Default.Image) },
                    trailingContent = {
                        IconButton(onClick = { model.removeToolImage(index) }) { Icon(Icons.Default.Close, "Quitar imagen") }
                    }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
        OutlinedButton(onClick = save, enabled = state.images.isNotEmpty()) { Text("Guardar") }
        Spacer(Modifier.width(8.dp))
        Button(enabled = state.images.isNotEmpty(), onClick = {
            model.shareConvertedPdf { launchShare(context, model, it) }
        }) {
            Icon(Icons.Default.PictureAsPdf, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Compartir PDF")
        }
    }
}

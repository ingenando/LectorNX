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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

@Composable
internal fun ColumnScope.PdfToImages(model: LectorViewModel, state: ToolState, open: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var format by rememberSaveable { mutableStateOf(ImageFormat.PNG) }
    val input = state.files.singleOrNull()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.convertToImages(format)
        else model.notice(resources.getString(R.string.tool_pdf_to_img_permission))
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
    ) {
        FilledTonalButton(onClick = open) {
            Text(stringResource(if (input == null) R.string.tool_choose_pdf else R.string.tool_change_pdf))
        }
        if (input != null) Text(input.source.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (input == null) {
        Text(stringResource(R.string.tool_pdf_to_img_empty), Modifier.padding(horizontal = LectorSpacing.lg))
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (option in ImageFormat.entries) {
            FilterChip(format == option, { format = option }, label = { Text(option.name) })
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = {
            model.selectPages(if (state.selected.size == input.sizes.size) emptySet() else input.sizes.indices.toSet())
        }) {
            Text(
                stringResource(
                    if (state.selected.size == input.sizes.size) R.string.tool_pdf_to_img_uncheck_all
                    else R.string.tool_pdf_to_img_check_all
                )
            )
        }
    }
    LazyColumn(Modifier.weight(1f).padding(horizontal = LectorSpacing.lg)) {
        items(input.sizes.size, key = { it }) { index ->
            val checked = index in state.selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LectorSpacing.minTouchTarget)
                    .toggleable(checked, role = Role.Checkbox) {
                        model.selectPages(if (it) state.selected + index else state.selected - index)
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked, onCheckedChange = null)
                Text(stringResource(R.string.common_page_number, index + 1), Modifier.padding(start = LectorSpacing.md))
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(enabled = state.selected.isNotEmpty(), onClick = {
                model.convertToImages(format) { launchShare(context, model, it) }
            }) { Text(stringResource(R.string.common_share)) }
            Button(enabled = state.selected.isNotEmpty(), onClick = {
                if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else model.convertToImages(format)
            }) { Text(stringResource(R.string.common_save)) }
        }
    }
}

@Composable
internal fun ColumnScope.ImagesToPdf(model: LectorViewModel, state: ToolState, save: () -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) model.imageInputs(getUris(data), data.flags)
    }
    Column(Modifier.padding(LectorSpacing.lg), verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
        FilledTonalButton(onClick = {
            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            })
        }) {
            Icon(Icons.Default.FolderOpen, null, Modifier.size(LectorSpacing.iconSizeSm))
            Spacer(Modifier.width(LectorSpacing.sm))
            Text(stringResource(if (state.images.isEmpty()) R.string.tool_img_to_pdf_choose else R.string.tool_img_to_pdf_add))
        }
        Text(stringResource(R.string.tool_img_to_pdf_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyColumn(
        modifier = Modifier.weight(1f).padding(horizontal = LectorSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        itemsIndexed(state.images, key = { _, image -> image.uri }) { index, image ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = state.images.size),
                colors = ListItemDefaults.segmentedColors(),
                leadingContent = { IconBadge(Icons.Default.Image) },
                supportingContent = { Text(stringResource(R.string.common_page_number, index + 1)) },
                trailingContent = {
                    IconButton(onClick = { model.removeToolImage(index) }) {
                        Icon(Icons.Default.Close, stringResource(R.string.tool_img_to_pdf_remove_cd))
                    }
                }
            ) {
                Text(image.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(enabled = state.images.isNotEmpty(), onClick = {
                model.shareConvertedPdf { launchShare(context, model, it) }
            }) {
                Text(stringResource(R.string.tool_img_to_pdf_share))
            }
            Button(onClick = save, enabled = state.images.isNotEmpty()) {
                Icon(Icons.Default.PictureAsPdf, null, Modifier.size(LectorSpacing.iconSizeSm))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(stringResource(R.string.tool_save_pdf))
            }
        }
    }
}

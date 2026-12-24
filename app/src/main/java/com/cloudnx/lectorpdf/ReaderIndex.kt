@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ReaderIndex(model: LectorViewModel, session: ReaderSession, current: Int, dismiss: () -> Unit, jump: (PdfLocation) -> Unit) {
    val outline = session.info.outline
    var chapters by rememberSaveable { mutableStateOf(outline.isNotEmpty()) }
    val grid = rememberLazyGridState((current - 2).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = dismiss) {
        Text(if (outline.isEmpty()) "Miniaturas" else "Índice y miniaturas",
            Modifier.padding(start = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
        if (outline.isNotEmpty()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SegmentedButton(chapters, { chapters = true }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Capítulos") }
                SegmentedButton(!chapters, { chapters = false }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Miniaturas") }
            }
        }
        if (chapters && outline.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                items(outline) { chapter ->
                    Box(Modifier.padding(start = (chapter.level.coerceAtMost(5) * 12).dp)) {
                        ActionRow(Icons.Default.List, chapter.title.ifBlank { "Página ${chapter.location.page + 1}" },
                            "Página ${chapter.location.page + 1}") { jump(chapter.location) }
                    }
                }
            }
        } else {
            LazyVerticalGrid(GridCells.Adaptive(88.dp), Modifier.fillMaxWidth().heightIn(max = 440.dp), state = grid,
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(session.info.sizes.size, key = { it }) { page ->
                    val selected = page == current
                    Surface(shape = MaterialTheme.shapes.small,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.selectable(selected, role = Role.Button) { jump(PdfLocation(page)) }) {
                        Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Thumbnail(session.source.file to page, Modifier.fillMaxWidth().height(98.dp)) {
                                model.repository.readerThumb(session, page)
                            }
                            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (selected) Icon(Icons.Default.Check, "Página actual", Modifier.size(14.dp))
                                Text("Página ${page + 1}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

@Composable
internal fun ReaderIndex(
    model: LectorViewModel,
    session: ReaderSession,
    current: Int,
    dismiss: () -> Unit,
    jump: (PdfLocation) -> Unit
) {
    val outline = session.info.outline
    var chapters by rememberSaveable { mutableStateOf(outline.isNotEmpty()) }
    val grid = rememberLazyGridState((current - 2).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = dismiss) {
        Text(
            text = stringResource(if (outline.isEmpty()) R.string.index_thumbnails_only else R.string.reader_action_index),
            modifier = Modifier.padding(start = LectorSpacing.xxl, bottom = LectorSpacing.sm),
            style = MaterialTheme.typography.headlineSmallEmphasized
        )
        if (outline.isNotEmpty()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg)) {
                SegmentedButton(chapters, { chapters = true }, SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text(stringResource(R.string.index_chapters))
                }
                SegmentedButton(!chapters, { chapters = false }, SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text(stringResource(R.string.index_thumbnails_only))
                }
            }
        }
        if (chapters && outline.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), contentPadding = PaddingValues(bottom = LectorSpacing.xl)) {
                items(outline) { chapter ->
                    val pageLabel = stringResource(R.string.common_page_number, chapter.location.page + 1)
                    Box(Modifier.padding(start = (chapter.level.coerceAtMost(5) * 12).dp)) {
                        ActionRow(Icons.AutoMirrored.Filled.List, chapter.title.ifBlank { pageLabel }, pageLabel) {
                            jump(chapter.location)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(88.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                state = grid,
                contentPadding = PaddingValues(
                    start = LectorSpacing.lg,
                    top = LectorSpacing.md,
                    end = LectorSpacing.lg,
                    bottom = LectorSpacing.xl
                ),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                items(session.info.sizes.size, key = { it }) { page ->
                    val selected = page == current
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.selectable(selected, role = Role.Button) { jump(PdfLocation(page)) }
                    ) {
                        Column(Modifier.padding(LectorSpacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                            Thumbnail(session.source.file to page, Modifier.fillMaxWidth().height(96.dp)) {
                                model.repository.readerThumb(session, page)
                            }
                            Row(
                                modifier = Modifier.padding(top = LectorSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                            ) {
                                if (selected) Icon(Icons.Default.Check, stringResource(R.string.index_current_page_cd), Modifier.size(16.dp))
                                Text(stringResource(R.string.common_page_number, page + 1), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

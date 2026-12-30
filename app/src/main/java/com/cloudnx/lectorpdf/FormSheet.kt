@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing

@Composable
fun FormSheet(
    fields: List<FormField>,
    values: Map<String, List<String>>,
    change: (String, List<String>) -> Unit,
    dismiss: () -> Unit,
    save: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.form_title),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = save) {
                Icon(Icons.Default.SaveAlt, null, Modifier.size(20.dp))
                Spacer(Modifier.width(LectorSpacing.sm))
                Text(stringResource(R.string.form_save_button))
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).imePadding(),
            contentPadding = PaddingValues(
                start = LectorSpacing.lg,
                end = LectorSpacing.lg,
                top = LectorSpacing.md,
                bottom = LectorSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
        ) {
            items(fields, key = FormField::name) { field ->
                val fieldValue = values[field.name] ?: field.values
                FormControl(field, fieldValue) { change(field.name, it) }
            }
        }
    }
}

@Composable
private fun FormControl(field: FormField, values: List<String>, change: (List<String>) -> Unit) {
    val current = values.firstOrNull().orEmpty()
    SectionCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LectorSpacing.xs)) {
                Text(
                    text = field.label,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    modifier = Modifier.weight(1f)
                )
                if (field.readOnly) {
                    Icon(Icons.Default.Lock, null, Modifier.size(16.dp))
                    Text(stringResource(R.string.form_read_only), style = MaterialTheme.typography.labelSmall)
                }
            }
            when (field.kind) {
                FieldType.TEXT, FieldType.MULTILINE -> OutlinedTextField(
                    value = current,
                    onValueChange = { if (field.maxLength <= 0 || it.length <= field.maxLength) change(listOf(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = field.readOnly,
                    singleLine = field.kind == FieldType.TEXT,
                    minLines = if (field.kind == FieldType.MULTILINE) 3 else 1,
                    label = { Text(stringResource(R.string.form_value_label)) }
                )
                FieldType.CHECK -> {
                    val checked = current.isNotBlank() && !current.equals("Off", true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LectorSpacing.minTouchTarget)
                            .toggleable(checked, enabled = !field.readOnly, role = Role.Checkbox) {
                                change(listOf(if (it) "On" else "Off"))
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked, onCheckedChange = null, enabled = !field.readOnly)
                        Text(
                            text = stringResource(if (checked) R.string.form_checked else R.string.form_unchecked),
                            modifier = Modifier.padding(start = LectorSpacing.md)
                        )
                    }
                }
                FieldType.RADIO -> for (item in field.options) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LectorSpacing.minTouchTarget)
                            .clickable(enabled = !field.readOnly, role = Role.RadioButton) { change(listOf(item.value)) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(item.value == current, onClick = null, enabled = !field.readOnly)
                        Text(item.label, Modifier.padding(start = LectorSpacing.md))
                    }
                }
                FieldType.CHOICE, FieldType.LIST -> if (field.multiple) {
                    for (item in field.options) {
                        val selected = item.value in values
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LectorSpacing.minTouchTarget)
                                .toggleable(selected, enabled = !field.readOnly, role = Role.Checkbox) {
                                    change(if (it) values + item.value else values - item.value)
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(selected, onCheckedChange = null, enabled = !field.readOnly)
                            Text(item.label, Modifier.padding(start = LectorSpacing.md))
                        }
                    }
                } else {
                    var open by remember { mutableStateOf(false) }
                    val label = field.options.firstOrNull { it.value == current }?.label ?: current
                    Box(Modifier.fillMaxWidth()) {
                        if (field.editableChoice) {
                            OutlinedTextField(
                                value = label,
                                onValueChange = { change(listOf(it)) },
                                modifier = Modifier.fillMaxWidth(),
                                readOnly = field.readOnly,
                                singleLine = true,
                                label = { Text(stringResource(R.string.form_value_label)) },
                                trailingIcon = {
                                    IconButton(onClick = { open = true }, enabled = !field.readOnly) {
                                        Icon(Icons.Default.ArrowDropDown, stringResource(R.string.form_see_options_cd))
                                    }
                                }
                            )
                        } else {
                            OutlinedButton(onClick = { open = true }, enabled = !field.readOnly) {
                                Text(label.ifBlank { stringResource(R.string.form_choose_option) })
                                Icon(Icons.Default.ArrowDropDown, null)
                            }
                        }
                        DropdownMenu(
                            expanded = open,
                            onDismissRequest = { open = false },
                            shape = MaterialTheme.shapes.large,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            tonalElevation = 3.dp,
                            shadowElevation = 6.dp
                        ) {
                            for (item in field.options) {
                                DropdownMenuItem(
                                    text = { Text(item.label) },
                                    onClick = { change(listOf(item.value)); open = false }
                                )
                            }
                        }
                    }
                }
                FieldType.OTHER -> Text(
                    text = current.ifBlank { stringResource(R.string.form_no_value) },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

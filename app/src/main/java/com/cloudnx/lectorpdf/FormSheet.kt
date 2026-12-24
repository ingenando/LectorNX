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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun FormSheet(fields: List<FormField>, values: Map<String, List<String>>, change: (String, List<String>) -> Unit,
              dismiss: () -> Unit, save: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Formulario", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Button(onClick = save) {
                Icon(Icons.Default.SaveAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Guardar formulario")
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).imePadding(),
            contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 12.dp, bottom = 25.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)) {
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
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(field.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                if (field.readOnly) {
                    Icon(Icons.Default.Lock, null, Modifier.size(15.dp))
                    Text("Solo lectura", style = MaterialTheme.typography.labelSmall)
                }
            }
            when (field.kind) {
                FieldType.TEXT, FieldType.MULTILINE -> OutlinedTextField(
                    current, {
                        if (field.maxLength <= 0 || it.length <= field.maxLength) change(listOf(it))
                    }, Modifier.fillMaxWidth(), readOnly = field.readOnly, singleLine = field.kind == FieldType.TEXT,
                    minLines = if (field.kind == FieldType.MULTILINE) 3 else 1,
                    label = { Text("Valor") })
                FieldType.CHECK -> {
                    val checked = current.isNotBlank() && !current.equals("Off", true)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = !field.readOnly, role = Role.Checkbox) {
                        change(listOf(if (it) "On" else "Off"))
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, onCheckedChange = null, enabled = !field.readOnly)
                        Text(if (checked) "Marcada" else "Sin marcar", Modifier.padding(start = 10.dp))
                    }
                }
                FieldType.RADIO -> for (item in field.options) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !field.readOnly, role = Role.RadioButton) {
                        change(listOf(item.value))
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(item.value == current, onClick = null, enabled = !field.readOnly)
                        Text(item.label, Modifier.padding(start = 10.dp))
                    }
                }
                FieldType.CHOICE, FieldType.LIST -> if (field.multiple) {
                    for (item in field.options) {
                        val selected = item.value in values
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(selected, enabled = !field.readOnly, role = Role.Checkbox) {
                            change(if (it) values + item.value else values - item.value)
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(selected, onCheckedChange = null, enabled = !field.readOnly)
                            Text(item.label, Modifier.padding(start = 10.dp))
                        }
                    }
                } else {
                    var open by remember { mutableStateOf(false) }
                    val label = field.options.firstOrNull { it.value == current }?.label ?: current
                    Box(Modifier.fillMaxWidth()) {
                        if (field.editableChoice) {
                            OutlinedTextField(label, { change(listOf(it)) }, Modifier.fillMaxWidth(), readOnly = field.readOnly, singleLine = true,
                                label = { Text("Valor") }, trailingIcon = {
                                    IconButton(onClick = { open = true }, enabled = !field.readOnly) {
                                        Icon(Icons.Default.ArrowDropDown, "Ver opciones")
                                    }
                                })
                        } else {
                            OutlinedButton(onClick = { open = true }, enabled = !field.readOnly) {
                                Text(label.ifBlank { "Elegir una opción" })
                                Icon(Icons.Default.ArrowDropDown, null)
                            }
                        }
                        DropdownMenu(open, { open = false }) {
                            for (item in field.options) DropdownMenuItem(text = { Text(item.label) },
                                onClick = { change(listOf(item.value)); open = false })
                        }
                    }
                }
                FieldType.OTHER -> Text(current.ifBlank { "Sin valor" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

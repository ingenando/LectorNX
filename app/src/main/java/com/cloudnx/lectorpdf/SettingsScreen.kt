package com.cloudnx.lectorpdf

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

private data class Release(val version: String, val date: String, val changes: List<String>)
private val releases = listOf(
    Release("1.3.11", "25 de diciembre de 2026", listOf(
        "Menú de selección de una sola fila deslizable para no tapar el texto.",
        "Pantalla completa oculta la hora, la batería y la barra de navegación.",
        "La navegación inferior flota sobre el contenido sin franja negra.",
        "La versión de pruebas de GitHub Actions ya se puede instalar."
    )),
    Release("1.3.7", "25 de diciembre de 2026", listOf(
        "Barras superior e inferior flotantes y translúcidas sobre la página.",
        "La página ya no se encoge ni aparece una franja negra al mostrar u ocultar controles.",
        "Control de página integrado en la píldora inferior."
    )),
    Release("1.1", "11 de diciembre de 2026", listOf(
        "Barra de lectura de una fila con selectores de color integrados.",
        "Selección con tiradores, vínculos activos, índice y miniaturas.",
        "Exportación de copias con anotaciones y envío de páginas en PNG.",
        "Configuración por secciones y navegación inferior.",
        "Conversión de PDF a PNG o JPG y de imágenes a PDF."
    )),
    Release("1.0", "7 de diciembre de 2026", listOf(
        "Biblioteca de PDF, recientes, marcadores y progreso de lectura.",
        "Búsqueda de texto, resaltado, subrayado, tachado y notas.",
        "Formularios PDF y exportación de copias con campos editables o aplanados.",
        "Compartir páginas PNG, guardar en la galería y enviar archivos PDF.",
        "Herramientas para unir, extraer y rotar páginas.",
        "Temas de lectura y opción de colores dinámicos Material You."
    ))
)

private enum class SettingsSection(val title: String, val description: String, val icon: ImageVector) {
    APPEARANCE("Apariencia", "Tema, Material You y tamaño del texto", Icons.Default.Palette),
    READING("Lectura", "Páginas, pantalla y brillo", Icons.Default.AutoStories),
    ANNOTATIONS("Anotaciones", "Colores y guardado automático", Icons.Default.BorderColor),
    IMAGES("Imágenes y almacenamiento", "Calidad, carpeta y caché", Icons.Default.Image),
    GENERAL("General", "Idioma y valores por defecto", Icons.Default.Tune),
    ABOUT("Acerca de", "Versión, cambios y privacidad", Icons.Default.Info)
}

@Composable
fun SettingsScreen(model: LectorViewModel, prefs: Preferences) {
    val cache by model.cache.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var restore by rememberSaveable { mutableStateOf(false) }
    val active = section
    val hubScroll = rememberScrollState()

    BackHandler(enabled = active != null && busy == null) { section = null }

    Column(Modifier.fillMaxSize()) {
        TopHeading(active?.title ?: "Configuración", back = {
            if (active == null) model.back() else section = null
        }, titleLines = 2)
        if (active == null) {
            Column(Modifier.fillMaxWidth().verticalScroll(hubScroll).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (item in SettingsSection.entries) {
                    SectionCard(outlined = false) {
                        SettingRow(item.icon, item.title, item.description, click = {
                            if (item == SettingsSection.IMAGES) model.refreshCache()
                            section = item
                        }) {
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        } else key(active) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
                SectionCard(outlined = false) {
                    when (active) {
                        SettingsSection.APPEARANCE -> {
                            val options = listOf(
                                Triple(Appearance.DARK, Icons.Default.DarkMode, "Gris oscuro en toda la app."),
                                Triple(Appearance.AMOLED, Icons.Default.Brightness2, "Fondo negro para pantallas OLED."),
                                Triple(Appearance.SEPIA, Icons.Default.WbTwilight, "Superficies de tono cálido."),
                                Triple(Appearance.LIGHT, Icons.Default.LightMode, "Gris claro en toda la app."),
                                Triple(Appearance.SYSTEM, Icons.Default.Devices, "Sigue el modo claro u oscuro del dispositivo.")
                            )
                            for ((item, icon, detail) in options) {
                                SelectedRow(icon, item.label, detail, item == prefs.appearance) { model.update { it.copy(appearance = item) } }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 18.dp))
                            if (Build.VERSION.SDK_INT >= 31) {
                                ToggleRow(Icons.Default.Wallpaper, "Material You", "Usa los colores del fondo de pantalla.", prefs.accent == Accent.DYNAMIC) { enabled ->
                                    model.update { it.copy(accent = if (enabled) Accent.DYNAMIC else Accent.BLUE) }
                                }
                            } else {
                                SettingRow(Icons.Default.Wallpaper, "Material You", "Disponible desde Android 12.")
                            }
                            ChooseRow(Icons.Default.Palette, "Color de acento", prefs.accent.label,
                                Accent.entries.filterNot { it == Accent.DYNAMIC }, { it.label }, prefs.accent) { value ->
                                model.update { it.copy(accent = value) }
                            }
                            ChooseRow(Icons.Default.DarkMode, "Tema de lectura del PDF", prefs.reading.label,
                                Reading.entries, { it.label }, prefs.reading) { value ->
                                model.update { it.copy(reading = value) }
                            }
                            SliderRow(Icons.Default.FormatSize, "Tamaño del texto", "${(prefs.textScale * 100).roundToInt()} %",
                                prefs.textScale, .85f..1.3f, 8) { value -> model.update { it.copy(textScale = value) } }
                        }
                        SettingsSection.READING -> {
                            val themes = listOf(
                                Triple(Reading.DAY, Icons.Default.LightMode, "Páginas con sus colores originales."),
                                Triple(Reading.SEPIA, Icons.Default.WbTwilight, "Tono cálido para la lectura."),
                                Triple(Reading.NIGHT, Icons.Default.DarkMode, "Páginas invertidas sobre fondo oscuro.")
                            )
                            for ((item, icon, detail) in themes) {
                                SelectedRow(icon, item.label, detail, prefs.reading == item) { model.update { it.copy(reading = item) } }
                            }
                            ToggleRow(Icons.Default.AutoStories, "Página única", "Desliza entre páginas de una en una.", prefs.single) {
                                model.update { old -> old.copy(single = it) }
                            }
                            ToggleRow(Icons.Default.ViewColumn, "Doble página en horizontal",
                                "Muestra dos páginas juntas al girar la pantalla.", prefs.twoPagesLandscape) {
                                model.update { old -> old.copy(twoPagesLandscape = it) }
                            }
                            ToggleRow(Icons.Default.ScreenLockPortrait, "Mantener pantalla encendida", "Mientras tengas un PDF abierto.", prefs.keepOn) {
                                model.update { old -> old.copy(keepOn = it) }
                            }
                            ToggleRow(Icons.Default.BrightnessMedium, "Brillo propio", "Ajusta el brillo del lector.", prefs.ownBrightness) {
                                model.update { old -> old.copy(ownBrightness = it) }
                            }
                            if (prefs.ownBrightness) SliderRow(Icons.Default.BrightnessHigh, "Nivel de brillo", "${(prefs.brightness * 100).roundToInt()} %",
                                prefs.brightness, .05f..1f) { value -> model.update { it.copy(brightness = value) } }
                            ToggleRow(Icons.Default.FormatListNumbered, "Indicador de página", "Muestra el número y el total de páginas.", prefs.indicator) {
                                model.update { old -> old.copy(indicator = it) }
                            }
                            ToggleRow(Icons.Default.Fullscreen, "Pantalla completa", "Oculta las barras del sistema en el lector.", prefs.fullscreen) {
                                model.update { old -> old.copy(fullscreen = it) }
                            }
                            ToggleRow(Icons.Default.ScreenRotation, "Bloquear rotación", "Mantiene la orientación al leer.", prefs.lockRotation) {
                                model.update { old -> old.copy(lockRotation = it) }
                            }
                        }
                        SettingsSection.ANNOTATIONS -> {
                            ChooseRow(Icons.Default.BorderColor, "Color de resaltado", prefs.highlight.label, MarkColor.entries, { it.label }, prefs.highlight) { value ->
                                model.update { it.copy(highlight = value) }
                            }
                            ChooseRow(Icons.Default.FormatUnderlined, "Color de subrayado", prefs.underline.label, MarkColor.entries, { it.label }, prefs.underline) { value ->
                                model.update { it.copy(underline = value) }
                            }
                            ToggleRow(Icons.Default.Save, "Guardar anotaciones automáticamente", "Conserva las anotaciones en la biblioteca.", prefs.autoSave) {
                                model.update { old -> old.copy(autoSave = it) }
                            }
                        }
                        SettingsSection.IMAGES -> {
                            ChooseRow(Icons.Default.HighQuality, "Calidad de imagen", if (prefs.dpi == 300) "Alta · 300 dpi" else "Media · 200 dpi",
                                listOf(300, 200), { if (it == 300) "Alta · 300 dpi" else "Media · 200 dpi" }, prefs.dpi) { value ->
                                model.update { it.copy(dpi = value) }
                            }
                            SettingRow(Icons.Default.Folder, "Carpeta de destino", "Imágenes/Lector NX")
                            ActionRow(Icons.Default.DeleteSweep, "Borrar caché de miniaturas", readableBytes(cache), model::clearCache)
                        }
                        SettingsSection.GENERAL -> {
                            SettingRow(Icons.Default.Language, "Idioma", "Español")
                            ActionRow(Icons.Default.RestartAlt, "Restaurar valores por defecto", "Restablece la configuración.") { restore = true }
                        }
                        SettingsSection.ABOUT -> {
                            Row(Modifier.padding(17.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.ic_lector), "Icono de Lector NX", Modifier.size(50.dp))
                                Column {
                                    Text("Lector NX", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text("Versión ${BuildConfig.VERSION_NAME} · Compilación ${BuildConfig.VERSION_CODE}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            Text("Historial de cambios por versión", Modifier.padding(start = 17.dp, top = 15.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (release in releases) {
                                var expanded by rememberSaveable(release.version) { mutableStateOf(false) }
                                SettingRow(Icons.Default.Update, "Versión ${release.version}", release.date, { expanded = !expanded }) {
                                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (expanded) "Contraer" else "Expandir")
                                }
                                AnimatedVisibility(expanded) {
                                    Column(Modifier.padding(start = 22.dp, end = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        for (entry in release.changes) Text("• $entry", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            SettingRow(Icons.Default.PrivacyTip, "Privacidad", "Tus PDF no salen de tu teléfono. La app no usa internet.")
                        }
                    }
                }
            }
        }
    }
    if (restore) AlertDialog(onDismissRequest = { restore = false }, title = { Text("¿Restaurar la configuración?") },
        text = { Text("Se aplicarán los valores iniciales de Lector NX.") }, confirmButton = {
            Button(onClick = { model.reset(); restore = false }) { Text("Restaurar") }
        }, dismissButton = { TextButton(onClick = { restore = false }) { Text("Cancelar") } })
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, detail: String, click: (() -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    ListItem(headlineContent = { Text(title, fontWeight = FontWeight.Medium) }, supportingContent = { Text(detail) },
        leadingContent = { IconBadge(icon, round = true) }, trailingContent = end,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().then(if (click != null) Modifier.clickable(onClick = click) else Modifier))
}

@Composable
private fun SelectedRow(icon: ImageVector, title: String, detail: String, selected: Boolean, click: () -> Unit) {
    SettingRow(icon, title, detail, click) {
        if (selected) Icon(Icons.Default.CheckCircle, "Seleccionado", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    SettingRow(icon, title, detail, { change(!checked) }) { Switch(checked, change) }
}

@Composable
private fun SliderRow(icon: ImageVector, title: String, detail: String, value: Float, range: ClosedFloatingPointRange<Float>,
                      steps: Int = 0, change: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    SettingRow(icon, title, detail)
    Slider(local, { local = it }, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
        valueRange = range, steps = steps, onValueChangeFinished = { change(local) })
}

@Composable
private fun <T> ChooseRow(icon: ImageVector, title: String, detail: String, choices: List<T>, label: (T) -> String,
                          chosen: T, set: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingRow(icon, title, detail, { expanded = true }) {
        Box {
            Icon(Icons.Default.ExpandMore, null)
            DropdownMenu(expanded, { expanded = false }) {
                for (option in choices) DropdownMenuItem(text = { Text(label(option)) }, onClick = { set(option); expanded = false },
                    trailingIcon = { if (option == chosen) Icon(Icons.Default.Check, "Seleccionado") })
            }
        }
    }
}

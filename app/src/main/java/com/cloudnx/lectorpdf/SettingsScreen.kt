package com.cloudnx.lectorpdf

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorMotion
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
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

private enum class SettingsSection(
    @get:StringRes val titleRes: Int,
    @get:StringRes val descriptionRes: Int,
    val icon: ImageVector
) {
    APPEARANCE(R.string.settings_section_appearance, R.string.settings_section_appearance_desc, Icons.Default.Palette),
    READING(R.string.settings_section_reading, R.string.settings_section_reading_desc, Icons.Default.AutoStories),
    ANNOTATIONS(R.string.settings_section_annotations, R.string.settings_section_annotations_desc, Icons.Default.BorderColor),
    IMAGES(R.string.settings_section_images, R.string.settings_section_images_desc, Icons.Default.Image),
    GENERAL(R.string.settings_section_general, R.string.settings_section_general_desc, Icons.Default.Tune),
    ABOUT(R.string.settings_section_about, R.string.settings_section_about_desc, Icons.Default.Info)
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
        TopHeading(
            title = if (active == null) stringResource(R.string.settings_title) else stringResource(active.titleRes),
            back = { if (active == null) model.back() else section = null },
            titleLines = 2
        )
        if (active == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(hubScroll)
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.md, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                for (item in SettingsSection.entries) {
                    SectionCard(outlined = false) {
                        SettingRow(
                            icon = item.icon,
                            title = stringResource(item.titleRes),
                            detail = stringResource(item.descriptionRes),
                            click = {
                                if (item == SettingsSection.IMAGES) model.refreshCache()
                                section = item
                            }
                        ) {
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        } else key(active) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.md, bottom = 112.dp)
            ) {
                SectionCard(outlined = false) {
                    when (active) {
                        SettingsSection.APPEARANCE -> {
                            val options = listOf(
                                Triple(Appearance.DARK, Icons.Default.DarkMode, R.string.appearance_dark_desc),
                                Triple(Appearance.AMOLED, Icons.Default.Brightness2, R.string.appearance_amoled_desc),
                                Triple(Appearance.SEPIA, Icons.Default.WbTwilight, R.string.appearance_sepia_desc),
                                Triple(Appearance.LIGHT, Icons.Default.LightMode, R.string.appearance_light_desc),
                                Triple(Appearance.SYSTEM, Icons.Default.Devices, R.string.appearance_system_desc)
                            )
                            for ((item, icon, detailRes) in options) {
                                SelectedRow(icon, stringResource(item.labelRes), stringResource(detailRes), item == prefs.appearance) {
                                    model.update { it.copy(appearance = item) }
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = LectorSpacing.lg))
                            if (Build.VERSION.SDK_INT >= 31) {
                                ToggleRow(
                                    Icons.Default.Wallpaper,
                                    stringResource(R.string.settings_material_you),
                                    stringResource(R.string.settings_material_you_desc),
                                    prefs.accent == Accent.DYNAMIC
                                ) { enabled ->
                                    model.update { it.copy(accent = if (enabled) Accent.DYNAMIC else Accent.BLUE) }
                                }
                            } else {
                                SettingRow(
                                    Icons.Default.Wallpaper,
                                    stringResource(R.string.settings_material_you),
                                    stringResource(R.string.settings_material_you_min_api)
                                )
                            }
                            ChooseRow(
                                icon = Icons.Default.Palette,
                                title = stringResource(R.string.settings_accent_color),
                                detail = stringResource(prefs.accent.labelRes),
                                choices = Accent.entries.filterNot { it == Accent.DYNAMIC },
                                label = { stringResource(it.labelRes) },
                                chosen = prefs.accent
                            ) { value -> model.update { it.copy(accent = value) } }
                            ChooseRow(
                                icon = Icons.Default.DarkMode,
                                title = stringResource(R.string.settings_pdf_reading_theme),
                                detail = stringResource(prefs.reading.labelRes),
                                choices = Reading.entries,
                                label = { stringResource(it.labelRes) },
                                chosen = prefs.reading
                            ) { value -> model.update { it.copy(reading = value) } }
                            SliderRow(
                                icon = Icons.Default.FormatSize,
                                title = stringResource(R.string.settings_text_size),
                                detail = stringResource(R.string.settings_percent_value, (prefs.textScale * 100).roundToInt()),
                                value = prefs.textScale,
                                range = .85f..1.3f,
                                steps = 8
                            ) { value -> model.update { it.copy(textScale = value) } }
                        }
                        SettingsSection.READING -> {
                            val themes = listOf(
                                Triple(Reading.DAY, Icons.Default.LightMode, R.string.reading_day_desc),
                                Triple(Reading.SEPIA, Icons.Default.WbTwilight, R.string.reading_sepia_desc),
                                Triple(Reading.NIGHT, Icons.Default.DarkMode, R.string.reading_night_desc)
                            )
                            for ((item, icon, detailRes) in themes) {
                                SelectedRow(icon, stringResource(item.labelRes), stringResource(detailRes), prefs.reading == item) {
                                    model.update { it.copy(reading = item) }
                                }
                            }
                            ToggleRow(Icons.Default.AutoStories, stringResource(R.string.settings_single_page), stringResource(R.string.settings_single_page_desc), prefs.single) {
                                model.update { old -> old.copy(single = it) }
                            }
                            ToggleRow(Icons.Default.ViewColumn, stringResource(R.string.settings_two_pages_landscape), stringResource(R.string.settings_two_pages_landscape_desc), prefs.twoPagesLandscape) {
                                model.update { old -> old.copy(twoPagesLandscape = it) }
                            }
                            ToggleRow(Icons.Default.ScreenLockPortrait, stringResource(R.string.reader_controls_keep_on), stringResource(R.string.settings_keep_on_desc), prefs.keepOn) {
                                model.update { old -> old.copy(keepOn = it) }
                            }
                            ToggleRow(Icons.Default.BrightnessMedium, stringResource(R.string.reader_controls_own_brightness), stringResource(R.string.settings_own_brightness_desc), prefs.ownBrightness) {
                                model.update { old -> old.copy(ownBrightness = it) }
                            }
                            if (prefs.ownBrightness) {
                                SliderRow(
                                    Icons.Default.BrightnessHigh,
                                    stringResource(R.string.settings_brightness_level),
                                    stringResource(R.string.settings_percent_value, (prefs.brightness * 100).roundToInt()),
                                    prefs.brightness,
                                    .05f..1f
                                ) { value -> model.update { it.copy(brightness = value) } }
                            }
                            ToggleRow(Icons.Default.FormatListNumbered, stringResource(R.string.settings_page_indicator), stringResource(R.string.settings_page_indicator_desc), prefs.indicator) {
                                model.update { old -> old.copy(indicator = it) }
                            }
                            ToggleRow(Icons.Default.Fullscreen, stringResource(R.string.reader_controls_fullscreen), stringResource(R.string.settings_fullscreen_desc), prefs.fullscreen) {
                                model.update { old -> old.copy(fullscreen = it) }
                            }
                            ToggleRow(Icons.Default.ScreenRotation, stringResource(R.string.reader_controls_lock_rotation), stringResource(R.string.settings_lock_rotation_desc), prefs.lockRotation) {
                                model.update { old -> old.copy(lockRotation = it) }
                            }
                        }
                        SettingsSection.ANNOTATIONS -> {
                            ChooseRow(
                                Icons.Default.BorderColor,
                                stringResource(R.string.settings_highlight_color),
                                stringResource(prefs.highlight.labelRes),
                                MarkColor.entries,
                                { stringResource(it.labelRes) },
                                prefs.highlight
                            ) { value -> model.update { it.copy(highlight = value) } }
                            ChooseRow(
                                Icons.Default.FormatUnderlined,
                                stringResource(R.string.settings_underline_color),
                                stringResource(prefs.underline.labelRes),
                                MarkColor.entries,
                                { stringResource(it.labelRes) },
                                prefs.underline
                            ) { value -> model.update { it.copy(underline = value) } }
                            ToggleRow(Icons.Default.Save, stringResource(R.string.settings_autosave), stringResource(R.string.settings_autosave_desc), prefs.autoSave) {
                                model.update { old -> old.copy(autoSave = it) }
                            }
                        }
                        SettingsSection.IMAGES -> {
                            val dpiHigh = stringResource(R.string.settings_dpi_high)
                            val dpiMedium = stringResource(R.string.settings_dpi_medium)
                            ChooseRow(
                                Icons.Default.HighQuality,
                                stringResource(R.string.settings_image_quality),
                                if (prefs.dpi == 300) dpiHigh else dpiMedium,
                                listOf(300, 200),
                                { if (it == 300) dpiHigh else dpiMedium },
                                prefs.dpi
                            ) { value -> model.update { it.copy(dpi = value) } }
                            SettingRow(Icons.Default.Folder, stringResource(R.string.settings_dest_folder), stringResource(R.string.share_folder_name))
                            ActionRow(Icons.Default.DeleteSweep, stringResource(R.string.settings_clear_cache), readableBytes(cache), model::clearCache)
                        }
                        SettingsSection.GENERAL -> {
                            SettingRow(Icons.Default.Language, stringResource(R.string.settings_language), stringResource(R.string.settings_language_spanish))
                            ActionRow(Icons.Default.RestartAlt, stringResource(R.string.settings_reset), stringResource(R.string.settings_reset_desc)) { restore = true }
                        }
                        SettingsSection.ABOUT -> {
                            Row(
                                modifier = Modifier.padding(LectorSpacing.lg),
                                horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(painterResource(R.drawable.ic_lector), stringResource(R.string.settings_about_icon_cd), Modifier.size(48.dp))
                                Column {
                                    Text(stringResource(R.string.settings_about_brand), style = MaterialTheme.typography.titleLargeEmphasized)
                                    Text(
                                        text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = LectorSpacing.lg))
                            Text(
                                text = stringResource(R.string.settings_about_changelog),
                                modifier = Modifier.padding(start = LectorSpacing.lg, top = LectorSpacing.lg),
                                style = MaterialTheme.typography.labelLargeEmphasized,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            for (release in releases) {
                                var expanded by rememberSaveable(release.version) { mutableStateOf(false) }
                                SettingRow(
                                    Icons.Default.Update,
                                    stringResource(R.string.settings_about_release_title, release.version),
                                    release.date,
                                    { expanded = !expanded }
                                ) {
                                    Icon(
                                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = stringResource(if (expanded) R.string.common_collapse else R.string.common_expand)
                                    )
                                }
                                AnimatedVisibility(
                                    visible = expanded,
                                    enter = LectorMotion.expandEnter(),
                                    exit = LectorMotion.collapseExit()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(start = LectorSpacing.xxl, end = LectorSpacing.lg, bottom = LectorSpacing.sm),
                                        verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                                    ) {
                                        for (entry in release.changes) Text("• $entry", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = LectorSpacing.lg))
                            SettingRow(
                                Icons.Default.PrivacyTip,
                                stringResource(R.string.settings_about_privacy),
                                stringResource(R.string.settings_about_privacy_desc)
                            )
                        }
                    }
                }
            }
        }
    }
    if (restore) {
        AlertDialog(
            onDismissRequest = { restore = false },
            title = { Text(stringResource(R.string.settings_reset_title), style = MaterialTheme.typography.headlineSmallEmphasized) },
            text = { Text(stringResource(R.string.settings_reset_message)) },
            confirmButton = {
                Button(onClick = { model.reset(); restore = false }) { Text(stringResource(R.string.settings_reset_confirm)) }
            },
            dismissButton = { TextButton(onClick = { restore = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, detail: String, click: (() -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmallEmphasized) },
        supportingContent = { Text(detail) },
        leadingContent = { IconBadge(icon, round = true) },
        trailingContent = end,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LectorSpacing.minTouchTarget)
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
    )
}

@Composable
private fun SelectedRow(icon: ImageVector, title: String, detail: String, selected: Boolean, click: () -> Unit) {
    SettingRow(icon, title, detail, click) {
        if (selected) Icon(Icons.Default.CheckCircle, stringResource(R.string.common_selected), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    SettingRow(icon, title, detail, { change(!checked) }) { Switch(checked, change) }
}

@Composable
private fun SliderRow(
    icon: ImageVector,
    title: String,
    detail: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    change: (Float) -> Unit
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    SettingRow(icon, title, detail)
    Slider(
        value = local,
        onValueChange = { local = it },
        modifier = Modifier.padding(start = LectorSpacing.xl, end = LectorSpacing.xl, bottom = LectorSpacing.sm),
        valueRange = range,
        steps = steps,
        onValueChangeFinished = { change(local) }
    )
}

@Composable
private fun <T> ChooseRow(
    icon: ImageVector,
    title: String,
    detail: String,
    choices: List<T>,
    label: @Composable (T) -> String,
    chosen: T,
    set: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    SettingRow(icon, title, detail, { expanded = true }) {
        Box {
            Icon(Icons.Default.ExpandMore, null)
            DropdownMenu(expanded, { expanded = false }) {
                for (option in choices) {
                    val optionLabel = label(option)
                    DropdownMenuItem(
                        text = { Text(optionLabel) },
                        onClick = { set(option); expanded = false },
                        trailingIcon = {
                            if (option == chosen) Icon(Icons.Default.Check, stringResource(R.string.common_selected))
                        }
                    )
                }
            }
        }
    }
}

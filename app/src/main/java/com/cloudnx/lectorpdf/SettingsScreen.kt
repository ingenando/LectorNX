package com.cloudnx.lectorpdf

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorMotion
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import com.cloudnx.lectorpdf.ui.theme.accentSwatchColor
import com.cloudnx.lectorpdf.ui.theme.isDarkAppearance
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
    STORAGE(R.string.settings_section_storage, R.string.settings_section_storage_desc, Icons.Default.Storage),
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

    LaunchedEffect(active) {
        model.setSettingsSubscreen(active != null)
    }
    DisposableEffect(Unit) {
        onDispose { model.setSettingsSubscreen(false) }
    }

    BackHandler(enabled = active != null && busy == null) { section = null }

    Column(Modifier.fillMaxSize()) {
        TopHeading(
            title = if (active == null) stringResource(R.string.settings_title) else stringResource(active.titleRes),
            back = if (active == null) null else ({ section = null }),
            titleLines = 2
        )
        if (active == null) {
            val sections = SettingsSection.entries
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(hubScroll)
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.sm, bottom = LectorSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                sections.forEachIndexed { index, item ->
                    SegmentedActionRow(
                        index = index,
                        count = sections.size,
                        icon = item.icon,
                        title = stringResource(item.titleRes),
                        detail = stringResource(item.descriptionRes),
                        roundIcon = true,
                        trailing = { Icon(Icons.Default.ChevronRight, null) },
                        onClick = {
                            if (item == SettingsSection.STORAGE) model.refreshCache()
                            section = item
                        }
                    )
                }
            }
        } else key(active) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.sm, bottom = LectorSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.lg)
            ) {
                when (active) {
                    SettingsSection.APPEARANCE -> AppearanceSettings(model, prefs)
                    SettingsSection.READING -> ReadingSettings(model, prefs)
                    SettingsSection.ANNOTATIONS -> AnnotationSettings(model, prefs)
                    SettingsSection.STORAGE -> StorageSettings(model, prefs, cache) { restore = true }
                    SettingsSection.ABOUT -> AboutSettings()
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
private fun AppearanceSettings(model: LectorViewModel, prefs: Preferences) {
    val haptics = LocalHapticFeedback.current
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = isDarkAppearance(prefs.appearance, systemDark)
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Live theme preview card
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
        SectionLabel(stringResource(R.string.settings_preview_heading))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(LectorSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
                    ) {
                        IconBadge(Icons.Default.Description)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)) {
                            Text(
                                text = stringResource(R.string.settings_preview_doc_title),
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.settings_preview_doc_meta),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                            LinearProgressIndicator(
                                progress = { 0.25f },
                                modifier = Modifier.fillMaxWidth().height(4.dp),
                                drawStopIndicator = {}
                            )
                        }
                        Surface(
                            shape = LectorShapes.Pill,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(
                                text = stringResource(R.string.settings_preview_action),
                                modifier = Modifier.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                                style = MaterialTheme.typography.labelMediumEmphasized
                            )
                        }
                    }
                }
            }
        }
    }

    // 1. Theme selector: Sistema, Claro, Oscuro
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
        SectionLabel(stringResource(R.string.settings_theme_heading))
        val appearances = Appearance.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            appearances.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = prefs.appearance == option,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        model.update { it.copy(appearance = option) }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = appearances.size),
                    icon = {
                        Icon(
                            imageVector = when (option) {
                                Appearance.SYSTEM -> Icons.Default.Devices
                                Appearance.LIGHT -> Icons.Default.LightMode
                                Appearance.DARK -> Icons.Default.DarkMode
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                ) {
                    Text(stringResource(option.labelRes), maxLines = 1)
                }
            }
        }
    }

    // 2. Pure Black (AMOLED) toggle — applies only in dark mode
    SegmentedListItem(
        onClick = {
            if (effectiveDark) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                model.update { it.copy(amoled = !it.amoled) }
            }
        },
        enabled = effectiveDark,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = ListItemDefaults.segmentedColors(),
        leadingContent = { IconBadge(Icons.Default.Brightness2, round = true) },
        supportingContent = {
            Text(
                stringResource(
                    if (effectiveDark) R.string.settings_amoled_desc else R.string.settings_amoled_dark_only
                )
            )
        },
        trailingContent = {
            Switch(
                checked = effectiveDark && prefs.amoled,
                enabled = effectiveDark,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    model.update { it.copy(amoled = enabled) }
                }
            )
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.settings_amoled_title), style = MaterialTheme.typography.titleSmallEmphasized)
    }

    // 3. Color row of circles including "Fondo de pantalla" (Material You)
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
        SectionLabel(stringResource(R.string.settings_color_heading))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md),
                    verticalAlignment = Alignment.Top
                ) {
                    for (accent in Accent.entries) {
                        val isDynamic = accent == Accent.DYNAMIC
                        val enabled = !isDynamic || dynamicSupported
                        val selected = prefs.accent == accent && enabled
                        val label = stringResource(
                            if (isDynamic) R.string.accent_wallpaper_short else accent.labelRes
                        )
                        val fullLabel = stringResource(
                            if (isDynamic) R.string.accent_wallpaper else accent.labelRes
                        )
                        Column(
                            modifier = Modifier
                                .widthIn(min = 56.dp)
                                .alpha(if (enabled) 1f else 0.45f)
                                .semantics {
                                    contentDescription = fullLabel
                                    this.selected = selected
                                }
                                .clickable(enabled = enabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    model.update { it.copy(accent = accent) }
                                }
                                .padding(vertical = LectorSpacing.xs),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                        ) {
                            val ringColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            Box(
                                modifier = Modifier
                                    .size(LectorSpacing.minTouchTarget)
                                    .border(2.5.dp, ringColor, LectorShapes.Pill)
                                    .padding(4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isDynamic) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.sweepGradient(
                                                    listOf(
                                                        Color(0xFF4285F4),
                                                        Color(0xFF34A853),
                                                        Color(0xFFFBBC05),
                                                        Color(0xFFEA4335),
                                                        Color(0xFF4285F4)
                                                    )
                                                ),
                                                LectorShapes.Pill
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (selected) Icons.Default.Check else Icons.Default.Wallpaper,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = Color.White
                                        )
                                    }
                                } else {
                                    val swatch = accentSwatchColor(accent, effectiveDark)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(swatch, LectorShapes.Pill),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = if (effectiveDark) Color.Black else Color.White
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = label,
                                style = if (selected) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (!dynamicSupported) {
                    Text(
                        text = stringResource(R.string.settings_material_you_min_api),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingSettings(model: LectorViewModel, prefs: Preferences) {
    val haptics = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)) {
        SectionLabel(stringResource(R.string.settings_pdf_reading_theme))
        val themes = Reading.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            themes.forEachIndexed { index, item ->
                SegmentedButton(
                    selected = prefs.reading == item,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        model.update { it.copy(reading = item) }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                    icon = {
                        Icon(
                            imageVector = when (item) {
                                Reading.DAY -> Icons.Default.LightMode
                                Reading.SEPIA -> Icons.Default.WbTwilight
                                Reading.NIGHT -> Icons.Default.DarkMode
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                ) {
                    Text(stringResource(item.labelRes), maxLines = 1)
                }
            }
        }
        Text(
            text = stringResource(
                when (prefs.reading) {
                    Reading.DAY -> R.string.reading_day_desc
                    Reading.SEPIA -> R.string.reading_sepia_desc
                    Reading.NIGHT -> R.string.reading_night_desc
                }
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = LectorSpacing.xs)
        )
    }

    val toggleCount = 7
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedToggleRow(0, toggleCount, Icons.Default.AutoStories, stringResource(R.string.settings_single_page), stringResource(R.string.settings_single_page_desc), prefs.single) {
            model.update { old -> old.copy(single = it) }
        }
        SegmentedToggleRow(1, toggleCount, Icons.Default.ViewColumn, stringResource(R.string.settings_two_pages_landscape), stringResource(R.string.settings_two_pages_landscape_desc), prefs.twoPagesLandscape) {
            model.update { old -> old.copy(twoPagesLandscape = it) }
        }
        SegmentedToggleRow(2, toggleCount, Icons.Default.ScreenLockPortrait, stringResource(R.string.reader_controls_keep_on), stringResource(R.string.settings_keep_on_desc), prefs.keepOn) {
            model.update { old -> old.copy(keepOn = it) }
        }
        SegmentedToggleRow(3, toggleCount, Icons.Default.BrightnessMedium, stringResource(R.string.reader_controls_own_brightness), stringResource(R.string.settings_own_brightness_desc), prefs.ownBrightness) {
            model.update { old -> old.copy(ownBrightness = it) }
        }
        SegmentedToggleRow(4, toggleCount, Icons.Default.FormatListNumbered, stringResource(R.string.settings_page_indicator), stringResource(R.string.settings_page_indicator_desc), prefs.indicator) {
            model.update { old -> old.copy(indicator = it) }
        }
        SegmentedToggleRow(5, toggleCount, Icons.Default.Fullscreen, stringResource(R.string.reader_controls_fullscreen), stringResource(R.string.settings_fullscreen_desc), prefs.fullscreen) {
            model.update { old -> old.copy(fullscreen = it) }
        }
        SegmentedToggleRow(6, toggleCount, Icons.Default.ScreenRotation, stringResource(R.string.reader_controls_lock_rotation), stringResource(R.string.settings_lock_rotation_desc), prefs.lockRotation) {
            model.update { old -> old.copy(lockRotation = it) }
        }
    }

    if (prefs.ownBrightness) {
        var local by remember(prefs.brightness) { mutableFloatStateOf(prefs.brightness) }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(LectorSpacing.lg), verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_brightness_level), Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(stringResource(R.string.settings_percent_value, (local * 100).roundToInt()), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = local,
                    onValueChange = { local = it },
                    valueRange = .05f..1f,
                    onValueChangeFinished = { model.update { it.copy(brightness = local) } }
                )
            }
        }
    }
}

@Composable
private fun AnnotationSettings(model: LectorViewModel, prefs: Preferences) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedChooseRow(
            index = 0,
            count = 5,
            icon = Icons.Default.BorderColor,
            title = stringResource(R.string.settings_highlight_color),
            detail = stringResource(prefs.highlight.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.highlight,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(highlight = value) } }
        SegmentedChooseRow(
            index = 1,
            count = 5,
            icon = Icons.Default.FormatUnderlined,
            title = stringResource(R.string.settings_underline_color),
            detail = stringResource(prefs.underline.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.underline,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(underline = value) } }
        SegmentedChooseRow(
            index = 2,
            count = 5,
            icon = Icons.Default.FormatStrikethrough,
            title = stringResource(R.string.settings_strike_color),
            detail = stringResource(prefs.strike.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.strike,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(strike = value) } }
        SegmentedChooseRow(
            index = 3,
            count = 5,
            icon = Icons.Default.Draw,
            title = stringResource(R.string.settings_ink_color),
            detail = stringResource(prefs.ink.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.ink,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(ink = value) } }
        SegmentedToggleRow(
            index = 4,
            count = 5,
            icon = Icons.Default.Save,
            title = stringResource(R.string.settings_autosave),
            detail = stringResource(R.string.settings_autosave_desc),
            checked = prefs.autoSave
        ) { model.update { old -> old.copy(autoSave = it) } }
    }
}

@Composable
private fun StorageSettings(model: LectorViewModel, prefs: Preferences, cache: Long, onAskReset: () -> Unit) {
    val dpiHigh = stringResource(R.string.settings_dpi_high)
    val dpiMedium = stringResource(R.string.settings_dpi_medium)
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedChooseRow(
            index = 0,
            count = 4,
            icon = Icons.Default.HighQuality,
            title = stringResource(R.string.settings_image_quality),
            detail = if (prefs.dpi == 300) dpiHigh else dpiMedium,
            choices = listOf(300, 200),
            label = { if (it == 300) dpiHigh else dpiMedium },
            chosen = prefs.dpi
        ) { value -> model.update { it.copy(dpi = value) } }
        SegmentedActionRow(
            index = 1,
            count = 4,
            icon = Icons.Default.Folder,
            title = stringResource(R.string.settings_dest_folder),
            detail = stringResource(R.string.share_folder_name),
            roundIcon = true
        )
        SegmentedActionRow(
            index = 2,
            count = 4,
            icon = Icons.Default.DeleteSweep,
            title = stringResource(R.string.settings_clear_cache),
            detail = readableBytes(cache),
            roundIcon = true,
            onClick = model::clearCache
        )
        SegmentedActionRow(
            index = 3,
            count = 4,
            icon = Icons.Default.RestartAlt,
            title = stringResource(R.string.settings_reset),
            detail = stringResource(R.string.settings_reset_desc),
            roundIcon = true,
            onClick = onAskReset
        )
    }
}

@Composable
private fun AboutSettings() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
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
    }

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SectionLabel(stringResource(R.string.settings_about_changelog))
        releases.forEachIndexed { index, release ->
            var expanded by rememberSaveable(release.version) { mutableStateOf(false) }
            Column {
                SegmentedActionRow(
                    index = index,
                    count = releases.size,
                    icon = Icons.Default.Update,
                    title = stringResource(R.string.settings_about_release_title, release.version),
                    detail = release.date,
                    roundIcon = true,
                    trailing = {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = stringResource(if (expanded) R.string.common_collapse else R.string.common_expand)
                        )
                    },
                    onClick = { expanded = !expanded }
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = LectorMotion.expandEnter(),
                    exit = LectorMotion.collapseExit()
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = LectorSpacing.xs),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(
                            modifier = Modifier.padding(LectorSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                        ) {
                            for (entry in release.changes) Text("• $entry", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedActionRow(
            index = 0,
            count = 2,
            icon = Icons.Default.Language,
            title = stringResource(R.string.settings_language),
            detail = stringResource(R.string.settings_language_spanish),
            roundIcon = true
        )
        SegmentedActionRow(
            index = 1,
            count = 2,
            icon = Icons.Default.PrivacyTip,
            title = stringResource(R.string.settings_about_privacy),
            detail = stringResource(R.string.settings_about_privacy_desc),
            roundIcon = true
        )
    }
}

@Composable
private fun SegmentedToggleRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    detail: String,
    checked: Boolean,
    change: (Boolean) -> Unit
) {
    SegmentedActionRow(
        index = index,
        count = count,
        icon = icon,
        title = title,
        detail = detail,
        roundIcon = true,
        trailing = { Switch(checked = checked, onCheckedChange = change) },
        onClick = { change(!checked) }
    )
}

@Composable
private fun <T> SegmentedChooseRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    detail: String,
    choices: List<T>,
    label: @Composable (T) -> String,
    chosen: T,
    swatch: ((T) -> Color)? = null,
    set: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    SegmentedActionRow(
        index = index,
        count = count,
        icon = icon,
        title = title,
        detail = detail,
        roundIcon = true,
        trailing = {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
                ) {
                    swatch?.invoke(chosen)?.let { color ->
                        Box(Modifier.size(18.dp).background(color, LectorShapes.Pill))
                    }
                    Icon(Icons.Default.ExpandMore, null)
                }
                DropdownMenu(expanded, { expanded = false }) {
                    for (option in choices) {
                        val optionLabel = label(option)
                        DropdownMenuItem(
                            text = { Text(optionLabel) },
                            leadingIcon = swatch?.let { getter ->
                                { Box(Modifier.size(18.dp).background(getter(option), LectorShapes.Pill)) }
                            },
                            onClick = { set(option); expanded = false },
                            trailingIcon = {
                                if (option == chosen) Icon(Icons.Default.Check, stringResource(R.string.common_selected))
                            }
                        )
                    }
                }
            }
        },
        onClick = { expanded = true }
    )
}

package com.cloudnx.lectorpdf

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.draw.clip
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
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = isDarkAppearance(prefs.appearance, systemDark)

    LaunchedEffect(Unit) {
        model.refreshCache()
    }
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
            val appearanceSummary = buildString {
                append(stringResource(prefs.appearance.labelRes))
                if (effectiveDark && prefs.amoled) {
                    append(" · ")
                    append(stringResource(R.string.settings_amoled_title))
                }
                append(" · ")
                append(stringResource(if (prefs.accent == Accent.DYNAMIC) R.string.accent_wallpaper else prefs.accent.labelRes))
            }
            val readingSummary = buildString {
                append(stringResource(prefs.reading.labelRes))
                if (prefs.single) {
                    append(" · ")
                    append(stringResource(R.string.settings_single_page))
                }
                if (prefs.fullscreen) {
                    append(" · ")
                    append(stringResource(R.string.reader_controls_fullscreen))
                }
            }
            val annotationsSummary = stringResource(
                if (prefs.autoSave) R.string.settings_autosave_on_short else R.string.settings_autosave_off_short
            )
            val storageSummary = "${stringResource(if (prefs.dpi == 300) R.string.settings_dpi_high else R.string.settings_dpi_medium)} · ${readableBytes(cache)}"
            val aboutSummary = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(hubScroll)
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.xs, bottom = LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
            ) {
                SettingsGroup(stringResource(R.string.settings_group_preferences)) {
                    SettingsRow(
                        icon = SettingsSection.APPEARANCE.icon,
                        title = stringResource(SettingsSection.APPEARANCE.titleRes),
                        detail = appearanceSummary,
                        trailing = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { section = SettingsSection.APPEARANCE }
                    )
                    SettingsRow(
                        icon = SettingsSection.READING.icon,
                        title = stringResource(SettingsSection.READING.titleRes),
                        detail = readingSummary,
                        trailing = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { section = SettingsSection.READING }
                    )
                    SettingsRow(
                        icon = SettingsSection.ANNOTATIONS.icon,
                        title = stringResource(SettingsSection.ANNOTATIONS.titleRes),
                        detail = annotationsSummary,
                        trailing = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { section = SettingsSection.ANNOTATIONS }
                    )
                }

                SettingsGroup(stringResource(R.string.settings_group_system)) {
                    SettingsRow(
                        icon = SettingsSection.STORAGE.icon,
                        title = stringResource(SettingsSection.STORAGE.titleRes),
                        detail = storageSummary,
                        trailing = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = {
                            model.refreshCache()
                            section = SettingsSection.STORAGE
                        }
                    )
                    SettingsRow(
                        icon = SettingsSection.ABOUT.icon,
                        title = stringResource(SettingsSection.ABOUT.titleRes),
                        detail = aboutSummary,
                        trailing = { Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { section = SettingsSection.ABOUT }
                    )
                }

                SettingsCard(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_lector),
                            contentDescription = stringResource(R.string.settings_about_icon_cd),
                            modifier = Modifier.size(36.dp)
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_about_brand),
                                style = MaterialTheme.typography.titleSmallEmphasized
                            )
                            Text(
                                text = stringResource(R.string.settings_hub_privacy_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else key(active) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = LectorSpacing.lg, end = LectorSpacing.lg, top = LectorSpacing.xs, bottom = LectorSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(LectorSpacing.md)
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
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)) {
        SectionLabel(title)
        SettingsCard(content = content)
    }
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = color,
        tonalElevation = 1.dp,
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = LectorSpacing.xs),
            content = content
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val baseModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = LectorSpacing.xs, vertical = 2.dp)
        .clip(MaterialTheme.shapes.large)
    val interactiveModifier = if (onClick != null) {
        baseModifier.clickable(enabled = enabled, onClick = onClick)
    } else {
        baseModifier
    }
    Row(
        modifier = interactiveModifier
            .alpha(if (enabled) 1f else 0.48f)
            .heightIn(min = 56.dp)
            .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
    ) {
        IconBadge(icon, round = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun <T> TonalPillSelector(
    options: List<T>,
    selected: T,
    icon: (T) -> ImageVector,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = LectorShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (option in options) {
                val isSelected = option == selected
                val optionLabel = label(option)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = LectorSpacing.minTouchTarget)
                        .semantics {
                            this.selected = isSelected
                            contentDescription = optionLabel
                        },
                    shape = LectorShapes.Pill,
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSelect(option)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = LectorSpacing.sm, vertical = LectorSpacing.sm),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon(option),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(LectorSpacing.xs))
                        Text(
                            text = optionLabel,
                            style = if (isSelected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettings(model: LectorViewModel, prefs: Preferences) {
    val haptics = LocalHapticFeedback.current
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = isDarkAppearance(prefs.appearance, systemDark)
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Live theme preview card (borderless, tonal separation + soft shadow)
    SettingsGroup(stringResource(R.string.settings_preview_heading)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm)) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 1.dp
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

    // Theme selector (Sistema, Claro, Oscuro) + AMOLED toggle grouped inside one soft card
    SettingsGroup(stringResource(R.string.settings_theme_heading)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm)) {
            TonalPillSelector(
                options = Appearance.entries,
                selected = prefs.appearance,
                icon = { option ->
                    when (option) {
                        Appearance.SYSTEM -> Icons.Default.Devices
                        Appearance.LIGHT -> Icons.Default.LightMode
                        Appearance.DARK -> Icons.Default.DarkMode
                    }
                },
                label = { stringResource(it.labelRes) },
                onSelect = { option -> model.update { it.copy(appearance = option) } }
            )
        }
        SettingsRow(
            icon = Icons.Default.Brightness2,
            title = stringResource(R.string.settings_amoled_title),
            detail = stringResource(
                if (effectiveDark) R.string.settings_amoled_desc else R.string.settings_amoled_dark_only
            ),
            enabled = effectiveDark,
            trailing = {
                Switch(
                    checked = effectiveDark && prefs.amoled,
                    enabled = effectiveDark,
                    onCheckedChange = { enabled ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        model.update { it.copy(amoled = enabled) }
                    }
                )
            },
            onClick = {
                if (effectiveDark) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    model.update { it.copy(amoled = !it.amoled) }
                }
            }
        )
    }

    // Color row of circles including "Fondo de pantalla" (Material You)
    SettingsGroup(stringResource(R.string.settings_color_heading)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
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

@Composable
private fun ReadingSettings(model: LectorViewModel, prefs: Preferences) {
    SettingsGroup(stringResource(R.string.settings_pdf_reading_theme)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(LectorSpacing.sm)
        ) {
            TonalPillSelector(
                options = Reading.entries,
                selected = prefs.reading,
                icon = { item ->
                    when (item) {
                        Reading.DAY -> Icons.Default.LightMode
                        Reading.SEPIA -> Icons.Default.WbTwilight
                        Reading.NIGHT -> Icons.Default.DarkMode
                    }
                },
                label = { stringResource(it.labelRes) },
                onSelect = { item -> model.update { it.copy(reading = item) } }
            )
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
    }

    SettingsGroup(stringResource(R.string.settings_group_view)) {
        SettingsToggleRow(
            icon = Icons.Default.AutoStories,
            title = stringResource(R.string.settings_single_page),
            detail = stringResource(R.string.settings_single_page_desc),
            checked = prefs.single
        ) { model.update { old -> old.copy(single = it) } }
        SettingsToggleRow(
            icon = Icons.Default.ViewColumn,
            title = stringResource(R.string.settings_two_pages_landscape),
            detail = stringResource(R.string.settings_two_pages_landscape_desc),
            checked = prefs.twoPagesLandscape
        ) { model.update { old -> old.copy(twoPagesLandscape = it) } }
        SettingsToggleRow(
            icon = Icons.Default.FormatListNumbered,
            title = stringResource(R.string.settings_page_indicator),
            detail = stringResource(R.string.settings_page_indicator_desc),
            checked = prefs.indicator
        ) { model.update { old -> old.copy(indicator = it) } }
    }

    SettingsGroup(stringResource(R.string.settings_group_screen)) {
        SettingsToggleRow(
            icon = Icons.Default.ScreenLockPortrait,
            title = stringResource(R.string.reader_controls_keep_on),
            detail = stringResource(R.string.settings_keep_on_desc),
            checked = prefs.keepOn
        ) { model.update { old -> old.copy(keepOn = it) } }
        SettingsToggleRow(
            icon = Icons.Default.BrightnessMedium,
            title = stringResource(R.string.reader_controls_own_brightness),
            detail = stringResource(R.string.settings_own_brightness_desc),
            checked = prefs.ownBrightness
        ) { model.update { old -> old.copy(ownBrightness = it) } }
        AnimatedVisibility(
            visible = prefs.ownBrightness,
            enter = LectorMotion.expandEnter(),
            exit = LectorMotion.collapseExit()
        ) {
            var local by remember(prefs.brightness) { mutableFloatStateOf(prefs.brightness) }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(LectorSpacing.xs)
                ) {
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
        SettingsToggleRow(
            icon = Icons.Default.Fullscreen,
            title = stringResource(R.string.reader_controls_fullscreen),
            detail = stringResource(R.string.settings_fullscreen_desc),
            checked = prefs.fullscreen
        ) { model.update { old -> old.copy(fullscreen = it) } }
        SettingsToggleRow(
            icon = Icons.Default.ScreenRotation,
            title = stringResource(R.string.reader_controls_lock_rotation),
            detail = stringResource(R.string.settings_lock_rotation_desc),
            checked = prefs.lockRotation
        ) { model.update { old -> old.copy(lockRotation = it) } }
    }
}

@Composable
private fun AnnotationSettings(model: LectorViewModel, prefs: Preferences) {
    SettingsGroup(stringResource(R.string.settings_group_colors)) {
        SettingsChooseRow(
            icon = Icons.Default.BorderColor,
            title = stringResource(R.string.settings_highlight_color),
            detail = stringResource(prefs.highlight.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.highlight,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(highlight = value) } }
        SettingsChooseRow(
            icon = Icons.Default.FormatUnderlined,
            title = stringResource(R.string.settings_underline_color),
            detail = stringResource(prefs.underline.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.underline,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(underline = value) } }
        SettingsChooseRow(
            icon = Icons.Default.FormatStrikethrough,
            title = stringResource(R.string.settings_strike_color),
            detail = stringResource(prefs.strike.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.strike,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(strike = value) } }
        SettingsChooseRow(
            icon = Icons.Default.Draw,
            title = stringResource(R.string.settings_ink_color),
            detail = stringResource(prefs.ink.labelRes),
            choices = MarkColor.entries,
            label = { stringResource(it.labelRes) },
            chosen = prefs.ink,
            swatch = { Color(it.argb) }
        ) { value -> model.update { it.copy(ink = value) } }
    }

    SettingsGroup(stringResource(R.string.settings_group_saving)) {
        SettingsToggleRow(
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

    SettingsGroup(stringResource(R.string.settings_group_export)) {
        SettingsChooseRow(
            icon = Icons.Default.HighQuality,
            title = stringResource(R.string.settings_image_quality),
            detail = if (prefs.dpi == 300) dpiHigh else dpiMedium,
            choices = listOf(300, 200),
            label = { if (it == 300) dpiHigh else dpiMedium },
            chosen = prefs.dpi
        ) { value -> model.update { it.copy(dpi = value) } }
        SettingsRow(
            icon = Icons.Default.Folder,
            title = stringResource(R.string.settings_dest_folder),
            detail = stringResource(R.string.share_folder_name)
        )
    }

    SettingsGroup(stringResource(R.string.settings_group_maintenance)) {
        SettingsRow(
            icon = Icons.Default.DeleteSweep,
            title = stringResource(R.string.settings_clear_cache),
            detail = readableBytes(cache),
            onClick = model::clearCache
        )
        SettingsRow(
            icon = Icons.Default.RestartAlt,
            title = stringResource(R.string.settings_reset),
            detail = stringResource(R.string.settings_reset_desc),
            onClick = onAskReset
        )
    }
}

@Composable
private fun AboutSettings() {
    SettingsCard(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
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

    SettingsGroup(stringResource(R.string.settings_about_changelog)) {
        releases.forEach { release ->
            var expanded by rememberSaveable(release.version) { mutableStateOf(false) }
            Column {
                SettingsRow(
                    icon = Icons.Default.Update,
                    title = stringResource(R.string.settings_about_release_title, release.version),
                    detail = release.date,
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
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

    SettingsCard {
        SettingsRow(
            icon = Icons.Default.Language,
            title = stringResource(R.string.settings_language),
            detail = stringResource(R.string.settings_language_spanish)
        )
        SettingsRow(
            icon = Icons.Default.PrivacyTip,
            title = stringResource(R.string.settings_about_privacy),
            detail = stringResource(R.string.settings_about_privacy_desc)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    detail: String,
    checked: Boolean,
    change: (Boolean) -> Unit
) {
    SettingsRow(
        icon = icon,
        title = title,
        detail = detail,
        trailing = { Switch(checked = checked, onCheckedChange = change) },
        onClick = { change(!checked) }
    )
}

@Composable
private fun <T> SettingsChooseRow(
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
    SettingsRow(
        icon = icon,
        title = title,
        detail = detail,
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
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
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

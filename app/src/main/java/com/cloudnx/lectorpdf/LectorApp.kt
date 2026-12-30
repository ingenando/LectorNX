@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudnx.lectorpdf.ui.theme.LectorShapes
import com.cloudnx.lectorpdf.ui.theme.LectorSpacing
import com.cloudnx.lectorpdf.ui.theme.LectorTheme
import com.cloudnx.lectorpdf.ui.theme.isDarkAppearance
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun pdfPicker(multiple: Boolean = false) = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
    type = "application/pdf"
    addCategory(Intent.CATEGORY_OPENABLE)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
}

fun getUris(intent: Intent): List<Uri> {
    val clips = intent.clipData
    return if (clips == null) listOfNotNull(intent.data) else List(clips.itemCount) { clips.getItemAt(it).uri }
}

@Composable
fun LectorApp(activity: ComponentActivity, model: LectorViewModel) {
    val prefs by model.preferences.collectAsStateWithLifecycle()
    val screen by model.screen.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val passwordRequest by model.passwordRequest.collectAsStateWithLifecycle()
    val active by model.reader.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val dark = isDarkAppearance(prefs.appearance, systemDark)
    val snackbar = remember { SnackbarHostState() }
    val reading = screen == Screen.READER

    SideEffect {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        WindowCompat.setDecorFitsSystemWindows(window, false)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (reading && prefs.fullscreen) {
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
            controller.show(WindowInsetsCompat.Type.navigationBars())
        }
        if (reading && prefs.keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val brightness = if (reading && prefs.ownBrightness) prefs.brightness.coerceAtLeast(.05f) else -1f
        if (window.attributes.screenBrightness != brightness) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
        val orientation = if (reading && prefs.lockRotation) ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
    }

    LaunchedEffect(model) {
        model.notices.collect { notice ->
            val result = snackbar.showSnackbar(
                message = notice.message,
                actionLabel = if (notice.image != null) activity.getString(R.string.common_view) else null,
                duration = if (notice.image != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && notice.image != null) {
                val mime = activity.contentResolver.getType(notice.image) ?: "image/*"
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(notice.image, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    activity.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    model.notice(activity.getString(R.string.notice_image_in_gallery))
                }
            }
        }
    }

    BackHandler(screen != Screen.LIBRARY || busy != null) { if (busy == null) model.back() }

    LectorTheme(
        appearance = prefs.appearance,
        accent = prefs.accent,
        textScale = prefs.textScale
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                if (screen == Screen.LIBRARY) {
                    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                        val data = result.data
                        if (result.resultCode == Activity.RESULT_OK && data != null) {
                            getUris(data).firstOrNull()?.let { model.open(it, data.flags) }
                        }
                    }
                    ExtendedFloatingActionButton(
                        onClick = { picker.launch(pdfPicker()) },
                        modifier = Modifier.padding(bottom = LectorSpacing.navClearance),
                        icon = { Icon(Icons.Default.Add, null) },
                        text = {
                            Text(
                                text = stringResource(R.string.library_open_pdf),
                                style = MaterialTheme.typography.labelLargeEmphasized
                            )
                        }
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (reading && prefs.fullscreen) WindowInsets(0) else WindowInsets.safeDrawing
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
                when (screen) {
                    Screen.LIBRARY -> LibraryScreen(model)
                    Screen.READER -> active?.let { data -> key(data.session.document.uri) { ReaderScreen(model, data, prefs) } }
                    Screen.SETTINGS -> SettingsScreen(model, prefs)
                    Screen.TOOLS -> ToolsScreen(model)
                }
                if (!reading) Box(Modifier.align(Alignment.BottomCenter)) {
                    MainNavigation(screen, model::selectTab)
                }
            }
        }
        passwordRequest?.let { request ->
            var password by remember(request) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = model::dismissPassword,
                title = {
                    Text(
                        text = stringResource(R.string.password_dialog_title),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                },
                text = {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.password_field_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = request.rejected,
                        supportingText = if (request.rejected) ({ Text(stringResource(R.string.password_incorrect)) }) else null
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { val entered = password; password = ""; model.submitPassword(entered) },
                        enabled = password.isNotEmpty()
                    ) { Text(stringResource(R.string.common_open)) }
                },
                dismissButton = { TextButton(onClick = model::dismissPassword) { Text(stringResource(R.string.common_cancel)) } }
            )
        }
        busy?.let { label ->
            Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
                Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier.padding(LectorSpacing.xxl),
                        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.lg),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                        Text(label, style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
            }
        }
    }
}

@Composable
private fun MainNavigation(screen: Screen, select: (Screen) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.md),
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(72.dp).padding(horizontal = LectorSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            NavDestination(Icons.Default.Home, stringResource(R.string.nav_home), screen == Screen.LIBRARY) { select(Screen.LIBRARY) }
            NavDestination(Icons.Default.Build, stringResource(R.string.nav_tools), screen == Screen.TOOLS) { select(Screen.TOOLS) }
            NavDestination(Icons.Default.Settings, stringResource(R.string.nav_settings), screen == Screen.SETTINGS) { select(Screen.SETTINGS) }
        }
    }
}

@Composable
private fun RowScope.NavDestination(icon: ImageVector, label: String, selected: Boolean, click: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = LectorSpacing.minTouchTarget)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = click)
            .padding(vertical = LectorSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(LectorSpacing.iconSize))
        Text(
            text = label,
            color = color,
            style = if (selected) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
fun TopHeading(title: String, back: (() -> Unit)? = null, titleLines: Int = 1, end: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = LectorSpacing.lg, vertical = LectorSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LectorSpacing.md)
    ) {
        if (back != null) RoundAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back), back)
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLargeEmphasized,
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis
        )
        end()
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, click: () -> Unit, selected: Boolean = false, enabled: Boolean = true) {
    FilledTonalIconButton(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.size(LectorSpacing.minTouchTarget),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        )
    ) { Icon(icon, label, Modifier.size(LectorSpacing.iconSizeSm)) }
}

@Composable
fun IconBadge(icon: ImageVector, modifier: Modifier = Modifier, round: Boolean = false) {
    Surface(
        modifier = modifier.size(LectorSpacing.iconBadgeSize),
        shape = if (round) LectorShapes.Pill else MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(LectorSpacing.iconSizeSm)) }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(Locale.forLanguageTag("es")),
        modifier = modifier.padding(start = LectorSpacing.xs, bottom = LectorSpacing.sm),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLargeEmphasized
    )
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, outlined: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (outlined) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
    ) { Column(content = content) }
}

@Composable
fun Thumbnail(id: Any, modifier: Modifier = Modifier, rotation: Int = 0, load: suspend () -> Bitmap) {
    val bitmap by produceState<Bitmap?>(null, id, rotation) {
        value = null
        try {
            val loaded = load()
            value = if (rotation == 0) loaded else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val matrix = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(loaded, 0, 0, loaded.width, loaded.height, matrix, true)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }
    Surface(modifier, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
        val ready = bitmap
        if (ready != null) {
            Image(
                bitmap = ready.asImageBitmap(),
                contentDescription = stringResource(R.string.common_pdf_thumbnail),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
fun InputDialog(
    title: String,
    field: String,
    initial: String,
    dismiss: () -> Unit,
    submit: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    valid: (String) -> Boolean = { it.isNotBlank() },
    error: String? = null,
    action: String? = null
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val confirmLabel = action ?: stringResource(R.string.common_accept)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(field) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                singleLine = true,
                isError = error != null && text.isNotBlank() && !valid(text),
                supportingText = if (error != null && text.isNotBlank() && !valid(text)) ({ Text(error) }) else null
            )
        },
        confirmButton = {
            Button(onClick = { submit(text); dismiss() }, enabled = valid(text)) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

fun readableBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.forLanguageTag("es"), "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.forLanguageTag("es"), "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

fun readableDate(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag("es"))
    .format(Date(time))

fun launchShare(context: Context, model: LectorViewModel, share: PreparedShare, chooser: Boolean = true, whatsapp: Boolean = false) {
    val multiple = share.uris.size > 1
    val first = share.uris.first()
    val intent = Intent(if (multiple) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
        .setType(share.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
            if (multiple) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(share.uris))
            else putExtra(Intent.EXTRA_STREAM, first)
            clipData = ClipData.newUri(context.contentResolver, context.getString(R.string.share_clip_label), first).apply {
                for (uri in share.uris.drop(1)) addItem(ClipData.Item(uri))
            }
        }
    if (whatsapp) {
        for (app in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                context.startActivity(Intent(intent).setPackage(app))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }
    try {
        context.startActivity(if (chooser || whatsapp) Intent.createChooser(intent, null) else intent)
    } catch (_: ActivityNotFoundException) {
        model.notice(context.getString(R.string.notice_no_share_app))
    }
}

internal fun openPdfWith(context: Context, model: LectorViewModel, share: PreparedShare) {
    val uri = share.uris.single()
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, share.type).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newUri(context.contentResolver, context.getString(R.string.share_clip_pdf_label), uri)
    }
    val chooser = Intent.createChooser(view, context.getString(R.string.share_open_pdf_with_title)).putExtra(
        Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java))
    )
    try {
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        model.notice(context.getString(R.string.notice_no_other_pdf_reader))
    }
}

private enum class ShareStage { ROOT, PAGE_SCOPE, PAGE_PICKER, IMAGE_OPTIONS }

@Composable
fun ShareSheet(
    model: LectorViewModel,
    document: Document,
    reader: ReaderSession?,
    page: Int,
    dismiss: () -> Unit,
    lastImagePages: IntArray = intArrayOf(),
    rememberImagePages: (IntArray) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var stage by rememberSaveable { mutableStateOf(ShareStage.ROOT) }
    var chosenPages by rememberSaveable { mutableStateOf(intArrayOf(page)) }
    var choosingSeveral by rememberSaveable { mutableStateOf(false) }
    var pendingPages by rememberSaveable { mutableStateOf(intArrayOf()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pages = pendingPages.toList()
        pendingPages = intArrayOf()
        if (granted && reader != null && pages.isNotEmpty()) model.saveImages(reader, pages)
        else if (!granted) model.notice(resources.getString(R.string.notice_storage_permission_images))
    }

    fun imageOptions(pages: IntArray, several: Boolean) {
        chosenPages = pages
        choosingSeveral = several
        rememberImagePages(pages)
        stage = ShareStage.IMAGE_OPTIONS
    }

    fun goBack() {
        stage = when (stage) {
            ShareStage.ROOT, ShareStage.PAGE_SCOPE -> ShareStage.ROOT
            ShareStage.PAGE_PICKER -> ShareStage.PAGE_SCOPE
            ShareStage.IMAGE_OPTIONS -> if (choosingSeveral) ShareStage.PAGE_PICKER else ShareStage.PAGE_SCOPE
        }
    }

    ModalBottomSheet(onDismissRequest = dismiss) {
        BackHandler(enabled = stage != ShareStage.ROOT, onBack = ::goBack)
        Column(Modifier.fillMaxWidth().padding(start = LectorSpacing.lg, end = LectorSpacing.lg, bottom = LectorSpacing.xxl)) {
            val title = when (stage) {
                ShareStage.ROOT -> stringResource(R.string.share_title)
                ShareStage.PAGE_SCOPE -> stringResource(R.string.share_scope_title)
                ShareStage.PAGE_PICKER -> stringResource(R.string.share_pick_pages_title)
                ShareStage.IMAGE_OPTIONS -> if (chosenPages.size == 1) {
                    stringResource(R.string.share_page_as_image_one, chosenPages.first() + 1)
                } else {
                    stringResource(R.string.share_page_as_image_other, chosenPages.size)
                }
            }
            Text(
                text = title,
                modifier = Modifier.padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.xs),
                style = MaterialTheme.typography.headlineSmallEmphasized
            )
            when (stage) {
                ShareStage.ROOT -> {
                    if (reader != null) {
                        ActionRow(
                            Icons.Default.Image,
                            stringResource(R.string.share_action_page_image),
                            stringResource(R.string.share_action_page_image_detail)
                        ) { stage = ShareStage.PAGE_SCOPE }
                    }
                    ActionRow(
                        Icons.Default.PictureAsPdf,
                        stringResource(R.string.share_action_pdf),
                        stringResource(R.string.share_action_pdf_detail)
                    ) {
                        rememberImagePages(intArrayOf())
                        model.sharePdf(document) { launchShare(context, model, it, chooser = false) }
                        dismiss()
                    }
                    val lastPages = lastImagePages.filter { it in (reader?.info?.sizes?.indices ?: IntRange.EMPTY) }
                    val detail = when {
                        lastPages.size > 1 -> stringResource(R.string.share_android_sheet_images_other, lastPages.size)
                        lastPages.size == 1 -> stringResource(R.string.share_android_sheet_images_one)
                        else -> stringResource(R.string.share_android_sheet_pdf)
                    }
                    ActionRow(Icons.Default.MoreHoriz, stringResource(R.string.share_more_options), detail) {
                        if (reader != null && lastPages.isNotEmpty()) model.shareImages(reader, lastPages) { launchShare(context, model, it, chooser = true) }
                        else model.sharePdf(document) { launchShare(context, model, it, chooser = true) }
                        dismiss()
                    }
                }
                ShareStage.PAGE_SCOPE -> {
                    ActionRow(
                        Icons.Default.Image,
                        stringResource(R.string.share_only_this_page),
                        stringResource(R.string.common_page_number, page + 1)
                    ) { imageOptions(intArrayOf(page), several = false) }
                    ActionRow(
                        Icons.Default.Checklist,
                        stringResource(R.string.share_choose_pages),
                        stringResource(R.string.share_choose_pages_detail)
                    ) {
                        chosenPages = intArrayOf()
                        stage = ShareStage.PAGE_PICKER
                    }
                }
                ShareStage.PAGE_PICKER -> if (reader != null) {
                    val selected = remember(chosenPages) { chosenPages.toSet() }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(reader.info.sizes.size, key = { it }) { index ->
                            val checked = index in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = LectorSpacing.minTouchTarget)
                                    .toggleable(checked, role = Role.Checkbox) { select ->
                                        chosenPages = (if (select) selected + index else selected - index).sorted().toIntArray()
                                    }
                                    .padding(horizontal = LectorSpacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked, onCheckedChange = null)
                                Text(
                                    stringResource(R.string.common_page_number, index + 1),
                                    Modifier.padding(start = LectorSpacing.md)
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LectorSpacing.md, vertical = LectorSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (chosenPages.size == 1) stringResource(R.string.share_selected_pages_one)
                            else stringResource(R.string.share_selected_pages_other, chosenPages.size),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = { imageOptions(chosenPages, several = true) }, enabled = chosenPages.isNotEmpty()) {
                            Text(stringResource(R.string.common_continue))
                        }
                    }
                }
                ShareStage.IMAGE_OPTIONS -> if (reader != null) {
                    val pages = chosenPages.toList()
                    val summary = if (pages.size == 1) stringResource(R.string.share_whatsapp_summary_one)
                    else stringResource(R.string.share_whatsapp_summary_other, pages.size)
                    ActionRow(Icons.AutoMirrored.Filled.Chat, stringResource(R.string.share_whatsapp_direct), summary) {
                        model.shareImages(reader, pages) { launchShare(context, model, it, chooser = false, whatsapp = true) }
                        dismiss()
                    }
                    ActionRow(
                        Icons.Default.SaveAlt,
                        stringResource(R.string.share_save_device),
                        stringResource(R.string.share_folder_name)
                    ) {
                        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                            pendingPages = chosenPages
                            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else model.saveImages(reader, pages)
                    }
                    ActionRow(
                        Icons.Default.MoreHoriz,
                        stringResource(R.string.share_more_options),
                        stringResource(R.string.share_android_sheet_open)
                    ) {
                        model.shareImages(reader, pages) { launchShare(context, model, it, chooser = true) }
                        dismiss()
                    }
                }
            }
            if (stage != ShareStage.ROOT) {
                TextButton(onClick = ::goBack, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.common_back))
                }
            }
        }
    }
}

@Composable
fun ActionRow(icon: ImageVector, title: String, detail: String? = null, click: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmallEmphasized) },
        supportingContent = if (detail == null) null else ({ Text(detail) }),
        leadingContent = { IconBadge(icon) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LectorSpacing.minTouchTarget)
            .clickable(onClick = click)
    )
}

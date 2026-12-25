@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.cloudnx.lectorpdf

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model: LectorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) openIntent(intent)
        setContent { LectorApp(this, model) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    private fun openIntent(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri != null && uri.scheme == "content") model.open(uri, intent.flags)
    }
}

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
private fun LectorApp(activity: ComponentActivity, model: LectorViewModel) {
    val prefs by model.preferences.collectAsStateWithLifecycle()
    val screen by model.screen.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val passwordRequest by model.passwordRequest.collectAsStateWithLifecycle()
    val active by model.reader.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val dark = prefs.appearance == Appearance.DARK || prefs.appearance == Appearance.AMOLED ||
        prefs.appearance == Appearance.SYSTEM && systemDark
    val palette = lectorColors(prefs, dark, activity)
    val snackbar = remember { SnackbarHostState() }
    val density = LocalDensity.current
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
            val result = snackbar.showSnackbar(notice.message, actionLabel = if (notice.image != null) "Ver" else null,
                duration = if (notice.image != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed && notice.image != null) {
                val mime = activity.contentResolver.getType(notice.image) ?: "image/*"
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(notice.image, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try { activity.startActivity(intent) }
                catch (_: android.content.ActivityNotFoundException) { model.notice("La imagen está disponible en la galería.") }
            }
        }
    }

    BackHandler(screen != Screen.LIBRARY || busy != null) { if (busy == null) model.back() }
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * prefs.textScale)) {
        MaterialExpressiveTheme(colorScheme = palette, shapes = Shapes(
            small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp)
        )) {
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
                        ExtendedFloatingActionButton(onClick = { picker.launch(pdfPicker()) },
                            modifier = Modifier.padding(bottom = 96.dp),
                            icon = { Icon(Icons.Default.Add, null) }, text = { Text("Abrir PDF") })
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
                    title = { Text("PDF protegido") },
                    text = {
                        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                            label = { Text("Contraseña") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            isError = request.rejected,
                            supportingText = if (request.rejected) ({ Text("La contraseña es incorrecta.") }) else null)
                    },
                    confirmButton = { Button(onClick = { val entered = password; password = ""; model.submitPassword(entered) },
                        enabled = password.isNotEmpty()) { Text("Abrir") } },
                    dismissButton = { TextButton(onClick = model::dismissPassword) { Text("Cancelar") } }
                )
            }
            busy?.let { label ->
                Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp) {
                        Row(Modifier.padding(26.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(27.dp))
                            Text(label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MainNavigation(screen: Screen, select: (Screen) -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        shape = RoundedCornerShape(36.dp), color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f),
        shadowElevation = 10.dp) {
        Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceAround) {
            NavDestination(Icons.Default.Home, "Inicio", screen == Screen.LIBRARY) { select(Screen.LIBRARY) }
            NavDestination(Icons.Default.Build, "Herramientas", screen == Screen.TOOLS) { select(Screen.TOOLS) }
            NavDestination(Icons.Default.Settings, "Ajustes", screen == Screen.SETTINGS) { select(Screen.SETTINGS) }
        }
    }
}

@Composable
private fun RowScope.NavDestination(icon: ImageVector, label: String, selected: Boolean, click: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(onClick = click).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = color, modifier = Modifier.size(24.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelSmall)
    }
}

private fun lectorColors(prefs: Preferences, dark: Boolean, context: Context): ColorScheme {
    val mono = prefs.appearance == Appearance.AMOLED
    val sepia = prefs.appearance == Appearance.SEPIA
    val base = when {
        dark -> darkColorScheme(
            background = if (mono) Color.Black else Color(0xFF121212), onBackground = Color(0xFFF1F0F2),
            surface = if (mono) Color(0xFF0D0D0F) else Color(0xFF1E1E1E), onSurface = Color(0xFFF1F0F2),
            surfaceContainer = if (mono) Color(0xFF121214) else Color(0xFF1E1E1E),
            surfaceContainerHigh = if (mono) Color(0xFF18181B) else Color(0xFF28282C),
            surfaceContainerHighest = Color(0xFF303136), onSurfaceVariant = Color(0xFFB9B8BF),
            outline = Color(0xFF878891), outlineVariant = Color(0xFF38383E)
        )
        sepia -> lightColorScheme(
            background = Color(0xFFF2E6D4), surface = Color(0xFFFFF2DD), surfaceContainer = Color(0xFFF9ECD7),
            surfaceContainerHigh = Color(0xFFEFE0C8), surfaceContainerHighest = Color(0xFFE9D7BA),
            onSurface = Color(0xFF352B20), onBackground = Color(0xFF352B20), onSurfaceVariant = Color(0xFF625448),
            outlineVariant = Color(0xFFD7C6AD)
        )
        else -> lightColorScheme(
            background = Color(0xFFF4F4F5), surface = Color.White, surfaceContainer = Color(0xFFFCFCFF),
            surfaceContainerHigh = Color(0xFFECEEF3), surfaceContainerHighest = Color(0xFFE2E5ED),
            onBackground = Color(0xFF1B1C20), onSurface = Color(0xFF1B1C20), onSurfaceVariant = Color(0xFF50545E),
            outlineVariant = Color(0xFFD9DCE4)
        )
    }
    if (prefs.accent == Accent.DYNAMIC && Build.VERSION.SDK_INT >= 31) {
        val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return if (mono || sepia) base.copy(primary = dynamic.primary, onPrimary = dynamic.onPrimary,
            primaryContainer = dynamic.primaryContainer, onPrimaryContainer = dynamic.onPrimaryContainer,
            secondaryContainer = dynamic.secondaryContainer, onSecondaryContainer = dynamic.onSecondaryContainer)
        else dynamic
    }
    val color = when (prefs.accent) {
        Accent.GREEN -> if (dark) Color(0xFFA5D6AA) else Color(0xFF336640)
        Accent.PURPLE -> if (dark) Color(0xFFCDBCF7) else Color(0xFF62508D)
        Accent.ORANGE -> if (dark) Color(0xFFF5BA8D) else Color(0xFF8A4824)
        else -> if (dark) Color(0xFFADC3E1) else Color(0xFF335C9A)
    }
    val soft = androidx.compose.ui.graphics.lerp(base.surface, color, if (dark) .15f else .16f)
    return base.copy(primary = color, onPrimary = if (dark) Color(0xFF161E29) else Color.White,
        primaryContainer = soft, onPrimaryContainer = if (dark) color else base.onSurface,
        secondaryContainer = soft, onSecondaryContainer = if (dark) color else base.onSurface)
}

@Composable
fun TopHeading(title: String, back: (() -> Unit)? = null, titleLines: Int = 1, end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 65.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (back != null) RoundAction(Icons.AutoMirrored.Filled.ArrowBack, "Volver", back)
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            maxLines = titleLines, overflow = TextOverflow.Ellipsis)
        end()
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, click: () -> Unit, selected: Boolean = false, enabled: Boolean = true) {
    FilledTonalIconButton(onClick = click, enabled = enabled, modifier = Modifier.size(46.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )) { Icon(icon, label, Modifier.size(22.dp)) }
}

@Composable
fun IconBadge(icon: ImageVector, round: Boolean = false, modifier: Modifier = Modifier) {
    Surface(modifier.size(42.dp), shape = if (round) CircleShape else MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(21.dp)) }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(Locale.forLanguageTag("es")), modifier.padding(start = 4.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, outlined: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (outlined) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null) { Column(content = content) }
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
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {}
    }
    Surface(modifier, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
        val ready = bitmap
        if (ready != null) Image(ready.asImageBitmap(), "Miniatura del PDF", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
    }
}

@Composable
fun InputDialog(title: String, field: String, initial: String, dismiss: () -> Unit, submit: (String) -> Unit,
                keyboard: KeyboardType = KeyboardType.Text, valid: (String) -> Boolean = { it.isNotBlank() },
                error: String? = null, action: String = "Aceptar") {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        OutlinedTextField(text, { text = it }, label = { Text(field) }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard), singleLine = true,
            isError = error != null && text.isNotBlank() && !valid(text),
            supportingText = if (error != null && text.isNotBlank() && !valid(text)) ({ Text(error) }) else null)
    }, confirmButton = {
        Button(onClick = { submit(text); dismiss() }, enabled = valid(text)) { Text(action) }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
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
            clipData = ClipData.newUri(context.contentResolver, "Lector NX", first).apply {
                for (uri in share.uris.drop(1)) addItem(ClipData.Item(uri))
            }
        }
    if (whatsapp) {
        for (app in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                context.startActivity(Intent(intent).setPackage(app))
                return
            } catch (_: android.content.ActivityNotFoundException) {}
        }
    }
    try {
        context.startActivity(if (chooser || whatsapp) Intent.createChooser(intent, null) else intent)
    } catch (_: android.content.ActivityNotFoundException) {
        model.notice("No hay una aplicación disponible para compartir.")
    }
}


internal fun openPdfWith(context: Context, model: LectorViewModel, share: PreparedShare) {
    val uri = share.uris.single()
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, share.type).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newUri(context.contentResolver, "PDF de Lector NX", uri)
    }
    val chooser = Intent.createChooser(view, "Abrir PDF con").putExtra(
        Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java))
    )
    try { context.startActivity(chooser) }
    catch (_: ActivityNotFoundException) { model.notice("No hay otro lector de PDF disponible.") }
}

private enum class ShareStage { ROOT, PAGE_SCOPE, PAGE_PICKER, IMAGE_OPTIONS }

@Composable
fun ShareSheet(model: LectorViewModel, document: Document, reader: ReaderSession?, page: Int, dismiss: () -> Unit,
               lastImagePages: IntArray = intArrayOf(), rememberImagePages: (IntArray) -> Unit = {}) {
    val context = LocalContext.current
    var stage by rememberSaveable { mutableStateOf(ShareStage.ROOT) }
    var chosenPages by rememberSaveable { mutableStateOf(intArrayOf(page)) }
    var choosingSeveral by rememberSaveable { mutableStateOf(false) }
    var pendingPages by rememberSaveable { mutableStateOf(intArrayOf()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pages = pendingPages.toList()
        pendingPages = intArrayOf()
        if (granted && reader != null && pages.isNotEmpty()) model.saveImages(reader, pages)
        else if (!granted) model.notice("Concede el permiso de almacenamiento para guardar las imágenes.")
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
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 22.dp)) {
            val title = when (stage) {
                ShareStage.ROOT -> "Compartir"
                ShareStage.PAGE_SCOPE -> "¿Qué páginas quieres compartir?"
                ShareStage.PAGE_PICKER -> "Elegir páginas"
                ShareStage.IMAGE_OPTIONS -> if (chosenPages.size == 1) "Página ${chosenPages.first() + 1} como imagen"
                    else "${chosenPages.size} páginas como imágenes"
            }
            Text(title, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            when (stage) {
                ShareStage.ROOT -> {
                    if (reader != null) ActionRow(Icons.Default.Image, "Compartir la página como imagen", "Imágenes PNG") {
                        stage = ShareStage.PAGE_SCOPE
                    }
                    ActionRow(Icons.Default.PictureAsPdf, "Compartir el archivo PDF", "Documento completo") {
                        rememberImagePages(intArrayOf())
                        model.sharePdf(document) { launchShare(context, model, it, chooser = false) }
                        dismiss()
                    }
                    val lastPages = lastImagePages.filter { it in (reader?.info?.sizes?.indices ?: IntRange.EMPTY) }
                    val detail = when {
                        lastPages.size > 1 -> "Hoja de Android · ${lastPages.size} imágenes PNG"
                        lastPages.size == 1 -> "Hoja de Android · imagen PNG"
                        else -> "Hoja de Android · archivo PDF"
                    }
                    ActionRow(Icons.Default.MoreHoriz, "Más opciones", detail) {
                        if (reader != null && lastPages.isNotEmpty()) model.shareImages(reader, lastPages) { launchShare(context, model, it, chooser = true) }
                        else model.sharePdf(document) { launchShare(context, model, it, chooser = true) }
                        dismiss()
                    }
                }
                ShareStage.PAGE_SCOPE -> {
                    ActionRow(Icons.Default.Image, "Solo esta página", "Página ${page + 1}") {
                        imageOptions(intArrayOf(page), several = false)
                    }
                    ActionRow(Icons.Default.Checklist, "Elegir páginas", "Marca las páginas que quieras enviar juntas") {
                        chosenPages = intArrayOf()
                        stage = ShareStage.PAGE_PICKER
                    }
                }
                ShareStage.PAGE_PICKER -> if (reader != null) {
                    val selected = remember(chosenPages) { chosenPages.toSet() }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(reader.info.sizes.size, key = { it }) { index ->
                            val checked = index in selected
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, role = Role.Checkbox) { select ->
                                    chosenPages = (if (select) selected + index else selected - index).sorted().toIntArray()
                                }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked, onCheckedChange = null)
                                Text("Página ${index + 1}", Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (chosenPages.size == 1) "1 página seleccionada" else "${chosenPages.size} páginas seleccionadas",
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { imageOptions(chosenPages, several = true) }, enabled = chosenPages.isNotEmpty()) {
                            Text("Continuar")
                        }
                    }
                }
                ShareStage.IMAGE_OPTIONS -> if (reader != null) {
                    val pages = chosenPages.toList()
                    val summary = if (pages.size == 1) "Envía el PNG de la página" else "Envía ${pages.size} PNG en un solo envío"
                    ActionRow(Icons.AutoMirrored.Filled.Chat, "WhatsApp directo", summary) {
                        model.shareImages(reader, pages) { launchShare(context, model, it, chooser = false, whatsapp = true) }
                        dismiss()
                    }
                    ActionRow(Icons.Default.SaveAlt, "Guardar en el dispositivo", "Imágenes/Lector NX") {
                        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                            pendingPages = chosenPages
                            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else model.saveImages(reader, pages)
                    }
                    ActionRow(Icons.Default.MoreHoriz, "Más opciones", "Abrir la hoja de compartir de Android") {
                        model.shareImages(reader, pages) { launchShare(context, model, it, chooser = true) }
                        dismiss()
                    }
                }
            }
            if (stage != ShareStage.ROOT) TextButton(onClick = ::goBack, Modifier.align(Alignment.End)) { Text("Volver") }
        }
    }
}

@Composable
fun ActionRow(icon: ImageVector, title: String, detail: String? = null, click: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = if (detail == null) null else ({ Text(detail) }),
        leadingContent = { IconBadge(icon) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().clickable(onClick = click)
    )
}

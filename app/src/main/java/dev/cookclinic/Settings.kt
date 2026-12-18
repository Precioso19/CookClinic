package dev.cookclinic

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.net.toUri
import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import coil.ImageLoader
import coil.disk.DiskCache
import coil.imageLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val orders = listOf("Nombre", "Duración", "Última consulta")
internal data class Options(
    val theme: String = "Sistema", val compact: Boolean = false, val order: String = orders.first(),
    val auto: Boolean = false, val limit: Int = 64
) {
    fun save(prefs: SharedPreferences, server: String) = prefs.edit {
        putString("theme", theme)
        putBoolean("compact", compact)
        putString("order", order)
        putBoolean("auto/$server", auto)
        putInt("limit", limit)
    }

    companion object {
        fun read(prefs: SharedPreferences, server: String) = Options(
            prefs.getString("theme", null) ?: "Sistema", prefs.getBoolean("compact", false),
            prefs.getString("order", null) ?: orders.first(), prefs.getBoolean("auto/$server", false),
            prefs.getInt("limit", 64)
        )
    }
}

internal val LocalImages = staticCompositionLocalOf<ImageLoader?> { null }
// Coil requires a single DiskCache per directory, even across activity recreation.
private val caches = mutableMapOf<Int, DiskCache>()
internal fun newLoader(context: Context, limit: Int): ImageLoader {
    val cache = caches.getOrPut(limit) {
        val name = if (limit == 64) "image_cache" else "image_cache_$limit"
        DiskCache.Builder().directory(File(context.cacheDir, name))
            .maxSizeBytes(limit * 1024L * 1024L).build()
    }
    return ImageLoader.Builder(context.applicationContext).diskCache(cache).build()
}

@Composable
private fun Choices(values: List<String>, selected: String, select: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { label -> FilterChip(selected == label, { select(label) }, { Text(label) }) }
    }
}

@Composable
private fun SectionTitle(label: String) {
    Text(label, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalMaterial3Api::class, coil.annotation.ExperimentalCoilApi::class)
@Composable
internal fun SettingsScreen(
    state: AppState, options: Options, root: File, count: Int, configure: (Options) -> Unit,
    close: () -> Unit, connect: (String) -> Unit
) {
    val context = LocalContext.current
    val loader = LocalImages.current ?: context.imageLoader
    var editing by rememberSaveable { mutableStateOf(false) }
    var licenses by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    val usage by produceState("Calculando…", loader, count, revision) {
        value = withContext(Dispatchers.IO) {
            val pinned = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val cache = loader.diskCache?.size ?: 0L
            "Descargas en el móvil · ${Formatter.formatFileSize(context, pinned)}\nCaché de imágenes · ${Formatter.formatFileSize(context, cache)}"
        }
    }
    fun browse(url: String) = context.launchExternal(Intent(Intent.ACTION_VIEW, url.toUri()))
    fun clearCache(next: Options = options) {
        scope.launch {
            loader.memoryCache?.clear()
            withContext(Dispatchers.IO) { loader.diskCache?.clear() }
            if (next.limit != options.limit) configure(next)
            revision++
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(topBar = {
            TopAppBar(title = { Text("Ajustes") }, navigationIcon = {
                IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Cerrar ajustes") }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionTitle("Servidor")
                Text(state.server.ifBlank { "Sin configurar" })
                Text(when {
                    state.loading && state.selected == null -> "Conectando…"
                    state.connected -> "Última conexión correcta"
                    else -> "Sin conexión"
                }, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ editing = true }) { Text("Configurar servidor") }
                    if (state.server.isNotBlank()) TextButton({ connect(state.server) }) { Text("Reconectar") }
                }
                HorizontalDivider()
                SectionTitle("Apariencia")
                Choices(listOf("Sistema", "Claro", "Oscuro"), options.theme) { configure(options.copy(theme = it)) }
                SectionTitle("Recetario")
                Choices(listOf("Cuadrícula", "Lista"), if (options.compact) "Lista" else "Cuadrícula") {
                    configure(options.copy(compact = it == "Lista"))
                }
                Text("Ordenar por", style = MaterialTheme.typography.labelLarge)
                Choices(orders, options.order) { configure(options.copy(order = it)) }
                HorizontalDivider()
                SectionTitle("Sin conexión")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Descargar favoritos de este servidor", Modifier.weight(1f).padding(end = 12.dp))
                    Switch(options.auto, { configure(options.copy(auto = it)) }, enabled = state.api != null)
                }
                Text("Descargas de este servidor · $count", style = MaterialTheme.typography.bodyMedium)
                Text("Las copias se actualizan al conectar o actualizar la colección. Desactivar la opción conserva las descargas.", style = MaterialTheme.typography.bodySmall)
                SectionTitle("Almacenamiento")
                Text(usage)
                Text("Límite de caché temporal", style = MaterialTheme.typography.labelLarge)
                Choices(listOf("32 MB", "64 MB", "128 MB"), "${options.limit} MB") {
                    val limit = it.substringBefore(' ').toInt()
                    if (limit != options.limit) clearCache(options.copy(limit = limit))
                }
                Text("Cambiar el límite limpia la caché. Las fotos descargadas se conservan aparte.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ clearCache() }) { Text("Limpiar caché") }
                HorizontalDivider()
                SectionTitle("Acerca de")
                Text("CookClinic ${BuildConfig.VERSION_NAME}")
                TextButton({ browse("https://github.com/Precioso19/CookClinic") }) { Text("Proyecto en GitHub") }
                TextButton({ licenses = true }) { Text("Licencias") }
            }
        }
    }
    if (editing) ConnectionDialog(state.server, { editing = false }, connect)
    if (licenses) AlertDialog(onDismissRequest = { licenses = false }, title = { Text("Licencias") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Kotlin, AndroidX, Compose, Material, Coil, OkHttp y Okio")
            TextButton({ browse("https://www.apache.org/licenses/LICENSE-2.0") }) { Text("Apache License 2.0") }
            Text("Servidor compatible")
            TextButton({ browse("https://github.com/cooklang/cookcli/blob/main/LICENSE") }) { Text("CookCLI · MIT") }
        }
    }, confirmButton = { TextButton({ licenses = false }) { Text("Cerrar") } })
}

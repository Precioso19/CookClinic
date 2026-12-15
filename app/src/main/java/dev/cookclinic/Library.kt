package dev.cookclinic

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray

internal class Library(context: Context, server: String) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val stars = "favorites/$server"
    private val history = "recent/$server"
    val favorites get() = prefs.getStringSet(stars, emptySet()).orEmpty()
    val recent: List<String> get() {
        val paths = JSONArray(prefs.getString(history, "[]") ?: "[]")
        return List(paths.length()) { paths.getString(it) }
    }

    fun favorite(path: String, enabled: Boolean) {
        prefs.edit().putStringSet(stars, if (enabled) favorites + path else favorites - path).apply()
    }

    fun visit(path: String) {
        val paths = listOf(path) + (recent - path).take(19)
        prefs.edit().putString(history, JSONArray(paths).toString()).apply()
    }
}

@Composable
internal fun rememberLibrary(server: String): Library {
    val context = LocalContext.current.applicationContext
    return remember(server) { Library(context, server) }
}

internal fun folders(recipes: List<RecipeSummary>) = buildSet {
    for (recipe in recipes) {
        var folder = recipe.path.substringBeforeLast('/', "")
        while (folder.isNotEmpty()) {
            add(folder)
            folder = folder.substringBeforeLast('/', "")
        }
    }
}.sorted()

@Composable
internal fun Filters(
    recipes: List<RecipeSummary>, mode: String, tag: String, folder: String,
    onMode: (String) -> Unit, onTag: (String) -> Unit, onFolder: (String) -> Unit
) {
    val tags = remember(recipes) { recipes.flatMap { it.tags }.filter { it.isNotBlank() }.distinct().sorted() }
    val paths = remember(recipes) { folders(recipes) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (label in listOf("Favoritos", "Recientes")) {
            FilterChip(mode == label, { onMode(if (mode == label) "" else label) }, { Text(label) })
        }
        FilterMenu("Carpetas", paths, folder, onFolder)
        FilterMenu("Etiquetas", tags, tag, onTag)
    }
}

@Composable
private fun FilterMenu(label: String, options: List<String>, current: String, choose: (String) -> Unit) {
    if (options.isEmpty() && current.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        FilterChip(current.isNotEmpty(), { expanded = true }, { Text(current.ifEmpty { label } + " ▾") })
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("Todas") }, { choose(""); expanded = false })
            options.forEach { value ->
                DropdownMenuItem({ Text(value) }, { choose(value); expanded = false })
            }
        }
    }
}

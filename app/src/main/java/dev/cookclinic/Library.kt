package dev.cookclinic

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import org.json.JSONArray

internal class Library(context: Context, server: String) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val stars = "favorites/$server"
    private val history = "recent/$server"
    private val progress = "step/${server.length}/$server/"
    var cookingTextSize: Int
        get() = prefs.getInt("cookingTextSize", 24)
        set(value) = prefs.edit { putInt("cookingTextSize", value) }

    fun step(path: String, count: Int): Int =
        prefs.getInt(progress + path, 0).takeIf { it in 0 until count } ?: 0

    fun saveStep(path: String, index: Int) {
        prefs.edit {
            if (index == 0) remove(progress + path) else putInt(progress + path, index)
        }
    }

    val favorites get() = prefs.getStringSet(stars, emptySet()).orEmpty()
    val visits get() = JSONArray(prefs.getString(history, "[]") ?: "[]").strings()
    val recent get() = visits.take(20)

    fun favorite(path: String, enabled: Boolean) {
        prefs.edit { putStringSet(stars, if (enabled) favorites + path else favorites - path) }
    }

    fun visit(path: String) {
        val paths = listOf(path) + (visits - path)
        prefs.edit { putString(history, JSONArray(paths).toString()) }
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
    for (label in listOf("Favoritos", "Recientes")) {
        FilterChip(mode == label, { onMode(if (mode == label) "" else label) }, { Text(label) })
    }
    FilterMenu("Carpetas", paths, folder, onFolder)
    FilterMenu("Etiquetas", tags, tag, onTag)
}

@Composable
internal fun FilterMenu(label: String, options: List<String>, current: String, choose: (String) -> Unit, reset: Boolean = true) {
    if (options.isEmpty() && current.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        FilterChip(reset && current.isNotEmpty(), { expanded = true }, { Text(current.ifEmpty { label } + " ▾") })
        DropdownMenu(expanded, { expanded = false }) {
            if (reset) DropdownMenuItem({ Text("Todas") }, { choose(""); expanded = false })
            options.forEach { value ->
                DropdownMenuItem({ Text(value) }, { choose(value); expanded = false })
            }
        }
    }
}

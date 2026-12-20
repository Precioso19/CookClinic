package dev.cookclinic

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.math.roundToInt

data class CookTimer(val label: String, val seconds: Int)

internal fun cookTimer(timer: JSONObject): CookTimer? {
    val quantity = timer.optJSONObject("quantity") ?: return null
    val unit = quantity.string("unit")
    val factor = when (unit.lowercase()) {
        "s", "sec", "secs", "second", "seconds", "seg", "segundo", "segundos" -> 1
        "m", "min", "mins", "minute", "minutes", "minuto", "minutos" -> 60
        "h", "hr", "hrs", "hour", "hours", "hora", "horas" -> 3600
        else -> return null
    }
    val number = quantity.optJSONObject("value")?.optJSONObject("value") ?: return null
    val amount = when (number.string("type")) {
        "regular" -> number.optDouble("value")
        "fraction" -> number.optDouble("whole", 0.0) + number.optDouble("num") / number.optDouble("den")
        else -> return null
    }
    val seconds = amount * factor
    if (seconds !in 1.0..86400.0) return null
    return CookTimer(listOf(timer.string("name"), RecipeJson.quantity(quantity)).filter { it.isNotBlank() }.joinToString(" · "), seconds.roundToInt())
}

internal fun RecipeDetail.sharedText() = buildString {
    appendLine(title)
    metadata.firstOrNull { it.first == "servings" }?.let { appendLine("Raciones: ${it.second}") }
    appendLine("\nIngredientes")
    ingredients.forEach { appendLine("• " + listOf(it.quantity, it.name, it.note).filter(String::isNotBlank).joinToString(" ")) }
    appendLine("\nPreparación")
    sections.forEach { section ->
        if (section.name.isNotBlank()) appendLine(section.name)
        var step = 0
        section.paragraphs.forEach {
            if (it.isStep) append("${++step}. ")
            appendLine(it.text)
        }
    }
}

internal fun Context.launchExternal(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "No hay una aplicación compatible.", Toast.LENGTH_LONG).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, "Android no permitió abrir la aplicación.", Toast.LENGTH_LONG).show()
    }
}

internal data class Instruction(val section: String, val key: Pair<Int, Int>, val paragraph: Paragraph)

internal fun instructions(recipe: RecipeDetail) = recipe.sections.flatMapIndexed { index, section ->
    var step = 0
    section.paragraphs.map {
        Instruction(section.name, (index + 1) to (if (it.isStep) ++step else 0), it)
    }
}

@Composable
internal fun CookingScreen(
    state: AppState, recipe: RecipeDetail, modifier: Modifier, steps: List<Instruction>,
    index: Int, moveTo: (Int) -> Unit, checked: MutableMap<Int, Boolean>, exit: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    BackHandler(onBack = exit)
    val library = rememberLibrary(state.server)
    var size by remember { mutableIntStateOf(library.cookingTextSize) }
    var showIngredients by rememberSaveable { mutableStateOf(false) }
    if (showIngredients) {
        AlertDialog(onDismissRequest = { showIngredients = false },
            title = { Text("Ingredientes") },
            text = { LazyColumn { ingredients(recipe, checked) } },
            confirmButton = { TextButton({ showIngredients = false }) { Text("Cerrar") } })
    }
    val current = steps[index]
    val photos by produceState(state.local?.photos.orEmpty(), state.selected, state.local) {
        if (state.local != null) {
            value = state.local.photos
            return@produceState
        }
        val path = state.selected?.path ?: return@produceState
        try {
            value = state.api?.stepPhotos(path).orEmpty()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Photos are optional when the server is offline or lacks recipe_image.
        }
    }
    Column(modifier.padding(horizontal = 20.dp)) {
        LinearProgressIndicator(progress = { (index + 1f) / steps.size }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (recipe.ingredients.isNotEmpty()) {
                    TextButton({ showIngredients = true }) { Text("Ingredientes") }
                }
            }
            for (change in listOf(-4, 4)) {
                val larger = change > 0
                TextButton({
                    size += change
                    library.cookingTextSize = size
                }, Modifier.width(52.dp).semantics {
                    contentDescription = if (larger) "Aumentar texto" else "Reducir texto"
                }, enabled = size + change in 16..40, contentPadding = PaddingValues(0.dp)) {
                    Text(if (larger) "A+" else "A−")
                }
            }
        }
        key(index) {
            Column(Modifier.weight(1f).fillMaxWidth().pointerInput(index, steps.size) {
                val threshold = 56.dp.toPx()
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { _, dx -> distance += dx },
                    onDragEnd = {
                        when {
                            distance < -threshold && index < steps.lastIndex -> moveTo(index + 1)
                            distance > threshold && index > 0 -> moveTo(index - 1)
                        }
                    }
                )
            }.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val kind = if (current.paragraph.isStep) "Paso" else "Nota"
                Text(listOf(current.section, "$kind ${index + 1} de ${steps.size}").filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(current.paragraph.text, style = MaterialTheme.typography.headlineSmall,
                    fontSize = size.sp, lineHeight = (size + 8).sp)
                current.paragraph.timers.forEach { timer ->
                    FilledTonalButton(onClick = {
                        context.launchExternal(Intent(AlarmClock.ACTION_SET_TIMER)
                            .putExtra(AlarmClock.EXTRA_LENGTH, timer.seconds)
                            .putExtra(AlarmClock.EXTRA_MESSAGE, recipe.title + " · " + timer.label))
                    }) { Text("Temporizador · ${timer.label}") }
                }
                photos[current.key]?.let { RecipePhoto(it, "Paso ${index + 1}", Modifier.fillMaxWidth().height(220.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton({ moveTo(index - 1) }, enabled = index > 0) { Text("Anterior") }
            val last = index == steps.lastIndex
            Button({
                if (last) {
                    moveTo(0)
                    exit()
                } else moveTo(index + 1)
            }) { Text(if (last) "Terminar" else "Siguiente") }
        }
    }
}

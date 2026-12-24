package dev.cookclinic

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun LocalDate.monday(): LocalDate = with(DayOfWeek.MONDAY)
internal fun LocalDate.week(): List<LocalDate> {
    val start = monday()
    return (0L..6L).map { start.plusDays(it) }
}

internal data class Slot(val day: LocalDate, val index: Int) : Serializable
internal enum class Delivery { READY, REVIEW, SENT }
internal data class Meal(
    val path: String, val title: String, val base: Int? = null, val portions: Int? = base,
    val delivery: Delivery = Delivery.READY
) : Serializable {
    fun summary() = RecipeSummary(path, title, "", emptyList())
}

internal fun RecipeDetail.servings() = metadata.firstOrNull { it.first == "servings" }?.second?.toDoubleOrNull()
    ?.takeIf { it in 1.0..Int.MAX_VALUE.toDouble() && it % 1.0 == 0.0 }?.toInt()

internal fun Map<Slot, Meal>.onDay(day: LocalDate) =
    (0..3).mapNotNull { index ->
        val key = Slot(day, index)
        get(key)?.let { key to it }
    }

internal fun Map<Slot, Meal>.copies(from: LocalDate, to: LocalDate, wholeWeek: Boolean): Map<Slot, Meal> {
    val result = mutableMapOf<Slot, Meal>()
    val dates = if (wholeWeek) from.week() else listOf(from)
    dates.forEachIndexed { offset, date ->
        val destination = if (wholeWeek) to.monday().plusDays(offset.toLong()) else to
        for ((slot, meal) in onDay(date)) {
            val target = Slot(destination, slot.index)
            if (target !in this) result[target] = meal.copy(delivery = Delivery.READY)
        }
    }
    return result
}

internal fun List<RecipeSummary>.candidates(
    favorites: Set<String>?, folder: String, tag: String, minutes: Int?
) = filter {
    (favorites == null || it.path in favorites) &&
        (folder.isEmpty() || it.path.startsWith("$folder/")) && (tag.isEmpty() || tag in it.tags) &&
        (minutes == null || (it.minutes != null && it.minutes <= minutes))
}

internal fun List<RecipeSummary>.excluding(used: Set<String>) = filterNot { it.path in used }

internal data class Order(val slot: Slot, val meal: Meal, val recipe: ShoppingRecipe)

internal fun Meal.order(slot: Slot, detail: RecipeDetail, selected: Set<String>): Order? {
    val scale = if (portions == null) 1.0 else portions.toDouble() / (detail.servings() ?: return null)
    val optional = detail.optionalIngredients.filter { it in selected }
    return Order(slot, this, ShoppingRecipe(path, scale, detail.references, optional))
}

internal val defaultMeals = listOf("Desayuno", "Almuerzo", "Merienda", "Cena")

// One local calendar per normalized server URL. Dates are civil days, independent of time zone offsets.
internal class MealPlan(context: Context, val server: String) {
    private val prefs = context.getSharedPreferences("mealPlans", Context.MODE_PRIVATE)
    private val labelsKey = "labels/$server"
    var labels by mutableStateOf(prefs.getString(labelsKey, null)?.let { JSONArray(it).strings() } ?: defaultMeals)
        private set
    var meals by mutableStateOf(read())
        private set
    var sending by mutableStateOf(false)
        private set
    var result by mutableStateOf<String?>(null)

    private fun Slot.key() = "$server#$day#$index"

    private fun read() = prefs.all.filterKeys { it.startsWith("$server#") }.values.associate { value ->
        val json = JSONObject(value as String)
        val slot = Slot(LocalDate.parse(json.getString("date")), json.getInt("slot"))
        slot to Meal(json.getString("path"), json.getString("title"), json.optInt("base").takeIf { n -> n > 0 },
            json.optInt("portions").takeIf { n -> n > 0 }, Delivery.valueOf(json.getString("delivery")))
    }

    fun rename(names: List<String>) {
        require(names.size == 4 && names.none(String::isBlank) && names.distinct().size == 4)
        labels = names
        prefs.edit { putString(labelsKey, JSONArray(names).toString()) }
    }

    private fun Meal.encode(slot: Slot) = JSONObject()
        .put("date", slot.day.toString()).put("slot", slot.index)
        .put("path", path).put("title", title).put("base", base)
        .put("portions", portions).put("delivery", delivery.name).toString()

    private fun save(changes: Map<Slot, Meal>, previous: Slot? = null) {
        prefs.edit {
            if (previous != null) remove(previous.key())
            changes.forEach { (slot, meal) -> putString(slot.key(), meal.encode(slot)) }
        }
        meals = (if (previous == null) meals else meals - previous) + changes
    }

    fun place(target: Slot, meal: Meal, from: Slot? = null) {
        if (sending || (target != from && target in meals)) return
        save(mapOf(target to meal), from)
    }

    fun remove(slot: Slot) {
        if (!sending) save(emptyMap(), slot)
    }

    fun copy(from: LocalDate, to: LocalDate, wholeWeek: Boolean) {
        if (!sending) save(meals.copies(from, to, wholeWeek))
    }

    // Persist the uncertain state before each non-idempotent POST, including across process death.
    @android.annotation.SuppressLint("UseKtx")
    suspend fun send(orders: List<Order>, post: suspend (ShoppingRecipe) -> Unit) {
        if (sending || orders.isEmpty()) return
        sending = true
        var count = 0
        try {
            for ((slot, meal, recipe) in orders) {
                if (meal.delivery != Delivery.READY || meals[slot] != meal) continue
                val uncertain = meal.copy(delivery = Delivery.REVIEW)
                check(withContext(Dispatchers.IO) {
                    prefs.edit().putString(slot.key(), uncertain.encode(slot)).commit()
                })
                meals = meals + (slot to uncertain)
                post(recipe)
                save(mapOf(slot to meal.copy(delivery = Delivery.SENT)))
                count++
            }
            result = "Comidas añadidas a Compras: $count."
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            result = "Envío detenido. Comidas confirmadas: $count. Revisa Compras antes de repetir la que quedó sin confirmar."
        } finally {
            sending = false
        }
    }
}

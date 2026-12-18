package dev.cookclinic

import java.text.Normalizer
import java.util.Locale
import org.json.JSONObject

/** Normalize each recipe once when the collection changes, rather than on every keystroke. */
internal class RecipeSearch(recipes: List<RecipeSummary>) {
    private val entries = recipes.map { recipe ->
        recipe to normalize(listOf(recipe.title, recipe.description, recipe.tags.joinToString(" ")).joinToString("\n"))
    }
    fun find(query: String): List<RecipeSummary> {
        val normalized = normalize(query)
        return entries.mapNotNull { (recipe, text) -> if (normalized in text) recipe else null }
    }
    companion object {
        private val marks = Regex("\\p{M}+")
        fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(marks, "").lowercase(Locale.ROOT).trim()
    }
}
private val timePart = Regex("""(\d+)\s*(horas?|hours?|hrs?|h|minutos?|minutes?|mins?|m)""")

internal fun durationMinutes(meta: JSONObject): Int? {
    fun parse(key: String): Int? {
        val value = meta.string(key).lowercase().removePrefix("pt").trim()
        value.toIntOrNull()?.let { return it.takeIf { n -> n >= 0 } }
        if (value.isEmpty() || timePart.replace(value, "").isNotBlank()) return null
        return timePart.findAll(value).sumOf { match ->
            val amount = match.groupValues[1].toIntOrNull() ?: 0
            if (match.groupValues[2].startsWith("h")) amount * 60 else amount
        }
    }
    return parse("time") ?: parse("total time") ?: listOfNotNull(parse("prep time"), parse("cook time"))
        .takeIf { it.isNotEmpty() }?.sum()
}

internal fun List<RecipeSummary>.ordered(order: String, recent: List<String>): List<RecipeSummary> {
    val byTitle = compareBy<RecipeSummary> { RecipeSearch.normalize(it.title) }
    return sortedWith(when (order) {
        "Duración" -> compareBy<RecipeSummary> { it.minutes ?: Int.MAX_VALUE }.then(byTitle)
        "Última consulta" -> {
            val rank = recent.withIndex().associate { it.value to it.index }
            compareBy<RecipeSummary> { rank[it.path] ?: Int.MAX_VALUE }.then(byTitle)
        }
        else -> byTitle
    })
}

internal fun RecipeDetail.ingredientText() = ingredients.joinToString("\n") { RecipeSearch.normalize(it.name) }

internal fun String.matchesIngredients(query: String) =
    RecipeSearch.normalize(query).split(Regex("\\s+")).all { it in this }

internal fun RecipeDetail.hasIngredients(query: String) = ingredientText().matchesIngredients(query)

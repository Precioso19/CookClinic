package dev.cookclinic

import java.text.Normalizer
import java.util.Locale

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
        private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(marks, "").lowercase(Locale.ROOT).trim()
    }
}

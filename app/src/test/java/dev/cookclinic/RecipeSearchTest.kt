package dev.cookclinic

import org.junit.Assert.*
import org.junit.Test

class RecipeSearchTest {
    private val recipes = listOf(
        RecipeSummary("Avena.cook", "Avena con plátano", "Desayuno fácil", listOf("rápido")),
        RecipeSummary("Ensalada.cook", "Ensalada", "Con limón", listOf("ITALIAN"))
    )
    @Test fun `accented unaccented and decomposed spelling find the same recipe`() {
        val search = RecipeSearch(recipes)
        listOf("platano", "PLÁTANO", "pla\u0301tano", " plátano ").forEach { assertEquals(listOf(recipes[0]), search.find(it)) }
    }
    @Test fun `description and tags also ignore case and accents`() {
        val search = RecipeSearch(recipes)
        assertEquals(listOf(recipes[0]), search.find("FACIL"))
        assertEquals(listOf(recipes[0]), search.find("rapido"))
        assertEquals(listOf(recipes[1]), search.find("LIMON"))
        assertEquals(listOf(recipes[1]), search.find("italian"))
    }
    @Test fun `clearing returns all recipes and unknown text returns none`() {
        val search = RecipeSearch(recipes)
        assertEquals(recipes, search.find(""))
        assertTrue(search.find("zzzzxqv").isEmpty())
    }
}

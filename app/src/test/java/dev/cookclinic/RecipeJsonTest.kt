package dev.cookclinic

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecipeJsonTest {
    private fun fixture(name: String) = JSONObject(javaClass.getResource("/$name")!!.readText())
    @Test fun `CookCLI directory tree yields relative recipe paths and typed tags`() {
        val recipe = RecipeJson.listing(fixture("tree.json")).single()
        assertEquals("Breakfast/Easy Pancakes.cook", recipe.path)
        assertEquals(listOf("breakfast", "quick"), recipe.tags)
    }
    @Test fun `legacy absolute roots and menu entries are handled`() {
        val tree = fixture("tree.json")
        tree.put("path", "/srv/recipes")
        val children = tree.getJSONObject("children").getJSONObject("Breakfast").getJSONObject("children")
        children.getJSONObject("Easy Pancakes").put("path", "/srv/recipes/Breakfast/Easy Pancakes.cook")
        children.put("Menu", JSONObject("""{"name":"Menu","path":"/srv/recipes/Menu.menu","recipe":{},"children":{}}"""))
        assertEquals("Breakfast/Easy Pancakes.cook", RecipeJson.listing(tree).single().path)
    }
    @Test fun `CookCLI detail resolves steps and aggregated ingredient quantities`() {
        val recipe = RecipeJson.detail(fixture("recipe.json"), "Pancakes")
        assertEquals("6", recipe.ingredients.single().quantity)
        assertEquals("Crack the eggs into a blender.", recipe.sections.single().paragraphs.single().text)
        assertEquals("/api/static/Breakfast/Easy%20Pancakes.jpg", recipe.image)
        assertTrue(recipe.metadata.contains("servings" to "4"))
    }
    @Test fun `ranges fractions text and units keep their meaning`() {
        assertEquals("1–2 g", RecipeJson.quantity(JSONObject("""{"unit":"g","value":{"type":"range","start":{"type":"regular","value":1},"end":{"type":"regular","value":2}}}""")))
        assertEquals("1 1/2", RecipeJson.quantity(JSONObject("""{"type":"fraction","whole":1,"num":1,"den":2}""")))
        assertEquals("al gusto", RecipeJson.quantity(JSONObject("""{"type":"text","value":"al gusto"}""")))
    }
    @Test fun `live CookCLI 0_42_0 response renders timers cookware and quantities`() {
        val recipe = RecipeJson.detail(fixture("cookcli-0.42.0-pancakes.json"), "Easy Pancakes")
        assertEquals(6, recipe.ingredients.size)
        assertEquals("125 g", recipe.ingredients[1].quantity)
        assertEquals("Pour into a bowl and leave to stand for 15 minutes.", recipe.sections.single().paragraphs[1].text)
        assertTrue(recipe.sections.single().paragraphs[2].text.contains("large non-stick frying pan"))
        assertEquals(7, recipe.sections.single().paragraphs.size)
    }
    @Test fun `absent optional metadata and text notes do not break detail`() {
        val recipe = RecipeJson.detail(JSONObject("""{"recipe":{"sections":[{"name":"Nota","content":[{"type":"text","value":"Dejar reposar."}]}]}}"""), "Sopa")
        assertEquals("Sopa", recipe.title)
        assertFalse(recipe.sections.single().paragraphs.single().isStep)
        assertNull(recipe.image)
    }
}

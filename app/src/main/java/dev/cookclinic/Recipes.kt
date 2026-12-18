package dev.cookclinic

import org.json.JSONArray
import org.json.JSONObject

data class RecipeSummary(val path: String, val title: String, val description: String, val tags: List<String>, val minutes: Int? = null)
data class Ingredient(val name: String, val quantity: String, val note: String)
data class Section(val name: String, val paragraphs: List<Paragraph>)
data class Paragraph(val text: String, val isStep: Boolean, val timers: List<CookTimer> = emptyList())
data class RecipeDetail(
    val title: String, val image: String?, val ingredients: List<Ingredient>, val cookware: List<String>,
    val sections: List<Section>, val metadata: List<Pair<String, String>>,
    val references: List<String> = emptyList(),
    val optionalIngredients: List<String> = emptyList()
)

internal fun JSONObject.string(key: String): String = if (isNull(key)) "" else optString(key)
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

object RecipeJson {
    fun listing(json: JSONObject): List<RecipeSummary> {
        val result = mutableListOf<RecipeSummary>()
        val root = json.string("path").replace('\\', '/').trimEnd('/')
        fun walk(node: JSONObject) {
            val info = node.optJSONObject("recipe")
            val full = node.string("path").replace('\\', '/')
            val path = if (root.isNotEmpty()) full.removePrefix("$root/") else full
            if (info != null && path.endsWith(".cook", ignoreCase = true)) {
                val meta = info.optJSONObject("metadata") ?: JSONObject()
                val tags = when (val value = meta.opt("tags")) {
                    is JSONArray -> (0 until value.length()).map { value.optString(it) }
                    is String -> value.split(',').map { it.trim() }
                    else -> emptyList()
                }
                result += RecipeSummary(path, meta.string("title").ifBlank { node.string("name").removeSuffix(".cook") },
                    meta.string("description"), tags, durationMinutes(meta))
            }
            node.optJSONObject("children")?.let { children -> children.keys().forEach { key -> children.optJSONObject(key)?.let(::walk) } }
        }
        walk(json)
        return result.sortedBy { it.title.lowercase() }
    }

    fun quantity(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is Number -> if (value.toDouble() % 1.0 == 0.0) value.toLong().toString() else value?.toString().orEmpty()
        is String -> value
        is JSONObject -> when (value.string("type")) {
            "range" -> "${quantity(value.opt("start"))}–${quantity(value.opt("end"))}"
            "fraction" -> {
                val whole = quantity(value.opt("whole")).takeUnless { it == "0" || it.isEmpty() }
                listOfNotNull(whole, "${quantity(value.opt("num"))}/${quantity(value.opt("den"))}").joinToString(" ")
            }
            else -> {
                val number = quantity(value.opt("value"))
                listOf(number, value.string("unit")).filter { it.isNotBlank() }.joinToString(" ")
            }
        }
        else -> value.toString()
    }

    fun detail(json: JSONObject, fallbackTitle: String): RecipeDetail {
        val recipe = json.getJSONObject("recipe")
        val meta = recipe.optJSONObject("metadata")?.optJSONObject("map") ?: JSONObject()
        val ingredients = recipe.optJSONArray("ingredients") ?: JSONArray()
        val cookware = recipe.optJSONArray("cookware") ?: JSONArray()
        val timers = recipe.optJSONArray("timers") ?: JSONArray()
        val inline = recipe.optJSONArray("inline_quantities") ?: JSONArray()
        fun name(item: JSONObject) = item.string("alias").ifBlank { item.string("name") }
        fun render(item: JSONObject): String = when (item.string("type")) {
            "text" -> item.string("value")
            "inlineQuantity", "inline_quantity" -> quantity(inline.opt(item.optInt("index")))
            "ingredient", "cookware", "timer" -> {
                val items = when (item.string("type")) { "ingredient" -> ingredients; "cookware" -> cookware; else -> timers }
                val component = items.optJSONObject(item.optInt("index")) ?: JSONObject()
                if (item.string("type") == "timer") listOf(name(component), quantity(component.opt("quantity"))).filter { it.isNotBlank() }.joinToString(" ") else name(component)
            }
            else -> item.string("value")
        }
        val groups = recipe.optJSONArray("grouped_ingredients")
        val ingredientList = if (groups != null) groups.objects().map { group ->
            val item = ingredients.optJSONObject(group.optInt("index")) ?: JSONObject()
            val quantities = group.optJSONArray("quantities") ?: JSONArray()
            Ingredient(name(item), (0 until quantities.length()).map { quantity(quantities.opt(it)) }.filter { it.isNotBlank() }.joinToString(" + "), item.string("note"))
        } else ingredients.objects().filter { it.optJSONObject("relation")?.optJSONObject("relation")?.string("type") != "reference" }.map { Ingredient(name(it), quantity(it.opt("quantity")), it.string("note")) }
        val sections = recipe.optJSONArray("sections")?.objects()?.map { section ->
            Section(section.string("name"), section.optJSONArray("content")?.objects()?.map { content ->
                val value = content.opt("value")
                val parts = (value as? JSONObject)?.optJSONArray("items")?.objects()
                val text = parts?.joinToString("") { render(it) } ?: value?.toString().orEmpty()
                val alarms = parts.orEmpty().filter { it.string("type") == "timer" }.mapNotNull {
                    timers.optJSONObject(it.optInt("index", -1))?.let(::cookTimer)
                }
                Paragraph(text, content.string("type") == "step", alarms)
            }.orEmpty())
        }.orEmpty()
        val metadata = meta.keys().asSequence().filter { it !in setOf("title", "image", "images", "picture", "pictures") }.map { key ->
            val value = meta.opt(key)
            key to if (value is JSONArray) (0 until value.length()).joinToString(", ") { value.optString(it) } else value?.toString().orEmpty()
        }.toList()
        val references = ingredients.objects().mapNotNull { item ->
            val ref = item.optJSONObject("reference") ?: return@mapNotNull null
            val parts = ref.optJSONArray("components") ?: JSONArray()
            ((0 until parts.length()).map { parts.getString(it) } + ref.getString("name")).joinToString("/")
        }.distinct()
        val optional = ingredients.objects().filter { "OPT" in it.string("modifiers") }
            .map { it.string("name") }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        return RecipeDetail(meta.string("title").ifBlank { fallbackTitle }, json.string("image").ifBlank { null },
            ingredientList, cookware.objects().map { name(it) }, sections, metadata, references, optional)
    }
}

package dev.cookclinic

import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

data class ShoppingRecipe(val path: String, val scale: Double, val references: List<String>, val optional: List<String> = emptyList())
data class ExtraItem(val name: String, val quantity: String?)
data class ListEntry(val path: String, val name: String, val scale: Double, val index: Int)
data class Product(val name: String, val quantity: String, val optional: Boolean = false, val draftId: String? = null) {
    val key = draftId ?: name.lowercase()
    val label = if (optional) "$name (opcional)" else name
}
data class Aisle(val name: String, val products: List<Product>)
data class ShoppingList(
    val entries: List<ListEntry> = emptyList(),
    val aisles: List<Aisle> = emptyList(),
    val checked: Set<String> = emptySet(),
    val warnings: List<String> = emptyList(),
    val extras: List<ExtraItem> = emptyList()
) {
    val total = aisles.sumOf { it.products.size }
    val purchased = aisles.sumOf { aisle -> aisle.products.count { it.key in checked } }

    fun pendingText() = buildString {
        append("Lista de compras")
        for (aisle in aisles) {
            val pending = aisle.products.filterNot { it.key in checked }
            if (pending.isEmpty()) continue
            append("\n\n").append(aisle.name)
            for (product in pending) {
                append("\n• ").append(product.label)
                if (product.quantity.isNotBlank()) append(" · ").append(product.quantity)
            }
        }
    }
}

enum class ShoppingChange { LIST, CHECKED }

interface ShoppingService {
    suspend fun shoppingList(): ShoppingList
    suspend fun checkedProducts(): Set<String>
    suspend fun addRecipe(recipe: ShoppingRecipe)
    suspend fun addItem(line: String): String
    suspend fun removeItem(item: ExtraItem)
    suspend fun removeRecipe(entry: ListEntry)
    suspend fun checkProduct(name: String, checked: Boolean)
    fun shoppingChanges(): Flow<ShoppingChange>
}

internal fun JSONArray.strings() = (0 until length()).map { getString(it) }

internal object ShoppingJson {
    // CookCLI stores the selection. Its aggregation endpoint takes recipes, menu contents and loose items.
    fun aggregateRequest(entries: JSONArray, extras: JSONArray): JSONArray {
        val result = JSONArray()
        fun add(entry: JSONObject, menu: String? = null) {
            val recipe = JSONObject().put("recipe", entry.getString("path")).put("scale", entry.optDouble("scale", 1.0))
            if (menu != null) recipe.put("menu", menu)
            if (entry.has("recipes")) recipe.put("included_references", JSONArray())
            else entry.optJSONArray("included_references")?.let { recipe.put("included_references", it) }
            entry.optJSONArray("optional_ingredients")?.let { recipe.put("optional_ingredients", it) }
            result.put(recipe)
        }
        for (entry in entries.objects()) {
            add(entry)
            for (nested in entry.optJSONArray("recipes")?.objects().orEmpty()) add(nested, entry.getString("path"))
        }
        for (extra in extras.objects()) {
            val item = JSONObject().put("name", extra.getString("name"))
            if (!extra.isNull("quantity")) item.put("quantity", extra.getString("quantity"))
            result.put(item)
        }
        return result
    }

    fun parse(entries: JSONArray, json: JSONObject): ShoppingList {
        val recipes = entries.objects().mapIndexed { index, item ->
            val path = item.getString("path")
            ListEntry(path, item.string("name").ifBlank { path }, item.optDouble("scale", 1.0), index)
        }
        val aisles = json.getJSONArray("categories").objects().map { category ->
            val title = category.getString("category")
            val products = category.getJSONArray("items").objects().map { product ->
                val amounts = product.getJSONArray("quantities")
                val quantity = (0 until amounts.length()).map { RecipeJson.quantity(amounts.get(it)) }
                    .filter { it.isNotBlank() }.joinToString(" + ")
                Product(product.getString("name"), quantity, product.optBoolean("optional"))
            }
            Aisle(if (title == "other") "Otros" else title, products)
        }
        val warnings = buildList {
            if (json.string("pantry_error").isNotBlank()) add("CookCLI no pudo descontar la despensa.")
            addAll(json.optJSONArray("warnings")?.strings().orEmpty())
        }
        return ShoppingList(recipes, aisles, json.optJSONArray("checked")?.strings().orEmpty().map { it.lowercase() }.toSet(), warnings)
    }
}

package dev.cookclinic

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class Draft(val id: String, val line: String, val done: Boolean = false, val review: Boolean = false)

// One snapshot per normalized server, including the URL prefix. Only local edits are replayed.
internal class ShoppingCache(context: Context, private val server: String) {
    private val prefs = context.getSharedPreferences("shopping-v1", Context.MODE_PRIVATE)

    fun read(): ShoppingState {
        val raw = prefs.getString(server, null) ?: return ShoppingState()
        return try {
            val json = JSONObject(raw)
            val cart = json.optJSONObject("cart")?.let { data ->
                val entries = data.getJSONArray("entries").objects().mapIndexed { i, item ->
                    ListEntry(item.getString("path"), item.getString("name"), item.getDouble("scale"), i)
                }
                val aisles = data.getJSONArray("aisles").objects().map { group ->
                    Aisle(group.getString("name"), group.getJSONArray("products").objects().map {
                        Product(it.getString("name"), it.getString("quantity"), it.getBoolean("optional"))
                    })
                }
                val extras = data.getJSONArray("extras").objects().map {
                    ExtraItem(it.getString("name"), it.string("quantity").ifBlank { null })
                }
                ShoppingList(entries, aisles, data.getJSONArray("checked").strings().toSet(),
                    data.getJSONArray("warnings").strings(), extras)
            }
            val pending = json.getJSONObject("pending")
            ShoppingState(list = cart, lastSync = json.getLong("time"), conflict = json.string("conflict").ifBlank { null },
                pending = pending.keys().asSequence().associateWith { pending.getBoolean(it) },
                drafts = json.getJSONArray("drafts").objects().map {
                    Draft(it.getString("id"), it.getString("line"), it.getBoolean("done"), it.getBoolean("review"))
                })
        } catch (_: JSONException) {
            ShoppingState(message = "No se pudo leer la copia local de la lista.")
        }
    }

    fun save(state: ShoppingState) {
        val data = JSONObject().put("time", state.lastSync).put("pending", JSONObject(state.pending))
            .put("conflict", state.conflict)
            .put("drafts", JSONArray(state.drafts.map {
                JSONObject().put("id", it.id).put("line", it.line).put("done", it.done).put("review", it.review)
            }))
        state.list?.let { cart ->
            data.put("cart", JSONObject()
                .put("entries", JSONArray(cart.entries.map {
                    JSONObject().put("path", it.path).put("name", it.name).put("scale", it.scale)
                }))
                .put("aisles", JSONArray(cart.aisles.map { group ->
                    JSONObject().put("name", group.name).put("products", JSONArray(group.products.map {
                        JSONObject().put("name", it.name).put("quantity", it.quantity).put("optional", it.optional)
                    }))
                }))
                .put("extras", JSONArray(cart.extras.map { JSONObject().put("name", it.name).put("quantity", it.quantity) }))
                .put("checked", JSONArray(cart.checked)).put("warnings", JSONArray(cart.warnings)))
        }
        prefs.edit { putString(server, data.toString()) }
    }

    // Wait for outstanding apply() writes before a non-idempotent addition.
    @android.annotation.SuppressLint("UseKtx") // KTX does not return the commit result.
    suspend fun flush() = withContext(Dispatchers.IO) { prefs.edit().commit() }
}

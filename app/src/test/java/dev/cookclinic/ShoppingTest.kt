package dev.cookclinic

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

internal val groceries = ShoppingList(
    entries = listOf(ListEntry("Crema.cook", "Crema", 1.5, 0)),
    aisles = listOf(Aisle("Verduras", listOf(Product("Tomates", "3"), Product("Cebolla", "150 g"))),
        Aisle("Lácteos", listOf(Product("Leche", "250 ml")))),
    checked = setOf("leche", "sal")
)

@OptIn(ExperimentalCoroutinesApi::class)
class ShoppingTest {
    @Test fun unconfirmedRecipeIsNotQueuedWithOfflineMarks() = runTest {
        var submissions = 0
        val api = FakeRecipes().apply {
            list = groceries
            onAdd = { submissions++; throw IOException() }
        }
        val session = ShoppingSession(api, this)
        session.synchronize()
        session.addRecipe(ShoppingRecipe("Avena.cook", 1.0, emptyList()))
        runCurrent()
        session.check(groceries.aisles.first().products.first(), true)
        assertTrue(session.state.value.writeError!!.contains("envío de la receta"))
        assertEquals(1, session.state.value.changes)
        session.synchronize()
        assertEquals(1, submissions)
        assertNull(session.state.value.writeError)
        assertEquals(0, session.state.value.changes)
    }

    @Test fun sharesOnlyPendingProductsAndOmitsEmptyAisles() {
        assertEquals(1, groceries.purchased)
        assertEquals("Lista de compras\n\nVerduras\n• Tomates · 3\n• Cebolla · 150 g", groceries.pendingText())
    }

    @Test fun serverAggregatesScaledRecipesMenuAndLooseProducts() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = when (request.path) {
                    "/cook/api/shopping_list/items" -> MockResponse().setBody("""[
                        {"path":"Casa/Crema.cook","name":"Crema","scale":1.5,"included_references":["./Caldo"]},
                        {"path":"Plan.menu","recipes":[{"path":"Sopa","scale":2,"optional_ingredients":[{"name":"sal"}]}]}
                    ]""")
                    "/cook/api/shopping_list/extra_items" -> MockResponse().setBody("""[{"name":"pan","quantity":"2","edit_text":"pan 2"}]""")
                    "/cook/api/shopping_list" -> MockResponse().setBody("""{
                        "categories":[{"category":"other","items":[{"name":"Pan","quantities":[
                            {"unit":"g","value":{"type":"number","value":{"type":"regular","value":150.0}}},
                            {"value":{"type":"text","value":"rebanada"}}]}]}],
                        "checked":["pan"],"pantry_error":"error","warnings":["Aviso"]
                    }""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val list = CookApi(server.url("/cook/").toString()).shoppingList()
            assertEquals(1, list.purchased)
            assertEquals(2, list.warnings.size)
            assertEquals("Otros", list.aisles.single().name)
            assertEquals("150 g + rebanada", list.aisles.single().products.single().quantity)
            assertEquals(3, server.requestCount)
            val post = List(3) { server.takeRequest() }.single { it.method == "POST" }
            val json = JSONArray(post.body.readUtf8())
            assertEquals(4, json.length())
            assertEquals("Casa/Crema.cook", json.getJSONObject(0).getString("recipe"))
            assertEquals(1.5, json.getJSONObject(0).getDouble("scale"), 0.0)
            assertEquals("./Caldo", json.getJSONObject(0).getJSONArray("included_references").getString(0))
            assertEquals(0, json.getJSONObject(1).getJSONArray("included_references").length())
            assertEquals("Plan.menu", json.getJSONObject(2).getString("menu"))
            assertEquals(1, json.getJSONObject(2).getJSONArray("optional_ingredients").length())
            assertEquals("pan", json.getJSONObject(3).getString("name"))
            assertFalse(json.getJSONObject(3).has("edit_text"))
        }
    }

    @Test fun acceptsEmptyWriteResponsesAndUsesCookCliEventStream() = runBlocking {
        MockWebServer().use { server ->
            repeat(4) { server.enqueue(MockResponse()) }
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(": ping\n\nevent: change\ndata: {\"file\":\"checked\"}\n\nevent: change\ndata: {\"file\":\"list\"}\n\n"))
            val api = CookApi(server.url("/").toString())
            val recipe = RecipeJson.detail(JSONObject("""{"recipe":{"ingredients":[
                {"reference":{"components":[".","Casa"],"name":"Caldo"}}]}}"""), "Sopa")
            api.addRecipe(ShoppingRecipe("Sopa.cook", 1.5, recipe.references))
            api.checkProduct("Limón", true)
            api.checkProduct("Limón", false)
            api.removeRecipe(ListEntry("Sopa.cook", "Sopa", 1.5, 2))
            val requests = List(4) { server.takeRequest() }
            assertEquals(listOf("add", "check", "uncheck", "remove"), requests.map { it.path!!.substringAfterLast('/') })
            val payloads = requests.map { JSONObject(it.body.readUtf8()) }
            assertEquals(1.5, payloads[0].getDouble("scale"), 0.0)
            assertEquals("./Casa/Caldo", payloads[0].getJSONArray("included_references").getString(0))
            assertEquals("Limón", payloads[1].getString("name"))
            assertEquals(2, payloads[3].getInt("index"))
            assertEquals(listOf(ShoppingChange.CHECKED, ShoppingChange.LIST), api.shoppingChanges().toList())
        }
    }

    @Test fun resumeAndRemoteChangesNeverReplayAnAddition() = runTest {
        var adds = 0
        val api = FakeRecipes().apply { onAdd = { adds++; list = groceries } }
        val session = ShoppingSession(api, this, ShoppingRecipe("Crema.cook", 1.5, emptyList()))
        val first = backgroundScope.launch { session.watch() }
        runCurrent()
        assertEquals(groceries, session.state.value.list)
        api.list = groceries.copy(checked = setOf("cebolla"))
        api.changes.emit(ShoppingChange.CHECKED)
        runCurrent()
        assertEquals(api.list, session.state.value.list)
        first.cancel()
        backgroundScope.launch { session.watch() }
        runCurrent()
        api.list = ShoppingList()
        api.changes.emit(ShoppingChange.LIST)
        runCurrent()
        assertEquals(ShoppingList(), session.state.value.list)
        assertEquals(1, adds)
    }

    @Test fun failedWriteKeepsLocalTickAndRefreshCanRecover() = runTest {
        val deferred = CompletableDeferred<Unit>()
        var calls = 0
        val api = FakeRecipes().apply {
            list = groceries
            onCheck = { _, _ -> calls++; deferred.await(); throw IOException() }
        }
        val session = ShoppingSession(api, this)
        backgroundScope.launch { session.watch() }
        runCurrent()
        val product = groceries.aisles.first().products.first()
        repeat(2) { session.check(product, true) }
        deferred.complete(Unit)
        runCurrent()
        assertEquals(1, calls)
        assertNotNull(session.state.value.readError)
        assertEquals(groceries, session.state.value.list)
        assertEquals(2, session.state.value.visible()!!.purchased)
        assertEquals(1, session.state.value.changes)
        api.onCheck = { _, _ -> calls++ }
        session.reload()
        runCurrent()
        assertFalse(session.state.value.loading)
        assertEquals(2, calls)
        assertEquals(0, session.state.value.changes)
        assertEquals(2, session.state.value.list!!.purchased)
        assertNull(session.state.value.readError)
        session.remove(groceries.entries.single())
        runCurrent()
        assertEquals(ShoppingList(), session.state.value.list)
    }
}

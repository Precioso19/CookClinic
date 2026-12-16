package dev.cookclinic

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineShoppingTest {
    private val tomatoes = groceries.aisles.first().products.first()
    private val onion = groceries.aisles.first().products.last()

    @Test fun disconnectedScreenRetriesWithoutAnExtraTap() = runTest {
        var online = true
        val sent = mutableListOf<String>()
        val api = object : ShoppingService by FakeRecipes() {
            override suspend fun shoppingList(): ShoppingList {
                if (!online) throw IOException()
                return groceries
            }
            override suspend fun checkProduct(name: String, checked: Boolean) { sent.add(name) }
            override fun shoppingChanges() = kotlinx.coroutines.flow.emptyFlow<ShoppingChange>()
        }
        val session = ShoppingSession(api, this)
        session.synchronize()
        online = false
        backgroundScope.launch { session.watch() }
        runCurrent()
        session.check(onion, true)
        online = true
        testScheduler.advanceTimeBy(30_001)
        runCurrent()
        assertEquals(listOf("Cebolla"), sent)
        assertFalse(session.state.value.needsSync)
    }

    @Test fun offlineEditsCoalesceAndKeepOtherClientsTicks() = runTest {
        val sent = mutableListOf<String>()
        val api = FakeRecipes().apply {
            list = groceries
            onCheck = { name, done -> sent.add("$name=$done") }
        }
        val session = ShoppingSession(api, this)
        session.synchronize()
        api.onList = { throw IOException() }
        session.synchronize()
        session.check(tomatoes, true)
        session.check(tomatoes, false)
        session.check(onion, true)
        assertEquals(2, session.state.value.visible()!!.purchased)
        assertTrue(sent.isEmpty())
        api.onList = { groceries.copy(checked = emptySet()) }
        session.synchronize()
        assertEquals(listOf("Cebolla=true"), sent)
        assertEquals(setOf("cebolla"), session.state.value.list!!.checked)
        assertFalse(session.state.value.needsSync)
    }

    @Test fun removedProductsAndChangedQuantitiesAreNeverMarkedSilently() = runTest {
        val api = FakeRecipes().apply { list = groceries; onCheck = { _, _ -> fail("Unexpected write") } }
        val session = ShoppingSession(api, this)
        session.synchronize()
        api.onList = { throw IOException() }
        session.synchronize()
        session.check(tomatoes, true)
        session.check(onion, true)
        api.onList = { ShoppingList(aisles = listOf(Aisle("Verduras", listOf(tomatoes.copy(quantity = "10"))))) }
        session.synchronize()
        val state = session.state.value
        assertEquals(0, state.changes)
        assertEquals(0, state.visible()!!.purchased)
        val conflict = checkNotNull(state.conflict)
        assertTrue(conflict.contains("Tomates"))
        assertTrue(conflict.contains("Cebolla"))
    }

    @Test fun secondTapDuringRequestWins() = runTest {
        val gate = CompletableDeferred<Unit>()
        val writes = mutableListOf<Boolean>()
        val api = FakeRecipes().apply {
            list = groceries
            onCheck = { _, done -> writes.add(done); gate.await() }
        }
        val session = ShoppingSession(api, this)
        session.synchronize()
        session.check(onion, true)
        runCurrent()
        session.check(onion, false)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(true, false), writes)
        assertEquals(0, session.state.value.changes)
        assertEquals(groceries, session.state.value.list)
    }

    @Test fun manualProductCanBeCheckedBeforeTheServerNormalizesItsName() = runTest {
        val writes = mutableListOf<String>()
        val api = FakeRecipes().apply {
            onList = { throw IOException() }
            onItem = { line ->
                assertEquals("Jabón 2", line)
                list = ShoppingList(aisles = listOf(Aisle("Otros", listOf(Product("jabón", "2")))))
                "jabón"
            }
            onCheck = { name, checked -> if (checked) writes.add(name) }
        }
        val session = ShoppingSession(api, this)
        session.synchronize()
        session.addItem(" Jabón 2 ")
        val cart = session.state.value.visible()!!
        assertTrue(cart.pendingText().contains("Jabón 2"))
        session.check(cart.aisles.first().products.first(), true)
        api.onList = { api.list }
        session.synchronize()
        assertEquals(listOf("jabón"), writes)
        assertEquals(0, session.state.value.changes)
        assertEquals(1, session.state.value.list!!.purchased)
    }

    @Test fun ambiguousAdditionMustNotBeReplayed() = runTest {
        var calls = 0
        val api = FakeRecipes().apply { onItem = { calls++; throw IOException() } }
        val session = ShoppingSession(api, this)
        session.addItem("Papel")
        repeat(3) { session.synchronize() }
        val draft = session.state.value.drafts.single()
        assertTrue(draft.review)
        assertEquals(1, calls)
        session.resolve(draft, false)
        assertTrue(session.state.value.drafts.isEmpty())
    }

    @Test fun optionalNamesAndExtraItemPayloadsMatchCookCli() = runBlocking {
        MockWebServer().use { server ->
            val api = CookApi(server.url("/cocina/").toString())
            server.enqueue(MockResponse().setBody("""{"recipe":{"ingredients":[
              {"name":"tomates","modifiers":""},{"name":"sal","modifiers":"OPT"},{"name":"sal","modifiers":"OPT"}
            ]}}"""))
            server.enqueue(MockResponse())
            server.enqueue(MockResponse().setBody("""{"added":[{"name":"jabón","quantity":"2","row":"jabón"}]}"""))
            server.enqueue(MockResponse())
            val detail = api.detail(sampleRecipe)
            assertEquals(listOf("sal"), detail.optionalIngredients)
            api.addRecipe(ShoppingRecipe("Sopa.cook", 1.5, emptyList(), detail.optionalIngredients))
            assertEquals("jabón", api.addItem("Jabón 2"))
            api.removeItem(ExtraItem("jabón", "2"))
            server.takeRequest()
            val add = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("sal", add.getJSONArray("optional_ingredients").getString(0))
            val manual = server.takeRequest()
            assertEquals("/cocina/api/shopping_list/add_items", manual.path)
            assertEquals("Jabón 2", JSONObject(manual.body.readUtf8()).getJSONArray("lines").getString(0))
            val remove = server.takeRequest()
            assertEquals("/cocina/api/shopping_list/remove_extra_item", remove.path)
            assertEquals("2", JSONObject(remove.body.readUtf8()).getString("quantity"))
        }
    }
}

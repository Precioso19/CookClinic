package dev.cookclinic

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineBookTest {
    @get:Rule val storage = TemporaryFolder()
    private val recipe = sampleRecipe.copy(path = "Casa/Avena.cook", minutes = 25)
    private val fixture = javaClass.getResource("/cookcli-0.42.0-pancakes.json")!!.readText()

    private fun MockWebServer.recipeResponses(title: String = "Avena", fail: Boolean = false) {
        val document = JSONObject(fixture)
        document.getJSONObject("recipe").getJSONObject("metadata").getJSONObject("map").put("title", title)
        enqueue(MockResponse().setBody(document.toString()))
        enqueue(MockResponse().setBody("""{"image":"cover.jpg","sections":[{"section":1,"steps":[{"step":3,"image":"step.jpg"}]}]}"""))
        enqueue(MockResponse().setBody("step $title"))
        enqueue(if (fail) MockResponse().setResponseCode(503) else MockResponse().setBody("cover $title"))
    }

    @Test fun reopenWithoutNetworkKeepsPhotosTimersAndIngredientsByServer() = runBlocking {
        val server = MockWebServer()
        server.recipeResponses()
        val api = CookApi(server.url("/one/").toString())
        val url = api.base.toString()
        OfflineBook(storage.root, url).download(api, recipe)
        server.shutdown()
        assertTrue(OfflineBook(storage.root, url + "other/").read().isEmpty())
        val book = OfflineBook(storage.root, url)
        val saved = book.read().getValue(recipe.path)
        assertEquals(recipe, saved.summary)
        assertEquals("cover Avena", File(saved.cover!!).readText())
        assertEquals("step Avena", File(saved.photos.getValue(1 to 3)).readText())
        assertEquals(900, instructions(saved.detail)[1].paragraph.timers.single().seconds)
        assertTrue(saved.detail.hasIngredients("milk FLOUR"))
        assertFalse(saved.detail.hasIngredients("milk blender"))
        val session = RecipeSession(this, serviceFactory = { FakeRecipes().apply { loadDetail = { error("network") } } })
        session.connect(url)
        session.open(recipe, saved)
        assertEquals(saved.detail, session.state.value.detail)
        assertTrue(book.remove(recipe.path))
        assertTrue(book.read().isEmpty())
    }

    @Test fun failedRefreshPreservesPreviousCopyAndSuccessfulRefreshReplacesIt() = runBlocking {
        MockWebServer().use { server ->
            val api = CookApi(server.url("/").toString())
            val book = OfflineBook(storage.root, api.base.toString())
            server.recipeResponses()
            val original = book.download(api, recipe)
            server.recipeResponses("Nueva", fail = true)
            try { book.download(api, recipe); fail("expected failure") } catch (_: IOException) { }
            assertEquals(original, book.read().values.single())
            assertTrue(File(original.cover!!).isFile)
            server.recipeResponses("Nueva")
            book.download(api, recipe)
            val refreshed = book.read().values.single()
            assertEquals("Nueva", refreshed.detail.title)
            assertEquals("cover Nueva", File(refreshed.cover!!).readText())
            assertFalse(File(original.cover!!).exists())
        }
    }

    @Test fun missingPhotosDoNotBlockFirstDownload() = runBlocking {
        MockWebServer().use { server ->
            val api = CookApi(server.url("/").toString())
            server.recipeResponses(fail = true)
            val saved = OfflineBook(storage.root, api.base.toString()).download(api, recipe)
            assertTrue(saved.incomplete)
            assertNull(saved.cover)
            assertTrue(saved.detail.ingredients.isNotEmpty())
        }
    }

    @Test fun automaticRefreshSkipsUnchangedPhotoTransfers() = runBlocking {
        MockWebServer().use { server ->
            val api = CookApi(server.url("/").toString())
            val book = OfflineBook(storage.root, api.base.toString())
            server.recipeResponses()
            val original = book.download(api, recipe)
            server.recipeResponses()
            assertEquals(original, book.download(api, recipe, reuseImages = true))
            assertEquals(6, server.requestCount)
        }
    }

    @Test fun ingredientsIgnoreAccentsAndDoNotMatchDescription() {
        val detail = sampleDetail.copy(ingredients = listOf(Ingredient("Plátano", "1", ""), Ingredient("Leche", "", "")))
        assertTrue(detail.hasIngredients("leche platano"))
        assertFalse(detail.hasIngredients("fácil"))
    }

    @Test fun durationAndOrdering() {
        assertEquals(85, durationMinutes(JSONObject("""{"prep time":"10 min","cook time":"1h 15m"}""")))
        assertEquals(30, durationMinutes(JSONObject("""{"time":"PT30M","prep time":"2 h"}""")))
        assertNull(durationMinutes(JSONObject("""{"time":"al gusto"}""")))
        val quick = recipe.copy(path = "quick", title = "Sopa", minutes = 10)
        val unknown = recipe.copy(path = "unknown", title = "Árbol", minutes = null)
        val all = listOf(recipe, unknown, quick)
        assertEquals(listOf(quick, recipe, unknown), all.ordered("Duración", emptyList()))
        assertEquals(listOf(unknown, recipe, quick), all.ordered("Nombre", emptyList()))
        assertEquals(listOf(recipe, quick, unknown), all.ordered("Última consulta", listOf(recipe.path, quick.path)))
    }
}

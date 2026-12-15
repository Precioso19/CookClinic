package dev.cookclinic

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class CookApiTest {
    @Test fun scaleAndSectionPhotos() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(javaClass.getResource("/cookcli-0.42.0-pancakes.json")!!.readText()))
            server.enqueue(MockResponse().setBody("""{"sections":[{"section":2,"steps":[{"step":1,"image":"/pic.jpg"}]}]}"""))
            val api = CookApi(server.url("/").toString())
            val recipe = api.detail(sampleRecipe, 1.5)
            assertEquals("/api/recipes/Avena.cook?scale=1.5", server.takeRequest().path)
            assertEquals(900, instructions(recipe)[1].paragraph.timers.single().seconds)
            assertTrue(recipe.sharedText().contains("125 g"))
            api.thumbnail(sampleRecipe.path)
            assertEquals(server.url("/pic.jpg").toString(), api.stepPhotos(sampleRecipe.path)[2 to 1])
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `paths encode reserved characters and preserve deployment prefix`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"image":"/cook/api/static/Dinner.jpg"}"""))
            val api = CookApi(server.url("/cook").toString())
            assertEquals(server.url("/cook/api/static/Dinner.jpg").toString(), api.thumbnail("Dinner/A #1?.cook"))
            assertEquals("/cook/api/recipe_image/Dinner/A%20%231%3F.cook", server.takeRequest().path)
            api.thumbnail("Dinner/A #1?.cook")
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun `server failures surface as actionable errors`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            try { CookApi(server.url("/").toString()).recipes(); fail("Expected error") }
            catch (e: java.io.IOException) { assertTrue(e.message!!.contains("host")) }
        }
    }
    @Test fun `connection rejects credentials and query strings`() {
        listOf("file:///tmp/recipes", "https://user:secret@example.com", "https://example.com?x=y").forEach {
            try { CookApi.normalize(it); fail("Expected invalid URL") } catch (_: IllegalArgumentException) { }
        }
        assertEquals("https://example.com/cook/", CookApi.normalize("https://example.com/cook").toString())
    }
}

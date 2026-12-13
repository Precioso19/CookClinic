package dev.cookclinic

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class CookApiTest {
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

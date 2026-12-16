package dev.cookclinic

import java.net.ConnectException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

internal class FakeRecipes(address: String = "http://localhost:9080/") : RecipeService {
    override val base = address.toHttpUrl()
    var load: suspend () -> List<RecipeSummary> = { emptyList() }
    var loadDetail: suspend (RecipeSummary) -> RecipeDetail = { sampleDetail }
    override suspend fun recipes() = load()
    override suspend fun detail(summary: RecipeSummary, scale: Double) = loadDetail(summary)
    override suspend fun thumbnail(path: String): String? = null
    override fun imageUrl(image: String?) = image
    var list = ShoppingList()
    var onList: suspend () -> ShoppingList = { list }
    var onItem: suspend (String) -> String = { it }
    override suspend fun addItem(line: String) = onItem(line)
    override suspend fun removeItem(item: ExtraItem) { list = list.copy(extras = list.extras - item) }
    var onAdd: suspend (ShoppingRecipe) -> Unit = {}
    var onCheck: suspend (String, Boolean) -> Unit = { _, _ -> }
    val changes = kotlinx.coroutines.flow.MutableSharedFlow<ShoppingChange>()
    override suspend fun shoppingList() = onList()
    override suspend fun checkedProducts() = list.checked
    override suspend fun addRecipe(recipe: ShoppingRecipe) = onAdd(recipe)
    override suspend fun checkProduct(name: String, checked: Boolean) = onCheck(name, checked)
    override suspend fun removeRecipe(entry: ListEntry) { list = ShoppingList() }
    override fun shoppingChanges() = changes
}
internal val sampleRecipe = RecipeSummary("Avena.cook", "Avena con plátano", "Desayuno", listOf("rápido"))
internal val sampleDetail = RecipeDetail("Avena con plátano", null,
    listOf(Ingredient("Avena", "100 g", "")), listOf("Cazo"),
    listOf(Section("", listOf(Paragraph("Cocer y servir.", true)))), listOf("servings" to "2", "description" to "Una receta muy fácil. ".repeat(50)))

@OptIn(ExperimentalCoroutinesApi::class)
class RecipeSessionTest {
    @Test fun `unresponsive server stops loading after twelve seconds and can recover`() = runTest {
        val service = FakeRecipes().apply { load = { awaitCancellation() } }
        var saved: String? = null
        val session = RecipeSession(this, serviceFactory = { service }, saveServer = { saved = it })
        session.connect(service.base.toString())
        runCurrent()
        assertTrue(session.state.value.loading)
        advanceTimeBy(CONNECTION_TIMEOUT_MS)
        runCurrent()
        assertFalse(session.state.value.loading)
        assertTrue(session.state.value.error!!.contains("12 segundos"))
        assertNull(saved)
        service.load = { listOf(sampleRecipe) }
        session.connect(service.base.toString())
        advanceUntilIdle()
        assertNull(session.state.value.error)
        assertEquals(listOf(sampleRecipe), session.state.value.recipes)
        assertEquals(service.base.toString(), saved)
    }
    @Test fun `immediate network failure is actionable and retry clears the error`() = runTest {
        val service = FakeRecipes().apply { load = { throw ConnectException("refused") } }
        val session = RecipeSession(this, serviceFactory = { service })
        session.connect("http://localhost:9080/")
        advanceUntilIdle()
        assertFalse(session.state.value.loading)
        assertTrue(session.state.value.error!!.contains("No se pudo conectar"))
        service.load = { listOf(sampleRecipe) }
        session.connect("http://localhost:9080/")
        advanceUntilIdle()
        assertNull(session.state.value.error)
        assertEquals(1, session.state.value.recipes.size)
    }
    @Test fun `cancel stops pending request and does not save a failed server`() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val service = FakeRecipes().apply { load = { try { awaitCancellation() } finally { cancelled.complete(Unit) } } }
        var saved = false
        val session = RecipeSession(this, serviceFactory = { service }, saveServer = { saved = true })
        session.connect("http://localhost:9080/")
        runCurrent()
        session.cancelConnection()
        runCurrent()
        assertTrue(cancelled.isCompleted)
        assertFalse(session.state.value.loading)
        assertTrue(session.state.value.error!!.contains("cancelada"))
        assertFalse(saved)
    }
    @Test fun `changing server cancels the old load and never replaces the new collection`() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val first = FakeRecipes("http://192.0.2.1:9080/").apply { load = { try { awaitCancellation() } finally { cancelled.complete(Unit) } } }
        val second = FakeRecipes().apply { load = { listOf(sampleRecipe) } }
        val session = RecipeSession(this, serviceFactory = { if (it.contains("192.0.2.1")) first else second })
        session.connect(first.base.toString())
        runCurrent()
        session.connect(second.base.toString())
        advanceUntilIdle()
        assertTrue(cancelled.isCompleted)
        assertEquals(second.base.toString(), session.state.value.server)
        assertEquals(listOf(sampleRecipe), session.state.value.recipes)
        assertNull(session.state.value.error)
    }
    @Test fun `failed refresh keeps the last collection from that server`() = runTest {
        val service = FakeRecipes().apply { load = { listOf(sampleRecipe) } }
        val session = RecipeSession(this, serviceFactory = { service })
        session.connect(service.base.toString())
        advanceUntilIdle()
        service.load = { throw ConnectException() }
        session.connect(service.base.toString())
        advanceUntilIdle()
        assertEquals(listOf(sampleRecipe), session.state.value.recipes)
        assertNotNull(session.state.value.error)
    }
    @Test fun `opening cached recipe cancels refresh so its failure cannot replace detail`() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val service = FakeRecipes().apply { load = { listOf(sampleRecipe) } }
        val session = RecipeSession(this, serviceFactory = { service })
        session.connect(service.base.toString())
        advanceUntilIdle()
        service.load = { try { awaitCancellation() } finally { cancelled.complete(Unit) } }
        session.connect(service.base.toString())
        runCurrent()
        session.open(sampleRecipe)
        advanceUntilIdle()
        assertTrue(cancelled.isCompleted)
        assertFalse(session.state.value.loading)
        assertEquals(sampleDetail, session.state.value.detail)
        assertNull(session.state.value.error)
    }
    @Test fun `back cancels pending detail without leaking an error into the collection`() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val service = FakeRecipes().apply { loadDetail = { try { awaitCancellation() } finally { cancelled.complete(Unit) } } }
        val session = RecipeSession(this, serviceFactory = { service })
        session.connect(service.base.toString())
        advanceUntilIdle()
        session.open(sampleRecipe)
        runCurrent()
        session.back()
        advanceUntilIdle()
        assertTrue(cancelled.isCompleted)
        assertNull(session.state.value.selected)
        assertNull(session.state.value.detail)
        assertNull(session.state.value.error)
        assertFalse(session.state.value.loading)
    }
}

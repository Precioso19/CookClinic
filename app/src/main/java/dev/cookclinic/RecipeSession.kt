package dev.cookclinic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl

internal const val CONNECTION_TIMEOUT_MS = 12_000L

interface RecipeService : ShoppingService {
    val base: HttpUrl
    suspend fun recipes(): List<RecipeSummary>
    suspend fun shoppingPaths(): Set<String> = shoppingList().entries.map { it.path }.toSet()
    suspend fun detail(summary: RecipeSummary, scale: Double = 1.0): RecipeDetail
    suspend fun stepPhotos(path: String): Map<Pair<Int, Int>, String> = emptyMap()
    suspend fun thumbnail(path: String): String?
    fun imageUrl(image: String?): String?
}

data class AppState(
    val server: String = "", val api: RecipeService? = null,
    val recipes: List<RecipeSummary> = emptyList(), val loading: Boolean = false,
    val selected: RecipeSummary? = null, val detail: RecipeDetail? = null,
    val error: String? = null, val connected: Boolean = false, val local: SavedRecipe? = null
)

/** Owns request cancellation and bounded loading independently of Android's lifecycle. */
internal class RecipeSession(
    private val scope: CoroutineScope,
    initialServer: String = "",
    private val serviceFactory: (String) -> RecipeService = { CookApi(it) },
    private val saveServer: (String) -> Unit = {}
) {
    private val mutable = MutableStateFlow(AppState(server = initialServer))
    val state = mutable.asStateFlow()
    private var activeLoad: Job? = null

    fun connect(address: String) {
        val api = try { serviceFactory(address) } catch (e: IllegalArgumentException) {
            mutable.value = mutable.value.copy(error = e.message)
            return
        }
        val previous = mutable.value
        val collection = AppState(
            server = api.base.toString(), api = api,
            recipes = previous.recipes.takeIf { previous.api?.base == api.base }.orEmpty()
        )
        load(collection, api::recipes) { recipes ->
            saveServer(collection.server)
            collection.copy(recipes = recipes, connected = true)
        }
    }

    fun open(recipe: RecipeSummary, local: SavedRecipe? = null) {
        val api = mutable.value.api ?: return
        if (local != null) {
            activeLoad?.cancel()
            mutable.value = mutable.value.copy(selected = recipe, local = local, detail = local.detail, loading = false, error = null)
            return
        }
        val screen = mutable.value.copy(selected = recipe, detail = null, loading = false, error = null)
        load(screen, { api.detail(recipe) }) { detail -> screen.copy(detail = detail) }
    }

    private fun <T> load(screen: AppState, request: suspend () -> T, onSuccess: (T) -> AppState) {
        activeLoad?.cancel()
        mutable.value = screen.copy(loading = true)
        activeLoad = scope.launch {
            try {
                val result = withTimeout(CONNECTION_TIMEOUT_MS) { request() }
                currentCoroutineContext().ensureActive()
                mutable.value = onSuccess(result)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                mutable.value = screen.copy(error = message(e))
            }
        }
    }

    fun cancelConnection() {
        if (!mutable.value.loading || mutable.value.selected != null) return
        activeLoad?.cancel()
        mutable.value = mutable.value.copy(loading = false, error = "Conexión cancelada. Puedes reintentar o configurar otro servidor.")
    }

    fun back() {
        if (mutable.value.selected == null) return
        activeLoad?.cancel()
        mutable.value = mutable.value.copy(selected = null, detail = null, local = null, loading = false, error = null)
    }

    private fun message(e: Exception) = when (e) {
        is TimeoutCancellationException, is java.io.InterruptedIOException ->
            "No se pudo conectar en ${CONNECTION_TIMEOUT_MS / 1000} segundos. Comprueba la dirección, la red y que CookCLI esté activo."
        is java.net.ConnectException, is java.net.UnknownHostException -> "No se pudo conectar. Comprueba la dirección y que estés en la misma red que CookCLI."
        is org.json.JSONException -> "La respuesta no es compatible con la API de CookCLI. Comprueba la URL."
        else -> e.message ?: "No se pudo cargar la receta."
    }
}

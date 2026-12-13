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

interface RecipeService {
    val base: HttpUrl
    suspend fun recipes(): List<RecipeSummary>
    suspend fun detail(summary: RecipeSummary): RecipeDetail
    suspend fun thumbnail(path: String): String?
    fun imageUrl(image: String?): String?
}

data class AppState(
    val server: String = "", val api: RecipeService? = null,
    val recipes: List<RecipeSummary> = emptyList(), val loading: Boolean = false,
    val selected: RecipeSummary? = null, val detail: RecipeDetail? = null,
    val detailLoading: Boolean = false, val error: String? = null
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
    private var connectionJob: Job? = null
    private var detailJob: Job? = null

    fun connect(address: String) {
        val api = try { serviceFactory(address) } catch (e: IllegalArgumentException) {
            mutable.value = mutable.value.copy(error = e.message)
            return
        }
        connectionJob?.cancel()
        detailJob?.cancel()
        val previous = mutable.value
        mutable.value = AppState(
            server = api.base.toString(), api = api, loading = true,
            recipes = previous.recipes.takeIf { previous.api?.base == api.base }.orEmpty()
        )
        connectionJob = scope.launch {
            try {
                val recipes = withTimeout(CONNECTION_TIMEOUT_MS) { api.recipes() }
                currentCoroutineContext().ensureActive()
                saveServer(api.base.toString())
                mutable.value = mutable.value.copy(recipes = recipes, loading = false)
            } catch (e: TimeoutCancellationException) {
                mutable.value = mutable.value.copy(loading = false, error = timeoutMessage())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.value = mutable.value.copy(loading = false, error = message(e))
            }
        }
    }

    fun cancelConnection() {
        if (!mutable.value.loading) return
        connectionJob?.cancel()
        mutable.value = mutable.value.copy(loading = false, error = "Conexión cancelada. Puedes reintentar o configurar otro servidor.")
    }

    fun open(recipe: RecipeSummary) {
        val api = mutable.value.api ?: return
        connectionJob?.cancel()
        detailJob?.cancel()
        mutable.value = mutable.value.copy(selected = recipe, detail = null, detailLoading = true, loading = false, error = null)
        detailJob = scope.launch {
            try {
                val detail = withTimeout(CONNECTION_TIMEOUT_MS) { api.detail(recipe) }
                currentCoroutineContext().ensureActive()
                mutable.value = mutable.value.copy(detail = detail, detailLoading = false)
            } catch (e: TimeoutCancellationException) {
                mutable.value = mutable.value.copy(detailLoading = false, error = timeoutMessage())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.value = mutable.value.copy(detailLoading = false, error = message(e))
            }
        }
    }

    fun back() {
        detailJob?.cancel()
        mutable.value = mutable.value.copy(selected = null, detail = null, detailLoading = false, error = null)
    }

    private fun timeoutMessage() = "No se pudo conectar en 12 segundos. Comprueba la dirección, la red y que CookCLI esté activo."
    private fun message(e: Exception) = when (e) {
        is java.io.InterruptedIOException -> timeoutMessage()
        is java.net.ConnectException, is java.net.UnknownHostException -> "No se pudo conectar. Comprueba la dirección y que estés en la misma red que CookCLI."
        is org.json.JSONException -> "La respuesta no es compatible con la API de CookCLI. Comprueba la URL."
        else -> e.message ?: "No se pudo cargar la receta."
    }
}

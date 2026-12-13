package dev.cookclinic

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AppState(
    val server: String = "", val api: CookApi? = null,
    val recipes: List<RecipeSummary> = emptyList(), val loading: Boolean = false,
    val selected: RecipeSummary? = null, val detail: RecipeDetail? = null,
    val detailLoading: Boolean = false, val error: String? = null
)
class RecipeViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("connection", 0)
    private val mutable = MutableStateFlow(AppState(server = preferences.getString("server", "").orEmpty()))
    val state = mutable.asStateFlow()
    private var connectionJob: Job? = null
    private var detailJob: Job? = null
    init { if (mutable.value.server.isNotBlank()) connect(mutable.value.server) }

    fun connect(address: String) {
        val api = try { CookApi(address) } catch (e: IllegalArgumentException) { mutable.value = mutable.value.copy(error = e.message); return }
        connectionJob?.cancel(); detailJob?.cancel()
        mutable.value = AppState(server = address.trim(), api = api, loading = true)
        connectionJob = viewModelScope.launch {
            try {
                val recipes = api.recipes()
                preferences.edit().putString("server", api.base.toString()).apply()
                mutable.value = mutable.value.copy(server = api.base.toString(), recipes = recipes, loading = false)
            } catch (e: Exception) { if (e is CancellationException) throw e; mutable.value = mutable.value.copy(loading = false, error = message(e)) }
        }
    }
    fun open(recipe: RecipeSummary) {
        val api = mutable.value.api ?: return
        detailJob?.cancel()
        mutable.value = mutable.value.copy(selected = recipe, detail = null, detailLoading = true, error = null)
        detailJob = viewModelScope.launch {
            try { mutable.value = mutable.value.copy(detail = api.detail(recipe), detailLoading = false) }
            catch (e: Exception) { if (e is CancellationException) throw e; mutable.value = mutable.value.copy(detailLoading = false, error = message(e)) }
        }
    }
    fun back() { detailJob?.cancel(); mutable.value = mutable.value.copy(selected = null, detail = null, detailLoading = false, error = null) }
    private fun message(e: Exception) = when(e) {
        is java.net.SocketTimeoutException -> "El servidor tarda demasiado. Comprueba que CookCLI esté activo."
        is java.net.ConnectException, is java.net.UnknownHostException -> "No se pudo conectar. Comprueba la dirección y que estés en la misma red que CookCLI."
        is org.json.JSONException -> "La respuesta no es compatible con la API de CookCLI. Comprueba la URL."
        else -> e.message ?: "No se pudo cargar la receta."
    }
}

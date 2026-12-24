package dev.cookclinic

import android.app.Application
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class RecipeViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("connection", 0)
    private val savedServer = preferences.getString("server", "").orEmpty()
    private val session = RecipeSession(viewModelScope, savedServer, saveServer = { server ->
        preferences.edit { putString("server", server) }
    })
    val state = session.state
    internal val root = File(application.noBackupFilesDir, "recipes")
    internal var saved by mutableStateOf<Map<String, SavedRecipe>>(emptyMap())
        private set
    internal var working by mutableStateOf<Set<String>>(emptySet())
        private set
    internal var notice by mutableStateOf<String?>(null)
        private set
    private var reading: Job? = null
    private var interruptedLoad = false
    private var connectionCancelled = false
    private var initialLoad = true
    private val queue = Mutex()
    private val jobs = mutableListOf<Job>()
    internal var options by mutableStateOf(Options.read(preferences, savedServer))
        private set

    internal fun configure(next: Options) {
        val enable = !options.auto && next.auto
        options = next
        next.save(preferences, state.value.server)
        if (enable) syncSaved(onlyMissing = true)
    }

    private fun syncSaved(onlyMissing: Boolean = false) {
        val current = state.value
        val favorites = if (options.auto) Library(getApplication(), current.server).favorites else emptySet()
        for (recipe in current.recipes) {
            val refresh = recipe.path in saved && !onlyMissing
            if (refresh || (recipe.path !in saved && recipe.path in favorites)) download(recipe, reuseImages = initialLoad)
        }
    }

    internal fun download(recipe: RecipeSummary, remove: Boolean = false, reuseImages: Boolean = false) {
        val api = state.value.api as? CookApi ?: return
        val path = recipe.path
        if (path in working) return
        working = working + path
        notice = null
        jobs.removeAll { it.isCompleted }
        jobs += viewModelScope.launch {
            try {
                reading?.join()
                queue.withLock {
                    val book = OfflineBook(root, api.base.toString())
                    if (remove) {
                        check(book.remove(path))
                        saved = saved - path
                    } else {
                        val copy = book.download(api, recipe, reuseImages)
                        saved = saved + (path to copy)
                        if (copy.incomplete) notice = "${recipe.title} se guardó sin algunas fotos. Actualiza para reintentarlo."
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notice = "No se pudo actualizar la copia de ${recipe.title}. Revisa la conexión y el espacio disponible."
            } finally {
                if (api === state.value.api) working = working - path
            }
        }
    }
    internal var plan = MealPlan(application, savedServer)
        private set

    internal fun sendWeek(orders: List<Order>) {
        val api = state.value.api ?: return
        val calendar = plan
        if (calendar.server != api.base.toString() || !state.value.connected) return
        val cart = ShoppingSessions.get(getApplication(), api)
        viewModelScope.launch { calendar.send(orders, cart::sendPlanned) }
    }

    internal var shopping by mutableStateOf<ShoppingSession?>(null)
        private set

    internal fun showShopping(addition: ShoppingRecipe? = null) {
        val api = state.value.api ?: return
        if (shopping != null) return
        val cart = ShoppingSessions.get(getApplication(), api)
        shopping = cart
        if (addition != null) cart.addRecipe(addition)
    }

    internal fun closeShopping() {
        if (shopping?.state?.value?.saving != true) shopping = null
    }

    init {
        viewModelScope.launch {
            state.map { if (it.connected) it.api else null }.distinctUntilChanged().collectLatest { api ->
                if (api != null) {
                    reading?.join()
                    syncSaved()
                    initialLoad = false
                }
            }
        }
        if (savedServer.isNotBlank()) {
            connect(savedServer)
            // Android drops non-persistent jobs on reboot. Restore pending work on the next launch.
            if (ShoppingCache(application, savedServer).read().needsSync) ShoppingSessions.schedule(application, savedServer)
        }
    }
    fun returnToForeground() {
        val current = state.value
        if (current.connected || current.loading || current.api == null || connectionCancelled) return
        // Keep the open recipe and cooking step intact until the user returns to the collection.
        if (current.local != null) interruptedLoad = true
        else if (current.selected == null) connect(current.server)
    }

    fun connect(address: String) {
        connectionCancelled = false
        val previous = state.value.server
        session.connect(address)
        val server = state.value.server
        jobs.forEach { it.cancel() }
        jobs.clear()
        working = emptySet()
        notice = null
        if (previous != server) {
            saved = emptyMap()
            plan = MealPlan(getApplication(), server)
        }
        options = Options.read(preferences, server)
        reading?.cancel()
        reading = viewModelScope.launch {
            queue.withLock { saved = OfflineBook(root, server).read() }
        }
    }
    fun cancelConnection() {
        connectionCancelled = true
        session.cancelConnection()
    }
    fun open(recipe: RecipeSummary) {
        interruptedLoad = state.value.loading && state.value.selected == null
        session.open(recipe, saved[recipe.path])
    }
    fun back() {
        val retry = state.value.local != null && (interruptedLoad || saved.isEmpty()) && !state.value.connected && !connectionCancelled
        session.back()
        if (retry) connect(state.value.server)
    }
}

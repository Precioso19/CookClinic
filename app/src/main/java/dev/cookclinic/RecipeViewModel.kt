package dev.cookclinic

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class RecipeViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("connection", 0)
    private val savedServer = preferences.getString("server", "").orEmpty()
    private val session = RecipeSession(viewModelScope, savedServer, saveServer = { server ->
        preferences.edit().putString("server", server).apply()
    })
    val state = session.state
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
        if (savedServer.isNotBlank()) {
            session.connect(savedServer)
            // Android drops non-persistent jobs on reboot. Restore pending work on the next launch.
            if (ShoppingCache(application, savedServer).read().needsSync) ShoppingSessions.schedule(application, savedServer)
        }
    }
    fun connect(address: String) = session.connect(address)
    fun cancelConnection() = session.cancelConnection()
    fun open(recipe: RecipeSummary) = session.open(recipe)
    fun back() = session.back()
}

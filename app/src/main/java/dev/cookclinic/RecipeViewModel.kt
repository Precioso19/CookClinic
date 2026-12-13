package dev.cookclinic

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope

class RecipeViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("connection", 0)
    private val savedServer = preferences.getString("server", "").orEmpty()
    private val session = RecipeSession(viewModelScope, savedServer, saveServer = { server ->
        preferences.edit().putString("server", server).apply()
    })
    val state = session.state

    init { if (savedServer.isNotBlank()) session.connect(savedServer) }
    fun connect(address: String) = session.connect(address)
    fun cancelConnection() = session.cancelConnection()
    fun open(recipe: RecipeSummary) = session.open(recipe)
    fun back() = session.back()
}

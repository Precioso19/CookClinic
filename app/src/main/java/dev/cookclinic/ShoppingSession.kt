package dev.cookclinic

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ShoppingState(
    val list: ShoppingList? = null,
    val saving: Boolean = false,
    val loading: Boolean = true,
    val live: Boolean = true,
    val message: String? = null,
    val writeError: String? = null,
    val readError: String? = null
)

internal class ShoppingSession(
    private val api: ShoppingService, private val scope: CoroutineScope, addition: ShoppingRecipe? = null
) {
    private val mutable = MutableStateFlow(ShoppingState())
    val state = mutable.asStateFlow()
    // A snapshot requested before a tap must never overwrite a later, confirmed write.
    private val lock = Mutex()
    private val refreshes = MutableStateFlow(0)

    init {
        if (addition != null) write("No se pudo confirmar si se añadió la receta. Revisa la lista antes de repetir.") {
            api.addRecipe(addition)
            mutable.value = mutable.value.copy(message = "Receta añadida a la lista")
        }
    }

    suspend fun watch() = refreshes.collectLatest {
        coroutineScope {
            mutable.value = mutable.value.copy(live = true)
            launch {
                api.shoppingChanges().collect { change -> lock.withLock { refresh(change) } }
                mutable.value = mutable.value.copy(live = false)
            }
            lock.withLock { refresh() }
        }
    }

    private suspend fun refresh(change: ShoppingChange = ShoppingChange.LIST) {
        val previous = mutable.value.list
        try {
            val result = if (change == ShoppingChange.CHECKED && previous != null && mutable.value.readError == null)
                previous.copy(checked = api.checkedProducts()) else api.shoppingList()
            mutable.value = mutable.value.copy(list = result, loading = false, readError = null)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            mutable.value = mutable.value.copy(loading = false, readError = "No se pudo actualizar la lista. " + explanation(e))
        }
    }

    fun reload() {
        if (mutable.value.saving) return
        mutable.value = mutable.value.copy(loading = true, writeError = null, message = null)
        refreshes.value++
    }

    fun check(product: Product, checked: Boolean) = write("No se pudo confirmar el cambio.") {
        api.checkProduct(product.name, checked)
        val list = mutable.value.list ?: return@write
        val updated = if (checked) list.checked + product.key else list.checked - product.key
        mutable.value = mutable.value.copy(list = list.copy(checked = updated))
    }

    fun remove(entry: ListEntry) = write("No se pudo confirmar la eliminación.") {
        api.removeRecipe(entry)
        mutable.value = mutable.value.copy(message = "Receta retirada de la lista")
        refresh()
    }

    private fun write(failure: String, action: suspend () -> Unit) {
        if (mutable.value.saving) return
        mutable.value = mutable.value.copy(saving = true, writeError = null, message = null)
        scope.launch {
            lock.withLock {
                try {
                    action()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    mutable.value = mutable.value.copy(writeError = "$failure ${explanation(e)}")
                } finally {
                    mutable.value = mutable.value.copy(saving = false)
                }
            }
        }
    }

    private fun explanation(e: Exception) = when (e) {
        is org.json.JSONException -> "La respuesta no es compatible con CookCLI."
        is CookHttpException -> e.message
        is IOException -> "Comprueba la conexión con CookCLI."
        else -> "Comprueba la versión del servidor."
    }
}

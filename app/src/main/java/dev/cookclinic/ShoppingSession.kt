package dev.cookclinic

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ShoppingState(
    val list: ShoppingList? = null,
    val pending: Map<String, Boolean> = emptyMap(),
    val drafts: List<Draft> = emptyList(),
    val lastSync: Long = 0,
    val sending: String? = null,
    val saving: Boolean = false,
    val loading: Boolean = true,
    val live: Boolean = true,
    val message: String? = null,
    val conflict: String? = null,
    val writeError: String? = null,
    val readError: String? = null
) {
    val needsSync get() = pending.isNotEmpty() || drafts.any { !it.review }
    val changes get() = pending.size + drafts.size

    fun visible(): ShoppingList? {
        if (changes == 0) return list
        val cart = list ?: ShoppingList()
        val checked = cart.checked.toMutableSet()
        for ((key, done) in pending) if (done) checked.add(key) else checked.remove(key)
        val aisles = cart.aisles.toMutableList()
        if (drafts.isNotEmpty()) {
            val products = drafts.map {
                if (it.done) checked.add(it.id)
                Product(it.line, "", draftId = it.id)
            }
            aisles.add(0, Aisle("En este móvil", products))
        }
        return cart.copy(aisles = aisles, checked = checked)
    }
}

internal class ShoppingSession(
    private val api: ShoppingService, private val scope: CoroutineScope, addition: ShoppingRecipe? = null,
    private val cache: ShoppingCache? = null, private val schedule: () -> Unit = {}
) {
    private val mutable = MutableStateFlow(cache?.read() ?: ShoppingState())
    val state = mutable.asStateFlow()
    private val current get() = mutable.value
    // Serialize network operations, but let the shopper keep ticking while a request is in flight.
    private val lock = Mutex()
    private val refreshes = MutableStateFlow(0)

    init {
        if (addition != null) addRecipe(addition)
    }

    private fun save(next: ShoppingState) {
        val queue = !current.needsSync && next.needsSync
        mutable.value = next
        cache?.save(next)
        if (queue) schedule()
    }

    suspend fun watch() = refreshes.collectLatest {
        while (true) {
            coroutineScope {
                mutable.value = current.copy(live = true)
                launch {
                    api.shoppingChanges().collect { change -> synchronize(change) }
                    mutable.value = current.copy(live = false)
                }
                synchronize()
            }
            // A disconnected stream (e.g. returning from the supermarket) needs a new subscription.
            delay(30_000)
        }
    }

    suspend fun synchronize(change: ShoppingChange = ShoppingChange.LIST) = lock.withLock {
        try {
            val previous = current.list
            if (change == ShoppingChange.CHECKED && previous != null && !current.needsSync && current.readError == null && current.writeError == null) {
                val marks = api.checkedProducts()
                if (!current.needsSync) {
                    merge(previous.copy(checked = marks))
                    return@withLock
                }
            }
            merge(api.shoppingList())
            sendEdits()
        } catch (e: Exception) {
            failed(e)
        }
    }

    // CookCLI identifies ticks by lowercased name. A changed amount must be checked again by the user.
    private fun merge(remote: ShoppingList) {
        val old = current.list
        val skipped = mutableListOf<String>()
        val remaining = current.pending.filter { (key, done) ->
            val before = old?.products(key).orEmpty()
            val after = remote.products(key)
            when {
                after.isEmpty() || (before.isNotEmpty() && before != after) -> {
                    skipped.add(before.firstOrNull()?.name ?: key)
                    false
                }
                else -> (key in remote.checked) != done
            }
        }
        val notice = if (skipped.isEmpty()) current.conflict else
            "CookCLI cambió o retiró estos productos. Se conservó el estado del servidor para ${skipped.joinToString()}."
        save(current.copy(list = remote, pending = remaining, lastSync = System.currentTimeMillis(),
            loading = false, readError = null, conflict = notice, writeError = null,
            message = current.writeError ?: current.message))
    }

    private fun ShoppingList.products(key: String) = aisles.flatMap { it.products }.filter { it.key == key }

    private suspend fun sendEdits() {
        while (current.needsSync) {
            val draft = current.drafts.firstOrNull { !it.review }
            if (draft != null) {
                // An interrupted POST may already have increased the amount. Never blindly repeat it.
                save(current.copy(sending = draft.id, drafts = current.drafts.map {
                    if (it.id == draft.id) it.copy(review = true) else it
                }))
                try {
                    if (cache?.flush() == false) throw IOException()
                    val key = try {
                        api.addItem(draft.line).lowercase()
                    } catch (e: IOException) {
                        // A DNS or connection failure happens before CookCLI can receive the body.
                        if (e is java.net.ConnectException || e is java.net.UnknownHostException || e is java.net.NoRouteToHostException) {
                            save(current.copy(drafts = current.drafts.map {
                                if (it.id == draft.id) it.copy(review = false) else it
                            }))
                        }
                        throw e
                    }
                    val done = current.drafts.first { it.id == draft.id }.done
                    save(current.copy(drafts = current.drafts.filterNot { it.id == draft.id },
                        pending = if (done) current.pending + (key to true) else current.pending - key))
                } finally {
                    mutable.value = current.copy(sending = null)
                }
                merge(api.shoppingList())
                continue
            }
            val (key, desired) = current.pending.entries.first()
            val product = current.list?.products(key)?.firstOrNull() ?: return
            api.checkProduct(product.name, desired)
            val cart = current.list ?: return
            val marks = if (desired) cart.checked + key else cart.checked - key
            // A newer tap during the POST supersedes this response.
            val pending = if (current.pending[key] == desired) current.pending - key else current.pending
            save(current.copy(list = cart.copy(checked = marks), pending = pending, lastSync = System.currentTimeMillis()))
        }
    }

    private fun edit(next: ShoppingState) {
        save(next.copy(message = null))
        if (!current.needsSync || current.readError != null || current.loading) return
        scope.launch {
            lock.withLock {
                try {
                    if (current.readError == null) sendEdits()
                } catch (e: Exception) {
                    failed(e)
                }
            }
        }
    }

    fun check(product: Product, checked: Boolean) {
        if (product.draftId != null) {
            edit(current.copy(drafts = current.drafts.map { if (it.id == product.draftId) it.copy(done = checked) else it }))
        } else {
            edit(current.copy(pending = current.pending + (product.key to checked)))
        }
    }

    fun addItem(line: String) {
        val value = line.trim()
        if (value.isEmpty() || value.length > 500 || '\n' in value) return
        edit(current.copy(drafts = current.drafts + Draft(UUID.randomUUID().toString(), value)))
    }

    fun resolve(draft: Draft, retry: Boolean) {
        if (current.sending == draft.id) return
        val drafts = if (retry) current.drafts.map { if (it.id == draft.id) it.copy(review = false) else it }
            else current.drafts.filterNot { it.id == draft.id }
        edit(current.copy(drafts = drafts))
        if (draft.review && current.readError != null) reload()
    }

    fun reload() {
        if (current.saving) return
        save(current.copy(loading = true, writeError = null, message = null, conflict = null))
        refreshes.value++
    }

    // The planner tracks confirmation per meal. The shopping screen refreshes on open.
    suspend fun sendPlanned(recipe: ShoppingRecipe) = lock.withLock { api.addRecipe(recipe) }

    fun addRecipe(recipe: ShoppingRecipe) = write("Receta añadida a la lista", "el envío de la receta") { api.addRecipe(recipe) }
    fun remove(entry: ListEntry) = write("Receta retirada de la lista", "la retirada de la receta") { api.removeRecipe(entry) }
    fun removeItem(item: ExtraItem) = write("Producto retirado de la lista", "la retirada del producto") { api.removeItem(item) }

    private fun write(success: String, operation: String, action: suspend () -> Unit) {
        if (current.saving) return
        mutable.value = current.copy(saving = true, writeError = null, message = null)
        scope.launch {
            lock.withLock {
                var confirmed = false
                try {
                    action()
                    confirmed = true
                    mutable.value = current.copy(message = success)
                    merge(api.shoppingList())
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (confirmed) failed(e)
                    else mutable.value = current.copy(
                        writeError = "No se pudo confirmar $operation. Comprueba la lista antes de repetir.",
                        readError = explanation(e)
                    )
                } finally {
                    mutable.value = current.copy(saving = false)
                }
            }
        }
    }

    private fun failed(e: Exception) {
        if (e is CancellationException) throw e
        mutable.value = current.copy(loading = false, readError = explanation(e))
    }

    private fun explanation(e: Exception) = when (e) {
        is org.json.JSONException -> "La respuesta no es compatible con CookCLI."
        is CookHttpException -> e.message
        is IOException -> "Sin conexión con CookCLI"
        else -> "Comprueba la versión del servidor."
    }
}

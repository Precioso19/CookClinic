package dev.cookclinic

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle

@Composable
internal fun ShoppingDialog(session: ShoppingSession, close: () -> Unit) {
    val state by session.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(session, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { session.watch() }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ShoppingScreen(state, close, session::reload, session::check, session::remove,
            session::addItem, session::removeItem, session::resolve)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShoppingScreen(
    state: ShoppingState, close: () -> Unit, refresh: () -> Unit,
    check: (Product, Boolean) -> Unit, remove: (ListEntry) -> Unit,
    addItem: (String) -> Unit = {}, removeItem: (ExtraItem) -> Unit = {},
    resolve: (Draft, Boolean) -> Unit = { _, _ -> }
) {
    val list = remember(state.list, state.pending, state.drafts) { state.visible() }
    val context = LocalContext.current
    val busy = state.loading || state.saving
    val enabled = !busy && state.readError == null && state.writeError == null
    var expanded by rememberSaveable { mutableStateOf(false) }
    var confirm by remember(list?.entries) { mutableStateOf<ListEntry?>(null) }
    var confirmExtra by remember(list?.extras) { mutableStateOf<ExtraItem?>(null) }
    var showExtras by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var hide by rememberSaveable { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Compras", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(close, enabled = !state.saving) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") }
            },
            actions = {
                IconButton({ adding = !adding }) {
                    if (adding) Icon(Icons.Rounded.Close, "Cancelar producto")
                    else Icon(Icons.Rounded.Add, "Añadir producto")
                }
                IconButton(refresh, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Actualizar lista") }
                IconButton({
                    if (list != null) {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, list.pendingText())
                        context.launchExternal(Intent.createChooser(intent, "Compartir pendientes"))
                    }
                }, enabled = list != null && list.purchased < list.total) {
                    Icon(Icons.Rounded.Share, "Compartir pendientes")
                }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (adding) AddItemField { line -> adding = false; addItem(line) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val error = state.writeError ?: state.readError?.takeIf { list == null }
            if (error != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(refresh, enabled = !busy) { Text("Actualizar") }
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 40.dp)) {
                item {
                    SyncStatus(state)
                    state.conflict?.let { Text(it, Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.error) }
                    state.message?.let { Text(it, Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.primary) }
                }
                items(state.drafts.filter { it.review && it.id != state.sending }) { draft ->
                    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("No se pudo confirmar «${draft.line}». Comprueba si ya aparece en CookCLI antes de reenviar.")
                            TextButton({ resolve(draft, false) }) { Text("Descartar copia local") }
                            TextButton({ resolve(draft, true) }, enabled = enabled) { Text("Reenviar") }
                        }
                    }
                }
                if (list == null) return@LazyColumn
                if (list.total > 0) item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (list.purchased == list.total) "¡Compra completa!" else "${list.purchased} de ${list.total} comprados",
                                style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { list.purchased.toFloat() / list.total },
                                modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.12f))
                            FilterChip(hide, { hide = !hide }, { Text(if (hide) "Mostrar comprados" else "Ocultar comprados") })
                        }
                    }
                }
                if (list.entries.isNotEmpty()) {
                    item {
                        TextButton({ expanded = !expanded }) {
                            Text(if (expanded) "Ocultar recetas ▴" else "Ver recetas (${list.entries.size}) ▾")
                        }
                    }
                    if (expanded) items(list.entries) { entry ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val factor = if (entry.scale == 1.0) "" else " × ${RecipeJson.quantity(entry.scale)}"
                            Text(entry.name + factor, Modifier.weight(1f))
                            IconButton({ confirm = entry }, enabled = enabled) {
                                Icon(Icons.Rounded.Close, "Quitar ${entry.name} de la lista")
                            }
                        }
                    }
                }
                if (list.extras.isNotEmpty()) {
                    item {
                        TextButton({ showExtras = !showExtras }) {
                            Text(if (showExtras) "Ocultar productos manuales ▴" else "Productos manuales (${list.extras.size}) ▾")
                        }
                    }
                    if (showExtras) items(list.extras) { extra ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOfNotNull(extra.name, extra.quantity?.replace('%', ' ')).joinToString(" · "), Modifier.weight(1f))
                            IconButton({ confirmExtra = extra }, enabled = enabled) {
                                Icon(Icons.Rounded.Close, "Quitar ${extra.name} de la lista")
                            }
                        }
                    }
                }
                items(list.warnings) { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (list.total == 0) item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.ShoppingCart, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No hay productos por comprar", style = MaterialTheme.typography.titleLarge)
                        Text(if (list.entries.isEmpty()) "Pulsa + para añadir un producto o elige «Añadir a la lista de compras» en una receta."
                            else "CookCLI no ha devuelto productos para estas recetas. Revisa la despensa y los ingredientes opcionales.")
                    }
                }
                for (aisle in list.aisles) {
                    val visible = if (hide) aisle.products.filterNot { it.key in list.checked } else aisle.products
                    if (visible.isEmpty()) continue
                    item {
                        Text(aisle.name, Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    items(visible) { product ->
                        val done = product.key in list.checked
                        Row(Modifier.fillMaxWidth().toggleable(done, role = Role.Checkbox) { check(product, it) }
                            .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Checkbox(done, onCheckedChange = null)
                            Text(product.label, Modifier.weight(1f), textDecoration = if (done) TextDecoration.LineThrough else null)
                            if (product.quantity.isNotEmpty()) Text(product.quantity, Modifier.weight(0.65f, fill = false),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (product.draftId != null) {
                                val draft = state.drafts.first { it.id == product.draftId }
                                if (!draft.review) IconButton({ resolve(draft, false) }) {
                                    Icon(Icons.Rounded.Close, "Cancelar envío de ${draft.line}")
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    confirmExtra?.let { extra ->
        AlertDialog(onDismissRequest = { confirmExtra = null }, title = { Text("¿Quitar ${extra.name}?") },
            text = { Text("Se retirará el producto manual de la lista compartida. Se conservarán las cantidades de las recetas.") },
            confirmButton = { TextButton({ confirmExtra = null; removeItem(extra) }, enabled = enabled) { Text("Quitar") } },
            dismissButton = { TextButton({ confirmExtra = null }) { Text("Cancelar") } })
    }
    confirm?.let { entry ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("¿Quitar ${entry.name}?") },
            text = { Text("Se actualizarán las cantidades en la lista compartida de CookCLI. La receta seguirá en tu colección.") },
            confirmButton = { TextButton({ confirm = null; remove(entry) }, enabled = enabled) { Text("Quitar") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancelar") } })
    }
}
@Composable
private fun SyncStatus(state: ShoppingState) {
    val status = when {
        state.loading -> "Conectando…"
        state.readError != null -> state.readError
        !state.live -> "Sin actualizaciones en vivo"
        state.saving || state.sending != null -> "Enviando cambios…"
        state.changes == 0 && state.lastSync > 0 -> "Lista sincronizada"
        else -> "Conectado a CookCLI"
    }
    val context = LocalContext.current
    val time = if (state.lastSync > 0) DateUtils.formatDateTime(context, state.lastSync,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME) else null
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (time != null) Text("Última sincronización · $time", style = MaterialTheme.typography.bodySmall)
        val marks = state.pending.size
        val products = state.drafts.count { !it.review }
        if (marks > 0) Text(if (marks == 1) "1 marca pendiente de sincronizar" else "$marks marcas pendientes de sincronizar",
            style = MaterialTheme.typography.labelLarge)
        if (products > 0) Text(if (products == 1) "1 producto pendiente de enviar" else "$products productos pendientes de enviar",
            style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun AddItemField(add: (String) -> Unit) {
    var line by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(line, { if (it.length <= 500) line = it.replace('\n', ' ').replace('\r', ' ') },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        label = { Text("Producto y cantidad opcional") }, placeholder = { Text("Detergente 2 l") },
        singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (line.isNotBlank()) add(line.trim()) }),
        trailingIcon = { TextButton({ add(line.trim()) }, enabled = line.isNotBlank()) { Text("Añadir") } })
}

@Composable
internal fun OptionalIngredients(names: List<String>, close: () -> Unit, add: (List<String>) -> Unit) {
    var selection by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    AlertDialog(onDismissRequest = close, title = { Text("Ingredientes opcionales") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Elige los que quieres comprar además de los ingredientes principales.")
            for (name in names) {
                val checked = name in selection
                Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                    selection = if (it) selection + name else selection - name
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null)
                    Text(name, Modifier.padding(start = 12.dp))
                }
            }
        }
    }, confirmButton = { TextButton({ add(selection) }) { Text("Añadir a la lista") } },
        dismissButton = { TextButton(close) { Text("Cancelar") } })
}

package dev.cookclinic

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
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
        ShoppingScreen(state, close, session::reload, session::check, session::remove)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShoppingScreen(
    state: ShoppingState, close: () -> Unit, refresh: () -> Unit,
    check: (Product, Boolean) -> Unit, remove: (ListEntry) -> Unit
) {
    val list = state.list
    val context = LocalContext.current
    val busy = state.loading || state.saving
    val enabled = !busy && state.readError == null && state.writeError == null
    var expanded by rememberSaveable { mutableStateOf(false) }
    var confirm by remember(list?.entries) { mutableStateOf<ListEntry?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Lista de compras", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(close, enabled = !state.saving) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") }
            },
            actions = {
                IconButton(refresh, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Actualizar lista") }
                IconButton({
                    if (list != null) {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, list.pendingText())
                        context.launchExternal(Intent.createChooser(intent, "Compartir pendientes"))
                    }
                }, enabled = enabled && list != null && list.purchased < list.total) {
                    Icon(Icons.Rounded.Share, "Compartir pendientes")
                }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val error = state.writeError ?: state.readError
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
                    state.message?.let { Text(it, Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.primary) }
                    if (!state.live) Text("Sin cambios en vivo. Pulsa actualizar para sincronizar.", style = MaterialTheme.typography.bodySmall)
                }
                if (list == null) return@LazyColumn
                if (list.total > 0) item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (list.purchased == list.total) "¡Compra completa!" else "${list.purchased} de ${list.total} comprados",
                                style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { list.purchased.toFloat() / list.total },
                                modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.12f))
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
                items(list.warnings) { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (list.total == 0) item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.ShoppingCart, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No hay productos por comprar", style = MaterialTheme.typography.titleLarge)
                        Text(if (list.entries.isEmpty()) "Abre una receta y pulsa «Añadir a la lista de compras» en Ingredientes."
                            else "CookCLI no ha devuelto productos para estas recetas. Revisa la despensa y los ingredientes opcionales.")
                    }
                }
                for (aisle in list.aisles) {
                    item {
                        Text(aisle.name, Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    items(aisle.products) { product ->
                        val done = product.key in list.checked
                        Row(Modifier.fillMaxWidth().toggleable(done, enabled, Role.Checkbox) { check(product, it) }
                            .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Checkbox(done, onCheckedChange = null)
                            Text(product.label, Modifier.weight(1f), textDecoration = if (done) TextDecoration.LineThrough else null)
                            if (product.quantity.isNotEmpty()) Text(product.quantity, Modifier.weight(0.65f, fill = false),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    confirm?.let { entry ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("¿Quitar ${entry.name}?") },
            text = { Text("Se actualizarán las cantidades en la lista compartida de CookCLI. La receta seguirá en tu colección.") },
            confirmButton = { TextButton({ confirm = null; remove(entry) }, enabled = enabled) { Text("Quitar") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancelar") } })
    }
}

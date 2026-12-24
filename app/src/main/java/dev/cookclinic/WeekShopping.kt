@file:OptIn(ExperimentalLayoutApi::class)

package dev.cookclinic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

@Composable
private fun CheckLine(text: String, selected: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(selected, null)
        Text(text, Modifier.padding(start = 10.dp))
    }
}

@Composable
internal fun WeekShopping(
    plan: MealPlan, monday: LocalDate, state: AppState,
    back: () -> Unit, buy: (List<Order>) -> Unit, cart: () -> Unit
) {
    val days = monday.week().filter { plan.meals.onDay(it).isNotEmpty() }
    var selected by rememberSaveable { mutableStateOf(days) }
    var review by rememberSaveable { mutableStateOf(false) }
    val meals = selected.sorted().flatMap { plan.meals.onDay(it) }
    val pending = meals.filter { it.second.delivery == Delivery.READY }
    PlannerPage("Compra semanal", back) { modifier ->
        when {
            plan.sending -> Column(modifier.padding(20.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Enviando comidas a CookCLI…")
            }
            plan.result != null -> Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(plan.result.orEmpty())
                Button({ plan.result = null; cart() }) { Text("Ver Compras") }
                TextButton({ plan.result = null; back() }) { Text("Volver al plan") }
            }
            review && state.connected && state.api != null -> ReviewOrders(modifier, pending, plan, state.api,
                { review = false }, buy)
            else -> LazyColumn(modifier, contentPadding = PaddingValues(18.dp)) {
                item {
                    Text("Elige los días", style = MaterialTheme.typography.titleLarge)
                    Text("Solo se incluirán comidas pendientes. Cada comida cuenta una vez, aunque se repita la receta.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                items(days) { day ->
                    CheckLine(day.label(), day in selected) { selected = if (it) selected + day else selected - day }
                    if (day in selected) {
                        for ((slot, meal) in plan.meals.onDay(day)) {
                            Column(Modifier.padding(start = 30.dp, bottom = 8.dp)) {
                                Text("${plan.labels[slot.index]} · ${meal.title}${meal.portionLabel()}")
                                DeliveryLabel(meal)
                            }
                        }
                    }
                    HorizontalDivider()
                }
                item {
                    if (!state.connected) Text("Conecta con CookCLI para preparar la compra.")
                    Button({ review = true }, enabled = state.connected && pending.isNotEmpty()) {
                        Text("Revisar comidas · ${pending.size}")
                    }
                    TextButton(cart) { Text("Ver Compras") }
                }
            }
        }
    }
}

@Composable
private fun ReviewOrders(
    modifier: Modifier, pending: List<Pair<Slot, Meal>>, plan: MealPlan, api: RecipeService,
    changeDays: () -> Unit, buy: (List<Order>) -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    val existing = remember { mutableStateMapOf<String, Boolean>() }
    val details = remember { mutableStateMapOf<String, RecipeDetail>() }
    var included by rememberSaveable { mutableStateOf(emptyMap<Slot, Boolean>()) }
    var optional by rememberSaveable { mutableStateOf(emptyMap<Slot, Set<String>>()) }
    LaunchedEffect(api) {
        try {
            val paths = api.shoppingPaths()
            for ((slot, meal) in pending) {
                if (meal.path in paths) existing[meal.path] = true
                if (meal.path !in details) {
                    try {
                        details[meal.path] = api.detail(meal.summary())
                    } catch (e: CookHttpException) {
                        continue
                    }
                }
                if (slot !in included) included = included + (slot to (meal.path !in paths))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = true
        } finally { loading = false }
    }
    val orders = pending.mapNotNull { (slot, meal) ->
        if (included[slot] != true) null else details[meal.path]?.let { meal.order(slot, it, optional[slot].orEmpty()) }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            TextButton(changeDays) { Text("Cambiar días") }
            Text("Confirma las recetas y los ingredientes opcionales. Las recetas que ya aparecen en Compras están desmarcadas.")
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error) Text("No se pudo consultar CookCLI. Vuelve a elegir los días para reintentar.",
                color = MaterialTheme.colorScheme.error)
        }
        if (!loading && !error) {
            items(pending) { (slot, meal) ->
                OutlinedCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("${slot.day.label()} · ${plan.labels[slot.index]}", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge)
                        val detail = details[meal.path]
                        if (detail == null || meal.order(slot, detail, emptySet()) == null) {
                            Text("${meal.title} · No se pudo verificar la receta o sus raciones. Se omite.")
                        } else {
                            val checked = included[slot] == true
                            CheckLine(meal.title + (if (meal.portions == null) " · Receta original" else meal.portionLabel()), checked) { included = included + (slot to it) }
                            if (existing[meal.path] == true) Text("Ya figura en Compras. Marcarla sumará otra entrada.",
                                style = MaterialTheme.typography.bodySmall)
                            if (checked && detail.optionalIngredients.isNotEmpty()) {
                                Text("Opcionales", fontWeight = FontWeight.SemiBold)
                                for (name in detail.optionalIngredients) {
                                    val choices = optional[slot].orEmpty()
                                    CheckLine(name, name in choices) { optional = optional + (slot to if (it) choices + name else choices - name) }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Button({ buy(orders) }, enabled = orders.isNotEmpty() && !plan.sending) {
                    Text("Enviar a Compras · ${orders.size}")
                }
            }
        }
    }
}

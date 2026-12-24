@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package dev.cookclinic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Duration
import java.time.ZonedDateTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val spanish = Locale("es")
internal fun LocalDate.label(pattern: String = "EEEE d MMM") =
    format(DateTimeFormatter.ofPattern(pattern, spanish)).replaceFirstChar { it.titlecase(spanish) }

@Composable
internal fun currentDay(): LocalDate {
    val owner = LocalLifecycleOwner.current
    return produceState(LocalDate.now(), owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = ZonedDateTime.now()
                value = now.toLocalDate()
                val midnight = value.plusDays(1).atStartOfDay(now.zone)
                delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
            }
        }
    }.value
}

@Composable
internal fun PlanBar(plan: MealPlan, today: LocalDate, show: () -> Unit, open: (Meal, Boolean) -> Unit) {
    val meals = plan.meals.onDay(today)
    var expanded by rememberSaveable(today) { mutableStateOf(meals.size <= 1) }
    Column {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalButton(show) {
                Icon(painterResource(R.drawable.ic_calendar), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Plan semanal")
            }
            if (meals.isNotEmpty()) TextButton({ expanded = !expanded }) {
                Text("Hoy · ${meals.size}")
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    if (expanded) "Ocultar comidas" else "Mostrar comidas")
            }
        }
        if (expanded && meals.isNotEmpty()) OutlinedCard {
            meals.forEach { (slot, meal) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { open(meal, false) }.padding(12.dp)) {
                        Text(plan.labels[slot.index] + meal.portionLabel(), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        Text(meal.title, style = MaterialTheme.typography.titleSmall)
                    }
                    TextButton({ open(meal, true) }) { Text("Cocinar") }
                }
            }
        }
    }
}

internal fun Meal.portionLabel() = portions?.let { if (it == 1) " · 1 ración" else " · $it raciones" }.orEmpty()

@Composable
internal fun PlannerPage(
    title: String, close: () -> Unit, actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (Modifier) -> Unit
) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") } },
            actions = actions)
    }) { padding -> content(Modifier.fillMaxSize().padding(padding).imePadding()) }
}

@Composable
private fun WeekHeader(day: LocalDate, change: (LocalDate) -> Unit) {
    val monday = day.monday()
    val end = monday.plusDays(6)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ change(day.minusWeeks(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Semana anterior") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val start = monday.label(if (monday.month == end.month) "d" else "d MMM")
            Text("$start – ${end.label("d MMM yyyy")}", style = MaterialTheme.typography.titleMedium)
        }
        IconButton({ change(day.plusWeeks(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Semana siguiente") }
    }
}

@Composable
private fun PickDay(day: LocalDate, change: (LocalDate) -> Unit) {
    WeekHeader(day, change)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        day.week().forEach { date ->
            FilterChip(day == date, { change(date) }, { Text(date.label("EEE d")) })
        }
    }
}

@Composable
internal fun PlannerDialog(
    plan: MealPlan, today: LocalDate, state: AppState, saved: Map<String, SavedRecipe>,
    close: () -> Unit, open: (Meal) -> Unit, buy: (List<Order>) -> Unit, cart: () -> Unit
) {
    var monday by rememberSaveable { mutableStateOf(today.monday()) }
    var picking by rememberSaveable { mutableStateOf<Slot?>(null) }
    var editing by rememberSaveable { mutableStateOf<Slot?>(null) }
    var candidate by rememberSaveable { mutableStateOf<Meal?>(null) }
    var copying by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var wholeWeek by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var shopping by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun jump(day: LocalDate, item: Int) {
        monday = day.monday()
        scope.launch { list.scrollToItem(item) }
    }
    fun back() {
        when {
            plan.sending -> return
            shopping -> { plan.result = null; shopping = false }
            picking != null -> picking = null
            else -> close()
        }
    }
    Dialog(::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pick = picking
        when {
            shopping -> WeekShopping(plan, monday, state, ::back, buy) { shopping = false; cart() }
            pick != null -> RecipePicker(state, saved, plan, pick, ::back) {
                candidate = Meal(it.path, it.title)
                editing = pick
            }
            else -> PlannerPage("Plan semanal", ::back, actions = {
                TextButton({ jump(today, today.dayOfWeek.value) }) { Text("Hoy") }
                IconButton({ renaming = true }) { Icon(Icons.Rounded.Settings, "Configurar comidas") }
            }) { modifier ->
                val days = monday.week()
                val count = days.sumOf { plan.meals.onDay(it).size }
                Column(modifier) {
                    WeekHeader(monday) { jump(it, 0) }
                    LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(14.dp, 4.dp, 14.dp, 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                FilledTonalButton({ shopping = true }, enabled = count > 0) {
                                    Icon(Icons.Rounded.ShoppingCart, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Preparar compra")
                                }
                                TextButton({ wholeWeek = true; copying = monday }, enabled = count > 0) { Text("Copiar semana") }
                            }
                            Text("En este móvil · $count de 28 comidas", style = MaterialTheme.typography.bodySmall)
                        }
                        items(days) { day ->
                            DayCard(plan, day, day == today, { wholeWeek = false; copying = day }) { slot ->
                                if (slot in plan.meals) editing = slot else picking = slot
                            }
                        }
                    }
                }
            }
        }
        editing?.let { slot ->
            val from = slot.takeIf { candidate == null }
            val meal = candidate ?: plan.meals[slot] ?: return@let
            MealEditor(plan, state, saved[meal.path], meal, slot, from,
                close = { editing = null; candidate = null },
                done = { editing = null; candidate = null; picking = null; jump(it, it.dayOfWeek.value) },
                open = { open(meal) })
        }
        copying?.let { source ->
            CopyMeals(plan, source, wholeWeek, { copying = null }) { jump(it, if (wholeWeek) 0 else it.dayOfWeek.value); copying = null }
        }
        if (renaming) MealNames(plan) { renaming = false }
    }
}

@Composable
private fun DayCard(plan: MealPlan, day: LocalDate, today: Boolean, copy: () -> Unit, select: (Slot) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (today) "Hoy · " else "") + day.label(), Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            if (plan.meals.onDay(day).isNotEmpty()) TextButton(copy) { Text("Copiar día") }
        }
        plan.labels.forEachIndexed { index, label ->
            val slot = Slot(day, index)
            val meal = plan.meals[slot]
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable { select(slot) }.heightIn(min = 50.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label + meal?.portionLabel().orEmpty(), style = MaterialTheme.typography.bodySmall)
                    if (meal != null) {
                        Text(meal.title, fontWeight = FontWeight.SemiBold)
                        DeliveryLabel(meal)
                    }
                }
                if (meal == null) Icon(Icons.Rounded.Add, "Añadir a $label · ${day.label()}")
                else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Editar ${meal.title}")
            }
        }
    }
}

@Composable
internal fun DeliveryLabel(meal: Meal) {
    when (meal.delivery) {
        Delivery.READY -> Unit
        Delivery.SENT -> Text("Enviada a Compras", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary)
        Delivery.REVIEW -> Text("Envío sin confirmar · Revisa Compras", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun MealNames(plan: MealPlan, close: () -> Unit) {
    var names by rememberSaveable { mutableStateOf(plan.labels) }
    val clean = names.map { it.trim() }
    AlertDialog(close, title = { Text("Nombres de comidas") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Se aplican a todas las semanas de este servidor.")
            names.forEachIndexed { i, value ->
                OutlinedTextField(value, { text ->
                    if (text.length <= 32) names = names.toMutableList().apply { set(i, text) }
                }, label = { Text("Comida ${i + 1}") }, singleLine = true)
            }
            TextButton({ names = defaultMeals }) { Text("Restablecer nombres") }
        }
    }, confirmButton = {
        TextButton({ plan.rename(clean); close() }, enabled = clean.none(String::isBlank) && clean.distinct().size == 4) { Text("Guardar") }
    }, dismissButton = { TextButton(close) { Text("Cancelar") } })
}

@Composable
private fun CopyMeals(plan: MealPlan, source: LocalDate, whole: Boolean, close: () -> Unit, done: (LocalDate) -> Unit) {
    var target by rememberSaveable { mutableStateOf(if (whole) source.plusWeeks(1) else source.plusDays(1)) }
    val count = plan.meals.copies(source, target, whole).size
    AlertDialog(close, title = { Text(if (whole) "Copiar semana" else "Copiar día") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Destino")
            if (whole) WeekHeader(target) { target = it } else PickDay(target) { target = it }
            Text("Se copiarán $count comidas. Se respetan los huecos ocupados. Las copias no se envían a Compras.")
        }
    }, confirmButton = {
        TextButton({ plan.copy(source, target, whole); done(target) }, enabled = count > 0) { Text("Copiar") }
    }, dismissButton = { TextButton(close) { Text("Cancelar") } })
}

@Composable
internal fun MealEditor(
    plan: MealPlan, state: AppState, saved: SavedRecipe?, meal: Meal, initial: Slot, from: Slot? = null,
    close: () -> Unit, done: (LocalDate) -> Unit, open: (() -> Unit)? = null
) {
    var day by rememberSaveable { mutableStateOf(initial.day) }
    var index by rememberSaveable { mutableIntStateOf(initial.index) }
    var base by rememberSaveable { mutableStateOf(meal.base) }
    var portions by rememberSaveable { mutableStateOf(meal.portions) }
    var delivery by rememberSaveable { mutableStateOf(meal.delivery) }
    var remove by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(base == null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(meal) {
        if (base == null) {
            try {
                val detail = state.detail?.takeIf { state.selected?.path == meal.path } ?: saved?.detail
                    ?: if (state.connected) state.api?.detail(meal.summary()) else null
                failed = detail == null
                base = detail?.servings()
                portions = base
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failed = true
            } finally { loading = false }
        }
    }
    val target = Slot(day, index)
    val free = target == from || target !in plan.meals
    AlertDialog(close, title = { Text(meal.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (from != null && open != null) TextButton(open) { Text("Abrir receta") }
            PickDay(day) { day = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.labels.forEachIndexed { i, label ->
                    val slot = Slot(day, i)
                    FilterChip(index == i, { index = i }, { Text(label) }, enabled = slot == from || slot !in plan.meals)
                }
            }
            if (!free) Text("Elige un hueco libre.", color = MaterialTheme.colorScheme.error)
            val amount = portions
            when {
                loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                amount != null -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton({ portions = amount - 1 }, Modifier.semantics { contentDescription = "Reducir raciones" }, enabled = amount > 1) { Text("−", style = MaterialTheme.typography.titleLarge) }
                    Text("Raciones: $amount", Modifier.align(Alignment.CenterVertically))
                    IconButton({ portions = amount + 1 }, enabled = amount < Int.MAX_VALUE) { Icon(Icons.Rounded.Add, "Aumentar raciones") }
                }
                failed -> Text("Sin datos de raciones. Se guardará la cantidad original.")
                else -> Text("Esta receta no indica raciones ajustables.")
            }
            if (meal.delivery != Delivery.READY) {
                DeliveryLabel(meal)
                Text("Editar el plan no cambia la lista de compras.")
                if (meal.delivery == Delivery.REVIEW) {
                    TextButton({ delivery = Delivery.SENT }) { Text("Ya está en Compras") }
                    TextButton({ delivery = Delivery.READY }) { Text("He comprobado que falta") }
                    if (delivery != Delivery.REVIEW) Text(if (delivery == Delivery.SENT) "Se marcará como enviada." else "Disponible para el próximo envío.")
                }
            }
            if (from != null) TextButton({ remove = true }) { Text("Quitar del plan", color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({
            plan.place(target, meal.copy(base = base, portions = portions, delivery = delivery), from)
            done(day)
        }, enabled = free && !loading && !plan.sending) {
            Text(if (from != null && target != from) "Mover" else "Guardar")
        }
    }, dismissButton = { TextButton(close) { Text("Cancelar") } })
    if (remove && from != null) AlertDialog({ remove = false }, title = { Text("¿Quitar del plan?") },
        text = { Text("Se conservarán la receta y la lista de compras.") },
        confirmButton = { TextButton({ plan.remove(from); done(from.day) }) { Text("Quitar") } },
        dismissButton = { TextButton({ remove = false }) { Text("Cancelar") } })
}

@Composable
private fun RecipePicker(
    state: AppState, saved: Map<String, SavedRecipe>, plan: MealPlan, slot: Slot,
    back: () -> Unit, choose: (RecipeSummary) -> Unit
) {
    val recipes = remember(state.recipes, state.connected, saved) {
        (state.recipes.filter { state.connected } + saved.values.map { it.summary }).distinctBy { it.path }
    }
    val favorites = rememberLibrary(plan.server).favorites
    val search = remember(recipes) { RecipeSearch(recipes) }
    var query by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable { mutableStateOf(false) }
    var stars by rememberSaveable { mutableStateOf(false) }
    var unique by rememberSaveable { mutableStateOf(true) }
    var tag by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf("") }
    val matches = remember(search, query, stars, folder, tag, time) {
        search.find(query).candidates(if (stars) favorites else null, folder, tag, time.substringBefore(' ').toIntOrNull())
    }
    val suggestions = remember(matches, unique, plan.meals) {
        val used = slot.day.week().flatMap { plan.meals.onDay(it) }.map { it.second.path }.toSet()
        if (unique) matches.excluding(used) else matches
    }
    var pick by remember(suggestions) { mutableStateOf<RecipeSummary?>(null) }
    PlannerPage(plan.labels[slot.index], back) { modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp, 6.dp, 16.dp, 24.dp)) {
            item {
                Text(slot.day.label(), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Buscar recetas") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(filters, { filters = !filters }, { Text("Filtros") })
                    FilterChip(stars, { stars = !stars }, { Text("Favoritos") })
                }
                if (filters) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterMenu("Carpetas", remember(recipes) { folders(recipes) }, folder, { folder = it })
                    FilterMenu("Etiquetas", remember(recipes) { recipes.flatMap { it.tags }.distinct().sorted() }, tag, { tag = it })
                    FilterMenu("Hasta", listOf("15 min", "30 min", "45 min", "60 min"), time, { time = it })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({
                        pick = suggestions.filterNot { it == pick }.randomOrNull() ?: suggestions.firstOrNull()
                    }, enabled = suggestions.size > 1 || (pick == null && suggestions.isNotEmpty())) { Text(if (pick == null) "Sugerir al azar" else "Otra sugerencia") }
                    FilterChip(unique, { unique = !unique }, { Text("Sin repetir") })
                }
                Text(if (unique) "Las sugerencias excluyen las recetas de esta semana." else "Las sugerencias pueden repetirse.",
                    style = MaterialTheme.typography.bodySmall)
                pick?.let { recipe ->
                    Card({ choose(recipe) }, Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("Elegir · ${recipe.title}", Modifier.padding(16.dp), fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(if (matches.isEmpty()) "Sin recetas disponibles" else "Recetas · ${matches.size}",
                    Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.primary)
            }
            items(matches, key = { it.path }) { recipe ->
                Column(Modifier.fillMaxWidth().clickable { choose(recipe) }.padding(vertical = 12.dp)) {
                    Text(recipe.title, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(recipe.minutes?.let { "$it min" }, recipe.path.removeSuffix(".cook")).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
            }
        }
    }
}

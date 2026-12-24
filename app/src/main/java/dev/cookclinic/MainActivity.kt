package dev.cookclinic

import android.content.Intent
import android.os.Build
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.horizontalScroll
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model by viewModels<RecipeViewModel>()

    override fun onRestart() {
        super.onRestart()
        model.returnToForeground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val options = model.options
            val dark = when (options.theme) {
                "Claro" -> false
                "Oscuro" -> true
                else -> isSystemInDarkTheme()
            }
            val loader = remember(options.limit) { newLoader(context, options.limit) }
            DisposableEffect(loader) { onDispose { loader.shutdown() } }
            val colors = if (Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) }
            else if (dark) darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFFA2D4B5)) else lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF235C45), secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE1F0DF))
            CompositionLocalProvider(LocalImages provides loader) {
                MaterialTheme(colorScheme = colors) { CookClinic(model) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookClinic(model: RecipeViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(state.server) { mutableStateOf("") }
    val holder = rememberSaveableStateHolder()
    val today = currentDay()
    val plan = model.plan
    val context = LocalContext.current
    var planner by rememberSaveable(state.server) { mutableStateOf(false) }
    var schedule by rememberSaveable(state.server) { mutableStateOf<Meal?>(null) }
    var planned by rememberSaveable(state.server) { mutableStateOf<Meal?>(null) }
    var autoCook by rememberSaveable(state.server) { mutableStateOf(false) }
    fun openMeal(meal: Meal, cook: Boolean) {
        val recipe = model.saved[meal.path]?.summary ?: state.recipes.find { it.path == meal.path }
        if (recipe == null) {
            android.widget.Toast.makeText(context, "Receta no disponible. Comprueba CookCLI o la descarga.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        planner = false
        planned = meal
        autoCook = cook
        model.open(recipe)
    }
    var cooking by rememberSaveable(state.selected?.path) { mutableStateOf(false) }
    BackHandler(state.selected != null) { model.back() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (cooking) "Modo cocina" else if (state.selected == null) "CookClinic" else "Tu receta", fontWeight = FontWeight.Bold) }, navigationIcon = {
            if (state.selected != null) IconButton(onClick = { if (cooking) cooking = false else model.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") }
        }, actions = {
            if (state.api != null && !cooking) IconButton(onClick = { model.showShopping() }) {
                Icon(Icons.Rounded.ShoppingCart, "Lista de compras")
            }
            if (state.api != null && state.selected == null) IconButton(onClick = { model.connect(state.server) }, enabled = !state.loading) { Icon(Icons.Rounded.Refresh, "Actualizar recetas") }
            IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Settings, "Ajustes") }
        })
    }) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).imePadding()
        when {
            state.selected != null -> {
                val selected = state.selected!!
                val copy = model.saved[selected.path]
                DetailScreen(state, modifier, cooking, { cooking = it }, model::showShopping,
                    saved = copy, working = selected.path in model.working, notice = model.notice,
                    schedule = { schedule = it }, planned = planned, autoCook = autoCook, consumed = { autoCook = false },
                    auto = model.options.auto, download = { model.download(selected, it) }) { model.open(selected) }
            }
            state.server.isBlank() && state.api == null -> Column(modifier.verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.Center) {
                Icon(painterResource(R.drawable.ic_food), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(24.dp))
                Text("Tu recetario, a mano.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Conecta tu servidor CookCLI y encuentra algo rico para preparar. Tus recetas, ingredientes y pasos en un solo lugar.", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(28.dp))
                Button(onClick = { setup = true }) { Text("Conectar CookCLI") }
            }
            else -> holder.SaveableStateProvider(state.server) {
                CollectionScreen(state, query, { query = it }, modifier,
                    retry = { model.connect(state.server) }, cancel = model::cancelConnection,
                    open = { planned = null; autoCook = false; model.open(it) },
                    planBar = { PlanBar(plan, today, { planner = true }, ::openMeal) },
                    schedule = { schedule = Meal(it.path, it.title) },
                    saved = model.saved, options = model.options, configure = model::configure,
                    pending = model.working.size, notice = model.notice)
            }
        }
    }
    if (setup) ConnectionDialog(state.server, { setup = false }) { address -> model.connect(address); setup = false }
    if (settings) SettingsScreen(state, model.options, model.root, model.saved.size, model::configure, { settings = false }) {
        cooking = false
        model.connect(it)
        settings = false
    }
    if (planner) PlannerDialog(plan, today, state, model.saved, { planner = false },
        { openMeal(it, false) }, model::sendWeek, { model.showShopping() })
    schedule?.let { meal ->
        val index = plan.labels.indices.firstOrNull { Slot(today, it) !in plan.meals } ?: 0
        MealEditor(plan, state, model.saved[meal.path], meal, Slot(today, index), close = { schedule = null },
            done = { day ->
                schedule = null
                android.widget.Toast.makeText(context, "Planificada · ${day.label()}", android.widget.Toast.LENGTH_SHORT).show()
            })
    }
    model.shopping?.let { ShoppingDialog(it, model::closeShopping) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionScreen(
    state: AppState, query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier,
    retry: () -> Unit, cancel: () -> Unit, saved: Map<String, SavedRecipe> = emptyMap(),
    options: Options = Options(), configure: (Options) -> Unit = {}, pending: Int = 0, notice: String? = null,
    planBar: (@Composable () -> Unit)? = null, schedule: ((RecipeSummary) -> Unit)? = null,
    open: (RecipeSummary) -> Unit
) {
    val recipes = remember(state.recipes, saved, state.connected) {
        val local = saved.values.map { it.summary }
        if (!state.connected && local.isNotEmpty()) local
        else (state.recipes + local).distinctBy { it.path }
    }
    val library = rememberLibrary(state.server)
    val favorites = remember(library) { library.favorites }
    val visits = remember(library) { library.visits }
    var mode by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var onlySaved by rememberSaveable { mutableStateOf(false) }
    var ingredients by rememberSaveable { mutableStateOf(false) }
    val order = if (mode == "Recientes") "Última consulta" else options.order
    val sorted = remember(recipes, order, visits) { recipes.ordered(order, visits) }
    val search = remember(sorted) { RecipeSearch(sorted) }
    val ingredientQuery = if (ingredients) query.trim() else ""
    val hits = ingredientMatches(ingredientQuery, state, saved, onlySaved)
    val filtered = remember(search, query, mode, folder, tag, onlySaved, hits, ingredients, saved) {
        val candidates = if (ingredientQuery.isBlank()) search.find(query) else sorted.filter { it.path in hits.paths }
        val paths = when (mode) {
            "Favoritos" -> favorites
            "Recientes" -> visits.take(20).toSet()
            else -> null
        }
        candidates.filter {
            (paths == null || it.path in paths) &&
            (!onlySaved || it.path in saved) &&
            (folder.isEmpty() || it.path.startsWith("$folder/")) && (tag.isEmpty() || tag in it.tags)
        }
    }
    LazyVerticalGrid(
        columns = if (options.compact) GridCells.Fixed(1) else GridCells.Adaptive(160.dp), modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val status = when {
                        state.loading -> "Conectando con ${state.api?.base?.host ?: state.server}…"
                        !state.connected && saved.size == 1 -> "Sin conexión · 1 receta guardada"
                        !state.connected && saved.isNotEmpty() -> "Sin conexión · ${saved.size} recetas guardadas"
                        state.error != null -> "Sin conexión con el servidor"
                        else -> "${recipes.size} recetas en tu colección"
                    }
                    Text(status, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    if (recipes.isNotEmpty()) {
                        TextButton({ configure(options.copy(compact = !options.compact)) }) {
                            Text(if (options.compact) "Ver cuadrícula" else "Ver lista")
                        }
                    }
                }
                if (state.api != null) planBar?.invoke()
                if (state.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("La conexión puede tardar hasta ${CONNECTION_TIMEOUT_MS / 1000} segundos.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = cancel) { Text("Cancelar conexión") }
                }
                if (saved.isEmpty()) state.error?.let { ErrorNotice(it, retry) }
                if (pending > 0) Text("Descargas pendientes · $pending", style = MaterialTheme.typography.bodySmall)
                notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(value = query, onValueChange = onQueryChange,
                    placeholder = { Text(if (ingredients) "Buscar ingredientes" else "Buscar recetas") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, "Borrar búsqueda") } },
                    singleLine = true, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth())
                if (recipes.isNotEmpty()) {
                    val active = listOf(ingredients, onlySaved, mode.isNotEmpty(), tag.isNotEmpty(), folder.isNotEmpty()).count { it }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(showFilters || active > 0, { showFilters = !showFilters },
                            { Text(if (active == 0) "Filtros" else "Filtros ($active)") },
                            trailingIcon = { Icon(if (showFilters) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null) })
                        FilterMenu("Orden", orders, order, { chosen ->
                            if (mode == "Recientes") mode = ""
                            configure(options.copy(order = chosen))
                        }, reset = false)
                        TextButton({ filtered.randomOrNull()?.let(open) }, enabled = filtered.isNotEmpty()) {
                            Text("Al azar · ${filtered.size}")
                        }
                    }
                    if (showFilters) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(ingredients, { ingredients = !ingredients }, { Text("Ingredientes") })
                            FilterChip(onlySaved, { onlySaved = !onlySaved }, { Text("Sin conexión") })
                            Filters(recipes, mode, tag, folder, { mode = it }, { tag = it }, { folder = it })
                        }
                    }
                    if (hits.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (hits.partial) Text("Búsqueda parcial. No se pudieron comprobar todas las recetas.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!state.loading && !hits.busy && (state.error == null || saved.isNotEmpty()) && filtered.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (recipes.isEmpty()) "Tu colección aún no tiene recetas .cook." else "No hay recetas para esta búsqueda.", Modifier.padding(vertical = 24.dp))
            }
        }
        items(filtered, key = { it.path }) { recipe -> RecipeCard(recipe, state.api, saved[recipe.path], options.compact, schedule) { open(recipe) } }
    }
}

@Composable
internal fun ConnectionDialog(server: String, close: () -> Unit, connect: (String) -> Unit) {
    var address by rememberSaveable { mutableStateOf(server) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = close, icon = { Icon(Icons.Rounded.Home, null) }, title = { Text("Conectar CookCLI") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Inicia CookCLI con «cook server --host» y escribe la dirección accesible desde tu móvil.")
            OutlinedTextField(value = address, onValueChange = { address = it; error = null }, label = { Text("Dirección del servidor") }, placeholder = { Text("http://192.168.1.50:9080") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = error != null, supportingText = { Text(error ?: "También admite HTTPS y prefijos de ruta.") })
            Text("Usa HTTP solo en una red de confianza. El móvil y el servidor deben poder comunicarse.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { try { CookApi.normalize(address); connect(address) } catch (e: IllegalArgumentException) { error = e.message } }) { Text("Conectar") } }, dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
}

@Composable
private fun RecipeCard(recipe: RecipeSummary, api: RecipeService?, saved: SavedRecipe?, compact: Boolean, schedule: ((RecipeSummary) -> Unit)?, open: () -> Unit) {
    var image by remember(api, recipe.path, saved) { mutableStateOf(saved?.cover) }
    LaunchedEffect(api, recipe.path, saved) {
        if (saved == null) try { image = api?.thumbnail(recipe.path) } catch (e: Exception) { if (e is CancellationException) throw e }
    }
    ElevatedCard(onClick = open, shape = RoundedCornerShape(24.dp)) {
        if (!compact) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
            RecipeImage(image, recipe.title, Modifier.fillMaxWidth().height(132.dp))
            if (schedule != null) ScheduleButton(recipe, schedule)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (compact) RecipeImage(image, recipe.title, Modifier.padding(start = 10.dp).size(64.dp))
            Column(Modifier.padding(14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(recipe.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val info = listOfNotNull(if (saved != null) "Guardada" else null, recipe.minutes?.let { "$it min" })
                if (info.isNotEmpty()) Text(info.joinToString(" · "), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                if (!compact && recipe.description.isNotBlank()) Text(recipe.description, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                if (!compact && recipe.tags.isNotEmpty()) Text(recipe.tags.take(2).joinToString(" · "), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (compact && schedule != null) ScheduleButton(recipe, schedule)
        }
    }
}

@Composable
private fun ScheduleButton(recipe: RecipeSummary, schedule: (RecipeSummary) -> Unit) {
    FilledTonalIconButton({ schedule(recipe) }, Modifier.padding(4.dp)) {
        Icon(painterResource(R.drawable.ic_calendar), "Planificar ${recipe.title}", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun RecipeImage(url: String?, title: String, modifier: Modifier) {
    @Composable fun Placeholder() { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_food), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) } }
    Box(modifier.clip(RoundedCornerShape(20.dp))) {
        Placeholder()
        if (url != null) AsyncImage(model = url, imageLoader = LocalImages.current ?: LocalContext.current.imageLoader,
            contentDescription = "Foto de $title", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun ErrorNotice(message: String, retry: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp)) { Text(message); TextButton(onClick = retry) { Text("Reintentar") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailScreen(
    state: AppState, modifier: Modifier = Modifier, cooking: Boolean = false,
    onCooking: (Boolean) -> Unit = {}, addToList: (ShoppingRecipe) -> Unit = {},
    saved: SavedRecipe? = null, working: Boolean = false, notice: String? = null, auto: Boolean = false,
    schedule: ((Meal) -> Unit)? = null, planned: Meal? = null, autoCook: Boolean = false, consumed: () -> Unit = {},
    download: (Boolean) -> Unit = {}, retry: () -> Unit
) {
    if (state.loading) { Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    if (state.error != null) {
        Column(modifier.verticalScroll(rememberScrollState()).padding(20.dp)) { ErrorNotice(state.error, retry) }
        return
    }
    val original = state.detail ?: return
    val path = state.selected?.path.orEmpty()
    val library = rememberLibrary(state.server)
    val context = LocalContext.current
    LaunchedEffect(path) { library.visit(path) }
    var favorite by remember(path) { mutableStateOf(path in library.favorites) }
    var removing by rememberSaveable(path) { mutableStateOf(false) }
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("¿Quitar descarga?") },
        text = { Text(if (auto && favorite) "El servidor conservará la receta. Mientras sea favorita se descargará de nuevo al actualizar."
            else "Se borrará la copia del móvil y sus fotos. La receta seguirá en CookCLI.") },
        confirmButton = { TextButton({ removing = false; download(true) }) { Text("Quitar") } },
        dismissButton = { TextButton({ removing = false }) { Text("Cancelar") } })
    val base = original.servings()
    val desired = planned?.takeIf { it.path == path }?.portions
    var target by rememberSaveable(path) {
        mutableIntStateOf(if (state.connected && base != null) desired ?: base else base ?: 1)
    }
    var recipe by remember(original) { mutableStateOf(original) }
    var servings by remember(original) { mutableIntStateOf(base ?: 1) }
    val scaling = target != servings
    var scaleError by remember { mutableStateOf(false) }
    var chooseOptional by rememberSaveable(path) { mutableStateOf(false) }
    val shoppingRecipe = ShoppingRecipe(path, if (base == null) 1.0 else servings.toDouble() / base, original.references)
    if (chooseOptional) {
        OptionalIngredients(original.optionalIngredients, { chooseOptional = false }) { selected ->
            chooseOptional = false
            addToList(shoppingRecipe.copy(optional = selected))
        }
    }
    LaunchedEffect(target, original) {
        if (target == servings) return@LaunchedEffect
        val selected = state.selected ?: return@LaunchedEffect
        val api = state.api ?: return@LaunchedEffect
        scaleError = false
        try {
            recipe = if (base == null || target == base) original else {
                val result = api.detail(selected, target.toDouble() / base)
                result.copy(metadata = result.metadata.filterNot { it.first == "servings" } + ("servings" to target.toString()))
            }
            servings = target
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            target = servings
            scaleError = true
        }
    }
    var tab by rememberSaveable(state.selected?.path) { mutableIntStateOf(0) }
    val checked = remember(state.selected?.path) { mutableStateMapOf<Int, Boolean>() }
    val steps = remember(recipe) { instructions(recipe) }
    LaunchedEffect(autoCook, scaling) {
        if (autoCook && !scaling) {
            consumed()
            if (steps.isNotEmpty() && (desired == null || (base != null && desired == servings))) onCooking(true)
        }
    }
    var step by remember(library, path, steps.size) { mutableIntStateOf(library.step(path, steps.size)) }
    fun moveTo(index: Int) {
        step = index
        library.saveStep(path, index)
    }
    if (cooking && steps.isNotEmpty()) {
        CookingScreen(state.copy(local = saved), recipe, modifier, steps, step, ::moveTo, checked) { onCooking(false) }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxHeight < 480.dp
        val image = if (saved != null) saved.cover else state.api?.imageUrl(recipe.image)
        Column(Modifier.fillMaxSize()) {
            Text(recipe.title, Modifier.padding(horizontal = 20.dp, vertical = if (compact) 4.dp else 12.dp),
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Tabs stay reachable even when the photo, description or font is large.
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                listOf("Ingredientes", "Preparación", "Información").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, maxLines = 1) })
                }
            }
            key(state.selected?.path, tab) {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 28.dp)) {
                    when (tab) {
                        0 -> {
                            item {
                                Column(Modifier.padding(horizontal = 20.dp)) {
                                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                        if (base != null) {
                                            IconButton({ target-- }, enabled = state.connected && !scaling && target > 1) {
                                                Text("−", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { contentDescription = "Reducir raciones" })
                                            }
                                            Text("Raciones: $servings")
                                            IconButton({ target++ }, enabled = state.connected && !scaling && target < Int.MAX_VALUE) {
                                                Icon(Icons.Rounded.Add, "Aumentar raciones")
                                            }
                                        }
                                        IconButton({
                                            favorite = !favorite
                                            library.favorite(path, favorite)
                                            if (favorite && auto && saved == null) download(false)
                                        }) {
                                            Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                if (favorite) "Quitar de favoritos" else "Añadir a favoritos")
                                        }
                                        IconButton({
                                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                                .putExtra(Intent.EXTRA_TEXT, recipe.sharedText())
                                            context.launchExternal(Intent.createChooser(send, "Compartir receta"))
                                        }, enabled = !scaling) { Icon(Icons.Rounded.Share, "Compartir receta") }
                                    }
                                    if (base == null) original.metadata.firstOrNull { it.first == "servings" }?.let { Text("Raciones: ${it.second}") }
                                    TextButton({ if (saved != null) removing = true else download(false) }, enabled = !working) {
                                        Text(when {
                                            working -> "Guardando…"
                                            saved != null -> "Guardada · Quitar descarga"
                                            else -> "Guardar sin conexión"
                                        })
                                    }
                                    if (saved?.incomplete == true) Text("Algunas fotos no están disponibles sin conexión.", style = MaterialTheme.typography.bodySmall)
                                    notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    if (desired != null && !scaling && (base == null || desired != servings)) {
                                        Text("Plan: $desired raciones. Comprueba las cantidades antes de cocinar.",
                                            color = MaterialTheme.colorScheme.error)
                                    }
                                    if (scaling) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (scaleError) {
                                        Text("No se pudo ajustar la receta. Se mantienen las cantidades anteriores.", color = MaterialTheme.colorScheme.error)
                                    } else if (base != null && !state.connected) {
                                        Text("Conecta con CookCLI para ajustar las raciones.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    recipe.metadata.filter { it.first in listOf("prep time", "cook time", "time") }.forEach {
                                        Text("${metadataLabel(it.first)} · ${it.second}")
                                    }
                                    if (steps.isNotEmpty()) {
                                        Button({ onCooking(true) }, enabled = !scaling) {
                                            Text(if (step == 0) "Empezar a cocinar" else "Continuar · ${step + 1} de ${steps.size}")
                                        }
                                        if (step > 0) TextButton({ moveTo(0) }) { Text("Volver al inicio") }
                                    }
                                    if (schedule != null) TextButton({
                                        schedule(Meal(path, recipe.title, base, if (base == null) null else servings))
                                    }, enabled = !scaling) {
                                        Icon(painterResource(R.drawable.ic_calendar), null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Planificar")
                                    }
                                    if (recipe.ingredients.isNotEmpty()) {
                                        OutlinedButton({
                                            if (original.optionalIngredients.isEmpty()) addToList(shoppingRecipe)
                                            else chooseOptional = true
                                        }, enabled = !scaling) {
                                            Icon(Icons.Rounded.ShoppingCart, null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Añadir a la lista de compras")
                                        }
                                    }
                                }
                            }
                            photo(image, recipe.title, compact)
                            ingredients(recipe, checked)
                        }
                        1 -> preparation(recipe.sections)
                        2 -> information(recipe, image, compact)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.photo(image: String?, title: String, compact: Boolean) {
    if (image == null) return
    item {
        RecipePhoto(image, title, Modifier.padding(20.dp).fillMaxWidth().height(if (compact) 100.dp else 220.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.ingredients(recipe: RecipeDetail, checked: MutableMap<Int, Boolean>) {
    if (recipe.ingredients.isEmpty()) item { Text("Esta receta no indica ingredientes.", Modifier.padding(20.dp)) }
    itemsIndexed(recipe.ingredients) { index, ingredient ->
        val marked = checked[index] == true
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = marked, role = Role.Checkbox, onValueChange = { checked[index] = it })
                .heightIn(min = 48.dp)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = marked, onCheckedChange = null)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ingredient.name, Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
                        style = MaterialTheme.typography.bodyLarge)
                    if (ingredient.quantity.isNotBlank()) {
                        Text(ingredient.quantity, Modifier.align(Alignment.CenterVertically),
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (ingredient.note.isNotBlank()) Text(ingredient.note, style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
    }
}

private fun LazyListScope.preparation(sections: List<Section>) {
    if (sections.isEmpty()) item { Text("Esta receta no indica pasos.", Modifier.padding(20.dp)) }
    sections.forEach { section ->
        if (section.name.isNotBlank()) item {
            Text(section.name, Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
        }
        var number = 0
        section.paragraphs.forEach { paragraph ->
            val label = if (paragraph.isStep) (++number).toString().padStart(2, '0') else null
            item {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (label != null) Text(label, color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(paragraph.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private fun LazyListScope.information(recipe: RecipeDetail, image: String?, compact: Boolean) {
    item { Text(recipe.title, Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge) }
    photo(image, recipe.title, compact)
    if (recipe.cookware.isNotEmpty()) item {
        Column(Modifier.padding(20.dp)) {
            Text("Utensilios", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(recipe.cookware.joinToString(", "), Modifier.padding(top = 6.dp))
        }
    }
    items(recipe.metadata) { (key, value) ->
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(metadataLabel(key), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Text(value, Modifier.padding(top = 4.dp))
        }
    }
}

private fun metadataLabel(key: String) = when (key) {
    "author" -> "Autor"
    "servings" -> "Raciones"
    "source" -> "Fuente"
    "tags" -> "Etiquetas"
    "time" -> "Tiempo"
    "prep time" -> "Tiempo de preparación"
    "cook time" -> "Tiempo de cocción"
    "description" -> "Descripción"
    else -> key.replaceFirstChar { it.uppercase() }
}
private data class IngredientHits(val paths: Set<String> = emptySet(), val busy: Boolean = false, val partial: Boolean = false)

@Composable
private fun ingredientMatches(query: String, state: AppState, saved: Map<String, SavedRecipe>, onlySaved: Boolean): IngredientHits {
    val api = state.api as? CookApi
    val index = remember(api) { mutableMapOf<String, String>() }
    var hits by remember(query, api, saved, onlySaved) { mutableStateOf(IngredientHits()) }
    LaunchedEffect(query, api, saved, onlySaved, state.connected) {
        if (query.isBlank()) return@LaunchedEffect
        val matches = saved.filterValues { it.detail.hasIngredients(query) }.keys.toMutableSet()
        if (api == null || onlySaved || !state.connected) {
            hits = IngredientHits(matches)
            return@LaunchedEffect
        }
        hits = IngredientHits(matches.toSet(), busy = true)
        delay(400)
        var partial = false
        try {
            val candidates = api.search(query)
            // CookCLI also matches titles and prose. Verify the actual ingredients of candidate recipes.
            val recipes = state.recipes.filter { it.path in candidates && it.path !in saved }
            for (batch in recipes.chunked(3)) {
                coroutineScope {
                    batch.map { summary ->
                        async {
                            try {
                                val names = index[summary.path] ?: api.detail(summary).ingredientText()
                                    .also { index[summary.path] = it }
                                if (names.matchesIngredients(query)) matches.add(summary.path)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                partial = true
                            }
                        }
                    }.awaitAll()
                }
                hits = IngredientHits(matches.toSet(), busy = true, partial = partial)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            partial = true
        }
        hits = IngredientHits(matches, partial = partial)
    }
    return hits
}

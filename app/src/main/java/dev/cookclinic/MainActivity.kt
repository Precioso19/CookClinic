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
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colors = if (Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) }
            else if (dark) darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFFA2D4B5)) else lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF235C45), secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE1F0DF))
            MaterialTheme(colorScheme = colors) { CookClinic() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookClinic(model: RecipeViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val holder = rememberSaveableStateHolder()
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
            IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Settings, "Configurar servidor") }
        })
    }) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).imePadding()
        when {
            state.selected != null -> DetailScreen(state, modifier, cooking, { cooking = it }, model::showShopping) { model.open(state.selected!!) }
            state.server.isBlank() && state.api == null -> Column(modifier.verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.Center) {
                Icon(painterResource(R.drawable.ic_food), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(24.dp))
                Text("Tu recetario, a mano.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Conecta tu servidor CookCLI y encuentra algo rico para preparar. Tus recetas, ingredientes y pasos en un solo lugar.", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(28.dp))
                Button(onClick = { settings = true }) { Text("Conectar CookCLI") }
            }
            else -> holder.SaveableStateProvider(state.server) {
                CollectionScreen(state, query, { query = it }, modifier,
                    retry = { model.connect(state.server) }, cancel = model::cancelConnection, open = model::open)
            }
        }
    }
    if (settings) ConnectionDialog(state.server, { settings = false }) { address -> model.connect(address); settings = false }
    model.shopping?.let { ShoppingDialog(it, model::closeShopping) }
}

@Composable
internal fun CollectionScreen(
    state: AppState, query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier,
    retry: () -> Unit, cancel: () -> Unit, open: (RecipeSummary) -> Unit
) {
    val search = remember(state.recipes) { RecipeSearch(state.recipes) }
    val library = rememberLibrary(state.server)
    val favorites = remember(library) { library.favorites }
    val recent = remember(library) { library.recent }
    var mode by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    val filtered = remember(search, query, mode, folder, tag) {
        val matches = search.find(query).filter {
            (folder.isEmpty() || it.path.startsWith("$folder/")) && (tag.isEmpty() || tag in it.tags)
        }
        when (mode) {
            "Favoritos" -> matches.filter { it.path in favorites }
            "Recientes" -> recent.mapNotNull(matches.associateBy { it.path }::get)
            else -> matches
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp), modifier = modifier,
        contentPadding = PaddingValues(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("¿Qué cocinamos hoy?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        state.loading -> "Conectando con ${state.api?.base?.host ?: state.server}…"
                        state.error != null -> "Sin conexión con el servidor"
                        else -> "${state.recipes.size} recetas en tu colección"
                    }, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("La conexión puede tardar hasta ${CONNECTION_TIMEOUT_MS / 1000} segundos.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = cancel) { Text("Cancelar conexión") }
                }
                state.error?.let { ErrorNotice(it, retry) }
                OutlinedTextField(value = query, onValueChange = onQueryChange,
                    placeholder = { Text("Buscar receta o etiqueta") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Rounded.Close, "Borrar búsqueda") } },
                    singleLine = true, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth())
                if (state.recipes.isNotEmpty()) {
                    Filters(state.recipes, mode, tag, folder, { mode = it }, { tag = it }, { folder = it })
                    TextButton({ filtered.randomOrNull()?.let(open) }, enabled = filtered.isNotEmpty()) {
                        Text("Receta al azar · ${filtered.size}")
                    }
                }
            }
        }
        if (!state.loading && state.error == null && filtered.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (state.recipes.isEmpty()) "Tu colección aún no tiene recetas .cook." else "No hay recetas para esta búsqueda.", Modifier.padding(vertical = 24.dp))
            }
        }
        items(filtered, key = { it.path }) { recipe -> RecipeCard(recipe, state.api) { open(recipe) } }
    }
}

@Composable
private fun ConnectionDialog(server: String, close: () -> Unit, connect: (String) -> Unit) {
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
private fun RecipeCard(recipe: RecipeSummary, api: RecipeService?, open: () -> Unit) {
    var image by remember(api, recipe.path) { mutableStateOf<String?>(null) }
    LaunchedEffect(api, recipe.path) { try { image = api?.thumbnail(recipe.path) } catch (e: Exception) { if (e is CancellationException) throw e } }
    ElevatedCard(onClick = open, shape = RoundedCornerShape(24.dp)) {
        RecipeImage(image, recipe.title, Modifier.fillMaxWidth().height(132.dp))
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(recipe.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (recipe.description.isNotBlank()) Text(recipe.description, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            if (recipe.tags.isNotEmpty()) Text(recipe.tags.take(2).joinToString(" · "), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun RecipeImage(url: String?, title: String, modifier: Modifier) {
    @Composable fun Placeholder() { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_food), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) } }
    Box(modifier.clip(RoundedCornerShape(20.dp))) {
        Placeholder()
        if (url != null) AsyncImage(model = url, contentDescription = "Foto de $title", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
    onCooking: (Boolean) -> Unit = {}, addToList: (ShoppingRecipe) -> Unit = {}, retry: () -> Unit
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
    val base = original.metadata.firstOrNull { it.first == "servings" }?.second?.toDoubleOrNull()
        ?.takeIf { it in 1.0..Int.MAX_VALUE.toDouble() && it % 1.0 == 0.0 }?.toInt()
    var target by rememberSaveable(path) { mutableIntStateOf(base ?: 1) }
    var recipe by remember(original) { mutableStateOf(original) }
    var scaling by remember { mutableStateOf(false) }
    var scaleError by remember { mutableStateOf(false) }
    var chooseOptional by rememberSaveable(path) { mutableStateOf(false) }
    val shoppingRecipe = ShoppingRecipe(path, if (base == null) 1.0 else target.toDouble() / base, original.references)
    if (chooseOptional) {
        OptionalIngredients(original.optionalIngredients, { chooseOptional = false }) { selected ->
            chooseOptional = false
            addToList(shoppingRecipe.copy(optional = selected))
        }
    }
    LaunchedEffect(target, original) {
        val selected = state.selected ?: return@LaunchedEffect
        val api = state.api ?: return@LaunchedEffect
        scaleError = false
        scaling = true
        try {
            recipe = if (base == null || target == base) original else {
                val result = api.detail(selected, target.toDouble() / base)
                result.copy(metadata = result.metadata.filterNot { it.first == "servings" } + ("servings" to target.toString()))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            scaleError = true
        } finally {
            scaling = false
        }
    }
    var tab by rememberSaveable(state.selected?.path) { mutableIntStateOf(0) }
    val checked = remember(state.selected?.path) { mutableStateMapOf<Int, Boolean>() }
    if (cooking) {
        CookingScreen(state, recipe, modifier) { onCooking(false) }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxHeight < 480.dp
        val image = state.api?.imageUrl(recipe.image)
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
                                            IconButton({ target-- }, enabled = !scaling && target > 1) {
                                                Text("−", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { contentDescription = "Reducir raciones" })
                                            }
                                            Text("Raciones: $target")
                                            IconButton({ target++ }, enabled = !scaling && target < Int.MAX_VALUE) {
                                                Icon(Icons.Rounded.Add, "Aumentar raciones")
                                            }
                                        }
                                        IconButton({
                                            favorite = !favorite
                                            library.favorite(path, favorite)
                                        }) {
                                            Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                if (favorite) "Quitar de favoritos" else "Añadir a favoritos")
                                        }
                                        IconButton({
                                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                                .putExtra(Intent.EXTRA_TEXT, recipe.sharedText())
                                            context.launchExternal(Intent.createChooser(send, "Compartir receta"))
                                        }, enabled = !scaling && !scaleError) { Icon(Icons.Rounded.Share, "Compartir receta") }
                                    }
                                    if (base == null) original.metadata.firstOrNull { it.first == "servings" }?.let { Text("Raciones: ${it.second}") }
                                    if (scaling) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (scaleError) TextButton({ target = base ?: 1 }) { Text("No se pudieron ajustar las raciones. Restablecer") }
                                    recipe.metadata.filter { it.first in listOf("prep time", "cook time", "time") }.forEach {
                                        Text("${metadataLabel(it.first)} · ${it.second}")
                                    }
                                    if (recipe.sections.any { it.paragraphs.isNotEmpty() }) {
                                        Button({ onCooking(true) }, enabled = !scaling && !scaleError) { Text("Empezar a cocinar") }
                                    }
                                    if (recipe.ingredients.isNotEmpty()) {
                                        OutlinedButton({
                                            if (original.optionalIngredients.isEmpty()) addToList(shoppingRecipe)
                                            else chooseOptional = true
                                        }, enabled = !scaling && !scaleError) {
                                            Icon(Icons.Rounded.ShoppingCart, null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Añadir a la lista de compras")
                                        }
                                    }
                                }
                            }
                            if (!scaling && !scaleError) ingredients(recipe, image, compact, checked)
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
        RecipeImage(image, title, Modifier.padding(20.dp).fillMaxWidth().height(if (compact) 100.dp else 220.dp))
    }
}

private fun LazyListScope.ingredients(
    recipe: RecipeDetail, image: String?, compact: Boolean, checked: MutableMap<Int, Boolean>
) {
    photo(image, recipe.title, compact)
    if (recipe.ingredients.isEmpty()) item { Text("Esta receta no indica ingredientes.", Modifier.padding(20.dp)) }
    itemsIndexed(recipe.ingredients) { index, ingredient ->
        val marked = checked[index] == true
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = marked, role = Role.Checkbox, onValueChange = { checked[index] = it })
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = marked, onCheckedChange = null)
            Column(Modifier.weight(1f).padding(8.dp)) {
                Text(ingredient.name, style = MaterialTheme.typography.bodyLarge)
                if (ingredient.note.isNotBlank()) Text(ingredient.note, style = MaterialTheme.typography.bodySmall)
            }
            Text(ingredient.quantity, Modifier.widthIn(max = 140.dp).padding(end = 8.dp),
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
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

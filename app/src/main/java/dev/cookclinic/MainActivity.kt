package dev.cookclinic

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
    BackHandler(state.selected != null) { model.back() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (state.selected == null) "CookClinic" else "Tu receta", fontWeight = FontWeight.Bold) }, navigationIcon = {
            if (state.selected != null) IconButton(onClick = model::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver a recetas") }
        }, actions = {
            if (state.api != null && state.selected == null) IconButton(onClick = { model.connect(state.server) }, enabled = !state.loading) { Icon(Icons.Rounded.Refresh, "Actualizar recetas") }
            IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Settings, "Configurar servidor") }
        })
    }) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when {
            state.selected != null -> DetailScreen(state, modifier) { model.open(state.selected!!) }
            state.server.isBlank() && state.api == null -> Column(modifier.padding(28.dp), verticalArrangement = Arrangement.Center) {
                Icon(painterResource(R.drawable.ic_food), null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(24.dp))
                Text("Tu recetario, a mano.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Conecta tu servidor CookCLI y encuentra algo rico para preparar. Tus recetas, ingredientes y pasos en un solo lugar.", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(28.dp))
                Button(onClick = { settings = true }) { Text("Conectar CookCLI") }
            }
            else -> Column(modifier) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("¿Qué cocinamos hoy?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("${state.recipes.size} recetas en tu colección", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
                    OutlinedTextField(value = query, onValueChange = { query = it }, placeholder = { Text("Buscar receta o etiqueta") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Borrar búsqueda") } }, singleLine = true, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth())
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
                state.error?.let { ErrorNotice(it) { model.connect(state.server) } }
                val filtered = remember(state.recipes, query) { state.recipes.filter { it.title.contains(query, true) || it.description.contains(query, true) || it.tags.any { tag -> tag.contains(query, true) } } }
                if (!state.loading && state.error == null && filtered.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(if (query.isBlank()) "Tu colección aún no tiene recetas .cook." else "No hay recetas para esta búsqueda.", modifier = Modifier.padding(24.dp)) }
                LazyVerticalGrid(columns = GridCells.Adaptive(160.dp), contentPadding = PaddingValues(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(filtered, key = { it.path }) { recipe -> RecipeCard(recipe, state.api) { model.open(recipe) } }
                }
            }
        }
    }
    if (settings) ConnectionDialog(state.server, { settings = false }) { address -> model.connect(address); settings = false }
}

@Composable
private fun ConnectionDialog(server: String, close: () -> Unit, connect: (String) -> Unit) {
    var address by rememberSaveable { mutableStateOf(server) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = close, icon = { Icon(Icons.Rounded.Home, null) }, title = { Text("Conectar CookCLI") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Inicia CookCLI con «cook server --host» y escribe la dirección accesible desde tu móvil.")
            OutlinedTextField(value = address, onValueChange = { address = it; error = null }, label = { Text("Dirección del servidor") }, placeholder = { Text("http://192.168.1.50:9080") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = error != null, supportingText = { Text(error ?: "También admite HTTPS y prefijos de ruta.") })
            Text("Usa HTTP solo en una red de confianza. El móvil y el servidor deben poder comunicarse.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { try { CookApi.normalize(address); connect(address) } catch (e: IllegalArgumentException) { error = e.message } }) { Text("Conectar") } }, dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
}

@Composable
private fun RecipeCard(recipe: RecipeSummary, api: CookApi?, open: () -> Unit) {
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
private fun RecipeImage(url: String?, title: String, modifier: Modifier) {
    @Composable fun Placeholder() { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_food), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) } }
    Box(modifier.clip(RoundedCornerShape(20.dp))) {
        Placeholder()
        if (url != null) AsyncImage(model = url, contentDescription = "Foto de $title", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun ErrorNotice(message: String, retry: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp)) { Text(message); TextButton(onClick = retry) { Text("Reintentar") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScreen(state: AppState, modifier: Modifier, retry: () -> Unit) {
    if (state.detailLoading) { Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    if (state.error != null) { Column(modifier) { ErrorNotice(state.error, retry) }; return }
    val recipe = state.detail ?: return
    var tab by rememberSaveable(state.selected?.path) { mutableIntStateOf(0) }
    val checked = remember(state.selected?.path) { mutableStateMapOf<Int, Boolean>() }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 28.dp)) {
        item { RecipeImage(state.api?.imageUrl(recipe.image), recipe.title, Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(230.dp)) }
        item {
            Column(Modifier.padding(20.dp)) {
                Text(recipe.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                recipe.metadata.firstOrNull { it.first == "description" }?.let { Text(it.second, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge) }
                recipe.metadata.firstOrNull { it.first == "servings" }?.let { SuggestionChip(onClick = {}, label = { Text("Raciones: ${it.second}") }, icon = { Icon(Icons.Rounded.Person, null, Modifier.size(18.dp)) }) }
            }
        }
        item { PrimaryTabRow(selectedTabIndex = tab) { listOf("Ingredientes", "Preparación", "Información").forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }) } } }
        when (tab) {
            0 -> {
                if (recipe.ingredients.isEmpty()) item { Text("Esta receta no indica ingredientes.", Modifier.padding(20.dp)) }
                items(recipe.ingredients.size) { index ->
                    val ingredient = recipe.ingredients[index]
                    Row(Modifier.fillMaxWidth().toggleable(value = checked[index] == true, role = Role.Checkbox, onValueChange = { checked[index] = it }).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked[index] == true, onCheckedChange = null)
                        Column(Modifier.weight(1f).padding(8.dp)) { Text(ingredient.name, style = MaterialTheme.typography.bodyLarge); if (ingredient.note.isNotBlank()) Text(ingredient.note, style = MaterialTheme.typography.bodySmall) }
                        Text(ingredient.quantity, Modifier.widthIn(max = 140.dp).padding(end = 8.dp), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                }
            }
            1 -> {
                if (recipe.sections.isEmpty()) item { Text("Esta receta no indica pasos.", Modifier.padding(20.dp)) }
                recipe.sections.forEach { section ->
                    if (section.name.isNotBlank()) item { Text(section.name, Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    var number = 0
                    section.paragraphs.forEach { paragraph ->
                        val label = if (paragraph.isStep) (++number).toString().padStart(2, '0') else ""
                        item { Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { if (label.isNotEmpty()) Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(paragraph.text, style = MaterialTheme.typography.bodyLarge) } }
                    }
                }
            }
            2 -> {
                if (recipe.cookware.isNotEmpty()) item { Column(Modifier.padding(20.dp)) { Text("Utensilios", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(recipe.cookware.joinToString(", "), Modifier.padding(top = 6.dp)) } }
                items(recipe.metadata) { (key, value) -> Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { Text(metadataLabel(key), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text(value, Modifier.padding(top = 4.dp)) } }
            }
        }
    }
}
private fun metadataLabel(key: String) = mapOf("author" to "Autor", "servings" to "Raciones", "source" to "Fuente", "tags" to "Etiquetas", "time" to "Tiempo", "prep time" to "Tiempo de preparación", "cook time" to "Tiempo de cocción", "description" to "Descripción")[key] ?: key.replaceFirstChar { it.uppercase() }

package dev.cookclinic

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import java.io.File
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h280dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipeScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test @Config(qualifiers = "w360dp-h780dp-port")
    fun savedRecipeRemainsUsableOffline() {
        val copy = SavedRecipe(sampleRecipe, sampleDetail, null, emptyMap(), false)
        var cooking = false
        compose.setContent {
            MaterialTheme {
                DetailScreen(AppState(api = FakeRecipes(), selected = sampleRecipe, detail = sampleDetail, local = copy),
                    saved = copy, onCooking = { cooking = it }) {}
            }
        }
        compose.onNodeWithContentDescription("Aumentar raciones").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Reducir raciones").assertIsNotEnabled()
        compose.onNodeWithText("100 g").assertIsDisplayed()
        compose.onNodeWithContentDescription("Compartir receta").assertIsEnabled()
        compose.onNodeWithText("Empezar a cocinar").performClick()
        assertTrue(cooking)
    }

    @Test @Config(qualifiers = "w360dp-h780dp-port")
    fun failedResizeKeepsLastConfirmedIngredientsAndShoppingScale() {
        val api = FakeRecipes().apply {
            loadDetail = { sampleDetail.copy(ingredients = listOf(Ingredient("Avena", "150 g", ""))) }
        }
        var added: ShoppingRecipe? = null
        compose.setContent {
            MaterialTheme {
                DetailScreen(AppState(connected = true, api = api, selected = sampleRecipe, detail = sampleDetail),
                    addToList = { added = it }) {}
            }
        }
        val plus = compose.onNodeWithContentDescription("Aumentar raciones")
        plus.performClick()
        compose.onNodeWithText("150 g").assertIsDisplayed()
        api.loadDetail = { throw java.net.ConnectException() }
        plus.performClick()
        compose.onNodeWithText("Se mantienen", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Raciones: 3").assertIsDisplayed()
        compose.onNodeWithText("150 g").assertIsDisplayed()
        compose.onNodeWithContentDescription("Compartir receta").assertIsEnabled()
        compose.onNodeWithText("Empezar a cocinar").assertIsEnabled()
        compose.onNodeWithText("Añadir a la lista de compras").performClick()
        assertTrue(added?.scale == 1.5)
        compose.onNodeWithContentDescription("Reducir raciones").performClick()
        compose.onNodeWithText("100 g").assertIsDisplayed()
        compose.onNodeWithText("Se mantienen", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w320dp-h760dp-port")
    fun narrowCollectionWrapsControlsAndShowsTenRecentRecipes() {
        val recipes = (1..10).map { sampleRecipe.copy(path = "Casa/$it.cook") }
        val library = Library(compose.activity, "test")
        recipes.forEach { library.visit(it.path) }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                MaterialTheme {
                    CollectionScreen(AppState(server = "test", recipes = recipes), "", {}, Modifier.fillMaxSize(), {}, {}) {}
                }
            }
        }
        compose.onNodeWithText("Ver lista").assertIsDisplayed()
        compose.onNodeWithText("Filtros").performClick()
        compose.onNodeWithText("Recientes").performClick()
        compose.onNodeWithText("Etiquetas ▾").assertIsDisplayed()
        compose.onNodeWithText("Filtros (1)").performClick()
        compose.onNodeWithText("Última consulta ▾").assertIsDisplayed()
        val bounds = compose.onNodeWithText("Al azar · 10").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(bounds.right <= compose.onRoot().getUnclippedBoundsInRoot().right)
        saveScreenshot("collection-narrow")
    }

    @Test @Config(qualifiers = "w384dp-h760dp-port")
    fun ingredientRowsAdaptToAvailableWidthAndFontScale() {
        val recipe = sampleDetail.copy(ingredients = listOf(
            Ingredient("cilantro", "0.5 manojo", "picado"),
            Ingredient("sal", "", ""),
            Ingredient("agua", "1 l", "")
        ))
        val checked = mutableStateMapOf<Int, Boolean>()
        var scale by androidx.compose.runtime.mutableFloatStateOf(1f)
        var width by androidx.compose.runtime.mutableStateOf(208.dp)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                MaterialTheme { LazyColumn(Modifier.width(width)) { ingredients(recipe, checked) } }
            }
        }
        fun bounds(label: String) = compose.onNodeWithText(label, useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                val results = mutableListOf<TextLayoutResult>()
                getLayout(results)
                val layout = results.single()
                assertTrue("$label at $scale", layout.lineCount == 1 && layout.getLineRight(0) <= layout.size.width)
            }.getUnclippedBoundsInRoot()

        for (fontScale in listOf(1f, 1.3f, 1.5f)) {
            compose.runOnIdle { scale = fontScale }
            saveScreenshot("ingredients-${(fontScale * 100).toInt()}")
            val name = bounds("cilantro")
            val quantity = bounds("0.5 manojo")
            if (fontScale == 1f) {
                assertTrue(quantity.left >= name.right && quantity.top < name.bottom)
            } else {
                assertTrue(quantity.left == name.left && quantity.top >= name.bottom)
            }
            assertTrue(bounds("picado").top >= quantity.bottom)
            assertTrue(bounds("1 l").left >= bounds("agua").right)
            compose.onNodeWithText("sal").assertIsDisplayed()
            compose.onNodeWithText("0.5 manojo", useUnmergedTree = true).performTouchInput { click() }
            compose.onNodeWithText("cilantro").assertIsOn().performClick().assertIsOff()
        }
        compose.runOnIdle { width = 384.dp }
        assertTrue(bounds("0.5 manojo").left >= bounds("cilantro").right)
    }

    @Test fun foregroundRetryOnlyWhenDisconnectedAndNotCancelled() {
        MockWebServer().use { server ->
            val address = server.url("/").toString()
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("""{"children":{}}"""))
            lateinit var model: RecipeViewModel
            compose.setContent { androidx.compose.material3.Text("CookClinic") }
            compose.runOnIdle { model = RecipeViewModel(compose.activity.application); model.connect(address) }
            fun awaitLoad() = compose.waitUntil(8000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                !model.state.value.loading
            }
            awaitLoad()
            assertTrue(!model.state.value.connected)
            compose.runOnIdle { model.returnToForeground(); model.returnToForeground() }
            awaitLoad()
            compose.runOnIdle {
                assertTrue(model.state.value.connected && server.requestCount == 2)
                model.returnToForeground()
                assertTrue(!model.state.value.loading)
                model.connect(address)
                model.cancelConnection()
                model.returnToForeground()
                assertTrue(!model.state.value.loading)
            }
        }
    }

    @Test fun autoDownloadFavoritesAndRefreshOnlySelectedRecipes() {
        MockWebServer().use { server ->
            val address = server.url("/").toString()
            val app = compose.activity.application
            Library(app, address).favorite("Avena.cook", true)
            val prefs = app.getSharedPreferences("connection", 0)
            Options(auto = true).save(prefs, address)
            val listing = """{"children":{"a":{"path":"Avena.cook","name":"Avena","recipe":{}},
                "b":{"path":"Pan.cook","name":"Pan","recipe":{}}}}"""
            fun enqueue(title: String) {
                server.enqueue(MockResponse().setBody(listing))
                server.enqueue(MockResponse().setBody("""{"recipe":{"metadata":{"map":{"title":"$title"}}}}"""))
                server.enqueue(MockResponse().setBody("""{"sections":[]}"""))
            }
            enqueue("Primera")
            lateinit var model: RecipeViewModel
            compose.setContent { androidx.compose.material3.Text("CookClinic") }
            compose.runOnIdle { model = RecipeViewModel(app); model.connect(address) }
            fun awaitTitle(title: String) {
                compose.waitUntil(8000) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    check(model.state.value.error == null && model.notice == null) {
                        "${model.state.value.error} ${model.notice} requests=${server.requestCount}"
                    }
                    model.saved["Avena.cook"]?.detail?.title == title
                }
            }
            awaitTitle("Primera")
            assertTrue(model.saved.size == 1 && server.requestCount == 3)
            enqueue("Actualizada")
            compose.runOnIdle { model.connect(address) }
            awaitTitle("Actualizada")
            assertTrue(server.requestCount == 6)
            compose.runOnIdle {
                model.open(model.saved.getValue("Avena.cook").summary)
                assertTrue(model.state.value.detail?.title == "Actualizada")
                assertTrue(model.state.value.local != null)
            }
        }
    }

    @Test @Config(qualifiers = "w390dp-h860dp-port")
    fun offlineLibrarySearchViewAndSort() {
        val recipe = sampleRecipe.copy(minutes = 10)
        val other = sampleRecipe.copy(title = "Tortilla", path = "Tortilla.cook", minutes = 5)
        val saved = SavedRecipe(recipe, sampleDetail.copy(ingredients = listOf(Ingredient("Canela", "1 g", ""))), null, emptyMap(), false)
        val api = FakeRecipes()
        var options by androidx.compose.runtime.mutableStateOf(Options())
        var query by androidx.compose.runtime.mutableStateOf("")
        var opened: RecipeSummary? = null
        compose.setContent {
            MaterialTheme {
                CollectionScreen(AppState(api = api, connected = true, recipes = listOf(recipe, other)),
                    query, { query = it }, Modifier.fillMaxSize(), {}, {}, mapOf(recipe.path to saved),
                    options, { options = it }) { opened = it }
            }
        }
        saveScreenshot("collection-05")
        compose.onNodeWithText("Ver lista").performClick()
        assertTrue(options.compact)
        compose.onNodeWithText("Nombre ▾").performClick()
        compose.onNodeWithText("Duración").performClick()
        assertTrue(options.order == "Duración")
        compose.onNodeWithText("Filtros").performClick()
        compose.onNodeWithText("Sin conexión").performClick()
        compose.onNodeWithText("Tortilla").assertDoesNotExist()
        compose.onNodeWithText("Ingredientes").performClick()
        compose.runOnIdle { query = "canela" }
        compose.onNodeWithText("Guardada · 10 min").assertIsDisplayed()
        compose.onNodeWithText(recipe.title).performClick()
        assertTrue(opened == recipe)
        compose.runOnIdle { query = "vainilla" }
        compose.onNodeWithText("No hay recetas para esta búsqueda.").assertExists()
    }

    @Test @Config(qualifiers = "w390dp-h860dp-port")
    fun settingsPersistAndSeparateServers() {
        val prefs = compose.activity.getSharedPreferences("options-test", 0)
        val server = "https://example.org/one/"
        var options by androidx.compose.runtime.mutableStateOf(Options())
        compose.setContent {
            MaterialTheme {
                SettingsScreen(AppState(server = server, api = FakeRecipes(server), connected = true), options,
                    compose.activity.noBackupFilesDir, 1, { options = it; it.save(prefs, server) }, {}, {})
            }
        }
        compose.onNodeWithText("Oscuro").performClick()
        compose.onNodeWithText("Lista").performClick()
        compose.onNodeWithText("Duración").performClick()
        compose.onNode(isToggleable() and hasClickAction()).performScrollTo().performClick()
        assertTrue(Options.read(prefs, server) == Options("Oscuro", true, "Duración", true))
        assertTrue(!Options.read(prefs, "https://example.org/two/").auto)
        compose.onNodeWithText("Licencias").performScrollTo().performClick()
        compose.onNodeWithText("Apache License 2.0").assertExists()
        compose.onNodeWithText("Cerrar").performClick()
        compose.onNodeWithText("CookClinic ${BuildConfig.VERSION_NAME}").assertExists()
    }

    @Test @Config(qualifiers = "w390dp-h820dp-port")
    fun saveAndRemoveRequireExplicitActions() {
        val copy = SavedRecipe(sampleRecipe, sampleDetail, null, emptyMap(), false)
        var saved by androidx.compose.runtime.mutableStateOf<SavedRecipe?>(null)
        compose.setContent {
            MaterialTheme {
                DetailScreen(AppState(connected = true, api = FakeRecipes(), selected = sampleRecipe, detail = sampleDetail),
                    saved = saved, download = { saved = if (it) null else copy }) {}
            }
        }
        compose.onNodeWithText("Guardar sin conexión").performClick()
        compose.onNodeWithText("Guardada · Quitar descarga").performClick()
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(saved != null)
        compose.onNodeWithText("Guardada · Quitar descarga").performClick()
        compose.onNodeWithText("Quitar").performClick()
        assertTrue(saved == null)
    }

    @Test fun offlineTicksSurviveSessionRecreationAndReachServerOnce() = kotlinx.coroutines.test.runTest {
        val server = "https://example.test/restart/"
        val api = FakeRecipes(server).apply { list = groceries }
        var jobs = 0
        val session = ShoppingSession(api, this, cache = ShoppingCache(compose.activity, server)) { jobs++ }
        session.synchronize()
        api.onList = { throw java.net.ConnectException() }
        session.synchronize()
        session.check(groceries.aisles.first().products.first(), true)
        session.check(groceries.aisles.first().products.last(), true)
        assertTrue(jobs == 1)
        val reopened = ShoppingSession(api, this, cache = ShoppingCache(compose.activity, server))
        assertTrue(reopened.state.value.visible()!!.purchased == 3)
        val sent = mutableListOf<String>()
        api.onList = { api.list }
        api.onCheck = { name, _ ->
            sent.add(name)
            api.list = api.list.copy(checked = api.list.checked + name.lowercase())
        }
        reopened.synchronize()
        reopened.synchronize()
        assertTrue(sent.sorted() == listOf("Cebolla", "Tomates"))
        assertTrue(ShoppingCache(compose.activity, server).read().changes == 0)
    }

    @Test fun shoppingCacheSurvivesReopeningAndSeparatesServerPrefixes() {
        val server = "https://example.test/home/"
        val cache = ShoppingCache(compose.activity, server)
        val cart = groceries.copy(extras = listOf(ExtraItem("Leche", "250%ml")), warnings = listOf("Aviso"))
        val state = ShoppingState(list = cart, lastSync = 12345L, pending = mapOf("tomates" to true, "leche" to false),
            drafts = listOf(Draft("abc", "Papel", done = true), Draft("def", "Jabón", review = true)))
        cache.save(state)
        val restored = ShoppingCache(compose.activity, server).read()
        assertTrue(restored == state)
        assertTrue(restored.visible()!!.purchased == 2)
        assertTrue(ShoppingCache(compose.activity, "https://example.test/work/").read().visible() == null)
        ShoppingSessions.schedule(compose.activity, server)
        val scheduler = compose.activity.getSystemService(android.app.job.JobScheduler::class.java)!!
        assertTrue(scheduler.allPendingJobs.any { it.extras.getString("server") == server })
    }

    @Test @Config(qualifiers = "w390dp-h800dp-port")
    fun offlineControlsAndManualProduct() {
        var line = ""
        val offline = ShoppingState(list = groceries, loading = false, lastSync = 1760000000000L,
            readError = "Sin conexión con CookCLI", pending = mapOf("tomates" to true))
        compose.setContent {
            MaterialTheme { ShoppingScreen(offline, {}, {}, { _, _ -> }, {}, addItem = { line = it }) }
        }
        compose.onNodeWithText("1 marca pendiente de sincronizar").assertIsDisplayed()
        compose.onNodeWithText("Tomates").assertIsOn().assertIsEnabled()
        compose.onNodeWithContentDescription("Compartir pendientes").assertIsEnabled()
        saveScreenshot("offline-shopping")
        compose.onNodeWithText("Ocultar comprados").performClick()
        compose.onNodeWithText("Tomates").assertDoesNotExist()
        compose.onNodeWithText("Lácteos").assertDoesNotExist()
        compose.onNodeWithText("Cebolla").assertIsDisplayed()
        compose.onNodeWithText("Mostrar comprados").performClick()
        compose.onNodeWithText("Leche").assertIsOn()
        compose.onNodeWithContentDescription("Añadir producto").performClick()
        compose.onNodeWithText("Añadir").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Detergente 2 l")
        compose.onNodeWithText("Añadir").performClick()
        assertTrue(line == "Detergente 2 l")
    }

    @Test @Config(qualifiers = "w390dp-h800dp-port")
    fun optionalIngredientsStartUncheckedAndOnlySelectedNamesAreSent() {
        var result: ShoppingRecipe? = null
        val detail = sampleDetail.copy(optionalIngredients = listOf("Sal", "Pimienta"))
        val state = AppState(connected = true, api = FakeRecipes(), selected = sampleRecipe, detail = detail)
        compose.setContent { MaterialTheme { DetailScreen(state, addToList = { result = it }) {} } }
        compose.onNodeWithText("Añadir a la lista de compras").performScrollTo().performClick()
        compose.onNodeWithText("Sal").assertIsOff().performClick()
        compose.onNodeWithText("Pimienta").assertIsOff()
        compose.onNodeWithText("Añadir a la lista").performClick()
        assertTrue(result?.optional == listOf("Sal"))
    }

    @Test fun shoppingDialogRefreshesAndReturnsToTheSameRecipe() {
        val api = FakeRecipes().apply { list = groceries }
        val show = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            MaterialTheme {
                DetailScreen(AppState(connected = true, api = api, selected = sampleRecipe, detail = sampleDetail),
                    Modifier.fillMaxSize(), addToList = { show.value = true }) {}
                if (show.value) {
                    val session = androidx.compose.runtime.remember { ShoppingSession(api, scope) }
                    ShoppingDialog(session) { show.value = false }
                }
            }
        }
        compose.onNodeWithContentDescription("Aumentar raciones").performClick()
        compose.onNodeWithText("Añadir a la lista de compras").performScrollTo().performClick()
        compose.onNodeWithText("1 de 3 comprados").assertIsDisplayed()
        compose.runOnIdle { api.list = ShoppingList() }
        compose.onNodeWithContentDescription("Actualizar lista").performClick()
        compose.onNodeWithText("No hay productos por comprar").assertExists()
        compose.onNodeWithContentDescription("Compartir pendientes").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.onNodeWithText("Raciones: 3").performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w390dp-h800dp-port")
    fun scaledRecipeAndShoppingControls() {
        val detail = AppState(connected = true, api = FakeRecipes(), selected = sampleRecipe, detail = sampleDetail)
        var added: ShoppingRecipe? = null
        var removed: ListEntry? = null
        var ticked: String? = null
        val show = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                if (!show.value) {
                    DetailScreen(detail, Modifier.fillMaxSize(), addToList = { added = it; show.value = true }) {}
                } else {
                    ShoppingScreen(ShoppingState(list = groceries, loading = false), {}, {},
                        { product, done -> if (done) ticked = product.name }, { removed = it })
                }
            }
        }
        compose.onNodeWithContentDescription("Aumentar raciones").performClick()
        compose.onNodeWithText("Añadir a la lista de compras").performScrollTo().performClick()
        compose.onNodeWithText("1 de 3 comprados").assertIsDisplayed()
        assertTrue(added == ShoppingRecipe("Avena.cook", 1.5, emptyList()))
        compose.onNodeWithText("Leche").assertIsOn()
        compose.onNodeWithText("Tomates").assertIsOff().performClick()
        assertTrue(ticked == "Tomates")
        compose.onNodeWithContentDescription("Compartir pendientes").assertIsEnabled()
        saveScreenshot("shopping")
        compose.onNodeWithText("Ver recetas (1) ▾").performClick()
        compose.onNodeWithContentDescription("Quitar Crema de la lista").performClick()
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(removed == null)
        compose.onNodeWithContentDescription("Quitar Crema de la lista").performClick()
        compose.onNodeWithText("Quitar").performClick()
        assertTrue(removed == groceries.entries.single())
    }

    @Test fun `landscape large font keeps tabs reachable despite long description and photo`() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                MaterialTheme {
                    DetailScreen(AppState(connected = true, api = FakeRecipes(), selected = sampleRecipe,
                        detail = sampleDetail.copy(image = "file:///missing-test-photo.jpg")), Modifier.fillMaxSize()) {}
                }
            }
        }
        saveScreenshot("landscape-large-font")
        compose.onNodeWithText("Ingredientes").assertIsDisplayed()
        compose.onNodeWithText("Preparación").assertIsDisplayed().performClick()
        compose.onNodeWithText("Cocer y servir.").assertIsDisplayed()
        compose.onNodeWithText("Información").performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Utensilios"))
        compose.onNodeWithText("Utensilios").assertIsDisplayed()
    }
    @Test fun `failed connection shows retry without a misleading zero recipe count`() {
        var retried = false
        compose.setContent {
            MaterialTheme {
                CollectionScreen(AppState(server = "http://192.0.2.1:9080/", error = "No se pudo conectar en 12 segundos."), "", {}, Modifier.fillMaxSize(), retry = { retried = true }, cancel = {}, open = {})
            }
        }
        saveScreenshot("connection-error")
        compose.onNodeWithText("Sin conexión con el servidor").assertIsDisplayed()
        compose.onNodeWithText("No se pudo conectar en 12 segundos.").assertIsDisplayed()
        compose.onNodeWithText("0 recetas en tu colección").assertDoesNotExist()
        compose.onNodeWithText("Reintentar").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(retried)
    }
    @Test fun cookingNavigatesAndReturnsToRecipe() {
        val cooking = androidx.compose.runtime.mutableStateOf(false)
        val detail = sampleDetail.copy(sections = listOf(Section("Masa", listOf(
            Paragraph("Mezclar", true), Paragraph("Hornear", true, listOf(CookTimer("10 min", 600)))
        ))))
        val state = AppState(connected = true, api = FakeRecipes().apply { loadDetail = { detail } }, selected = sampleRecipe, detail = detail)
        compose.setContent {
            MaterialTheme { DetailScreen(state, Modifier.fillMaxSize(), cooking.value, { cooking.value = it }) {} }
        }
        compose.onNodeWithContentDescription("Añadir a favoritos").performClick()
        compose.onNodeWithContentDescription("Quitar de favoritos").assertExists()
        compose.onNodeWithContentDescription("Aumentar raciones").performClick()
        compose.onNodeWithText("Raciones: 3").assertExists()
        compose.onNodeWithText("Empezar a cocinar").performScrollTo().performClick()
        compose.onNodeWithText("Mezclar").assertIsDisplayed()
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Temporizador · 10 min").assertIsDisplayed()
        saveScreenshot("cooking")
        compose.onNodeWithText("Anterior").performClick()
        compose.onNodeWithText("Mezclar").assertIsDisplayed()
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Terminar").performClick()
        compose.onNodeWithText("Raciones: 3").assertIsDisplayed()
    }

    @Test fun cookingProgressIsLocalToServerAndRecipe() {
        val library = Library(compose.activity, "one/")
        library.saveStep("Casa/a", 2)
        assertTrue(Library(compose.activity, "one/").step("Casa/a", 3) == 2)
        assertTrue(library.step("Casa/b", 3) == 0)
        assertTrue(Library(compose.activity, "one/Casa/").step("a", 3) == 0)
        assertTrue(library.step("Casa/a", 2) == 0)
        library.saveStep("Casa/a", 0)
        assertTrue(library.step("Casa/a", 3) == 0)
    }

    @Test @Config(qualifiers = "w320dp-h760dp-port")
    fun offlineCookingSwipesResumesAndSharesChecksWithDetail() {
        val cooking = androidx.compose.runtime.mutableStateOf(true)
        val detail = sampleDetail.copy(sections = listOf(Section("", listOf(
            Paragraph("Mezclar los ingredientes", true), Paragraph("Dejar enfriar", true)
        ))))
        val state = AppState(server = "offline", selected = sampleRecipe, detail = detail)
        val copy = SavedRecipe(sampleRecipe, detail, null, emptyMap(), false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                MaterialTheme {
                    DetailScreen(state, Modifier.fillMaxSize(), cooking.value, { cooking.value = it }, saved = copy) {}
                }
            }
        }
        compose.onNodeWithContentDescription("Aumentar texto").performClick()
        assertTrue(Library(compose.activity, "offline").cookingTextSize == 28)
        compose.onNodeWithText("Mezclar los ingredientes").performTouchInput { swipeLeft() }
        compose.onNodeWithText("Paso 2 de 2").assertIsDisplayed()
        compose.onNodeWithText("Ingredientes").performClick()
        compose.onNodeWithText("100 g").assertIsDisplayed()
        compose.onNodeWithText("Avena").performClick()
        compose.onNodeWithText("Cerrar").performClick()
        compose.onNodeWithText("Paso 2 de 2").assertIsDisplayed()
        compose.runOnIdle { cooking.value = false }
        compose.onNodeWithText("Avena").performScrollTo().assertIsOn()
        compose.onNodeWithText("Continuar · 2 de 2").performScrollTo().performClick()
        compose.onNodeWithText("Paso 2 de 2").performTouchInput { swipeRight() }
        compose.onNodeWithText("Paso 1 de 2").assertIsDisplayed()
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Terminar").performClick()
        compose.onNodeWithText("Empezar a cocinar").performScrollTo().assertIsDisplayed()
        assertTrue(Library(compose.activity, "offline").step(sampleRecipe.path, 2) == 0)
    }

    @Test @Config(qualifiers = "w360dp-h780dp-port")
    fun downloadedStepPhotoCanBeEnlargedAndClosed() {
        val file = File(compose.activity.cacheDir, "step.png")
        file.outputStream().use {
            Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val copy = SavedRecipe(sampleRecipe, sampleDetail, null, mapOf((1 to 1) to file.absolutePath), false)
        compose.setContent {
            MaterialTheme {
                DetailScreen(AppState(selected = sampleRecipe, detail = sampleDetail),
                    Modifier.fillMaxSize(), cooking = true, saved = copy) {}
            }
        }
        val photo = compose.onNodeWithContentDescription("Foto de Paso 1")
        compose.waitUntil(5000) { photo.fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled).not() }
        photo.performClick()
        compose.onNodeWithText("Ampliar ×2").performClick()
        compose.onNodeWithText("Restablecer").performClick()
        compose.onNodeWithText("Cerrar").performClick()
        compose.onNodeWithText("Paso 1 de 1").assertIsDisplayed()
    }

    @Test fun librarySeparatesServersAndOrdersVisits() {
        val library = Library(compose.activity, "one")
        library.favorite("a", true)
        listOf("a", "b", "a").forEach(library::visit)
        val restored = Library(compose.activity, "one")
        assertTrue(restored.recent == listOf("a", "b"))
        assertTrue("a" in restored.favorites)
        assertTrue(Library(compose.activity, "two").favorites.isEmpty())
    }

    @Test fun randomSelectionRespectsFoldersAndTags() {
        val breakfast = sampleRecipe.copy(path = "Casa/Desayunos/Avena.cook")
        val others = listOf(sampleRecipe.copy(path = "Otra.cook"), breakfast.copy(path = "Casa/Pan.cook", tags = listOf("pan")))
        val state = AppState(recipes = others + breakfast)
        var selected: RecipeSummary? = null
        compose.setContent {
            MaterialTheme {
                CollectionScreen(state, "", {}, Modifier.fillMaxSize(), {}, {}) { selected = it }
            }
        }
        compose.onNodeWithText("Filtros").performClick()
        compose.onNodeWithText("Carpetas ▾").performScrollTo().performClick()
        compose.onNodeWithText("Casa").performClick()
        compose.onNodeWithText("Etiquetas ▾").performClick()
        compose.onNode(hasText("rápido") and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText("Al azar · 1").performScrollTo().performClick()
        assertTrue(selected == breakfast)
    }

    private fun saveScreenshot(name: String) {
        val file = File("build/reports/screenshots/$name.png")
        file.parentFile!!.mkdirs()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            file.outputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
            bitmap.recycle()
        }
    }
    @Test fun `pending connection explains the wait and offers cancellation`() {
        var cancelled = false
        compose.setContent {
            MaterialTheme {
                CollectionScreen(AppState(server = "http://192.0.2.1:9080/", loading = true), "", {}, Modifier.fillMaxSize(), retry = {}, cancel = { cancelled = true }, open = {})
            }
        }
        compose.onNodeWithText("La conexión puede tardar hasta 12 segundos.").assertIsDisplayed()
        compose.onNodeWithText("0 recetas en tu colección").assertDoesNotExist()
        compose.onNodeWithText("Cancelar conexión").performScrollTo().performClick()
        assertTrue(cancelled)
    }
}

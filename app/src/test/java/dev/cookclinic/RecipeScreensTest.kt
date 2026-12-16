package dev.cookclinic

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import java.io.File
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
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

    @Test fun shoppingDialogRefreshesAndReturnsToTheSameRecipe() {
        val api = FakeRecipes().apply { list = groceries }
        val show = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            MaterialTheme {
                DetailScreen(AppState(api = api, selected = sampleRecipe, detail = sampleDetail),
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
        val detail = AppState(api = FakeRecipes(), selected = sampleRecipe, detail = sampleDetail)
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
                    DetailScreen(AppState(api = FakeRecipes(), selected = sampleRecipe,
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
        val state = AppState(api = FakeRecipes().apply { loadDetail = { detail } }, selected = sampleRecipe, detail = detail)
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
        compose.onNodeWithText("Carpetas ▾").performClick()
        compose.onNodeWithText("Casa").performClick()
        compose.onNodeWithText("Etiquetas ▾").performClick()
        compose.onNode(hasText("rápido") and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText("Receta al azar · 1").performScrollTo().performClick()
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

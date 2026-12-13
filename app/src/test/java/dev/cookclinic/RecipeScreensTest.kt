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

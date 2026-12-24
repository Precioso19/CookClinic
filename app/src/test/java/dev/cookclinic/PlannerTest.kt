package dev.cookclinic

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w384dp-h800dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlannerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val day = LocalDate.of(2026, 12, 28)
    private val breakfast = Slot(day, 0)
    private val dinner = Slot(day, 3)
    private val meal = Meal(sampleRecipe.path, sampleRecipe.title, 2, 3)
    private fun plan(server: String = "server") = MealPlan(compose.activity, server)

    @Test fun moveCopyAndReopenAcrossYearAndServers() {
        val calendar = plan()
        calendar.rename(listOf("Mañana", "Comida", "Merienda", "Noche"))
        calendar.place(breakfast, meal)
        calendar.place(dinner, meal.copy(title = "Tortilla", delivery = Delivery.SENT))
        calendar.place(dinner, meal, breakfast)
        assertEquals(2, calendar.meals.size)
        val next = Slot(day.plusDays(1), 0)
        calendar.place(next, meal, breakfast)
        assertFalse(breakfast in calendar.meals)
        calendar.copy(day, next.day, false)
        assertEquals(Delivery.READY, calendar.meals.getValue(next.copy(index = 3)).delivery)
        val occupied = dinner.copy(day = day.plusWeeks(1))
        calendar.place(occupied, meal)
        calendar.copy(day, occupied.day, true)
        val restored = plan()
        assertEquals(meal, restored.meals[occupied])
        assertEquals(meal, restored.meals[next.copy(day = LocalDate.of(2027, 1, 5))])
        assertEquals("Noche", restored.labels.last())
        assertEquals(Delivery.SENT, restored.meals[dinner]?.delivery)
        assertEquals(6, restored.meals.size)
        assertTrue(plan("another").meals.isEmpty())
        assertEquals(defaultMeals, plan("another").labels)
        restored.remove(dinner)
        assertFalse(dinner in plan().meals)
    }

    @Test fun suggestionsCombineAllFiltersAndAvoidRepeatedRecipes() {
        val fast = sampleRecipe.copy(path = "Casa/A.cook", minutes = 15)
        val recipes = listOf(fast, fast.copy(path = "Casa/B.cook", minutes = null), fast.copy(path = "Fuera/C.cook"))
        fun match(exclude: Set<String> = emptySet(), limit: Int = 15, tag: String = "rápido") =
            recipes.candidates(recipes.map { it.path }.toSet(), "Casa", tag, limit).excluding(exclude)
        assertEquals(listOf(fast), match())
        assertTrue(match(setOf(fast.path)).isEmpty())
        assertTrue(match(limit = 10).isEmpty())
        assertTrue(match(tag = "otra").isEmpty())
        assertTrue(recipes.candidates(emptySet(), "", "", null).isEmpty())
    }

    @Test fun interruptedPurchaseDoesNotReplayOrLoseUnsentMeals() = runBlocking {
        val calendar = plan()
        val slots = listOf(breakfast, dinner, breakfast.copy(day = day.plusDays(1)))
        val detail = sampleDetail.copy(optionalIngredients = listOf("canela", "nuez"), references = listOf("Masa"))
        val orders = slots.map {
            calendar.place(it, meal)
            meal.order(it, detail, setOf("nuez"))!!
        }
        assertEquals(ShoppingRecipe(sampleRecipe.path, 1.5, listOf("Masa"), listOf("nuez")), orders.first().recipe)
        assertNull(meal.order(dinner, detail.copy(metadata = emptyList()), emptySet()))
        val calls = mutableListOf<ShoppingRecipe>()
        calendar.send(orders) {
            assertEquals(Delivery.REVIEW, plan().meals[slots[calls.size]]?.delivery)
            calls.add(it)
            if (calls.size == 2) throw IOException()
        }
        val restored = plan()
        assertEquals(2, calls.size)
        assertEquals(listOf(Delivery.SENT, Delivery.REVIEW, Delivery.READY), slots.map { restored.meals[it]?.delivery })
        restored.send(orders) { calls.add(it) }
        restored.send(orders) { fail("Duplicate") }
        assertEquals(3, calls.size)
    }

    private fun screenshot(name: String) {
        compose.runOnIdle {
            val view = ShadowDialog.getLatestDialog().window!!.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val file = File("build/reports/screenshots/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    @Test @Config(qualifiers = "w320dp-h740dp-port")
    fun offlinePlanFromSavedRecipeAndMoveAtLargeFont() {
        val calendar = plan()
        val saved = SavedRecipe(sampleRecipe, sampleDetail, null, emptyMap(), false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                MaterialTheme {
                    PlannerDialog(calendar, day, AppState(), mapOf(sampleRecipe.path to saved), {}, {}, {}, {})
                }
            }
        }
        compose.onNodeWithContentDescription("Añadir a Desayuno · ${day.label()}").performClick()
        compose.onNodeWithText("Sugerir al azar").performClick()
        screenshot("week-pick")
        compose.onNodeWithText("Elegir · ${meal.title}").performClick()
        compose.onNodeWithContentDescription("Aumentar raciones").performScrollTo().performClick()
        compose.onNodeWithText("Guardar").performClick()
        compose.onNodeWithText(meal.title).assertIsDisplayed().performClick()
        compose.onNodeWithText(day.plusDays(1).label("EEE d")).performScrollTo().performClick()
        compose.onNodeWithText("Mover").performClick()
        compose.waitForIdle()
        assertEquals(meal, calendar.meals[breakfast.copy(day = day.plusDays(1))])
        compose.onNodeWithContentDescription("Semana siguiente").performClick()
        compose.onNodeWithText("En este móvil · 0 de 28 comidas").assertExists()
    }

    @Test fun chooseDaysAndOptionalIngredientsBeforePurchase() {
        val calendar = plan()
        val api = FakeRecipes().apply {
            loadDetail = { sampleDetail.copy(optionalIngredients = listOf("canela")) }
        }
        calendar.place(breakfast, meal)
        calendar.place(dinner, meal.copy(title = "Sopa de verduras", delivery = Delivery.SENT))
        calendar.place(breakfast.copy(day = day.plusDays(1)), meal.copy(title = "Tortitas", path = "Tortitas.cook"))
        var orders = emptyList<Order>()
        compose.setContent {
            MaterialTheme {
                PlannerDialog(calendar, day, AppState(connected = true, api = api), emptyMap(), {}, {}, { orders = it }, {})
            }
        }
        compose.onNodeWithText("Preparar compra").assertIsDisplayed()
        screenshot("week")
        compose.onNodeWithText("Preparar compra").performClick()
        compose.onNodeWithText(day.plusDays(1).label()).performClick()
        compose.onNodeWithText("Revisar comidas · 1").performScrollTo().performClick()
        compose.onNodeWithText("canela").performClick()
        assertTrue(orders.isEmpty())
        screenshot("week-review")
        compose.onNodeWithText("Enviar a Compras · 1").performClick()
        assertEquals(breakfast, orders.single().slot)
        assertEquals(listOf("canela"), orders.single().recipe.optional)
    }

    @Test fun todayUsesPlannedScaleBeforeCooking() {
        val calendar = plan()
        calendar.place(breakfast, meal)
        var selected by mutableStateOf<Meal?>(null)
        var cooking by mutableStateOf(false)
        var auto by mutableStateOf(false)
        val api = FakeRecipes().apply {
            loadDetail = { sampleDetail.copy(ingredients = listOf(Ingredient("Avena", "150 g", ""))) }
        }
        compose.setContent {
            MaterialTheme {
                if (selected == null) PlanBar(calendar, day, {}) { pick, cook -> selected = pick; auto = cook }
                else DetailScreen(AppState(selected = sampleRecipe, detail = sampleDetail, connected = true, api = api),
                    Modifier.fillMaxSize(), cooking, { cooking = it }, planned = selected, autoCook = auto, consumed = { auto = false }) {}
            }
        }
        compose.onNodeWithText("Hoy · 1").performClick()
        compose.onNodeWithText("Cocinar").assertDoesNotExist()
        compose.onNodeWithText("Hoy · 1").performClick()
        compose.onNodeWithText("Cocinar").performClick()
        compose.onNodeWithText("Paso 1 de 1").assertIsDisplayed()
        compose.onNodeWithText("Ingredientes").performClick()
        compose.onNodeWithText("150 g").assertIsDisplayed()
    }

    @Test fun existingShoppingEntryRequiresDeliberateSelection() {
        val calendar = plan()
        calendar.place(breakfast, meal)
        val api = FakeRecipes().apply { list = ShoppingList(entries = listOf(ListEntry(meal.path, meal.title, 1.0, 0))) }
        compose.setContent {
            MaterialTheme { WeekShopping(calendar, day, AppState(connected = true, api = api), {}, {}, {}) }
        }
        compose.onNodeWithText("Revisar comidas · 1").performClick()
        compose.onNodeWithText("Enviar a Compras · 0").assertIsNotEnabled()
        compose.onNodeWithText(meal.title + meal.portionLabel()).assertIsOff().performClick()
        compose.onNodeWithText("Enviar a Compras · 1").assertIsEnabled()
    }

    @Test fun offlineCookingNeverSilentlyUsesTheWrongQuantity() {
        val copy = SavedRecipe(sampleRecipe, sampleDetail, null, emptyMap(), false)
        compose.setContent {
            MaterialTheme {
                DetailScreen(AppState(selected = sampleRecipe, detail = sampleDetail, local = copy), saved = copy,
                    planned = meal, autoCook = true, onCooking = { fail("Wrong portions") }) {}
            }
        }
        compose.onNodeWithText("Raciones: 2").assertIsDisplayed()
        compose.onNodeWithText("Plan: 3 raciones", substring = true).assertIsDisplayed()
    }

    @Test fun scheduleFromCollectionThenSendExactlyOneScaledRecipe() {
        MockWebServer().use { server ->
            val additions = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/api/recipes" -> MockResponse().setBody("""{"children":{"a":{"path":"Avena.cook","name":"Avena","recipe":{}}}}""")
                    "/api/recipes/Avena.cook" -> MockResponse().setBody("""{"recipe":{"metadata":{"map":{"servings":2}}}}""")
                    "/api/shopping_list/items" -> MockResponse().setBody("[]")
                    "/api/shopping_list", "/api/shopping_list/extra_items" -> MockResponse().setResponseCode(400)
                    "/api/shopping_list/add" -> {
                        additions.add(JSONObject(request.body.readUtf8()))
                        MockResponse().setBody("{}")
                    }
                    else -> MockResponse().setBody("{}")
                }
            }
            lateinit var model: RecipeViewModel
            compose.runOnUiThread {
                model = RecipeViewModel(compose.activity.application)
                model.connect(server.url("/").toString())
            }
            compose.setContent { MaterialTheme { CookClinic(model) } }
            fun awaitNode(matcher: SemanticsMatcher) {
                compose.waitUntil(10000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            }
            awaitNode(hasContentDescription("Planificar Avena"))
            compose.onNodeWithContentDescription("Planificar Avena").performClick()
            awaitNode(hasContentDescription("Aumentar raciones"))
            compose.onNodeWithContentDescription("Aumentar raciones").performScrollTo().performClick()
            compose.onNodeWithText("Guardar").performClick()
            compose.onNodeWithText("Hoy · 1").assertIsDisplayed()
            compose.onNodeWithText("Plan semanal").performClick()
            compose.onNodeWithText("Preparar compra").performClick()
            compose.onNodeWithText("Revisar comidas · 1").performClick()
            awaitNode(hasText("Enviar a Compras · 1"))
            compose.onNodeWithText("Enviar a Compras · 1").performClick()
            awaitNode(hasText("Comidas añadidas a Compras: 1."))
            assertEquals("Avena.cook", additions.single().getString("path"))
            assertEquals(1.5, additions.single().getDouble("scale"), 0.0)
            assertEquals(Delivery.SENT, plan(model.state.value.server).meals.values.single().delivery)
        }
    }
}

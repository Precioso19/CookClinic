package dev.cookclinic

import java.io.IOException
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CookHttpException(override val message: String) : IOException(message)

class CookApi(address: String, private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(CONNECTION_TIMEOUT_MS, TimeUnit.MILLISECONDS).build()) : RecipeService {
    override val base: HttpUrl = normalize(address)
    private val slots = Semaphore(4)
    private val images = androidFreeCache<String, Photos>(100)

    companion object {
        fun normalize(address: String): HttpUrl {
            val url = address.trim().toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Introduce una dirección http:// o https:// válida.")
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) { "La dirección no debe incluir credenciales, consultas ni fragmentos." }
            return url.newBuilder().encodedPath(url.encodedPath.trimEnd('/') + "/").build()
        }
    }
    private fun url(endpoint: String, path: String? = null): HttpUrl = base.newBuilder().addPathSegments("api/$endpoint").apply { path?.split('/')?.forEach { addPathSegment(it) } }.build()
    override fun imageUrl(image: String?): String? = image?.let { base.resolve(it)?.takeIf { resolved -> resolved.scheme in setOf("http", "https") }?.toString() }

    private val posts by lazy { client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).build() }

    private suspend fun request(url: HttpUrl, payload: String? = null) = fetch(url, payload) { it.string() }

    private suspend fun <T> fetch(url: HttpUrl, payload: String? = null, accept: String = "application/json",
                                  read: (ResponseBody) -> T): T = slots.withPermit {
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder().url(url).header("Accept", accept)
            if (payload != null) request.post(payload.toRequestBody("application/json".toMediaType()))
            val call = (if (payload == null) client else posts).newCall(request.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            if (!it.isSuccessful) throw CookHttpException(when (it.code) {
                                401 -> "El servidor requiere autenticación."
                                403 -> "Acceso rechazado. Comprueba los permisos y el host permitido en CookCLI."
                                404 -> "Receta o API no encontrada. Comprueba la dirección y la versión de CookCLI."
                                409 -> "La lista cambió en otro dispositivo. Actualízala antes de continuar."
                                else -> "El servidor respondió HTTP ${it.code}."
                            })
                            val result = read(it.body ?: throw IOException("Respuesta vacía del servidor."))
                            if (continuation.isActive) continuation.resume(result)
                        } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
                    }
                }
            })
        }
    }

    private suspend fun json(url: HttpUrl) = withContext(Dispatchers.Default) { JSONObject(request(url)) }

    private suspend fun shoppingEntries() = JSONArray(request(url("shopping_list/items")))

    // A weekly review only needs existing recipe paths, not the entire aggregated shopping list.
    override suspend fun shoppingPaths(): Set<String> = withContext(Dispatchers.Default) {
        shoppingEntries().objects().map { it.getString("path") }.toSet()
    }

    override suspend fun shoppingList(): ShoppingList = withContext(Dispatchers.Default) {
        val looseItems = async { JSONArray(request(url("shopping_list/extra_items"))) }
        val entries = shoppingEntries()
        val extras = looseItems.await()
        val input = ShoppingJson.aggregateRequest(entries, extras)
        if (input.length() == 0) return@withContext ShoppingList()
        ShoppingJson.parse(entries, JSONObject(request(url("shopping_list"), input.toString()))).copy(
            extras = extras.objects().map { ExtraItem(it.getString("name"), it.string("quantity").ifBlank { null }) }
        )
    }

    override suspend fun checkedProducts() = withContext(Dispatchers.Default) {
        JSONArray(request(url("shopping_list/checked"))).strings().map { it.lowercase() }.toSet()
    }

    override suspend fun addRecipe(recipe: ShoppingRecipe) {
        val payload = JSONObject().put("path", recipe.path).put("scale", recipe.scale)
            .put("included_references", JSONArray(recipe.references))
            .put("optional_ingredients", JSONArray(recipe.optional))
        request(url("shopping_list/add"), payload.toString())
    }

    override suspend fun addItem(line: String): String {
        val payload = JSONObject().put("lines", JSONArray().put(line))
        val response = JSONObject(request(url("shopping_list/add_items"), payload.toString()))
        return response.getJSONArray("added").getJSONObject(0).getString("row")
    }

    override suspend fun removeItem(item: ExtraItem) {
        val payload = JSONObject().put("name", item.name).put("quantity", item.quantity)
        request(url("shopping_list/remove_extra_item"), payload.toString())
    }

    override suspend fun removeRecipe(entry: ListEntry) {
        request(url("shopping_list/remove"), JSONObject().put("path", entry.path).put("index", entry.index).toString())
    }

    override suspend fun checkProduct(name: String, checked: Boolean) {
        val action = if (checked) "check" else "uncheck"
        request(url("shopping_list/$action"), JSONObject().put("name", name).toString())
    }

    // CookCLI sends one data line per event and a keep-alive every 30 seconds.
    override fun shoppingChanges() = callbackFlow {
        val stream = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
        val call = stream.newCall(Request.Builder().url(url("shopping_list/events"))
            .header("Accept", "text/event-stream").build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close() }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (!it.isSuccessful || it.body?.contentType()?.subtype != "event-stream") return
                        val source = it.body!!.source()
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            if (!line.startsWith("data:")) continue
                            val file = JSONObject(line.substringAfter(':')).string("file")
                            val change = if (file == "checked") ShoppingChange.CHECKED else ShoppingChange.LIST
                            if (trySendBlocking(change).isFailure) break
                        }
                    } catch (_: IOException) {
                        // The screen still supports a manual refresh if the stream disconnects.
                    } catch (_: org.json.JSONException) {
                        // A proxy or an older server may return a different event format.
                    } finally { close() }
                }
            }
        })
        awaitClose { call.cancel() }
    }
    override suspend fun recipes(): List<RecipeSummary> = withContext(Dispatchers.Default) { RecipeJson.listing(json(url("recipes"))) }
    internal suspend fun document(path: String) = json(url("recipes", path))

    internal suspend fun search(query: String): Set<String> = withContext(Dispatchers.Default) {
        val endpoint = url("search").newBuilder().addQueryParameter("q", query).build()
        JSONArray(request(endpoint)).objects().map { it.getString("path").replace('\\', '/') }.toSet()
    }

    internal suspend fun savePhoto(address: String, target: File) {
        val source = address.toHttpUrlOrNull() ?: throw IOException()
        fetch(source, accept = "image/*") { body ->
            val input = body.byteStream()
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 24 * 1024 * 1024) throw IOException("Imagen demasiado grande")
                    output.write(buffer, 0, count)
                }
                if (total == 0 || body.contentType()?.type == "text") throw IOException("Imagen inválida")
            }
        }
    }

    override suspend fun detail(summary: RecipeSummary, scale: Double): RecipeDetail = withContext(Dispatchers.Default) {
        val request = url("recipes", summary.path).newBuilder()
        if (scale != 1.0) request.addQueryParameter("scale", scale.toString())
        RecipeJson.detail(json(request.build()), summary.title)
    }

    internal data class Photos(val cover: String?, val steps: Map<Pair<Int, Int>, String>)

    internal suspend fun photos(path: String, fresh: Boolean = false): Photos {
        if (!fresh) synchronized(images) { images[path]?.let { return it } }
        val data = json(url("recipe_image", path))
        val steps = buildMap {
            for (section in data.optJSONArray("sections")?.objects().orEmpty()) {
                for (step in section.optJSONArray("steps")?.objects().orEmpty()) {
                    val image = step.string("image").takeIf { it.isNotBlank() } ?: continue
                    imageUrl(image)?.let { put(section.getInt("section") to step.getInt("step"), it) }
                }
            }
        }
        val photos = Photos(imageUrl(data.string("image").ifBlank { null }), steps)
        synchronized(images) { images[path] = photos }
        return photos
    }

    override suspend fun thumbnail(path: String) = photos(path).cover
    override suspend fun stepPhotos(path: String) = photos(path).steps
}

private fun <K, V> androidFreeCache(limit: Int) = object : LinkedHashMap<K, V>(limit, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > limit
}

package dev.cookclinic

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    private suspend fun json(url: HttpUrl): JSONObject = slots.withPermit {
        val body = suspendCancellableCoroutine<String> { continuation ->
            val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            if (!it.isSuccessful) throw IOException(when(it.code) { 401 -> "El servidor requiere autenticación."; 403 -> "Acceso rechazado. Comprueba el host permitido en CookCLI."; 404 -> "Receta o API no encontrada. Comprueba la dirección y la versión de CookCLI."; else -> "El servidor respondió HTTP ${it.code}." })
                            val text = it.body?.string() ?: throw IOException("Respuesta vacía del servidor.")
                            if (continuation.isActive) continuation.resume(text)
                        } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
                    }
                }
            })
        }
        withContext(Dispatchers.Default) { JSONObject(body) }
    }
    override suspend fun recipes(): List<RecipeSummary> = withContext(Dispatchers.Default) { RecipeJson.listing(json(url("recipes"))) }
    override suspend fun detail(summary: RecipeSummary, scale: Double): RecipeDetail = withContext(Dispatchers.Default) {
        val request = url("recipes", summary.path).newBuilder()
        if (scale != 1.0) request.addQueryParameter("scale", scale.toString())
        RecipeJson.detail(json(request.build()), summary.title)
    }

    private data class Photos(val cover: String?, val steps: Map<Pair<Int, Int>, String>)

    private suspend fun photos(path: String): Photos {
        synchronized(images) { images[path]?.let { return it } }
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

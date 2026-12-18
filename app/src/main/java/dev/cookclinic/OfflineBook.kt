package dev.cookclinic

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class SavedRecipe(
    val summary: RecipeSummary, val detail: RecipeDetail, val cover: String?,
    val photos: Map<Pair<Int, Int>, String>, val incomplete: Boolean
)

private fun key(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

// Only generated file names reach the filesystem. CookCLI paths may contain arbitrary separators.
internal class OfflineBook(root: File, server: String) {
    private val directory = File(root, key(server))

    suspend fun read() = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty().mapNotNull { folder ->
            val manifest = File(folder, "recipe.json")
            if (!manifest.isFile) return@mapNotNull null
            try {
                decode(folder, JSONObject(manifest.readText()))
            } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }
        }.associateBy { it.summary.path }
    }

    private fun decode(folder: File, data: JSONObject): SavedRecipe {
        val summary = RecipeSummary(data.getString("path"), data.getString("title"), data.string("description"),
            data.getJSONArray("tags").strings(), data.optInt("minutes", -1).takeIf { it >= 0 })
        val detail = RecipeJson.detail(data.getJSONObject("document"), summary.title)
        val photos = mutableMapOf<Pair<Int, Int>, String>()
        var incomplete = data.optBoolean("incomplete")
        for (image in data.getJSONArray("photos").objects()) {
            val file = File(folder, image.getString("file"))
            if (file.isFile) photos[image.getInt("section") to image.getInt("step")] = file.absolutePath
            else incomplete = true
        }
        return SavedRecipe(summary, detail, photos.remove(0 to 0), photos, incomplete)
    }

    suspend fun download(api: CookApi, recipe: RecipeSummary, reuseImages: Boolean = false): SavedRecipe = withContext(Dispatchers.IO) {
        val document = api.document(recipe.path)
        val detail = RecipeJson.detail(document, recipe.title)
        val folder = File(directory, key(recipe.path))
        folder.mkdirs()
        val manifest = File(folder, "recipe.json")
        val version = UUID.randomUUID().toString()
        val files = JSONArray()
        var incomplete = false
        val images = try {
            api.photos(recipe.path, fresh = true)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            incomplete = true
            CookApi.Photos(null, emptyMap())
        }
        val sources = images.steps.toMutableMap()
        (images.cover ?: api.imageUrl(detail.image))?.let { sources[0 to 0] = it }
        val previous = if (manifest.isFile) try { JSONObject(manifest.readText()) } catch (_: org.json.JSONException) { null } else null
        val signature = key(document.toString() + sources.toString())
        if (reuseImages && !incomplete && previous?.string("signature") == signature) {
            val saved = decode(folder, previous)
            if (!saved.incomplete && saved.summary == recipe) return@withContext saved
        }
        var committed = false
        try {
            for ((position, url) in sources) {
                val file = File(folder, "$version-${position.first}-${position.second}.img")
                try {
                    api.savePhoto(url, file)
                    files.put(JSONObject().put("section", position.first).put("step", position.second).put("file", file.name))
                } catch (_: IOException) {
                    file.delete()
                    incomplete = true
                }
            }
            // Never replace a complete copy with a partially downloaded update.
            if (incomplete && previous != null && !previous.optBoolean("incomplete"))
                throw IOException("No se pudieron actualizar las fotos.")
            val data = JSONObject().put("path", recipe.path).put("title", recipe.title)
                .put("description", recipe.description).put("tags", JSONArray(recipe.tags)).put("minutes", recipe.minutes)
                .put("document", document).put("photos", files).put("incomplete", incomplete).put("signature", signature)
            val staging = File(folder, "$version.json")
            staging.writeText(data.toString())
            currentCoroutineContext().ensureActive()
            Files.move(staging.toPath(), manifest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            committed = true
            decode(folder, data)
        } finally {
            folder.listFiles().orEmpty().filter { it != manifest && it.name.startsWith(version) != committed }
                .forEach { it.delete() }
        }
    }

    suspend fun remove(path: String) = withContext(Dispatchers.IO) {
        File(directory, key(path)).deleteRecursively()
    }
}

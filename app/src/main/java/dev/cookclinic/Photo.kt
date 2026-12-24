package dev.cookclinic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.imageLoader

@Composable
internal fun RecipePhoto(url: String, title: String, modifier: Modifier) {
    val loader = LocalImages.current ?: LocalContext.current.imageLoader
    var preview by remember(url) { mutableStateOf<Painter?>(null) }
    var opened by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center) {
        if (preview == null) Icon(painterResource(R.drawable.ic_food), null, Modifier.size(40.dp))
        AsyncImage(model = url, imageLoader = loader, contentDescription = "Foto de $title",
            contentScale = ContentScale.Crop, onSuccess = { preview = it.painter },
            modifier = Modifier.fillMaxSize()
                .clickable(enabled = preview != null, onClickLabel = "Ampliar foto") { opened = true })
    }
    if (!opened) return
    val image = preview ?: return
    Dialog({ opened = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val next = (scale * zoom).coerceIn(1f, 4f)
                        val focus = centroid - Offset(size.width / 2f, size.height / 2f)
                        val moved = focus + (offset - focus) * (next / scale) + pan
                        // Keep the fitted photo in view, including wide or tall images.
                        val photo = image.intrinsicSize
                        val fit = minOf(size.width / photo.width, size.height / photo.height)
                        val dx = ((photo.width * fit * next - size.width) / 2).coerceAtLeast(0f)
                        val dy = ((photo.height * fit * next - size.height) / 2).coerceAtLeast(0f)
                        offset = Offset(moved.x.coerceIn(-dx, dx), moved.y.coerceIn(-dy, dy))
                        scale = next
                    }
                }) {
                    AsyncImage(model = url, imageLoader = loader, placeholder = image, error = image,
                        contentDescription = "Foto ampliada de $title", contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({
                        scale = if (scale == 1f) 2f else 1f
                        offset = Offset.Zero
                    }) { Text(if (scale == 1f) "Ampliar ×2" else "Restablecer") }
                    Button({ opened = false }) { Text("Cerrar") }
                }
            }
        }
    }
}

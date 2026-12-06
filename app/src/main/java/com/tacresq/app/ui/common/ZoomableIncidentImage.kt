package com.tacresq.app.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs

/**
 * Extract a bounded representative frame from a local incident video.
 * The retriever is always released; malformed/unsupported files return null.
 */
fun extractIncidentVideoThumbnail(videoPath: String): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(videoPath)
        val frame = retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: return null
        val maxDimension = 1280
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(frame.width, frame.height))
        val bounded = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                frame,
                (frame.width * scale).toInt().coerceAtLeast(1),
                (frame.height * scale).toInt().coerceAtLeast(1),
                true,
            ).also { if (it !== frame) frame.recycle() }
        } else frame
        bounded.asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/** Reusable video cover with a play affordance; playback remains an explicit user action. */
@Composable
fun IncidentVideoThumbnail(
    videoPath: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    contentDescription: String = "Play incident video",
) {
    val thumbnail by produceState<ImageBitmap?>(initialValue = null, videoPath) {
        value = withContext(Dispatchers.IO) { extractIncidentVideoThumbnail(videoPath) }
    }
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail!!,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                "VIDEO",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier.size(52.dp)
                .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶", color = Color.White, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/**
 * Decode review images with bounded dimensions so full-resolution phone photos
 * do not exhaust the Android heap. The viewer can still zoom and pan the sampled bitmap.
 */
fun decodeIncidentMediaBitmap(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 2200 || bounds.outHeight / sample > 2200) sample *= 2
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )?.asImageBitmap()
}

/**
 * Native touch photo surface for incident review and requester attachment editing.
 * Pinch zoom and pan are clamped to the displayed image bounds; double tap toggles
 * between fit and 2.5x zoom. The caller owns attachment paging and video playback.
 */
@Composable
fun ZoomableIncidentImage(
    bitmap: ImageBitmap,
    modifier: Modifier = Modifier,
    contentDescription: String = "Incident photo",
    onSwipePrevious: () -> Unit = {},
    onSwipeNext: () -> Unit = {},
) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var translation by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var viewport by remember(bitmap) { mutableStateOf(IntSize.Zero) }

    fun boundedOffset(candidate: Offset, targetScale: Float): Offset {
        if (viewport.width <= 0 || viewport.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
            return Offset.Zero
        }
        val fit = min(
            viewport.width.toFloat() / bitmap.width.toFloat(),
            viewport.height.toFloat() / bitmap.height.toFloat(),
        )
        val horizontalLimit = max(0f, (bitmap.width * fit * targetScale - viewport.width) / 2f)
        val verticalLimit = max(0f, (bitmap.height * fit * targetScale - viewport.height) / 2f)
        return Offset(
            x = candidate.x.coerceIn(-horizontalLimit, horizontalLimit),
            y = candidate.y.coerceIn(-verticalLimit, verticalLimit),
        )
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        val ratio = nextScale / scale
        scale = nextScale
        translation = boundedOffset(translation * ratio + panChange, nextScale)
    }

    Box(
        modifier = modifier
            .onSizeChanged { viewport = it }
            .pointerInput(bitmap, scale, onSwipePrevious, onSwipeNext) {
                if (scale <= 1.01f) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var horizontalDistance = 0f
                        var multiTouch = false
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size > 1) {
                                multiTouch = true
                            } else if (!multiTouch && pressed.size == 1) {
                                val change = pressed.first()
                                val delta = change.positionChange()
                                horizontalDistance += delta.x
                                if (abs(horizontalDistance) > viewConfiguration.touchSlop) {
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        val swipeThreshold = 80.dp.toPx()
                        if (!multiTouch && horizontalDistance <= -swipeThreshold) onSwipeNext()
                        else if (!multiTouch && horizontalDistance >= swipeThreshold) onSwipePrevious()
                    }
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            translation = Offset.Zero
                        } else {
                            scale = 2.5f
                            translation = Offset.Zero
                        }
                    },
                )
            }
            .transformable(transformState),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = translation.x
                    translationY = translation.y
                },
            contentScale = ContentScale.Fit,
        )
        if (scale > 1.01f) {
            TextButton(
                onClick = {
                    scale = 1f
                    translation = Offset.Zero
                },
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Text("Reset zoom", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

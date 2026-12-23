package com.textlens.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.textlens.app.text.TextRegion

/** Shows the image fitted to the screen with pinch-zoom/pan and tappable text-line boxes. */
@Composable
fun ZoomableImage(
    bitmap: Bitmap,
    resetKey: Any,
    regions: List<TextRegion>,
    showBoxes: Boolean,
    selectedId: Int?,
    onTapRegion: (TextRegion) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val currentRegions by rememberUpdatedState(regions)
    val currentOnTap by rememberUpdatedState(onTapRegion)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(resetKey) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val fit = minOf(constraints.maxWidth.toFloat() / bitmap.width, constraints.maxHeight.toFloat() / bitmap.height)
        val widthDp = with(density) { (bitmap.width * fit).toDp() }
        val heightDp = with(density) { (bitmap.height * fit).toDp() }

        Box(
            modifier = Modifier
                .size(widthDp, heightDp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                .pointerInput(resetKey, fit) {
                    detectTapGestures { p ->
                        val x = p.x / fit
                        val y = p.y / fit
                        val slop = 8f / fit
                        currentRegions.lastOrNull { it.contains(x, y, slop) }?.let(currentOnTap)
                    }
                },
        ) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            if (showBoxes) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 1.5.dp.toPx() / scale, join = StrokeJoin.Round)
                    regions.forEach { region ->
                        val pts = region.corners()
                        val path = Path().apply {
                            moveTo(pts[0].x * fit, pts[0].y * fit)
                            for (i in 1 until pts.size) lineTo(pts[i].x * fit, pts[i].y * fit)
                            close()
                        }
                        val color = when {
                            region.id == selectedId -> Palette.Selected
                            region.edited -> Palette.Edited
                            else -> Palette.Accent
                        }
                        drawPath(path, color.copy(alpha = 0.12f))
                        drawPath(path, color, style = stroke)
                    }
                }
            }
        }
    }
}

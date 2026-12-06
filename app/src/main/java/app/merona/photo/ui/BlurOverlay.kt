package app.merona.photo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Interactive reference-style-style focus guide overlay for Radial (inner + outer circle)
 * and Linear / Tilt-Shift blur modes.
 *
 * Drag to move the focal point; pinch to resize the inner & outer focus zone.
 */
@Composable
fun BlurFocusOverlay(
    blurMode: Int,
    cx: Float,
    cy: Float,
    inner: Float,
    outer: Float,
    onChange: (cx: Float, cy: Float, inner: Float, outer: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (blurMode != 1 && blurMode != 2) return

    val curCx by rememberUpdatedState(cx)
    val curCy by rememberUpdatedState(cy)
    val curInner by rememberUpdatedState(inner)
    val curOuter by rememberUpdatedState(outer)
    val curOnChange by rememberUpdatedState(onChange)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(blurMode) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (size.width <= 0 || size.height <= 0) return@detectTransformGestures
                    val ncx = (curCx + pan.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                    val ncy = (curCy + pan.y / size.height.toFloat()).coerceIn(0.05f, 0.95f)
                    val gap = (curOuter - curInner).coerceAtLeast(0.08f)
                    val nInner = (curInner * zoom).coerceIn(0.06f, 0.65f)
                    val nOuter = (nInner + gap * zoom).coerceIn(nInner + 0.06f, 0.95f)
                    curOnChange(ncx, ncy, nInner, nOuter)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val center = Offset(cx * w, cy * h)
            val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
            val accent = DarkPalette.accent

            if (blurMode == 1) {
                // Radial: inner sharp circle + outer full-blur circle.
                val rInner = inner * h
                val rOuter = outer * h
                drawCircle(
                    color = Color(0xCCFFFFFF),
                    radius = rInner,
                    center = center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = Color(0x88FFFFFF),
                    radius = rOuter,
                    center = center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.25.dp.toPx(), pathEffect = dash),
                )
                drawCircle(color = accent, radius = 5.dp.toPx(), center = center)
            } else if (blurMode == 2) {
                // Linear / Tilt-Shift: inner sharp band + outer transition band.
                val halfIn = inner * 0.55f * h
                val halfOut = outer * 0.85f * h
                drawLine(Color(0xCCFFFFFF), Offset(0f, center.y - halfIn), Offset(w, center.y - halfIn), 1.5.dp.toPx())
                drawLine(Color(0xCCFFFFFF), Offset(0f, center.y + halfIn), Offset(w, center.y + halfIn), 1.5.dp.toPx())
                drawLine(Color(0x88FFFFFF), Offset(0f, center.y - halfOut), Offset(w, center.y - halfOut), 1.25.dp.toPx(), pathEffect = dash)
                drawLine(Color(0x88FFFFFF), Offset(0f, center.y + halfOut), Offset(w, center.y + halfOut), 1.25.dp.toPx(), pathEffect = dash)
                drawCircle(color = accent, radius = 5.dp.toPx(), center = center)
            }
        }
    }
}

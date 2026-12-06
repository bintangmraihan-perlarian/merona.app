package app.merona.photo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class Handle {
    None, TopLeft, TopRight, BottomLeft, BottomRight, Left, Right, Top, Bottom, Move
}

/**
 * Interactive crop frame aligned directly to the photo bounds.
 *
 * Uses [rememberUpdatedState] so drag gestures always accumulate from the live
 * crop coordinates (fixing the stale-closure bug that prevented freeform drag).
 */
@Composable
fun CropFrame(
    cropX: Float,
    cropY: Float,
    cropW: Float,
    cropH: Float,
    lockedAspect: Float? = null,
    imageAspect: Float = 1f,
    onDragActiveChange: (Boolean) -> Unit = {},
    onChange: (Float, Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val hitSlopPx = with(density) { 36.dp.toPx() }
    var active by remember { mutableStateOf(Handle.None) }

    val curX by rememberUpdatedState(cropX)
    val curY by rememberUpdatedState(cropY)
    val curW by rememberUpdatedState(cropW)
    val curH by rememberUpdatedState(cropH)
    val curLockedAspect by rememberUpdatedState(lockedAspect)
    val curImageAspect by rememberUpdatedState(imageAspect)
    val curOnDragActive by rememberUpdatedState(onDragActiveChange)
    val curOnChange by rememberUpdatedState(onChange)

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        val l = size.width * curX
                        val t = size.height * curY
                        val r = size.width * (curX + curW)
                        val b = size.height * (curY + curH)

                        fun near(a: Float, bVal: Float) = abs(a - bVal) <= hitSlopPx

                        active = when {
                            near(start.x, l) && near(start.y, t) -> Handle.TopLeft
                            near(start.x, r) && near(start.y, t) -> Handle.TopRight
                            near(start.x, l) && near(start.y, b) -> Handle.BottomLeft
                            near(start.x, r) && near(start.y, b) -> Handle.BottomRight
                            near(start.x, l) && start.y in (t - hitSlopPx)..(b + hitSlopPx) -> Handle.Left
                            near(start.x, r) && start.y in (t - hitSlopPx)..(b + hitSlopPx) -> Handle.Right
                            near(start.y, t) && start.x in (l - hitSlopPx)..(r + hitSlopPx) -> Handle.Top
                            near(start.y, b) && start.x in (l - hitSlopPx)..(r + hitSlopPx) -> Handle.Bottom
                            start.x in l..r && start.y in t..b -> Handle.Move
                            else -> Handle.None
                        }
                        if (active != Handle.None) curOnDragActive(true)
                    },
                    onDragEnd = { active = Handle.None; curOnDragActive(false) },
                    onDragCancel = { active = Handle.None; curOnDragActive(false) },
                    onDrag = { change, drag ->
                        if (active == Handle.None || size.width == 0 || size.height == 0) return@detectDragGestures
                        change.consume()
                        val dx = drag.x / size.width.toFloat()
                        val dy = drag.y / size.height.toFloat()
                        val minSize = 0.08f

                        var left = curX
                        var top = curY
                        var right = curX + curW
                        var bottom = curY + curH

                        when (active) {
                            Handle.Move -> {
                                val nx = (left + dx).coerceIn(0f, 1f - curW)
                                val ny = (top + dy).coerceIn(0f, 1f - curH)
                                curOnChange(nx, ny, curW, curH)
                                return@detectDragGestures
                            }
                            Handle.TopLeft -> {
                                left = (left + dx).coerceIn(0f, right - minSize)
                                top = (top + dy).coerceIn(0f, bottom - minSize)
                            }
                            Handle.TopRight -> {
                                right = (right + dx).coerceIn(left + minSize, 1f)
                                top = (top + dy).coerceIn(0f, bottom - minSize)
                            }
                            Handle.BottomLeft -> {
                                left = (left + dx).coerceIn(0f, right - minSize)
                                bottom = (bottom + dy).coerceIn(top + minSize, 1f)
                            }
                            Handle.BottomRight -> {
                                right = (right + dx).coerceIn(left + minSize, 1f)
                                bottom = (bottom + dy).coerceIn(top + minSize, 1f)
                            }
                            Handle.Left -> {
                                left = (left + dx).coerceIn(0f, right - minSize)
                            }
                            Handle.Right -> {
                                right = (right + dx).coerceIn(left + minSize, 1f)
                            }
                            Handle.Top -> {
                                top = (top + dy).coerceIn(0f, bottom - minSize)
                            }
                            Handle.Bottom -> {
                                bottom = (bottom + dy).coerceIn(top + minSize, 1f)
                            }
                            Handle.None -> return@detectDragGestures
                        }

                        var w = (right - left).coerceAtLeast(minSize)
                        var h = (bottom - top).coerceAtLeast(minSize)

                        // Enforce locked aspect ratio if active (in normalised coords: w / h = locked / imageAspect).
                        val lock = curLockedAspect
                        if (lock != null && lock > 0f && curImageAspect > 0f) {
                            val normRatio = lock / curImageAspect
                            when (active) {
                                Handle.Top, Handle.Bottom -> {
                                    w = (h * normRatio).coerceIn(minSize, 1f)
                                    h = (w / normRatio).coerceIn(minSize, 1f)
                                    val cx = (left + right) / 2f
                                    left = (cx - w / 2f).coerceIn(0f, 1f - w)
                                    if (active == Handle.Top) top = (bottom - h).coerceIn(0f, 1f - h)
                                }
                                else -> {
                                    h = (w / normRatio).coerceIn(minSize, 1f)
                                    if (top + h > 1f) {
                                        h = (1f - top).coerceAtLeast(minSize)
                                        w = (h * normRatio).coerceIn(minSize, 1f - left)
                                    }
                                    if (active == Handle.TopLeft || active == Handle.TopRight) {
                                        top = (bottom - h).coerceIn(0f, 1f - h)
                                    }
                                    if (active == Handle.TopLeft || active == Handle.BottomLeft) {
                                        left = (right - w).coerceIn(0f, 1f - w)
                                    }
                                }
                            }
                        }

                        left = left.coerceIn(0f, 1f - minSize)
                        top = top.coerceIn(0f, 1f - minSize)
                        w = w.coerceIn(minSize, 1f - left)
                        h = h.coerceIn(minSize, 1f - top)
                        curOnChange(left, top, w, h)
                    },
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { curOnChange(0f, 0f, 1f, 1f) })
            },
    ) {
        val draggingNow = active != Handle.None
        Canvas(Modifier.fillMaxSize()) {
            val l = size.width * cropX
            val t = size.height * cropY
            val r = size.width * (cropX + cropW)
            val b = size.height * (cropY + cropH)
            val frameW = r - l
            val frameH = b - t

            // Dim outside the crop region with four strips.
            val dim = Color(if (draggingNow) 0x99000000 else 0xB8000000)
            drawRect(dim, topLeft = Offset(0f, 0f), size = Size(size.width, t))
            drawRect(dim, topLeft = Offset(0f, b), size = Size(size.width, (size.height - b).coerceAtLeast(0f)))
            drawRect(dim, topLeft = Offset(0f, t), size = Size(l, frameH))
            drawRect(dim, topLeft = Offset(r, t), size = Size((size.width - r).coerceAtLeast(0f), frameH))

            // Rule-of-thirds grid inside the frame.
            val gridAlpha = if (draggingNow) 0x88FFFFFF else 0x44FFFFFF
            for (i in 1..2) {
                val fx = l + frameW * i / 3f
                val fy = t + frameH * i / 3f
                drawLine(Color(gridAlpha), Offset(fx, t), Offset(fx, b), 1.dp.toPx())
                drawLine(Color(gridAlpha), Offset(l, fy), Offset(r, fy), 1.dp.toPx())
            }

            // Frame outline.
            drawRect(
                color = Color(0xE6FFFFFF),
                topLeft = Offset(l, t),
                size = Size(frameW, frameH),
                style = Stroke(width = 1.25.dp.toPx()),
            )

            // Eight crisp handles (4 corners + 4 edges).
            val arm = 20.dp.toPx().coerceAtMost(minOf(frameW, frameH) * 0.3f)
            val thick = 3.dp.toPx()
            val handleColor = Color.White

            fun corner(px: Float, py: Float, sx: Float, sy: Float) {
                drawLine(handleColor, Offset(px, py), Offset(px + arm * sx, py), thick, StrokeCap.Round)
                drawLine(handleColor, Offset(px, py), Offset(px, py + arm * sy), thick, StrokeCap.Round)
            }
            corner(l, t, 1f, 1f)
            corner(r, t, -1f, 1f)
            corner(l, b, 1f, -1f)
            corner(r, b, -1f, -1f)

            val edgeHalf = 11.dp.toPx().coerceAtMost(minOf(frameW, frameH) * 0.2f)
            drawLine(handleColor, Offset((l + r) / 2f - edgeHalf, t), Offset((l + r) / 2f + edgeHalf, t), thick, StrokeCap.Round)
            drawLine(handleColor, Offset((l + r) / 2f - edgeHalf, b), Offset((l + r) / 2f + edgeHalf, b), thick, StrokeCap.Round)
            drawLine(handleColor, Offset(l, (t + b) / 2f - edgeHalf), Offset(l, (t + b) / 2f + edgeHalf), thick, StrokeCap.Round)
            drawLine(handleColor, Offset(r, (t + b) / 2f - edgeHalf), Offset(r, (t + b) / 2f + edgeHalf), thick, StrokeCap.Round)
        }
    }
}

/**
 * Precision straighten dial (-45°..+45°) with 1:1 horizontal drag,
 * haptic detent at 0°, and double-tap to reset.
 */
@Composable
fun AngleDial(
    angle: Float,
    onAngle: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = -45f..45f,
) {
    val measurer = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current
    val curAngle by rememberUpdatedState(angle)
    val curOnAngle by rememberUpdatedState(onAngle)
    val accent = DarkPalette.accent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    if (size.width <= 0) return@detectDragGestures
                    // 1 full width drag = 60 degrees -> smooth, direct 1:1 feel.
                    val deltaDeg = -(drag.x / size.width.toFloat()) * 60f
                    val raw = (curAngle + deltaDeg).coerceIn(range.start, range.endInclusive)
                    val snapped = if (abs(raw) < 0.6f) 0f else (raw * 2f).roundToInt() / 2f
                    if (snapped == 0f && curAngle != 0f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    curOnAngle(snapped)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    curOnAngle(0f)
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val readout = if (abs(angle) < 0.05f) "0.0°" else "%+.1f°".format(angle)
            val layout = measurer.measure(
                text = readout,
                style = TextStyle(
                    color = if (abs(angle) < 0.05f) Color.White else accent,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
            )
            drawText(
                textLayoutResult = layout,
                topLeft = Offset((size.width - layout.size.width) / 2f, 2.dp.toPx()),
            )

            // Arc centered above the dial so it gently sags like a darkroom level.
            val cx = size.width / 2f
            val arcTop = 22.dp.toPx()
            val radius = size.width * 0.9f
            val cy = arcTop - radius + 24.dp.toPx()

            fun point(deg: Float, r: Float): Offset {
                val rad = Math.toRadians(deg.toDouble())
                return Offset(cx + (r * sin(rad)).toFloat(), cy + (r * cos(rad)).toFloat())
            }

            // Draw ticks scrolled by -angle so center pointer stays fixed.
            for (d in -45..45 step 2) {
                val screenDeg = (d - angle) * 0.45f
                if (abs(screenDeg) > 22f) continue
                val isZero = d == 0
                val isMajor = d % 10 == 0
                val len = when {
                    isZero -> 14.dp.toPx()
                    isMajor -> 10.dp.toPx()
                    else -> 5.dp.toPx()
                }
                val outer = point(screenDeg, radius)
                val inner = point(screenDeg, radius - len)
                drawLine(
                    color = when {
                        isZero -> accent
                        isMajor -> Color(0xCCFFFFFF)
                        else -> Color(0x4DFFFFFF)
                    },
                    start = inner,
                    end = outer,
                    strokeWidth = if (isZero) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Fixed center needle.
            val needleOuter = point(0f, radius + 3.dp.toPx())
            val needleInner = point(0f, radius - 16.dp.toPx())
            drawLine(accent, needleInner, needleOuter, 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

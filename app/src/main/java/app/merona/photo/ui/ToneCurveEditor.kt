package app.merona.photo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot

enum class CurveChannel(val label: String, val color: Color) {
    White("RGB", Color(0xFFF5F5F7)),
    Red("Red", Color(0xFFFF5A5F)),
    Green("Green", Color(0xFF4CD964)),
    Blue("Blue", Color(0xFF5AC8FA)),
}

/**
 * Interactive 4-channel Tone Curve editor (reference-style style).
 *
 * - Tap anywhere on the curve to add a new control point.
 * - Drag any point freely (endpoints stay anchored on X so the curve never breaks).
 * - Drag a middle point outside the curve box OR double-tap a middle point to delete it.
 */
@Composable
fun ToneCurveEditor(
    channel: CurveChannel,
    onChannel: (CurveChannel) -> Unit,
    xs: List<Float>,
    ys: List<Float>,
    onChange: (List<Float>, List<Float>) -> Unit,
    onDragging: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MeronaColors
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val hitRadiusPx = with(density) { 26.dp.toPx() }
    val padPx = with(density) { 10.dp.toPx() }

    val pts: List<Pair<Float, Float>> = if (xs.size >= 2 && xs.size == ys.size) {
        xs.zip(ys).sortedBy { it.first }
    } else {
        listOf(0f to 0f, 255f to 255f)
    }

    val curPts by rememberUpdatedState(pts)
    val curOnChange by rememberUpdatedState(onChange)
    val curOnDragging by rememberUpdatedState(onDragging)
    var activeIndex by remember { mutableIntStateOf(-1) }
    var deletingActive by remember { mutableStateOf(false) }

    fun emitPoints(list: List<Pair<Float, Float>>) {
        val sorted = list.sortedBy { it.first }
        curOnChange(sorted.map { it.first }, sorted.map { it.second })
    }

    fun findNearest(pos: Offset, w: Float, h: Float): Pair<Int, Float> {
        val innerW = (w - padPx * 2f).coerceAtLeast(1f)
        val innerH = (h - padPx * 2f).coerceAtLeast(1f)
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        curPts.forEachIndexed { i, (cx, cy) ->
            val px = padPx + (cx / 255f) * innerW
            val py = padPx + (1f - cy / 255f) * innerH
            val d = hypot(pos.x - px, pos.y - py)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx to bestDist
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CurveChannel.entries.forEach { ch ->
                    val active = ch == channel
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.glassActivePill else Color.Transparent)
                            .clickable { onChannel(ch) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(ch.color))
                        Text(
                            text = ch.label,
                            color = if (active) palette.text else palette.muted,
                            style = MeronaType.labelSmall,
                        )
                    }
                }
            }
            Text(
                text = if (deletingActive) "Release to delete" else "Reset",
                color = if (deletingActive) palette.danger else palette.muted,
                style = MeronaType.labelSmall,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { curOnChange(emptyList(), emptyList()) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x66000000))
                .pointerInput(channel) {
                    detectTapGestures(
                        onTap = { pos ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val (_, dist) = findNearest(pos, w, h)
                            if (dist > hitRadiusPx && curPts.size < 12) {
                                val innerW = (w - padPx * 2f).coerceAtLeast(1f)
                                val innerH = (h - padPx * 2f).coerceAtLeast(1f)
                                val nx = (((pos.x - padPx) / innerW) * 255f).coerceIn(8f, 247f)
                                val ny = ((1f - (pos.y - padPx) / innerH) * 255f).coerceIn(0f, 255f)
                                // Avoid colliding with an existing point on X.
                                if (curPts.none { abs(it.first - nx) < 6f }) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    emitPoints(curPts + (nx to ny))
                                }
                            }
                        },
                        onDoubleTap = { pos ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val (idx, dist) = findNearest(pos, w, h)
                            if (dist <= hitRadiusPx && idx > 0 && idx < curPts.lastIndex) {
                                // Double-tap a middle point deletes it.
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                emitPoints(curPts.filterIndexed { i, _ -> i != idx })
                            } else {
                                // Double-tap empty area resets channel.
                                curOnChange(emptyList(), emptyList())
                            }
                        },
                    )
                }
                .pointerInput(channel) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val (idx, dist) = findNearest(start, w, h)
                            if (dist <= hitRadiusPx && idx in curPts.indices) {
                                activeIndex = idx
                            } else if (curPts.size < 12) {
                                // Dragging straight from the middle of the curve inserts and grabs a point!
                                val innerW = (w - padPx * 2f).coerceAtLeast(1f)
                                val innerH = (h - padPx * 2f).coerceAtLeast(1f)
                                val nx = (((start.x - padPx) / innerW) * 255f).coerceIn(8f, 247f)
                                val ny = ((1f - (start.y - padPx) / innerH) * 255f).coerceIn(0f, 255f)
                                val next = (curPts + (nx to ny)).sortedBy { it.first }
                                activeIndex = next.indexOfFirst { abs(it.first - nx) < 0.01f }
                                emitPoints(next)
                            }
                            deletingActive = false
                            curOnDragging(true)
                        },
                        onDragEnd = {
                            if (deletingActive && activeIndex > 0 && activeIndex < curPts.lastIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                emitPoints(curPts.filterIndexed { i, _ -> i != activeIndex })
                            }
                            activeIndex = -1
                            deletingActive = false
                            curOnDragging(false)
                        },
                        onDragCancel = {
                            activeIndex = -1
                            deletingActive = false
                            curOnDragging(false)
                        },
                        onDrag = { change, _ ->
                            val idx = activeIndex
                            if (idx !in curPts.indices || size.width <= 0 || size.height <= 0) return@detectDragGestures
                            change.consume()
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            val isMiddle = idx > 0 && idx < curPts.lastIndex
                            val margin = 18f
                            val outOfBounds = change.position.x < -margin || change.position.x > w + margin ||
                                change.position.y < -margin || change.position.y > h + margin

                            if (isMiddle && outOfBounds) {
                                deletingActive = true
                                return@detectDragGestures
                            }
                            deletingActive = false

                            val innerW = (w - padPx * 2f).coerceAtLeast(1f)
                            val innerH = (h - padPx * 2f).coerceAtLeast(1f)
                            val ny = ((1f - (change.position.y - padPx) / innerH) * 255f).coerceIn(0f, 255f)
                            val nx = if (!isMiddle) {
                                curPts[idx].first
                            } else {
                                val minX = curPts[idx - 1].first + 6f
                                val maxX = curPts[idx + 1].first - 6f
                                (((change.position.x - padPx) / innerW) * 255f).coerceIn(minX, maxX)
                            }
                            val next = curPts.toMutableList()
                            next[idx] = nx to ny
                            emitPoints(next)
                        },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxWidth().height(136.dp).padding(10.dp)) {
                val w = size.width
                val h = size.height

                for (i in 1..3) {
                    val fx = w * i / 4f
                    val fy = h * i / 4f
                    drawLine(Color(0x22FFFFFF), Offset(fx, 0f), Offset(fx, h), 1.dp.toPx())
                    drawLine(Color(0x22FFFFFF), Offset(0f, fy), Offset(w, fy), 1.dp.toPx())
                }
                drawLine(Color(0x33FFFFFF), Offset(0f, h), Offset(w, 0f), 1.dp.toPx())

                val path = Path()
                pts.forEachIndexed { i, (cx, cy) ->
                    val x = (cx / 255f) * w
                    val y = (1f - cy / 255f) * h
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = channel.color,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )

                pts.forEachIndexed { i, (cx, cy) ->
                    val x = (cx / 255f) * w
                    val y = (1f - cy / 255f) * h
                    val isBeingDeleted = i == activeIndex && deletingActive
                    val dotColor = if (isBeingDeleted) palette.danger else channel.color
                    drawCircle(Color(0xFF0A0A0B), radius = 6.dp.toPx(), center = Offset(x, y))
                    drawCircle(
                        color = dotColor,
                        radius = if (i == activeIndex) 5.5.dp.toPx() else 4.dp.toPx(),
                        center = Offset(x, y),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        }
    }
}

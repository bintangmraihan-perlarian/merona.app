package app.merona.photo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor

/**
 * Horizontal tick-mark ruler slider (the reference editor / pro camera dial style).
 *
 * Drag horizontally for 1:1 smooth scrubbing; double-tap label or ruler to
 * reset to [defaultValue]. Emits a subtle haptic tick when crossing neutral.
 */
@Composable
fun RulerSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float = 0f,
    onDragging: (Boolean) -> Unit = {},
) {
    val palette = MeronaColors
    val haptic = LocalHapticFeedback.current
    val curValue by rememberUpdatedState(value)
    val curRange by rememberUpdatedState(range)
    val curDefault by rememberUpdatedState(defaultValue)
    val curOnChange by rememberUpdatedState(onChange)
    val curOnDragging by rememberUpdatedState(onDragging)

    val modified = abs(value - defaultValue) > (range.endInclusive - range.start) * 0.004f

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = if (modified) palette.text else palette.muted,
                style = MeronaType.label,
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        curOnChange(curDefault)
                    })
                },
            )
            Text(
                text = display(value),
                color = if (modified) palette.accent else palette.text,
                style = MeronaType.numeric,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { curOnDragging(true) },
                        onDragEnd = { curOnDragging(false) },
                        onDragCancel = { curOnDragging(false) },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (size.width <= 0) return@detectHorizontalDragGestures
                            val span = curRange.endInclusive - curRange.start
                            // Dragging left increases value (like spinning a physical dial);
                            // natural 1:1 feel where ~1.1x width traverses the full span.
                            val delta = -(dragAmount / (size.width * 0.9f)) * span
                            val raw = (curValue + delta).coerceIn(curRange.start, curRange.endInclusive)
                            val snapEps = span * 0.008f
                            val next = if (abs(raw - curDefault) < snapEps && abs(curValue - curDefault) >= snapEps) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                curDefault
                            } else {
                                raw
                            }
                            curOnChange(next)
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        curOnChange(curDefault)
                    })
                },
        ) {
            Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                val w = size.width
                val h = size.height
                val midY = h / 2f
                val cx = w / 2f
                val span = (range.endInclusive - range.start).coerceAtLeast(1e-5f)
                val normalized = ((value - range.start) / span).coerceIn(0f, 1f)
                val totalTicks = 40f
                val tickSpacing = 9.dp.toPx()
                val valueTick = normalized * totalTicks

                val visibleHalf = (w / 2f / tickSpacing).toInt() + 2
                val startIdx = (floor(valueTick).toInt() - visibleHalf).coerceAtLeast(0)
                val endIdx = (floor(valueTick).toInt() + visibleHalf).coerceAtMost(totalTicks.toInt())

                for (i in startIdx..endIdx) {
                    val x = cx + (i - valueTick) * tickSpacing
                    if (x < 0f || x > w) continue
                    val distFromEdge = (1f - abs(x - cx) / (w * 0.48f)).coerceIn(0f, 1f)
                    val fade = distFromEdge * distFromEdge
                    val isMajor = i % 5 == 0
                    val tickHalf = (if (isMajor) 7.5.dp else 5.dp).toPx()
                    val baseAlpha = if (isMajor) 0.72f else 0.34f
                    drawLine(
                        color = Color.White.copy(alpha = baseAlpha * fade),
                        start = Offset(x, midY - tickHalf),
                        end = Offset(x, midY + tickHalf),
                        strokeWidth = (if (isMajor) 1.5.dp else 1.dp).toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Fixed center indicator bar.
                val needleHalf = 11.dp.toPx()
                drawLine(
                    color = if (modified) palette.accent else Color.White,
                    start = Offset(cx, midY - needleHalf),
                    end = Offset(cx, midY + needleHalf),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

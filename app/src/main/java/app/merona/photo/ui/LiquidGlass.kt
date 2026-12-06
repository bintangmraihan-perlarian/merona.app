package app.merona.photo.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Shared backdrop GraphicsLayer captured from the content behind floating glass chrome.
 * Guards against self-recording recursion via [isRecording] and [hasRecorded].
 */
class GlassBackdropState(
    val layer: GraphicsLayer,
    var originInRoot: Offset = Offset.Zero,
    var isRecording: Boolean = false,
    var hasRecorded: Boolean = false,
)

val LocalGlassBackdrop = compositionLocalOf<GlassBackdropState?> { null }

/**
 * Wraps the background content of a screen (grid, photo, etc.) and records it into a
 * hardware [GraphicsLayer] so sibling floating [LiquidGlass] overlays can blur what sits
 * behind them.
 *
 * CRITICAL: `background` runs with `LocalGlassBackdrop = null` so no child inside the
 * recorded layer can ever draw the layer into itself while it is recording.
 */
@Composable
fun GlassBackdropHost(
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val state = remember(layer) { GlassBackdropState(layer) }

    Box(modifier = modifier) {
        CompositionLocalProvider(LocalGlassBackdrop provides null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .onGloballyPositioned { coords ->
                        state.originInRoot = coords.positionInRoot()
                    }
                    .drawWithContent {
                        state.isRecording = true
                        try {
                            layer.record {
                                this@drawWithContent.drawContent()
                            }
                            state.hasRecorded = true
                        } finally {
                            state.isRecording = false
                        }
                        drawLayer(layer)
                    },
                content = background,
            )
        }
        CompositionLocalProvider(LocalGlassBackdrop provides state) {
            overlay()
        }
    }
}

/**
 * AGSL Liquid Glass optical layer (Android 13+ / API 33+).
 * Pure SkSL/AGSL syntax (`float2`, `float3`, `float4`, `half4`).
 */
private const val LIQUID_GLASS_SURFACE_AGSL = """
    uniform float2 size;
    uniform float cornerRadius;
    uniform float4 baseTint;
    uniform float isDark;

    float sdRoundRect(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r);
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }

    half4 main(float2 fragCoord) {
        float2 halfSize = size * 0.5;
        float r = min(cornerRadius, min(halfSize.x, halfSize.y));
        float2 p = fragCoord - halfSize;
        float d = sdRoundRect(p, halfSize, r);

        if (d > 0.5) {
            return half4(0.0);
        }

        float inset = max(-d, 0.0);
        float bevelWidth = max(min(r * 0.65, 18.0), 8.0);
        float edgeFactor = clamp(1.0 - inset / bevelWidth, 0.0, 1.0);
        float fresnel = pow(edgeFactor, 2.3);

        float2 n = normalize(p / max(halfSize, float2(1.0)));

        float topSpec = clamp(dot(n, normalize(float2(-0.45, -0.89))) * 0.5 + 0.5, 0.0, 1.0);
        float botBounce = clamp(dot(n, normalize(float2(0.45, 0.89))) * 0.5 + 0.5, 0.0, 1.0);

        float specArc = pow(topSpec, 2.8) * fresnel;
        float bounceArc = pow(botBounce, 3.8) * fresnel * 0.45;

        float2 uv = fragCoord / max(size, float2(1.0));
        float dome = smoothstep(0.58, 0.0, uv.y) * (1.0 - edgeFactor * 0.35);

        float prismMask = smoothstep(0.52, 1.0, edgeFactor) * (1.0 - smoothstep(0.92, 1.0, edgeFactor));
        float3 prism = float3(
            0.09 * smoothstep(-0.2, 0.9, -n.x - n.y),
            0.06 * smoothstep(-0.3, 0.8, -n.y),
            0.12 * smoothstep(-0.2, 0.9, n.x - n.y)
        ) * prismMask * (isDark > 0.5 ? 1.0 : 0.65);

        float rimLine = (1.0 - smoothstep(0.0, 2.0, inset)) * (0.35 + 0.65 * pow(topSpec, 1.8));

        float3 bodyRgb = baseTint.rgb;
        float bodyAlpha = baseTint.a;

        float sheenStrength = isDark > 0.5 ? 0.14 : 0.24;
        float specStrength = isDark > 0.5 ? 0.44 : 0.55;
        float rimStrength = isDark > 0.5 ? 0.62 : 0.82;

        float3 rgb = bodyRgb
            + float3(dome * sheenStrength)
            + float3((specArc + bounceArc) * specStrength)
            + prism
            + float3(rimLine * rimStrength);

        float alpha = clamp(
            bodyAlpha + fresnel * (isDark > 0.5 ? 0.22 : 0.18) + rimLine * 0.38 + dome * 0.04,
            0.0,
            0.94
        );

        return half4(clamp(rgb, 0.0, 1.0) * alpha, alpha);
    }
"""

/**
 * Real frosted Liquid Glass surface:
 * 1. Samples and hardware-blurs the live [LocalGlassBackdrop] behind this panel (API 31+).
 * 2. Composites our optical AGSL lens bevel, Fresnel specular rim, and frosted tint on top.
 */
@Composable
fun LiquidGlass(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    shape: Shape = RoundedCornerShape(corner),
    tint: Color? = null,
    blurRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = MeronaColors
    val density = LocalDensity.current
    val cornerPx = with(density) { corner.toPx() }
    val backdrop = LocalGlassBackdrop.current
    var selfPosInRoot by remember { mutableStateOf(Offset.Zero) }

    val baseColor = tint ?: if (palette.isDark) Color(0x6616161C) else Color(0xB8FFFFFF)

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_GLASS_SURFACE_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    val shaderModifier = if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Modifier.drawBehind {
            if (size.width > 0f && size.height > 0f) {
                runCatching {
                    shader.setFloatUniform("size", size.width, size.height)
                    shader.setFloatUniform("cornerRadius", cornerPx)
                    shader.setFloatUniform("baseTint", baseColor.red, baseColor.green, baseColor.blue, baseColor.alpha)
                    shader.setFloatUniform("isDark", if (palette.isDark) 1f else 0f)
                    drawRect(brush = ShaderBrush(shader))
                }
            }
        }
    } else {
        Modifier
            .background(
                Brush.verticalGradient(
                    listOf(
                        baseColor.copy(alpha = (baseColor.alpha * 1.15f).coerceAtMost(0.95f)),
                        baseColor,
                        baseColor.copy(alpha = (baseColor.alpha * 0.88f)),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(palette.glassRimTop, palette.glassRimBottom),
                ),
                shape = shape,
            )
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                selfPosInRoot = coords.positionInRoot()
            }
            .clip(shape),
    ) {
        // Layer 1: Live frosted backdrop blur of whatever sits behind this glass panel.
        if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .blur(blurRadius, BlurredEdgeTreatment.Rectangle)
                    .drawBehind {
                        if (backdrop.hasRecorded && !backdrop.isRecording && !backdrop.layer.isReleased) {
                            runCatching {
                                val dx = backdrop.originInRoot.x - selfPosInRoot.x
                                val dy = backdrop.originInRoot.y - selfPosInRoot.y
                                withTransform({ translate(left = dx, top = dy) }) {
                                    drawLayer(backdrop.layer)
                                }
                            }
                        }
                    },
            )
        }

        // Layer 2: Optical Liquid Glass refraction, tint, Fresnel rim, and specular sheen.
        Box(modifier = Modifier.matchParentSize().then(shaderModifier))

        // Layer 3: Foreground content.
        Box(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/**
 * Consistent Liquid Glass modal dialog replacing opaque Material AlertDialogs.
 */
@Composable
fun LiquidGlassDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = MeronaColors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlass(
                modifier = Modifier.fillMaxWidth(),
                corner = 28.dp,
                tint = if (palette.isDark) Color(0xD916161C) else Color(0xEBFFFFFF),
                blurRadius = 26.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                ) {
                    Text(
                        text = title,
                        color = palette.text,
                        style = MeronaType.sectionTitle,
                    )
                    Spacer(Modifier.height(14.dp))
                    content()
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/**
 * Circular liquid-glass icon button meeting Android's 48dp touch-target minimum
 * while keeping a refined 44dp visual capsule.
 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    val iconTint = when {
        !enabled -> palette.subtle
        active -> palette.accent
        else -> palette.text
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlass(
            modifier = Modifier.size(size),
            corner = size / 2,
            shape = CircleShape,
            tint = if (active) palette.glassActivePill else null,
        ) {
            Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Compact liquid-glass status pill for transient feedback. */
@Composable
fun GlassToast(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    val palette = MeronaColors
    LiquidGlass(
        modifier = modifier,
        corner = 20.dp,
        shape = CircleShape,
        tint = if (palette.isDark) Color(0xCC16161B) else Color(0xEBFFFFFF),
    ) {
        Text(
            text = text,
            color = if (isError) palette.danger else palette.text,
            style = MeronaType.label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

/** Subtle pill badge for upcoming features ("Soon") or preset format tags. */
@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val palette = MeronaColors
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (accent) palette.accent.copy(alpha = 0.16f) else palette.surfaceRaised)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = if (accent) palette.accent else palette.muted,
            style = MeronaType.labelSmall,
        )
    }
}

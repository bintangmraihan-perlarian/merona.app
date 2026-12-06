package app.merona.photo.camera

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.TextureView
import uniffi.merona_core.EditParams
import kotlin.math.pow

/**
 * Hardware-accelerated 60/120 FPS live camera filter applied directly to TextureView
 * via Android RenderEffect (AGSL RuntimeShader on API 33+, ColorMatrix on API 31-32).
 *
 * Eliminates CPU getBitmap() readback and 480px downscaling completely, keeping
 * full native viewfinder sharpness and frame rate.
 */
object LiveFilterEffect {

    private const val AGSL_FILTER = """
        uniform shader input;
        uniform float exposure;
        uniform float contrast;
        uniform float highlights;
        uniform float shadows;
        uniform float whites;
        uniform float blacks;
        uniform float saturation;
        uniform float vibrance;
        uniform float temperature;
        uniform float tint;
        uniform float grayscale;
        uniform float shadowHue;
        uniform float shadowSat;
        uniform float midHue;
        uniform float midSat;
        uniform float highHue;
        uniform float highSat;

        vec3 hsv2rgb(vec3 c) {
            vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
            vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
            return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
        }

        half4 main(float2 coord) {
            half4 src = input.eval(coord);
            vec3 c = vec3(src.rgb);
            const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

            // Exposure
            c = clamp(c * exp2(exposure * 0.65), 0.0, 1.0);

            // Whites / Blacks & Shadows / Highlights
            c = c + vec3(whites * 0.16) - vec3(blacks * 0.16);
            float luma = dot(c, LUMA);
            float sMask = 1.0 - smoothstep(0.0, 0.6, luma);
            float hMask = smoothstep(0.4, 1.0, luma);
            c = c + vec3(shadows * 0.22 * sMask) - vec3(highlights * 0.22 * hMask);

            // Contrast
            c = (c - vec3(0.5)) * (1.0 + contrast) + vec3(0.5);

            // White balance
            c = c * vec3(1.0 + temperature * 0.22, 1.0 + tint * 0.15, 1.0 - temperature * 0.22);

            // Saturation & Vibrance
            float l2 = dot(c, LUMA);
            c = mix(vec3(l2), c, 1.0 + saturation);
            float mx = max(max(c.r, c.g), c.b);
            float mn = min(min(c.r, c.g), c.b);
            c = mix(vec3(dot(c, LUMA)), c, 1.0 + vibrance * (1.0 - (mx - mn)));

            // Black & White
            if (grayscale > 0.5) {
                float bw = dot(c, LUMA);
                c = vec3(bw);
            }

            // 3-way Color Grading
            float lg = dot(c, LUMA);
            float sg = 1.0 - smoothstep(0.0, 0.55, lg);
            float hg = smoothstep(0.45, 1.0, lg);
            float mg = clamp(1.0 - sg - hg, 0.0, 1.0);
            if (shadowSat > 0.005) {
                c = mix(c, hsv2rgb(vec3(shadowHue / 360.0, 1.0, 1.0)) * max(lg, 0.08), sg * shadowSat * 0.42);
            }
            if (midSat > 0.005) {
                c = mix(c, hsv2rgb(vec3(midHue / 360.0, 1.0, 1.0)) * max(lg, 0.08), mg * midSat * 0.42);
            }
            if (highSat > 0.005) {
                c = mix(c, hsv2rgb(vec3(highHue / 360.0, 1.0, 1.0)) * max(lg, 0.08), hg * highSat * 0.42);
            }

            return half4(clamp(c, 0.0, 1.0), src.a);
        }
    """

    fun applyTo(view: TextureView, params: EditParams?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (params == null) {
            view.setRenderEffect(null)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val shader = RuntimeShader(AGSL_FILTER)
                shader.setFloatUniform("exposure", params.exposure)
                shader.setFloatUniform("contrast", params.contrast)
                shader.setFloatUniform("highlights", params.highlights)
                shader.setFloatUniform("shadows", params.shadows)
                shader.setFloatUniform("whites", params.whites)
                shader.setFloatUniform("blacks", params.blacks)
                shader.setFloatUniform("saturation", params.saturation)
                shader.setFloatUniform("vibrance", params.vibrance)
                shader.setFloatUniform("temperature", params.temperature)
                shader.setFloatUniform("tint", params.tint)
                shader.setFloatUniform("grayscale", if (params.grayscale) 1f else 0f)
                shader.setFloatUniform("shadowHue", params.splitShadowHue)
                shader.setFloatUniform("shadowSat", params.splitShadowSaturation)
                shader.setFloatUniform("midHue", params.gradeMidtoneHue)
                shader.setFloatUniform("midSat", params.gradeMidtoneSaturation)
                shader.setFloatUniform("highHue", params.splitHighlightHue)
                shader.setFloatUniform("highSat", params.splitHighlightSaturation)
                view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "input"))
            }.onFailure {
                applyColorMatrixFallback(view, params)
            }
        } else {
            applyColorMatrixFallback(view, params)
        }
    }

    private fun applyColorMatrixFallback(view: TextureView, params: EditParams) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val cm = ColorMatrix()
        if (params.grayscale) {
            cm.setSaturation(0f)
        } else {
            cm.setSaturation((1f + params.saturation + params.vibrance * 0.5f).coerceIn(0f, 2.5f))
        }
        val expGain = 2f.pow(params.exposure * 0.5f)
        val cScale = (1f + params.contrast * 0.5f) * expGain
        val offset = 128f * (1f - cScale) + (params.whites - params.blacks) * 28f
        val rGain = cScale * (1f + params.temperature * 0.2f)
        val gGain = cScale * (1f + params.tint * 0.15f)
        val bGain = cScale * (1f - params.temperature * 0.2f)
        val tone = ColorMatrix(
            floatArrayOf(
                rGain, 0f, 0f, 0f, offset,
                0f, gGain, 0f, 0f, offset,
                0f, 0f, bGain, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        cm.postConcat(tone)
        view.setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)))
    }
}

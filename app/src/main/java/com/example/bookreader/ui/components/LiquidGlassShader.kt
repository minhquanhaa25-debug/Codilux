package com.example.bookreader.ui.components

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AGSL Fresnel specular bevel + subtle chromatic rim dispersion shader (API 34+).
 *
 * Strictly evaluates an edge-only band (`sd <= 0` near perimeter) with ZERO interior
 * UV displacement, keeping underlying labels, book titles, and popup menu text razor-sharp.
 */
private const val LIQUID_GLASS_RIM_AGSL = """
uniform float2 iResolution;
uniform float iCornerRadius;
uniform float iRimWidth;
uniform float iDarkMode;
uniform float iPulse;
uniform float iChromatic;
uniform float iContrastRim;

half4 main(float2 fragCoord) {
    float2 halfSize = 0.5 * iResolution;
    float2 p = fragCoord - halfSize;
    float r = clamp(iCornerRadius, 1.0, min(halfSize.x, halfSize.y));
    float2 inner = max(halfSize - float2(r), float2(0.0));
    float2 q = abs(p) - inner;
    float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;

    // Early out for interior & outside pixels.
    if (sd > 1.2 || sd < -(iRimWidth * 1.6 + 2.0)) {
        return half4(0.0);
    }

    float2 sp = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 grad = (q.x > 0.0 && q.y > 0.0)
        ? normalize(q) * sp
        : ((q.x > q.y) ? float2(sp.x, 0.0) : float2(0.0, sp.y));

    float insideMask = smoothstep(0.85, -0.45, sd);
    float distIn = max(0.0, -sd);

    // Crisp outer specular edge + soft inner Fresnel bevel.
    float crispEdge = exp(-abs(sd + 0.9) * 0.85) * insideMask;
    float bevelBand = smoothstep(iRimWidth, 0.0, distIn) * insideMask;

    // Directional Apple Books lighting: top-left key light + bottom-right rim bounce.
    float2 keyDir = normalize(float2(-0.65, -0.76));
    float2 bounceDir = normalize(float2(0.65, 0.76));
    float keyCatch = pow(clamp(dot(grad, keyDir), 0.0, 1.0), 1.35);
    float bounceCatch = pow(clamp(dot(grad, bounceDir), 0.0, 1.0), 1.60);
    float topBias = clamp(-grad.y * 0.5 + 0.5, 0.0, 1.0);

    // Subtle chromatic dispersion concentrated at curved corners / grazing angles.
    float cornerFactor = clamp(abs(grad.x * grad.y) * 2.2, 0.0, 1.0);
    float rBand = exp(-abs(sd + 0.45) * 1.35) * insideMask;
    float bBand = exp(-abs(sd + 1.45) * 1.35) * insideMask;
    float3 chromaRgb = float3(
        0.96 + 0.12 * rBand,
        0.98,
        0.95 + 0.16 * bBand
    );

    float pulseBoost = 1.0 + iPulse * 0.42;

    // Light mode: subtle dark micro-rim around bottom/sides so glass separates cleanly from #FFFFFF paper.
    float darkMicroAlpha = 0.0;
    if (iDarkMode < 0.5) {
        float bottomSide = clamp(0.38 + 0.62 * (1.0 - topBias), 0.0, 1.0);
        darkMicroAlpha = crispEdge * (0.05 * iContrastRim) * bottomSide;
    }

    // Specular white highlight strength. Giữ sàn cao để viền sáng liền mạch
    // quanh cả chu vi thay vì đứt quãng ở hai cạnh giữa.
    float baseSpec = mix(
        0.30 + 0.46 * keyCatch + 0.20 * bounceCatch,
        0.14 + 0.30 * keyCatch + 0.20 * bounceCatch,
        iDarkMode
    );
    float specAlpha = clamp(
        (crispEdge * baseSpec + bevelBand * (0.07 + 0.14 * keyCatch + 0.06 * bounceCatch)) * pulseBoost,
        0.0,
        mix(0.86, 0.62, iDarkMode)
    );

    // Subtle chromatic rim sheen on top of specular edge.
    float chromaStrength = clamp(cornerFactor * iChromatic * (0.28 + 0.25 * iPulse), 0.0, 0.55);
    float3 specRgb = mix(float3(1.0), chromaRgb, chromaStrength);

    // Composite specular over subtle dark micro-rim in premultiplied alpha.
    float4 darkPremul = float4(0.0, 0.0, 0.0, darkMicroAlpha);
    float4 specPremul = float4(specRgb * specAlpha, specAlpha);
    float4 outColor = specPremul + darkPremul * (1.0 - specPremul.a);
    return half4(outColor);
}
"""

/**
 * Reusable AGSL rim/bevel shader wrapper for Compose surfaces and `Popup` cards.
 * Keeps a per-instance [RuntimeShader] + [Paint] without allocating per frame.
 *
 * `RuntimeShader` chỉ tồn tại từ API 33, nên phần shader được tách hẳn sang
 * [RimShaderImpl] và chỉ khởi tạo khi máy hỗ trợ - máy cũ không bao giờ nạp
 * lớp chứa kiểu API mới.
 */
class LiquidGlassRimPainter internal constructor() {
    private val impl: RimShaderImpl? =
        if (Build.VERSION.SDK_INT >= 33) RimShaderImpl() else null

    fun draw(
        scope: DrawScope,
        cornerRadiusPx: Float,
        rimWidthPx: Float,
        dark: Boolean,
        pulse: Float = 0f,
        chromatic: Float = 0.72f,
        contrastRim: Float = 1f
    ) {
        impl?.draw(
            scope = scope,
            cornerRadiusPx = cornerRadiusPx,
            rimWidthPx = rimWidthPx,
            dark = dark,
            pulse = pulse,
            chromatic = chromatic,
            contrastRim = contrastRim
        )
    }
}

private class RimShaderImpl {
    private val shader = RuntimeShader(LIQUID_GLASS_RIM_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
        this.shader = this@RimShaderImpl.shader
    }

    fun draw(
        scope: DrawScope,
        cornerRadiusPx: Float,
        rimWidthPx: Float,
        dark: Boolean,
        pulse: Float,
        chromatic: Float,
        contrastRim: Float
    ) {
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 1f || h <= 1f) return

        shader.setFloatUniform("iResolution", w, h)
        shader.setFloatUniform("iCornerRadius", cornerRadiusPx)
        shader.setFloatUniform("iRimWidth", rimWidthPx.coerceAtLeast(1f))
        shader.setFloatUniform("iDarkMode", if (dark) 1f else 0f)
        shader.setFloatUniform("iPulse", pulse.coerceIn(0f, 1.35f))
        shader.setFloatUniform("iChromatic", chromatic.coerceIn(0f, 1f))
        shader.setFloatUniform("iContrastRim", contrastRim.coerceIn(0f, 1.5f))

        scope.drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
        }
    }
}

@Composable
fun rememberLiquidGlassRimPainter(): LiquidGlassRimPainter = remember {
    LiquidGlassRimPainter()
}

/**
 * Draws only the AGSL Fresnel specular bevel + subtle chromatic rim dispersion along
 * the border of a shape. Never distorts interior pixels or text.
 */
fun Modifier.liquidGlassRim(
    shape: Shape = CircleShape,
    dark: Boolean,
    cornerRadius: Dp? = null,
    rimWidth: Dp = 3.5.dp,
    pulse: Float = 0f,
    chromatic: Float = 0.72f,
    contrastRim: Float = 1f
): Modifier = composed {
    val painter = rememberLiquidGlassRimPainter()
    val density = LocalDensity.current
    val rimWidthPx = with(density) { rimWidth.toPx() }
    val explicitCornerPx = cornerRadius?.let { with(density) { it.toPx() } }

    drawWithContent {
        drawContent()
        val resolvedCornerPx = explicitCornerPx ?: resolveCornerRadiusPx(shape, size.width, size.height, density.density)
        painter.draw(
            scope = this,
            cornerRadiusPx = resolvedCornerPx,
            rimWidthPx = rimWidthPx,
            dark = dark,
            pulse = pulse,
            chromatic = chromatic,
            contrastRim = contrastRim
        )
    }
}

internal fun ContentDrawScope.drawLiquidGlassRimWithPainter(
    painter: LiquidGlassRimPainter,
    cornerRadiusPx: Float,
    rimWidthPx: Float,
    dark: Boolean,
    pulse: Float = 0f,
    chromatic: Float = 0.72f,
    contrastRim: Float = 1f
) {
    painter.draw(
        scope = this,
        cornerRadiusPx = cornerRadiusPx,
        rimWidthPx = rimWidthPx,
        dark = dark,
        pulse = pulse,
        chromatic = chromatic,
        contrastRim = contrastRim
    )
}

private fun resolveCornerRadiusPx(
    shape: Shape,
    widthPx: Float,
    heightPx: Float,
    density: Float
): Float {
    val maxR = minOf(widthPx, heightPx) * 0.5f
    return when (shape) {
        CircleShape -> maxR
        is RoundedCornerShape -> {
            val size = androidx.compose.ui.geometry.Size(widthPx, heightPx)
            val d = androidx.compose.ui.unit.Density(density)
            shape.topStart.toPx(size, d).coerceIn(0f, maxR)
        }
        else -> maxR * 0.35f
    }
}

/**
 * Optionally enables API 34+ cross-window blur behind a Compose `Popup` window when the
 * platform window compositor supports it. Safely no-ops if disallowed or unsupported.
 */
@Composable
fun ConfigurePopupGlassWindowBlur(blurRadiusPx: Int = 44) {
    val view = LocalView.current
    SideEffect {
        configurePopupWindowBlurInternal(view, blurRadiusPx)
    }
}

private fun configurePopupWindowBlurInternal(view: View, blurRadiusPx: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    runCatching {
        val wm = view.context.getSystemService(WindowManager::class.java) ?: return
        if (!wm.isCrossWindowBlurEnabled) return
        val root = view.rootView
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        val clamped = blurRadiusPx.coerceIn(0, 80)
        if (params.blurBehindRadius != clamped || (params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) == 0) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = clamped
            wm.updateViewLayout(root, params)
        }
    }
}

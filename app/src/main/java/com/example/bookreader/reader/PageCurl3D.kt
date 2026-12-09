package com.example.bookreader.reader

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PAGE_CURL_COMMIT_FRACTION = 0.22f
private const val PAGE_CURL_FLING_VELOCITY = 760f
private const val LONG_PRESS_MS = 420L

private val PageCurlSpringSpec = spring<Float>(
    dampingRatio = 0.86f,
    stiffness = 520f,
    visibilityThreshold = 0.0015f
)

private const val PAGE_CURL_3D_AGSL = """
uniform shader currentTex;
uniform shader underTex;
uniform float2 resolution;
uniform float2 startPos;
uniform float2 dragPos;
uniform float progress;
uniform float direction;
uniform float spineOnRight;
uniform float4 paperBackColor;
uniform float4 bgColor;
uniform float hasColorMatrix;
uniform float4x4 colorMatrix;
uniform float4 colorOffset;

const float PI = 3.14159265;

float2 toTexCoord(float2 p) {
    return (spineOnRight > 0.5) ? float2(resolution.x - p.x, p.y) : p;
}

float4 sampleTex(float useUnder, float2 p) {
    float2 tc = toTexCoord(p);
    half4 c = (useUnder > 0.5) ? underTex.eval(tc) : currentTex.eval(tc);
    if (c.a <= 0.001) {
        return float4(bgColor.rgb, 1.0);
    }
    float3 rgb = float3(c.rgb) / max(float(c.a), 0.001);
    if (hasColorMatrix > 0.5) {
        float4 t = colorMatrix * float4(rgb, 1.0) + colorOffset;
        rgb = clamp(t.rgb, 0.0, 1.0);
    }
    return float4(mix(bgColor.rgb, rgb, float(c.a)), 1.0);
}

float4 shadeBackside(float4 texSample, float lighting) {
    float luma = dot(paperBackColor.rgb, float3(0.299, 0.587, 0.114));
    float bleed = mix(0.09, 0.15, smoothstep(0.2, 0.8, luma));
    float3 paper = mix(paperBackColor.rgb, texSample.rgb, bleed);
    return float4(clamp(paper * lighting, 0.0, 1.0), 1.0);
}

float rectCoverage(float2 pt, float2 size) {
    float dx = min(pt.x, size.x - pt.x);
    float dy = min(pt.y, size.y - pt.y);
    return smoothstep(-0.75, 0.75, min(dx, dy));
}

half4 main(float2 fragCoord) {
    float W = max(resolution.x, 1.0);
    float H = max(resolution.y, 1.0);
    float2 pageSize = float2(W, H);

    float2 p = toTexCoord(fragCoord);
    float2 sp = toTexCoord(startPos);
    float2 dp = toTexCoord(dragPos);

    float isBackward = (direction > 0.0) ? 1.0 : 0.0;
    float t = (isBackward > 0.5) ? (1.0 - clamp(progress, 0.0, 1.0)) : clamp(progress, 0.0, 1.0);

    float frontIsUnder = isBackward;
    float backIsUnder = 1.0 - isBackward;

    if (t <= 0.0005) {
        return half4(sampleTex(frontIsUnder, p));
    }
    if (t >= 0.9995) {
        return half4(sampleTex(backIsUnder, p));
    }

    float sinT = sin(t * PI);
    float R = max(W * 0.14 * pow(sinT, 0.70), 1.5);

    float edgeBias = (sp.y / H - 0.5) * 0.28;
    float dragBias = (sp.y - dp.y) / (H * 0.95);
    float angle = clamp((edgeBias + dragBias) * (1.0 - 0.55 * t), -0.44, 0.44);
    float2 n = float2(cos(angle), sin(angle));

    float cornerPad = 0.5 * H * abs(sin(angle)) + 8.0;
    float startX = W + cornerPad;
    float endX = -R - cornerPad - 6.0;
    float fx = mix(startX, endX, t);
    float2 foldCenter = float2(fx, 0.5 * H);

    float d = dot(p - foldCenter, n);
    float spineAo = (1.0 - smoothstep(0.0, W * 0.085, p.x)) * 0.10 * sinT;

    if (d > R) {
        float4 under = sampleTex(backIsUnder, p);
        float shadowDist = d - R;
        float contactShadow = exp(-shadowDist / max(R * 0.28, 6.0)) * 0.40;
        float penumbraShadow = exp(-shadowDist / max(R * 2.30, 28.0)) * 0.22;
        float castShadow = clamp((contactShadow + penumbraShadow) * sinT, 0.0, 0.62);
        under.rgb *= (1.0 - max(castShadow, spineAo));
        return half4(under);
    }

    if (d >= 0.0) {
        float u = clamp(d / R, 0.0, 1.0);
        float asinU = asin(u);

        float4 under = sampleTex(backIsUnder, p);
        float cornerShadow = (1.0 - u) * 0.28 * sinT;
        under.rgb *= (1.0 - max(cornerShadow, spineAo));

        float sBot = R * asinU;
        float2 pBot = p + (sBot - d) * n;
        float botCov = rectCoverage(pBot, pageSize);
        float4 baseLayer = under;
        if (botCov > 0.001) {
            float4 texBot = sampleTex(frontIsUnder, pBot);
            float frontLight = (1.0 - 0.26 * pow(u, 1.35)) * (1.0 - spineAo * 0.5);
            texBot.rgb *= frontLight;
            baseLayer = mix(under, texBot, botCov);
        }

        float sTop = R * (PI - asinU);
        float2 pTop = p + (sTop - d) * n;
        float topCov = rectCoverage(pTop, pageSize);
        if (topCov > 0.001) {
            float4 texTop = sampleTex(frontIsUnder, pTop);
            float3 cylNormal = float3(u * n.x, u * n.y, sqrt(max(1.0 - u * u, 0.001)));
            float3 lightDir = normalize(float3(-0.32, -0.18, 0.93));
            float ndl = max(dot(cylNormal, lightDir), 0.0);
            float cylLight = 0.72 + 0.30 * ndl;
            float spec = pow(ndl, 14.0) * 0.20 * sinT + pow(ndl, 3.0) * 0.07 * sinT;
            float rim = smoothstep(0.85, 1.0, u) * 0.18 * sinT;
            float4 topColor = shadeBackside(texTop, cylLight);
            // Gờ sáng mảnh dọc sống lật: ánh sáng bắt đúng đỉnh hình trụ.
            float ridgeQ = (u - 0.94) / 0.06;
            float ridge = exp(-ridgeQ * ridgeQ) * 0.16 * sinT;
            topColor.rgb = clamp(topColor.rgb + float3(spec + rim + ridge), 0.0, 1.0);
            baseLayer = mix(baseLayer, topColor, topCov);
        }
        return half4(baseLayer);
    }

    // d < 0: peeled-back flap above uncurled front page
    float4 front = sampleTex(frontIsUnder, p);
    float sFlap = PI * R - d;
    float2 pFlap = p + (sFlap - d) * n;

    float2 outVec = max(max(-pFlap, pFlap - pageSize), float2(0.0));
    float overhangDist = length(outVec);
    float overhangShadowRange = max(R * 1.55, 18.0);
    float overhangFade = 1.0 - smoothstep(0.0, overhangShadowRange, overhangDist);
    float shadowMask = overhangFade * smoothstep(0.0, 0.07, t) * 0.26 * sinT;
    front.rgb *= (1.0 - max(shadowMask, spineAo));

    float flapCov = rectCoverage(pFlap, pageSize);
    if (flapCov > 0.001) {
        float4 texFlap = sampleTex(frontIsUnder, pFlap);
        float foldProximity = exp(d / max(R * 0.42, 6.0));
        float flapLight = 0.90 - 0.12 * foldProximity;
        float edgeDist = min(min(pFlap.x, W - pFlap.x), min(pFlap.y, H - pFlap.y));
        float edgeRim = smoothstep(6.0, 0.0, edgeDist) * 0.16;
        float4 flapColor = shadeBackside(texFlap, flapLight);
        flapColor.rgb = clamp(flapColor.rgb + float3(edgeRim), 0.0, 1.0);
        return half4(mix(front, flapColor, flapCov));
    }

    return half4(front);
}
"""

private class PageCurlShaderState {
    val shader = RuntimeShader(PAGE_CURL_3D_AGSL)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        this.shader = this@PageCurlShaderState.shader
    }
    val matrixA = Matrix()
    val matrixB = Matrix()
    val colorMatrix = android.graphics.ColorMatrix()
    val mat4Uniform = FloatArray(16)
    var fallbackBitmap: Bitmap? = null
    var fallbackColorArgb: Int = Int.MIN_VALUE

    private var cachedCurBmp: Bitmap? = null
    private var cachedCurW: Float = -1f
    private var cachedCurH: Float = -1f
    private var cachedCurZoom: Float = -1f
    private var cachedCurShader: BitmapShader? = null

    private var cachedUndBmp: Bitmap? = null
    private var cachedUndW: Float = -1f
    private var cachedUndH: Float = -1f
    private var cachedUndZoom: Float = -1f
    private var cachedUndShader: BitmapShader? = null

    fun ensureFallbackBitmap(argb: Int): Bitmap {
        val existing = fallbackBitmap
        if (existing != null && !existing.isRecycled && fallbackColorArgb == argb) {
            return existing
        }
        existing?.recycle()
        val bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(argb)
        fallbackBitmap = bmp
        fallbackColorArgb = argb
        return bmp
    }

    fun getCurrentShader(bitmap: Bitmap, w: Float, h: Float, zoom: Float): BitmapShader {
        val existing = cachedCurShader
        if (existing != null && cachedCurBmp === bitmap &&
            cachedCurW == w && cachedCurH == h && cachedCurZoom == zoom
        ) {
            return existing
        }
        val created = configureFittedBitmapShader(bitmap, w, h, zoom, matrixA)
        cachedCurBmp = bitmap
        cachedCurW = w
        cachedCurH = h
        cachedCurZoom = zoom
        cachedCurShader = created
        return created
    }

    fun getUnderShader(bitmap: Bitmap, w: Float, h: Float, zoom: Float): BitmapShader {
        val existing = cachedUndShader
        if (existing != null && cachedUndBmp === bitmap &&
            cachedUndW == w && cachedUndH == h && cachedUndZoom == zoom
        ) {
            return existing
        }
        val created = configureFittedBitmapShader(bitmap, w, h, zoom, matrixB)
        cachedUndBmp = bitmap
        cachedUndW = w
        cachedUndH = h
        cachedUndZoom = zoom
        cachedUndShader = created
        return created
    }

    fun release() {
        cachedCurShader = null
        cachedUndShader = null
        cachedCurBmp = null
        cachedUndBmp = null
        fallbackBitmap?.recycle()
        fallbackBitmap = null
    }
}

private fun configureFittedBitmapShader(
    bitmap: Bitmap,
    canvasW: Float,
    canvasH: Float,
    zoom: Float,
    matrix: Matrix
): BitmapShader {
    val bw = bitmap.width.toFloat().coerceAtLeast(1f)
    val bh = bitmap.height.toFloat().coerceAtLeast(1f)
    val scale = min(canvasW / bw, canvasH / bh) * zoom.coerceAtLeast(0.5f)
    val drawnW = bw * scale
    val drawnH = bh * scale
    val dx = (canvasW - drawnW) * 0.5f
    val dy = (canvasH - drawnH) * 0.5f
    matrix.reset()
    matrix.setScale(scale, scale)
    matrix.postTranslate(dx, dy)
    return BitmapShader(bitmap, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply {
        setLocalMatrix(matrix)
    }
}

/**
 * Bản lật trang nhẹ cho máy không có AGSL (API < 33): trượt-mờ chéo giữa
 * trang hiện tại và trang kế. Không shader, không cấp phát bitmap mới, chỉ
 * hai lệnh drawImage nên chạy được trên GPU yếu như Mali-T830.
 */
@Composable
private fun LitePageTurnOverlay(
    currentBitmap: ImageBitmap?,
    underBitmap: ImageBitmap?,
    progress: () -> Float,
    startPos: () -> Offset,
    dragPos: () -> Offset,
    backgroundColor: Color,
    modifier: Modifier,
    colorFilter: ColorFilter?
) {
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        drawRect(backgroundColor)
        val p = progress().coerceIn(0f, 1f)
        if (p <= 0f) return@Canvas
        // Hướng trượt lấy từ chuyển động ngón tay thật, không phụ thuộc quy ước
        // "direction" khác nhau giữa trình đọc EPUB và container PDF/truyện.
        val dx = dragPos().x - startPos().x
        val sign = if (dx <= 0f) -1f else 1f
        val travel = w * 0.22f * sign
        val dst = IntSize(w.roundToInt(), h.roundToInt())
        // Trang kế nằm yên bên dưới, vẽ đúng một lần (không alpha, không dịch):
        // rẻ hơn nữa so với crossfade và không bị bóng mờ hai lớp.
        underBitmap?.let {
            drawImage(image = it, dstSize = dst, colorFilter = colorFilter)
        }
        currentBitmap?.let {
            drawImage(
                image = it,
                dstOffset = IntOffset((p * travel).roundToInt(), 0),
                dstSize = dst,
                alpha = 1f - 0.35f * p,
                colorFilter = colorFilter
            )
        }
    }
}

/**
 * Stateless AGSL `RuntimeShader` 3D conical/cylindrical page curl overlay.
 *
 * Uses `Canvas` + `android.graphics.Paint` + `RuntimeShader.setInputShader(...)`
 * for dual-texture binding (`currentTex` & `underTex`) and optional `colorFilter`
 * preservation (avoiding white flashes on themed PDFs).
 *
 * Reusable directly by EPUB (`EpubReaderFragment`) and by [PageCurl3DContainer].
 */
@Composable
fun PageCurl3DShaderOverlay(
    currentBitmap: ImageBitmap?,
    underBitmap: ImageBitmap?,
    progress: () -> Float,
    startPos: () -> Offset,
    dragPos: () -> Offset,
    direction: Int,
    paperBackColor: Color,
    modifier: Modifier = Modifier,
    backgroundColor: Color = paperBackColor,
    rightToLeft: Boolean = false,
    colorFilter: ColorFilter? = null,
    zoom: Float = 1f
) {
    if (Build.VERSION.SDK_INT < 33) {
        // Máy không có AGSL: dùng bản lật nhẹ (trượt mờ) thay vì RuntimeShader.
        LitePageTurnOverlay(
            currentBitmap = currentBitmap,
            underBitmap = underBitmap,
            progress = progress,
            startPos = startPos,
            dragPos = dragPos,
            backgroundColor = backgroundColor,
            modifier = modifier,
            colorFilter = colorFilter
        )
        return
    }
    val state = remember { PageCurlShaderState() }
    androidx.compose.runtime.DisposableEffect(state) {
        onDispose { state.release() }
    }

    val currentAndroid = remember(currentBitmap) { currentBitmap?.asAndroidBitmap() }
    val underAndroid = remember(underBitmap) { underBitmap?.asAndroidBitmap() }

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val bgArgb = backgroundColor.toArgb()
        val curBmp = currentAndroid ?: state.ensureFallbackBitmap(bgArgb)
        val undBmp = underAndroid ?: state.ensureFallbackBitmap(bgArgb)

        val currentShader = state.getCurrentShader(curBmp, w, h, zoom)
        val underShader = state.getUnderShader(undBmp, w, h, zoom)

        val shader = state.shader
        shader.setInputShader("currentTex", currentShader)
        shader.setInputShader("underTex", underShader)
        shader.setFloatUniform("resolution", w, h)
        // Đọc state trong draw phase: kéo trang chỉ làm redraw, không recompose.
        val start = startPos()
        val drag = dragPos()
        shader.setFloatUniform("startPos", start.x, start.y)
        shader.setFloatUniform("dragPos", drag.x, drag.y)
        shader.setFloatUniform("progress", progress().coerceIn(0f, 1f))
        shader.setFloatUniform("direction", direction.toFloat())
        shader.setFloatUniform("spineOnRight", if (rightToLeft) 1f else 0f)
        shader.setFloatUniform(
            "paperBackColor",
            paperBackColor.red,
            paperBackColor.green,
            paperBackColor.blue,
            paperBackColor.alpha
        )
        shader.setFloatUniform(
            "bgColor",
            backgroundColor.red,
            backgroundColor.green,
            backgroundColor.blue,
            backgroundColor.alpha
        )

        val androidCf = colorFilter?.asAndroidColorFilter()
        if (androidCf is ColorMatrixColorFilter) {
            androidCf.getColorMatrix(state.colorMatrix)
            val m = state.colorMatrix.array
            val out = state.mat4Uniform
            // Row-major ColorMatrix -> column-major float4x4
            out[0] = m[0]; out[1] = m[5]; out[2] = m[10]; out[3] = m[15]
            out[4] = m[1]; out[5] = m[6]; out[6] = m[11]; out[7] = m[16]
            out[8] = m[2]; out[9] = m[7]; out[10] = m[12]; out[11] = m[17]
            out[12] = m[3]; out[13] = m[8]; out[14] = m[13]; out[15] = m[18]
            shader.setFloatUniform("hasColorMatrix", 1f)
            shader.setFloatUniform("colorMatrix", out)
            shader.setFloatUniform(
                "colorOffset",
                m[4] / 255f,
                m[9] / 255f,
                m[14] / 255f,
                m[19] / 255f
            )
            state.paint.colorFilter = null
        } else {
            shader.setFloatUniform("hasColorMatrix", 0f)
            shader.setFloatUniform("colorMatrix", state.mat4Uniform)
            shader.setFloatUniform("colorOffset", 0f, 0f, 0f, 0f)
            state.paint.colorFilter = androidCf
        }

        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, w, h, state.paint)
        }
    }
}

/**
 * Stateful 3D page-curl container for Bitmap-backed readers (PDF / Manga).
 *
 * - 1:1 finger tracking past `touchSlop` with `VelocityTracker`.
 * - Commits on `> 22%` travel or `> 800 px/s` directional fling (~300ms settle).
 * - Edge taps (`< 18%` left / `> 82%` right) trigger a smooth ~320ms 3D curl.
 * - Supports `rightToLeft` (Manga RTL), `colorFilter` (PDF paper themes), and `enabled`.
 */
@Composable
fun PageCurl3DContainer(
    current: ImageBitmap?,
    next: ImageBitmap?,
    previous: ImageBitmap?,
    canGoNext: Boolean,
    canGoBackward: Boolean,
    locked: Boolean,
    background: Color,
    colorFilter: ColorFilter?,
    cardZoom: Float,
    onTurn: (Int) -> Unit,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    chromeVisible: Boolean,
    modifier: Modifier = Modifier,
    rightToLeft: Boolean = false,
    paperBackColor: Color = background,
    enabled: Boolean = true
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val pageSound = remember { PageTurnSound(context) }
    DisposableEffect(pageSound) {
        onDispose { pageSound.release() }
    }
    var curlProgress by remember { mutableFloatStateOf(0f) }
    // +1 = next logical page, -1 = previous logical page, 0 = idle
    var turnDelta by remember { mutableIntStateOf(0) }
    var shaderDirection by remember { mutableIntStateOf(0) } // -1 forward in book, +1 backward in book
    var startPos by remember { mutableStateOf(Offset.Zero) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var animating by remember { mutableStateOf(false) }

    val latestLocked by rememberUpdatedState(locked)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestCanGoNext by rememberUpdatedState(canGoNext)
    val latestCanGoBackward by rememberUpdatedState(canGoBackward)
    val latestChromeVisible by rememberUpdatedState(chromeVisible)
    val latestRtl by rememberUpdatedState(rightToLeft)
    val latestOnTurn by rememberUpdatedState(onTurn)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val latestOnTap by rememberUpdatedState(onTap)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(background)
    ) {
        val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        fun settleCurl(
            targetProgress: Float,
            commit: Boolean,
            deltaToCommit: Int,
            initialVelocityPxPerSec: Float = 0f,
            archEdgeTap: Boolean = false
        ) {
            animating = true
            val normalizedVelocity = (initialVelocityPxPerSec / (width * 0.88f)).coerceIn(-5.5f, 5.5f)
            val tapStart = startPos
            val tapEndX = if (tapStart.x > width * 0.5f) width * 0.08f else width * 0.92f
            scope.launch {
                val anim = Animatable(curlProgress)
                anim.animateTo(
                    targetValue = targetProgress,
                    animationSpec = PageCurlSpringSpec,
                    initialVelocity = normalizedVelocity
                ) {
                    val v = value.coerceIn(0f, 1f)
                    curlProgress = v
                    if (archEdgeTap) {
                        val arcY = height * (0.62f - 0.14f * sin(v * Math.PI).toFloat())
                        dragPos = Offset(tapStart.x + (tapEndX - tapStart.x) * v, arcY)
                    }
                }
                if (commit && deltaToCommit != 0) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnTurn(deltaToCommit)
                }
                turnDelta = 0
                shaderDirection = 0
                curlProgress = 0f
                animating = false
            }
        }

        fun runEdgeTapTurn(logicalDelta: Int) {
            if (animating || !latestEnabled) return
            if (logicalDelta == 1 && !latestCanGoNext) return
            if (logicalDelta == -1 && !latestCanGoBackward) return
            val rtl = latestRtl
            val sDir = if (logicalDelta == 1) -1 else 1
            val fromRightSide = if (rtl) (sDir == 1) else (sDir == -1)
            val edgeX = if (fromRightSide) width * 0.92f else width * 0.08f
            val midY = height * 0.62f
            startPos = Offset(edgeX, midY)
            dragPos = startPos
            turnDelta = logicalDelta
            shaderDirection = sDir
            curlProgress = 0.01f
            pageSound.play(volume = 0.46f, rate = 1.03f)
            settleCurl(
                targetProgress = 1f,
                commit = true,
                deltaToCommit = logicalDelta,
                initialVelocityPxPerSec = width * 1.4f,
                archEdgeTap = true
            )
        }

        if (turnDelta != 0 && shaderDirection != 0) {
            val under = if (turnDelta == 1) next else previous
            PageCurl3DShaderOverlay(
                currentBitmap = current,
                underBitmap = under,
                progress = { curlProgress },
                startPos = { startPos },
                dragPos = { dragPos },
                direction = shaderDirection,
                paperBackColor = paperBackColor,
                backgroundColor = background,
                rightToLeft = rightToLeft,
                colorFilter = colorFilter,
                zoom = cardZoom
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(background),
                contentAlignment = Alignment.Center
            ) {
                if (current != null) {
                    Image(
                        bitmap = current,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = cardZoom
                                scaleY = cardZoom
                            },
                        contentScale = ContentScale.Fit,
                        colorFilter = colorFilter
                    )
                }
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(width, height, rightToLeft) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )
                        if (latestLocked || !latestEnabled) return@awaitEachGesture

                        // Leave bottom scrubber / chrome action buttons untouched when chrome is visible
                        val inBottomChrome = latestChromeVisible &&
                            down.position.y > size.height - 170.dp.toPx()
                        val inTopChrome = latestChromeVisible &&
                            down.position.y < 110.dp.toPx()
                        if (inBottomChrome || inTopChrome) return@awaitEachGesture

                        var dx = 0f
                        var dy = 0f
                        var dragging = false
                        var activeLogicalDelta = 0
                        var activeShaderDir = 0
                        var aborted = false
                        var longPressFired = false
                        val startedAt = down.uptimeMillis
                        var lastEventAt = startedAt
                        val pressAt = System.currentTimeMillis()
                        val tracker = VelocityTracker()

                        while (true) {
                            val event = withTimeoutOrNull(40L) {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                            if (event == null) {
                                if (!dragging && !aborted && !longPressFired && !animating &&
                                    abs(dx) <= viewConfiguration.touchSlop &&
                                    abs(dy) <= viewConfiguration.touchSlop &&
                                    System.currentTimeMillis() - pressAt >= LONG_PRESS_MS
                                ) {
                                    longPressFired = true
                                    latestOnLongPress()
                                }
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastEventAt = change.uptimeMillis
                            tracker.addPosition(change.uptimeMillis, change.position)
                            dx = change.position.x - down.position.x
                            dy = change.position.y - down.position.y

                            if (!dragging && !aborted && change.pressed && !animating) {
                                if (abs(dx) > viewConfiguration.touchSlop &&
                                    abs(dx) > abs(dy) * 1.3f
                                ) {
                                    val swipeLeft = dx < 0f
                                    val rtl = latestRtl
                                    // LTR: swipeLeft -> next (+1), swipeRight -> previous (-1)
                                    // RTL: swipeRight -> next (+1), swipeLeft -> previous (-1)
                                    val logicalDelta = if (rtl) {
                                        if (swipeLeft) -1 else 1
                                    } else {
                                        if (swipeLeft) 1 else -1
                                    }
                                    val allowed = if (logicalDelta == 1) {
                                        latestCanGoNext
                                    } else {
                                        latestCanGoBackward
                                    }
                                    if (allowed) {
                                        activeLogicalDelta = logicalDelta
                                        activeShaderDir = if (logicalDelta == 1) -1 else 1
                                        turnDelta = logicalDelta
                                        shaderDirection = activeShaderDir
                                        startPos = down.position
                                        dragPos = change.position
                                        dragging = true
                                        pageSound.play(volume = 0.50f, rate = 0.97f)
                                    } else {
                                        aborted = true
                                    }
                                }
                            }

                            if (dragging) {
                                change.consume()
                                dragPos = change.position
                                val travelPx = if (activeShaderDir == -1) {
                                    if (latestRtl) (change.position.x - startPos.x) else (startPos.x - change.position.x)
                                } else {
                                    if (latestRtl) (startPos.x - change.position.x) else (change.position.x - startPos.x)
                                }
                                curlProgress = (travelPx / (width * 0.88f)).coerceIn(0f, 1f)
                            }

                            if (!change.pressed) break
                        }

                        if (dragging) {
                            val releaseVelocityX = tracker.calculateVelocity().x
                            val directionalVelocity = if (activeShaderDir == -1) {
                                if (latestRtl) releaseVelocityX else -releaseVelocityX
                            } else {
                                if (latestRtl) -releaseVelocityX else releaseVelocityX
                            }
                            val commit = when {
                                directionalVelocity > PAGE_CURL_FLING_VELOCITY -> true
                                directionalVelocity < -PAGE_CURL_FLING_VELOCITY -> false
                                else -> curlProgress > PAGE_CURL_COMMIT_FRACTION
                            }
                            settleCurl(
                                targetProgress = if (commit) 1f else 0f,
                                commit = commit,
                                deltaToCommit = activeLogicalDelta,
                                initialVelocityPxPerSec = directionalVelocity
                            )
                        } else if (!aborted && !longPressFired &&
                            abs(dx) < viewConfiguration.touchSlop &&
                            abs(dy) < viewConfiguration.touchSlop &&
                            lastEventAt - startedAt < 400
                        ) {
                            val tapLeft = down.position.x < size.width * 0.18f
                            val tapRight = down.position.x > size.width * 0.82f
                            val rtl = latestRtl
                            val edgeDelta = when {
                                tapLeft -> if (rtl) 1 else -1
                                tapRight -> if (rtl) -1 else 1
                                else -> 0
                            }
                            if (edgeDelta == 1 && latestCanGoNext) {
                                runEdgeTapTurn(1)
                            } else if (edgeDelta == -1 && latestCanGoBackward) {
                                runEdgeTapTurn(-1)
                            } else {
                                latestOnTap()
                            }
                        }
                    }
                }
        )
    }
}

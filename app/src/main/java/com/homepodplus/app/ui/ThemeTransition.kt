package com.homepodplus.app.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.PixelCopy
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.RequiresApi
import com.homepodplus.app.UiStyle
import kotlin.math.hypot
import kotlin.math.max

/** 手指最后按下的位置（窗口坐标），新主题从这里扩散开。由 MainActivity 更新。 */
object LastTouch {
    var point: PointF? = null
}

/**
 * 切换风格或深浅色时，让新界面从点按处扩散开，盖掉旧画面：
 * Material 是圆形揭开；液态玻璃是一滴水铺开，边缘折射旧画面。[fade] 为真时改为整屏渐变。
 *
 * 逐项渐变颜色会让整个界面每帧都重组，所以先截下当前画面盖在上面，再在它下面一次换好新主题。
 * [settleMs] 是新主题就绪至少需要的时间，期间一直显示旧画面。
 */
fun revealTheme(context: Context, style: UiStyle, settleMs: Long = 50, fade: Boolean = false, change: () -> Unit) {
    val window = context.findActivity()?.window
    val decor = window?.decorView
    if (decor == null || decor.width == 0 || decor.height == 0 || !ValueAnimator.areAnimatorsEnabled()) return change()
    val origin = LastTouch.point ?: PointF(decor.width / 2f, decor.height / 2f)
    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val done = PixelCopy.OnPixelCopyFinishedListener { result ->
        if (result == PixelCopy.SUCCESS && decor.isAttachedToWindow) {
            val density = decor.resources.displayMetrics.density
            val old = when {
                fade -> FadeReveal(bitmap, origin)
                style == UiStyle.MATERIAL -> CircleReveal(bitmap, origin)
                Build.VERSION.SDK_INT >= 33 -> DropletReveal(bitmap, origin, density)
                else -> FadeReveal(bitmap, origin)
            }
            old.setBounds(0, 0, decor.width, decor.height)
            decor.overlay.add(old)
            change()
            whenSmooth(settleMs) { play(decor, old, if (fade) 450L else if (style == UiStyle.MATERIAL) 500L else 700L) }
        } else change()
    }
    try {
        PixelCopy.request(window, bitmap, done, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        // 窗口还没有可用的画面
        change()
    }
}

private fun play(decor: View, old: OldScreen, ms: Long) {
    ValueAnimator.ofFloat(0f, 1f).apply {
        duration = ms
        interpolator = old.easing
        addUpdateListener {
            old.progress = it.animatedValue as Float
            old.invalidateSelf()
            decor.invalidate()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = decor.overlay.remove(old)
        })
        start()
    }
}

/** 重建整个界面会卡住几帧；等帧率恢复再开始，否则动画会被跳过去。 */
private fun whenSmooth(minMs: Long, action: () -> Unit) {
    val start = SystemClock.uptimeMillis()
    val choreographer = Choreographer.getInstance()
    var last = 0L
    var smooth = 0
    choreographer.postFrameCallback(object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            smooth = if (last != 0L && now - last < 30_000_000L) smooth + 1 else 0
            last = now
            val waited = SystemClock.uptimeMillis() - start
            if ((waited >= minMs && smooth >= 2) || waited > 800) action() else choreographer.postFrameCallback(this)
        }
    })
}

/** 盖在新界面上的旧画面，[progress] 到 1 时完全消失。 */
private abstract class OldScreen(protected val bitmap: Bitmap, protected val origin: PointF) : Drawable() {
    var progress = 0f
    abstract val easing: PathInterpolator

    /** 圆要扩大到这么大才能盖住最远的角。 */
    protected val reach = hypot(
        max(origin.x, bitmap.width - origin.x),
        max(origin.y, bitmap.height - origin.y)
    )

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private class CircleReveal(bitmap: Bitmap, origin: PointF) : OldScreen(bitmap, origin) {
    override val easing = PathInterpolator(0.3f, 0f, 0.1f, 1f)
    private val hole = Path()

    override fun draw(canvas: Canvas) {
        hole.rewind()
        hole.addCircle(origin.x, origin.y, reach * progress, Path.Direction.CW)
        canvas.save()
        canvas.clipOutPath(hole)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        canvas.restore()
    }
}

/** 整屏渐变；旧系统不支持自定义着色器时也用它。 */
private class FadeReveal(bitmap: Bitmap, origin: PointF) : OldScreen(bitmap, origin) {
    override val easing = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        paint.alpha = (255 * (1f - progress)).toInt()
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
    }
}

@RequiresApi(33)
private class DropletReveal(bitmap: Bitmap, origin: PointF, density: Float) : OldScreen(bitmap, origin) {
    override val easing = PathInterpolator(0.35f, 0f, 0.15f, 1f)
    private val band = 44f * density
    private val shader = RuntimeShader(DROPLET).apply {
        setInputShader("image", BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        setFloatUniform("center", origin.x, origin.y)
        setFloatUniform("feather", 1.5f * density)
    }
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        val radius = reach * progress
        shader.setFloatUniform("radius", radius)
        // 刚开始水滴很小，边缘也要相应地窄
        shader.setFloatUniform("band", band * (radius / (band * 2)).coerceIn(0.02f, 1f))
        paint.shader = shader
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
    }
}

/** 圆内透明，露出新界面；圆外紧贴边缘的一圈像水滴边缘那样折射旧画面，并带高光和轻微色散。 */
private const val DROPLET = """
uniform shader image;
uniform float2 center;
uniform float radius;
uniform float band;
uniform float feather;

half4 main(float2 p) {
    float2 d = p - center;
    float r = length(d);
    float x = r - radius;
    if (x <= 0.0) return half4(0.0);
    if (x >= band) return image.eval(p);
    float2 n = d / max(r, 1.0);
    float t = 1.0 - x / band;
    float bend = t * t * band;
    half4 c = image.eval(p - n * bend);
    c.r = image.eval(p - n * bend * 0.9).r;
    c.b = image.eval(p - n * bend * 1.1).b;
    float facing = 0.35 + 0.65 * abs(dot(n, float2(-0.7071, -0.7071)));
    half3 rgb = mix(c.rgb, half3(1.0), half(0.55 * pow(t, 8.0) * facing));
    float a = smoothstep(0.0, feather, x);
    return half4(rgb * half(a), half(a));
}
"""

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

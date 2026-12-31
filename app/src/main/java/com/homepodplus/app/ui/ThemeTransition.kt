package com.homepodplus.app.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy

private const val FADE_MS = 300L

/**
 * 切换配色时让旧画面淡出。逐项渐变颜色会让整个界面每帧都重组，
 * 所以先截下当前画面盖在上面，再在它下面一次换好新主题。
 *
 * [settleMs] 是新主题就绪所需的时间，期间一直显示旧画面。
 */
fun crossfadeTheme(context: Context, settleMs: Long = 50, change: () -> Unit) {
    val window = context.findActivity()?.window
    val decor = window?.decorView
    if (decor == null || decor.width == 0 || decor.height == 0) return change()
    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val done = PixelCopy.OnPixelCopyFinishedListener { result ->
        if (result == PixelCopy.SUCCESS && decor.isAttachedToWindow) {
            val old = BitmapDrawable(decor.resources, bitmap).apply { setBounds(0, 0, decor.width, decor.height) }
            decor.overlay.add(old)
            ValueAnimator.ofInt(255, 0).apply {
                duration = FADE_MS
                startDelay = settleMs
                addUpdateListener { old.alpha = it.animatedValue as Int }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = decor.overlay.remove(old)
                })
                start()
            }
        }
        change()
    }
    try {
        PixelCopy.request(window, bitmap, done, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        // 窗口还没有可用的画面
        change()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

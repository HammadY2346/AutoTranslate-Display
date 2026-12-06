package com.autotranslate.display.accessibility

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Draws non-touchable, non-focusable translated labels directly over CJK screen nodes
 * using TYPE_ACCESSIBILITY_OVERLAY.
 */
class OverlayRenderer(private val context: Context) {

    data class OverlayItem(val bounds: Rect, val translatedText: String)

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootContainer: FrameLayout? = null

    fun render(items: List<OverlayItem>, alpha: Int) {
        clear()
        if (items.isEmpty()) return

        val metrics = context.resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val statusBarOffset = getStatusBarHeight()

        val container = FrameLayout(context).apply {
            isClickable = false
            isFocusable = false
        }

        val clampedAlpha = alpha.coerceIn(80, 255)
        val bgColor = Color.argb(clampedAlpha, 18, 22, 29)
        val borderColor = Color.argb(120, 96, 165, 250)

        for (item in items) {
            val rect = item.bounds
            if (rect.width() < 24 || rect.height() < 18) continue
            if (rect.right <= 0 || rect.bottom <= 0 || rect.left >= screenW || rect.top >= screenH) continue

            val left = rect.left.coerceAtLeast(0)
            val top = (rect.top - statusBarOffset).coerceAtLeast(0)
            val width = rect.width().coerceAtMost(screenW - left)
            val height = rect.height().coerceAtMost(screenH - top)
            if (width < 24 || height < 18) continue

            val tv = TextView(context).apply {
                text = item.translatedText
                setTextColor(Color.WHITE)
                setPadding(8, 2, 8, 2)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                ellipsize = TextUtils.TruncateAt.END
                maxLines = if (height > 90) 4 else if (height > 54) 2 else 1

                val spSize = when {
                    height >= 90 -> 13f
                    height >= 50 -> 11.5f
                    else -> 10f
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize)

                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = 8f
                    setStroke(1, borderColor)
                }
            }

            val lp = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = left
                topMargin = top
            }
            tv.maxHeight = (height * 1.35f).toInt().coerceAtLeast(height)
            container.addView(tv, lp)
        }

        if (container.childCount == 0) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY
            },
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        try {
            windowManager.addView(container, params)
            rootContainer = container
        } catch (_: Exception) {
        }
    }

    fun clear() {
        val current = rootContainer ?: return
        rootContainer = null
        try {
            windowManager.removeViewImmediate(current)
        } catch (_: Exception) {
        }
    }

    private fun getStatusBarHeight(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
    }
}

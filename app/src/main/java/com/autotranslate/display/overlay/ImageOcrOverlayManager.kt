package com.autotranslate.display.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.autotranslate.display.ocr.ScreenOcrTranslator

/**
 * Displays translated English cards directly over detected Chinese text in screen images/screenshots.
 * Tapping any card copies its English text; a bottom pill button closes the overlay.
 */
class ImageOcrOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: FrameLayout? = null

    fun show(blocks: List<ScreenOcrTranslator.OcrOverlayBlock>) {
        dismiss()
        if (blocks.isEmpty()) return

        val metrics = context.resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.argb(45, 0, 0, 0))
        }

        val cardBgColor = Color.argb(232, 16, 22, 32)
        val borderColor = Color.argb(200, 59, 130, 246)

        for (block in blocks) {
            val rect = block.bounds
            if (rect.width() < 20 || rect.height() < 14) continue

            val left = rect.left.coerceIn(0, (screenW - 80).coerceAtLeast(0))
            val top = rect.top.coerceIn(0, (screenH - 60).coerceAtLeast(0))
            val width = rect.width().coerceAtLeast(160).coerceAtMost(screenW - left)

            val tv = TextView(context).apply {
                text = block.translatedText
                setTextColor(Color.WHITE)
                setPadding(12, 6, 12, 6)
                val spSize = when {
                    rect.height() >= 95 -> 13f
                    rect.height() >= 55 -> 11.5f
                    else -> 10.5f
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize)
                background = GradientDrawable().apply {
                    setColor(cardBgColor)
                    cornerRadius = 12f
                    setStroke(2, borderColor)
                }
                setOnClickListener {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OCR Translation", block.translatedText))
                    Toast.makeText(context, "Copied image text", Toast.LENGTH_SHORT).show()
                }
            }

            val lp = FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = left
                topMargin = top
            }
            root.addView(tv, lp)
        }

        // Bottom control bar to dismiss
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 14, 24, 14)
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 20, 27, 40))
                cornerRadius = 40f
                setStroke(2, Color.argb(200, 34, 197, 94))
            }
        }

        val infoText = TextView(context).apply {
            text = "${blocks.size} image text blocks (tap box to copy)"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 20, 0)
        }

        val closeBtn = Button(context).apply {
            text = "Close Overlay"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(24, 8, 24, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EF4444"))
                cornerRadius = 24f
            }
            setOnClickListener { dismiss() }
        }

        bottomBar.addView(infoText)
        bottomBar.addView(closeBtn)

        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 96
        }
        root.addView(bottomBar, barLp)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Settings.canDrawOverlays(context)) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(root, params)
            rootView = root
        } catch (e: Exception) {
            Toast.makeText(context, "Overlay error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun dismiss() {
        val current = rootView ?: return
        rootView = null
        try {
            windowManager.removeViewImmediate(current)
        } catch (_: Exception) {
        }
    }
}

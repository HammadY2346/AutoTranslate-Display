package com.autotranslate.display.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.autotranslate.display.R
import com.autotranslate.display.accessibility.ScreenTranslateAccessibilityService
import com.autotranslate.display.ocr.ScreenOcrTranslator
import com.autotranslate.display.search.SmartChineseSearchEngine
import com.autotranslate.display.ui.MainActivity
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Draggable over-screen floating assistant bubble providing:
 * 1. Smart Chinese Search helper (English prompt -> idiomatic CoolApk/BBS Chinese queries + Auto-Fill)
 * 2. 1-Tap Live Screen Image OCR translation overlay
 */
class FloatingAssistService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var ocrOverlay: ImageOcrOverlayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: LinearLayout? = null
    private var resultsContainer: LinearLayout? = null
    private var searchInput: EditText? = null
    private var statusText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ocrOverlay = ImageOcrOverlayManager(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant 'Display over other apps' permission first", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        showBubble()
        return START_STICKY
    }

    private fun startForegroundSafely() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isRunning = true
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        if (bubbleView != null) return

        val bubble = TextView(this).apply {
            text = "译 • Assist"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(24, 16, 24, 16)
            gravity = Gravity.CENTER
            elevation = 10f
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 30, 58, 138))
                cornerRadius = 48f
                setStroke(2, Color.parseColor("#60A5FA"))
            }
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 420
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try {
                        windowManager.updateViewLayout(bubble, params)
                    } catch (_: Exception) {
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        togglePanel()
                    } else {
                        val screenW = resources.displayMetrics.widthPixels
                        params.x = if (params.x + bubble.width / 2 < screenW / 2) 16 else (screenW - bubble.width - 16).coerceAtLeast(16)
                        try {
                            windowManager.updateViewLayout(bubble, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }

                else -> false
            }
        }

        try {
            windowManager.addView(bubble, params)
            bubbleView = bubble
            bubbleParams = params
        } catch (_: Exception) {
        }
    }

    private fun togglePanel() {
        if (panelView != null) {
            hidePanel()
        } else {
            showPanel()
        }
    }

    private fun showPanel() {
        if (panelView != null) return

        val screenW = resources.displayMetrics.widthPixels
        val panelWidth = (screenW * 0.92f).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 22)
            background = GradientDrawable().apply {
                setColor(Color.argb(246, 15, 20, 28))
                cornerRadius = 28f
                setStroke(2, Color.parseColor("#3B82F6"))
            }
        }

        // Header Row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "Smart Chinese Search & OCR"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val ocrBtn = Button(this).apply {
            text = "Scan Images"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(18, 6, 18, 6)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#16A34A"))
                cornerRadius = 20f
            }
            setOnClickListener { triggerScreenOcr() }
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(18, 4, 18, 4)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { hidePanel() }
        }

        header.addView(title)
        header.addView(ocrBtn)
        header.addView(closeBtn)
        root.addView(header)

        // Input Row
        val input = EditText(this).apply {
            hint = "Describe in English (e.g. redmagic 10 pro custom rom wifi fix)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(20, 16, 20, 16)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = 18f
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    runSmartSearch()
                    true
                } else {
                    false
                }
            }
        }
        val inputLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 14 }
        root.addView(input, inputLp)
        searchInput = input

        val genBtn = Button(this).apply {
            text = "Generate Chinese Forum Queries"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2563EB"))
                cornerRadius = 18f
            }
            setOnClickListener { runSmartSearch() }
        }
        val genLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 10 }
        root.addView(genBtn, genLp)

        val status = TextView(this).apply {
            text = "Converts English into real CoolApk / BBS Chinese keywords."
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(4, 10, 4, 6)
        }
        root.addView(status)
        statusText = status

        val scroll = ScrollView(this)
        val scrollLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.34f).toInt()
        ).apply { topMargin = 4 }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(container)
        root.addView(scroll, scrollLp)
        resultsContainer = container

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 140
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        try {
            windowManager.addView(root, params)
            panelView = root
        } catch (_: Exception) {
        }
    }

    private fun hidePanel() {
        val current = panelView ?: return
        panelView = null
        resultsContainer = null
        searchInput = null
        statusText = null
        try {
            windowManager.removeViewImmediate(current)
        } catch (_: Exception) {
        }
    }

    private fun runSmartSearch() {
        val query = searchInput?.text?.toString().orEmpty().trim()
        if (query.isEmpty()) return
        statusText?.text = "Generating Chinese search queries..."
        resultsContainer?.removeAllViews()

        worker.execute {
            val suggestions = SmartChineseSearchEngine.suggestQueries(applicationContext, query)
            mainHandler.post {
                val container = resultsContainer ?: return@post
                container.removeAllViews()
                if (suggestions.isEmpty()) {
                    statusText?.text = "No suggestions generated — check internet or try shorter terms."
                    return@post
                }
                statusText?.text = "Tap Auto-Fill into search bar or Copy:"
                for (item in suggestions) {
                    container.addView(buildSuggestionCard(item))
                }
            }
        }
    }

    private fun buildSuggestionCard(item: SmartChineseSearchEngine.SearchSuggestion): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#182232"))
                cornerRadius = 16f
                setStroke(1, Color.parseColor("#334155"))
            }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 10 }
        card.layoutParams = lp

        val badgeTv = TextView(this).apply {
            text = "${item.badge} • ${item.englishExplanation}"
            setTextColor(Color.parseColor("#60A5FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }

        val zhTv = TextView(this).apply {
            text = item.chineseQuery
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setPadding(0, 4, 0, 8)
            setTextIsSelectable(true)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val fillBtn = Button(this).apply {
            text = "Auto-Fill Search"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(16, 4, 16, 4)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22C55E"))
                cornerRadius = 14f
            }
            setOnClickListener {
                copyToClipboard(item.chineseQuery)
                hidePanel()
                mainHandler.postDelayed({
                    val filled = ScreenTranslateAccessibilityService.activeInstance
                        ?.fillActiveInputText(item.chineseQuery) == true
                    val msg = if (filled) {
                        "Filled: ${item.chineseQuery}"
                    } else {
                        "Copied '${item.chineseQuery}' — tap search box & paste"
                    }
                    Toast.makeText(this@FloatingAssistService, msg, Toast.LENGTH_SHORT).show()
                }, 160L)
            }
        }

        val copyBtn = Button(this).apply {
            text = "Copy"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(16, 4, 16, 4)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#334155"))
                cornerRadius = 14f
            }
            setOnClickListener {
                copyToClipboard(item.chineseQuery)
                hidePanel()
                Toast.makeText(this@FloatingAssistService, "Copied: ${item.chineseQuery}", Toast.LENGTH_SHORT).show()
            }
        }

        val copyLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = 12 }

        btnRow.addView(fillBtn)
        btnRow.addView(copyBtn, copyLp)

        card.addView(badgeTv)
        card.addView(zhTv)
        card.addView(btnRow)
        return card
    }

    private fun triggerScreenOcr() {
        hidePanel()
        ocrOverlay.dismiss()
        bubbleView?.visibility = View.GONE
        Toast.makeText(this, "Scanning screen images...", Toast.LENGTH_SHORT).show()

        mainHandler.postDelayed({
            ScreenOcrTranslator.captureAndTranslateScreen(this) { blocks, error ->
                bubbleView?.visibility = View.VISIBLE
                if (blocks.isNotEmpty()) {
                    ocrOverlay.show(blocks)
                } else {
                    Toast.makeText(
                        this,
                        error ?: "No Chinese image text found",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }, 160L)
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Chinese Search", text))
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingAssistService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_translate)
            .setContentTitle("AutoTranslate Assist Bubble Active")
            .setContentText("Tap floating '译 • Assist' pill for Image OCR & Smart Chinese Search")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AutoTranslate Floating Assist",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Floating bubble for Smart Chinese Search and Image OCR"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        hidePanel()
        ocrOverlay.dismiss()
        bubbleView?.let {
            try {
                windowManager.removeViewImmediate(it)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.autotranslate.display.ACTION_STOP_FLOATING_ASSIST"
        private const val CHANNEL_ID = "autotranslate_assist_channel"
        private const val NOTIFICATION_ID = 1043

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}

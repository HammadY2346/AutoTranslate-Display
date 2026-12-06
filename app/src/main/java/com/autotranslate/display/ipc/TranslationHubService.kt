package com.autotranslate.display.ipc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.autotranslate.display.R
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.engine.TranslationRepository
import com.autotranslate.display.ui.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground Service hosting a localhost loopback TCP JSON bridge on 127.0.0.1.
 * Bypasses Android 11+ package visibility blocks and cleartextTraffic restrictions in hooked apps.
 */
class TranslationHubService : Service() {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE -> {
                val prefs = PrefsManager(this)
                prefs.isEnabled = !prefs.isEnabled
                updateNotification()
                return START_STICKY
            }
        }

        startForegroundSafely()
        startBridgeServer()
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

    private fun startBridgeServer() {
        if (running.getAndSet(true)) return
        val prefs = PrefsManager(this)
        val port = prefs.bridgePort
        workerPool = Executors.newCachedThreadPool()

        acceptThread = Thread {
            try {
                val socket = ServerSocket(port, 32, InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                while (running.get() && !socket.isClosed) {
                    val client = socket.accept()
                    workerPool?.execute { handleClient(client) }
                }
            } catch (_: Exception) {
                // Socket closed on shutdown or port busy
            }
        }.apply {
            name = "TranslationHubAccept"
            isDaemon = true
            start()
        }
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            try {
                sock.soTimeout = 10000
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8))
                val line = reader.readLine() ?: return
                val req = JSONObject(line)
                val arr = req.optJSONArray("texts") ?: JSONArray()
                val texts = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "")
                    if (s.isNotEmpty()) texts.add(s)
                }

                val repo = TranslationRepository.getInstance(applicationContext)
                val map = repo.translateBatch(texts)
                val translationsJson = JSONObject()
                for ((k, v) in map) {
                    translationsJson.put(k, v)
                }
                val resp = JSONObject().put("translations", translationsJson).toString()
                writer.write(resp)
                writer.newLine()
                writer.flush()
            } catch (_: Exception) {
                // Ignore client disconnect or malformed frame
            }
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val prefs = PrefsManager(this)
        val stateLabel = if (prefs.isEnabled) "Active" else "Paused"
        val toggleLabel = if (prefs.isEnabled) "Pause" else "Resume"

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TranslationHubService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TranslationHubService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_translate)
            .setContentTitle("AutoTranslate Hub ($stateLabel)")
            .setContentText("Engine: ${prefs.engineType} • Loopback 127.0.0.1:${prefs.bridgePort}")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AutoTranslate Translation Hub",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background translation bridge for LSPosed hooks"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        running.set(false)
        isRunning = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        workerPool?.shutdownNow()
        workerPool = null
        acceptThread = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_TOGGLE = "com.autotranslate.display.ACTION_TOGGLE_HUB"
        const val ACTION_STOP = "com.autotranslate.display.ACTION_STOP_HUB"
        private const val CHANNEL_ID = "autotranslate_hub_channel"
        private const val NOTIFICATION_ID = 1042

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}

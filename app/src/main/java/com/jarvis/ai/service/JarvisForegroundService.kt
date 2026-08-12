package com.jarvis.ai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import com.jarvis.ai.MainActivity
import com.jarvis.ai.R
import com.jarvis.ai.core.Jarvis
import com.jarvis.ai.core.Orchestrator
import com.jarvis.ai.voice.VoiceManager
import com.jarvis.ai.wake.WakeWordManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Service persistant : garde Jarvis actif, affiche la bulle flottante,
 * écoute le mot d'activation « Jarvis » (mains-libres), capture la commande,
 * et la route vers l'orchestrateur (réponse / web / tâche multi-étapes).
 */
class JarvisForegroundService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var voice: VoiceManager
    private var wake: WakeWordManager? = null
    private var bubble: View? = null
    private var bubbleIcon: ImageView? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var capturing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        voice = VoiceManager(this).apply {
            onStateChange = { listening -> bubbleIcon?.alpha = if (listening) 1f else 0.82f }
            onResult = { text -> processCommand(text) }
            onNoResult = { main.post { endCapture() } }
        }

        startForeground(NOTIF_ID, buildNotification())
        addBubble()

        scope.launch(Dispatchers.IO) { Jarvis.executor.appScanner.scan() }

        // Mot d'activation "Jarvis" (si le modèle Vosk est présent dans assets/model-fr)
        wake = WakeWordManager(this) { main.post { startCommandCapture() } }.also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    // ---- Cycle d'une commande ----

    private fun startCommandCapture() {
        if (capturing) return
        capturing = true
        wake?.pauseListening()
        Jarvis.speak("Oui ?")
        // Petit délai pour laisser le "Oui ?" se terminer et libérer le micro.
        main.postDelayed({ if (capturing) voice.startListening() }, 700)
    }

    private fun processCommand(text: String) {
        scope.launch {
            try {
                Orchestrator.process(text, allowVision = true)
            } finally {
                main.post { endCapture() }
            }
        }
    }

    private fun endCapture() {
        if (!capturing) return
        capturing = false
        wake?.resumeListening()
    }

    // ---- Bulle flottante ----

    private fun addBubble() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            dp(62), dp(62), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(170)
        }

        val container = FrameLayout(this)
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.jarvis_logo)
            setBackgroundResource(R.drawable.bubble_bg)
            val pad = dp(9)
            setPadding(pad, pad, pad, pad)
            alpha = 0.82f
        }
        bubbleIcon = icon
        container.addView(icon, FrameLayout.LayoutParams(dp(62), dp(62)))
        attachDrag(container, params)
        bubble = container
        try {
            windowManager.addView(container, params)
        } catch (_: Exception) {
        }
    }

    private fun attachDrag(view: View, params: WindowManager.LayoutParams) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    touchX = e.rawX; touchY = e.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - touchX).toInt()
                    val dy = (e.rawY - touchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onBubbleTap()
                    true
                }
                else -> false
            }
        }
    }

    private fun onBubbleTap() {
        if (capturing) {
            voice.stopListening()
            endCapture()
        } else {
            startCommandCapture()
        }
    }

    // ---- Notification ----

    private fun buildNotification(): Notification {
        val channelId = "jarvis_core"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "Jarvis", NotificationManager.IMPORTANCE_LOW)
                        .apply { description = "Assistant Jarvis actif" }
                )
            }
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Jarvis est actif")
            .setContentText("Dis « Jarvis » ou appuie sur la bulle pour parler.")
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        try { bubble?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        wake?.stop()
        voice.destroy()
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            val i = Intent(ctx, JarvisForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, JarvisForegroundService::class.java))
        }
    }
}

package com.masverr.autoappswitcher

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class RotationAccessibilityService : AccessibilityService() {

    companion object {
        const val ACTION_START =
            "com.masverr.autoappswitcher.START"

        const val ACTION_PAUSE =
            "com.masverr.autoappswitcher.PAUSE"

        const val ACTION_RESUME =
            "com.masverr.autoappswitcher.RESUME"

        const val ACTION_STOP =
            "com.masverr.autoappswitcher.STOP"

        const val ACTION_STATUS =
            "com.masverr.autoappswitcher.STATUS"

        private const val CHANNEL_ID = "rotation_channel"
        private const val NOTIFICATION_ID = 4102
    }

    private val handler = Handler(Looper.getMainLooper())

    private val prefs by lazy {
        getSharedPreferences("rotation", MODE_PRIVATE)
    }

    private var apps = emptyList<String>()
    private var index = 0
    private var currentRound = 1
    private var remainingSeconds = 0

    private var running = false
    private var paused = false

    private var tick: Runnable? = null

    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(
            context: Context?,
            intent: Intent?
        ) {
            when (intent?.action) {
                ACTION_START -> startRotation()
                ACTION_PAUSE -> pauseRotation()
                ACTION_RESUME -> resumeRotation()
                ACTION_STOP -> stopRotation()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()

        val filter = IntentFilter().apply {
            addAction(ACTION_START)
            addAction(ACTION_PAUSE)
            addAction(ACTION_RESUME)
            addAction(ACTION_STOP)
        }

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                controlReceiver,
                filter,
                RECEIVER_NOT_EXPORTED
            )
        } else {
            registerReceiver(controlReceiver, filter)
        }

        createNotificationChannel()
        publish("Siap")
    }

    override fun onAccessibilityEvent(
        event: AccessibilityEvent?
    ) {
        // Tidak membaca isi layar pengguna.
    }

    override fun onInterrupt() {
        pauseRotation()
    }

    private fun startRotation() {

        apps = prefs.getString("selected_order", "")
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        if (apps.isEmpty()) {
            publish("Pilih aplikasi terlebih dahulu")
            return
        }

        index = 0
        currentRound = 1
        running = true
        paused = false

        enterApp()
    }

    private fun durationForRound(): Int {
        return if (currentRound == 1) {
            prefs.getInt("duration1", 15)
        } else {
            prefs.getInt("duration2", 10)
        }
    }

    private fun enterApp() {

        if (!running || paused || apps.isEmpty()) return

        val packageName = apps[index]

        val launchIntent =
            packageManager.getLaunchIntentForPackage(packageName)

        if (launchIntent == null) {
            publish("Aplikasi tidak dapat dibuka")
            advance()
            return
        }

        try {
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            )

            startActivity(launchIntent)

        } catch (e: Exception) {
            publish("Gagal membuka aplikasi")
            advance()
            return
        }

        remainingSeconds =
            durationForRound().coerceAtLeast(1)

        publish("Berjalan")
        scheduleTick()
    }

    private fun scheduleTick() {

        tick?.let {
            handler.removeCallbacks(it)
        }

        if (!running || paused) return

        tick = object : Runnable {

            override fun run() {

                if (!running || paused) return

                remainingSeconds--

                if (remainingSeconds <= 0) {
                    advance()
                } else {
                    publish("Berjalan")
                    handler.postDelayed(this, 1000)
                }
            }
        }

        handler.postDelayed(tick!!, 1000)
    }

    private fun advance() {

        if (!running || paused) return

        index++

        if (index >= apps.size) {

            index = 0

            currentRound =
                if (currentRound == 1) 2 else 1
        }

        enterApp()
    }

    private fun pauseRotation() {

        if (!running || paused) return

        paused = true

        tick?.let {
            handler.removeCallbacks(it)
        }

        publish("Dijeda")
    }

    private fun resumeRotation() {

        if (!running || !paused) return

        paused = false

        publish("Berjalan")

        if (remainingSeconds <= 0) {
            enterApp()
        } else {
            scheduleTick()
        }
    }

    private fun stopRotation() {

        running = false
        paused = false

        tick?.let {
            handler.removeCallbacks(it)
        }

        tick = null

        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        publish("Dihentikan")
    }

    private fun publish(state: String) {

        val currentName =
            apps.getOrNull(index)?.let { appLabel(it) } ?: "-"

        val nextIndex =
            if (apps.isEmpty()) -1
            else (index + 1) % apps.size

        val nextName =
            apps.getOrNull(nextIndex)?.let { appLabel(it) } ?: "-"

        val intent = Intent(ACTION_STATUS)
            .setPackage(packageName)
            .apply {

                putExtra("status", state)

                putExtra(
                    "active",
                    if (running) currentName else "-"
                )

                putExtra(
                    "next",
                    if (running) nextName else "-"
                )

                putExtra(
                    "round",
                    if (running) currentRound else 0
                )

                putExtra(
                    "remaining",
                    if (running) remainingSeconds else 0
                )
            }

        sendBroadcast(intent)

        if (running) {

            val notification = Notification.Builder(
                this,
                CHANNEL_ID
            )
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Auto App Switcher - Mas Verr")
                .setContentText(
                    "$state | Putaran $currentRound | $currentName | ${remainingSeconds}s"
                )
                .setOngoing(true)
                .build()

            startForeground(
                NOTIFICATION_ID,
                notification
            )
        }
    }

    private fun appLabel(pkg: String): String {
        return try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Rotasi aplikasi",
                NotificationManager.IMPORTANCE_LOW
            )

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {

        tick?.let {
            handler.removeCallbacks(it)
        }

        try {
            unregisterReceiver(controlReceiver)
        } catch (_: Exception) {
        }

        super.onDestroy()
    }
}

package com.trydent.pantry.ui.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.trydent.pantry.MainActivity
import com.trydent.pantry.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Holds the running kitchen countdowns, shows the ongoing notification and rings when one ends. */
class TimerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tick: Job? = null
    private var player: MediaPlayer? = null
    private var lastKey = ""
    private val notified = HashSet<Int>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_RUNNING, "Running timers", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "Timer finished", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false)
            }
        )
        ServiceCompat.startForeground(
            this, ID_RUNNING, runningNotification(TimerController.timers.value),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        tick = scope.launch {
            while (true) {
                step()
                delay(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val id = intent.getIntExtra(EXTRA_ID, -1)
            if (id >= 0) TimerController.remove(id)
            getSystemService(NotificationManager::class.java).cancel(ID_DONE_BASE + id)
            step()
        }
        return START_NOT_STICKY
    }

    private fun step() {
        val now = System.currentTimeMillis()
        val list = TimerController.timers.value
        val due = list.filter { !it.ringing && it.endAt <= now }.map { it.id }.toSet()
        if (due.isNotEmpty()) TimerController.markRinging(due)
        val cur = TimerController.timers.value
        notified.retainAll(cur.map { it.id }.toSet())
        val nm = getSystemService(NotificationManager::class.java)
        for (t in cur.filter { it.ringing && notified.add(it.id) }) nm.notify(ID_DONE_BASE + t.id, doneNotification(t))
        // clear done notifications of timers removed elsewhere
        val ringing = cur.any { it.ringing }
        if (ringing) startAlarm() else stopAlarm()
        if (cur.isEmpty()) {
            nm.cancelAll()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val running = cur.filter { !it.ringing }
        val key = running.joinToString { "${it.id}:${it.endAt}" } + "|$ringing"
        if (key != lastKey) {
            lastKey = key
            nm.notify(ID_RUNNING, runningNotification(cur))
        }
    }

    private fun contentIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun runningNotification(list: List<TimerItem>): Notification {
        val running = list.filter { !it.ringing }.sortedBy { it.endAt }
        val b = NotificationCompat.Builder(this, CH_RUNNING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        val first = running.firstOrNull()
        if (first == null) {
            b.setContentTitle("Timer finished")
        } else {
            b.setContentTitle(first.label)
                .setContentText(if (running.size > 1) "${running.size} timers running" else "Timer running")
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
                .setWhen(first.endAt)
            // a cancel action for the soonest timer
            b.addAction(0, "Cancel", stopIntent(first.id))
        }
        return b.build()
    }

    private fun stopIntent(id: Int) = PendingIntent.getService(
        this, 100 + id, Intent(this, TimerService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun doneNotification(t: TimerItem): Notification =
        NotificationCompat.Builder(this, CH_DONE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Timer done")
            .setContentText(t.label)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(contentIntent())
            .setFullScreenIntent(contentIntent(), true)
            .setAutoCancel(false)
            .addAction(0, "Stop", stopIntent(t.id))
            .build()

    private fun startAlarm() {
        if (player == null) {
            player = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    )
                    setDataSource(this@TimerService, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                    isLooping = true
                    prepare(); start()
                }
            }.getOrNull()
            vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0))
            // never ring forever
            scope.launch {
                delay(120_000)
                TimerController.timers.value.filter { it.ringing }.forEach { TimerController.remove(it.id) }
            }
        }
    }

    private fun stopAlarm() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        vibrator()?.cancel()
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    override fun onDestroy() {
        stopAlarm()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CH_RUNNING = "timers_running"
        const val CH_DONE = "timers_done"
        const val ID_RUNNING = 4101
        const val ID_DONE_BASE = 5000
        const val ACTION_STOP = "com.trydent.pantry.TIMER_STOP"
        const val EXTRA_ID = "id"
    }
}

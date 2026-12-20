package com.burock.doco.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.burock.doco.R
import java.io.File
import java.time.LocalTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Runs the trials one after another in the foreground, with a progress notification. */
class JobService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val watcher = Executors.newSingleThreadScheduledExecutor()
    private val waiting = AtomicInteger()
    private val tools by lazy { Toolbox(this) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val wakeLock by lazy { power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BurockDoCo:job") }

    @Volatile
    private var title = ""

    @Volatile
    private var percent = 0

    @Volatile
    private var stopped = false

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        // A line every 10 s shows afterwards whether the download slept while the screen was off.
        watcher.scheduleWithFixedDelay({ runCatching(::heartbeat) }, 10, 10, TimeUnit.SECONDS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, 1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val job = intent?.getStringExtra(JOB)?.let(Job::valueOf)
        if (job == null) {
            stopped = true
            tools.stop()
            if (waiting.get() == 0) finish()
            return START_NOT_STICKY
        }
        waiting.incrementAndGet()
        worker.execute { runJob(job, intent.getStringExtra(LINK)) }
        return START_NOT_STICKY
    }

    private fun runJob(job: Job, link: String?) {
        stopped = false
        title = job.title
        show(0)
        wakeLock.acquire(6 * 3600 * 1000L)
        AppLog.add("▶ ${job.title}")
        val start = SystemClock.elapsedRealtime()
        fun seconds() = (SystemClock.elapsedRealtime() - start) / 1000.0
        try {
            tools.prepare()
            AppLog.add("Araçlar hazır (${seconds()} sn)")
            Jobs(this, tools, ::show).run(job, link)
            AppLog.add("✔ ${job.title} bitti (${seconds()} sn)")
        } catch (e: Exception) {
            AppLog.add(if (stopped) "■ ${job.title} durduruldu" else "✘ ${job.title}: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            wakeLock.release()
            if (waiting.decrementAndGet() == 0) finish()
        }
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun show(value: Int) {
        if (value == percent && value != 0) return
        percent = value
        getSystemService(NotificationManager::class.java).notify(1, notification())
    }

    private fun notification(): Notification {
        // The launcher entry, so the engine needs to know nothing about the screens.
        val open = packageManager.getLaunchIntentForPackage(packageName)
            ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        val stop = PendingIntent.getService(this, 1, Intent(this, JobService::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title.ifEmpty { getString(R.string.app_name) })
            .setContentText("%$percent")
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.action_stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun heartbeat() {
        val bytes = File(cacheDir, "work").walk().filter { it.isFile }.sumOf { it.length() }
        File(filesDir, "heartbeat.csv").appendText(
            listOf(
                LocalTime.now().withNano(0), SystemClock.elapsedRealtime() / 1000, SystemClock.uptimeMillis() / 1000,
                bytes / 1024, "ekran=${power.isInteractive}", "doze=${power.isDeviceIdleMode}",
                "muaf=${power.isIgnoringBatteryOptimizations(packageName)}", title,
                "sarj=${getSystemService(BatteryManager::class.java).isCharging}",
            ).joinToString(",") + "\n",
        )
    }

    /** Android 15+ ends dataSync services after six hours in the background. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.add("Android 6 saatlik ön plan sınırına ulaştı, indirme durduruldu")
        stopped = true
        tools.stop()
        finish()
    }

    override fun onDestroy() {
        tools.stop()
        worker.shutdownNow()
        watcher.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val JOB = "job"
        private const val LINK = "link"

        fun start(context: Context, job: Job, link: String?) = ContextCompat.startForegroundService(
            context, Intent(context, JobService::class.java).putExtra(JOB, job.name).putExtra(LINK, link),
        )
    }
}

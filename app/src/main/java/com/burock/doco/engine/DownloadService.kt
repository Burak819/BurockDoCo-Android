package com.burock.doco.engine

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.burock.doco.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the app running while something downloads, with a progress notification and its buttons. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BurockDoCo:downloads").apply { setReferenceCounted(false) }
    }
    private var lastStart = 0

    /** Jobs that were in the list, unfinished, at some time while this service ran. */
    private val seen = mutableSetOf<Long>()

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        scope.launch {
            Downloads.queue.jobs.collect { jobs ->
                // Before the first onStartCommand there is nothing to decide yet.
                if (lastStart != 0) show(jobs)
                // Android drops notifications that come faster.
                delay(700)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val id = intent?.getLongExtra(ID, 0) ?: 0
        when (intent?.action) {
            PAUSE -> Downloads.pause(id)
            CANCEL -> Downloads.remove(id)
            RESUME -> Downloads.putBack(id)
        }
        val jobs = Downloads.queue.jobs.value
        try {
            ServiceCompat.startForeground(this, RUNNING, progress(jobs), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: IllegalStateException) {
            // The six hours of today are used up; they start again when the user opens the app.
            AppLog.add("The download service was refused: $e")
            Downloads.interruptAll(Interruption.TIME_LIMIT)
            finish(Downloads.queue.jobs.value)
            return START_NOT_STICKY
        }
        NotificationManagerCompat.from(this).cancel(FINISHED)
        wakeLock.acquire(7 * 3600 * 1000L)
        Downloads.pump()
        show(Downloads.queue.jobs.value)
        return START_NOT_STICKY
    }

    private fun show(jobs: List<DownloadJob>) {
        val open = jobs.filter { it.state.isRunning || it.state == JobState.QUEUED }
        seen += open.map { it.id }
        if (open.isEmpty()) finish(jobs) else notify(this, RUNNING, progress(jobs))
    }

    /** Android 15 and newer end this kind of service after about six hours in the background. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.add("Android's daily limit for work in the background is reached")
        Downloads.interruptAll(Interruption.TIME_LIMIT)
        finish(Downloads.queue.jobs.value)
    }

    private fun finish(jobs: List<DownloadJob>) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock.release()
        summary(jobs)?.let { notify(this, FINISHED, it) }
        // False if another download came in meanwhile: its onStartCommand is on the way.
        if (stopSelfResult(lastStart)) scope.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notifications

    /** The app's own language, which a service does not get by itself before Android 13. */
    private val texts: Context get() = ContextCompat.getContextForLanguage(this)

    private fun builder() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(Downloads.notificationColor)
        .setContentIntent(openApp())
        .setOnlyAlertOnce(true)

    private fun progress(jobs: List<DownloadJob>): Notification {
        val t = texts
        val job = jobs.find { it.state == JobState.DOWNLOADING } ?: jobs.find { it.state.isRunning } ?: jobs.find { it.state == JobState.QUEUED }
        val others = jobs.count { (it.state.isRunning || it.state == JobState.QUEUED) && it.id != job?.id }
        val builder = builder().setOngoing(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentTitle(job?.title ?: t.getString(R.string.app_name))
        if (job == null) return builder.build()
        val status = listOfNotNull(
            t.getString(job.state.label).takeIf { job.state != JobState.DOWNLOADING },
            job.percent?.let { formatPercent(t, it) }, job.speed?.let { formatSpeed(t, it) }, job.eta?.let { formatLeft(t, it) },
            t.resources.getQuantityString(R.plurals.more_waiting, others, others).takeIf { others > 0 },
        )
        return builder.setContentText(status.joinToString(" · "))
            .setProgress(100, job.percent?.toInt() ?: 0, job.percent == null)
            .addAction(0, t.getString(R.string.action_pause), action(PAUSE, job.id))
            .addAction(0, t.getString(R.string.action_cancel), action(CANCEL, job.id))
            .build()
    }

    /** What to say when nothing runs any more; null after the user cancelled everything. */
    private fun summary(jobs: List<DownloadJob>): Notification? {
        val t = texts
        val mine = jobs.filter { it.id in seen }
        val stopped = mine.filter { it.state.isStopped }
        val files = mine.filter { it.state == JobState.DONE }.sumOf { it.files.size }
        val failed = mine.count { it.state == JobState.FAILED }
        val lines = listOfNotNull(
            t.resources.getQuantityString(R.plurals.files_downloaded, files, files).takeIf { files > 0 },
            t.resources.getQuantityString(R.plurals.downloads_failed, failed, failed).takeIf { failed > 0 },
        )
        val builder = builder().setAutoCancel(true)
        val job = stopped.firstOrNull() ?: return lines.firstOrNull()?.let { title ->
            builder.setContentTitle(title).setContentText(lines.getOrNull(1) ?: mine.lastOrNull { it.state.isFinished }?.title).build()
        }
        val state = t.getString(job.interruption?.label ?: R.string.state_paused)
        return builder.setContentTitle(job.title).setContentText((listOf(state) + lines).joinToString(" · "))
            .addAction(0, t.getString(R.string.action_resume), action(RESUME, job.id))
            .build()
    }

    /** The launcher entry, so the engine needs to know nothing about the screens. */
    private fun openApp() = packageManager.getLaunchIntentForPackage(packageName)
        ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }

    private fun action(name: String, id: Long): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(name).putExtra(ID, id)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getForegroundService(this, id.hashCode(), intent, flags)
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val RUNNING = 1
        private const val FINISHED = 2
        private const val ID = "id"
        private const val PAUSE = "pause"
        private const val CANCEL = "cancel"
        private const val RESUME = "resume"

        fun createChannel(context: Context) = NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(ContextCompat.getContextForLanguage(context).getString(R.string.channel_downloads)).build(),
        )

        /** Without the permission Android simply does not show it. */
        private fun notify(context: Context, id: Int, notification: Notification) =
            context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }
}

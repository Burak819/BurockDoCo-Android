package com.burock.doco.engine

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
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
    /**
     * "Pause" and "cancel" in the notification. They change the queue, which the screen and the service follow, and
     * must also work while Android holds back new starts of the service.
     */
    class Buttons : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(ID, 0)
            AppLog.add("Notification button: ${intent.action}, job $id is ${Downloads.queue.get(id)?.state}")
            when (intent.action) {
                PAUSE -> Downloads.pause(id)
                CANCEL -> Downloads.remove(id)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BurockDoCo:downloads").apply { setReferenceCounted(false) }
    }
    private var lastStart = 0

    /** Jobs that were in the list, unfinished, at some time while this service ran. */
    private val seen = mutableSetOf<Long>()

    override fun onBind(intent: Intent?) = null

    /** What the notification shows, so that it is not sent again without a change. */
    private var shown: Any? = null

    override fun onCreate() {
        super.onCreate()
        active = true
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
        if (intent?.action == RESUME) {
            AppLog.add("Notification button: resume, job $id is ${Downloads.queue.get(id)?.state}")
            Downloads.putBack(id)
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
        val open = jobs.filter { it.isWorkedOn }
        seen += open.map { it.id }
        if (open.isEmpty()) return finish(jobs)
        val new = open.map { listOf(it.id, it.state, it.title, it.percent?.toInt(), it.speed?.let { s -> formatSpeed(this, s) }, it.eta?.toInt()) }
        if (new != shown) notify(this, RUNNING, progress(jobs))
        shown = new
    }

    /** Links that were added long ago without internet stay in the list but keep nothing running. */
    private val DownloadJob.isWorkedOn get() = state.isOpen && !waitedOut

    /** Android 15 and newer end this kind of service after about six hours in the background. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.add("Android's daily limit for work in the background is reached")
        Downloads.interruptAll(Interruption.TIME_LIMIT)
        finish(Downloads.queue.jobs.value)
    }

    private fun finish(jobs: List<DownloadJob>) {
        shown = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock.release()
        summary(jobs)?.let { notify(this, FINISHED, it) }
        // False if another download came in meanwhile: its onStartCommand is on the way.
        if (stopSelfResult(lastStart)) {
            active = false
            scope.cancel()
        }
    }

    override fun onDestroy() {
        active = false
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
        val open = jobs.filter { it.isWorkedOn }
        val job = open.find { it.state == JobState.DOWNLOADING } ?: open.find { it.state.isRunning } ?: open.firstOrNull()
        val others = open.size - 1
        val builder = builder().setOngoing(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentTitle(job?.title ?: t.getString(R.string.app_name))
        if (job == null) return builder.build()
        val status = listOfNotNull(
            t.getString(job.state.label).takeIf { job.state != JobState.DOWNLOADING },
            job.percent?.let { formatPercent(t, it) }, job.speed?.let { formatSpeed(t, it) }, job.eta?.let { formatLeft(t, it) },
            t.resources.getQuantityString(R.plurals.more_waiting, others, others).takeIf { others > 0 },
        )
        builder.setContentText(status.joinToString(" · "))
        // A moving bar would say that something is going on.
        if (job.state != JobState.WAITING) builder.setProgress(100, job.percent?.toInt() ?: 0, job.percent == null)
        // A repair cannot go on in the middle, so there is no pause.
        if (job.work is Request) builder.addAction(0, t.getString(R.string.action_pause), action(PAUSE, job.id))
        return builder.addAction(0, t.getString(R.string.action_cancel), action(CANCEL, job.id)).build()
    }

    /** What to say when nothing runs any more; null after the user cancelled everything. */
    private fun summary(jobs: List<DownloadJob>): Notification? {
        val t = texts
        val mine = jobs.filter { it.id in seen }
        val stopped = mine.filter { it.state.isStopped }
        val done = mine.filter { it.state == JobState.DONE }
        val files = done.filter { it.work is Request }.sumOf { it.files.size }
        val repairs = done.count { it.work is Repair }
        val failed = mine.count { it.state == JobState.FAILED }
        val lines = listOfNotNull(
            t.resources.getQuantityString(R.plurals.files_downloaded, files, files).takeIf { files > 0 },
            t.resources.getQuantityString(R.plurals.files_repaired, repairs, repairs).takeIf { repairs > 0 },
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
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun intent(target: Class<*>) = Intent(this, target).setAction(name).putExtra(ID, id)
        return if (name == RESUME) PendingIntent.getForegroundService(this, id.hashCode(), intent(DownloadService::class.java), flags)
        else PendingIntent.getBroadcast(this, id.hashCode(), intent(Buttons::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), flags)
    }

    companion object {
        /** Changed and read on the main thread only. */
        internal var active = false
            private set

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

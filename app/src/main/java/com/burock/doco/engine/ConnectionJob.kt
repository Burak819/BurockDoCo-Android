package com.burock.doco.engine

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Wakes the app when the internet is back, for links that were added without it and have waited so long that nothing
 * keeps the app running. Whether Android then lets them start without the user depends on the battery setting.
 */
class ConnectionJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        AppLog.add("Woken up: the internet connection is back")
        Downloads.connectionIsBack()
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        fun schedule(context: Context) {
            val job = JobInfo.Builder(1, ComponentName(context, ConnectionJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}

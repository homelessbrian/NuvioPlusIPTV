package com.nuvio.tv.livetv.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Keeps a guide update going when the app leaves the screen. Android 14 freezes an app about ten
 * seconds after it goes to the background, and the update stood still until it was opened again.
 * A running job isn't frozen. It needs no permission or notification, and Android ends it after
 * about ten minutes at most; the update then waits, as before.
 */
class GuideUpdateJob : JobService() {
    // Holding the job is all it does: the update runs where it always did. In a new process there is
    // no update to hold it for.
    override fun onStartJob(params: JobParameters?): Boolean = wanted

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        internal const val ID = 10_120

        internal fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

        @Volatile private var wanted = false

        /** An update is under way and the app isn't on screen. */
        fun ask(context: Context) {
            wanted = true
            runCatching {
                val jobs = scheduler(context) ?: return
                // Scheduling it again would stop the one already running.
                if (jobs.getPendingJob(ID) != null) return
                jobs.schedule(
                    JobInfo.Builder(ID, ComponentName(context, GuideUpdateJob::class.java))
                        .setOverrideDeadline(0).build()
                )
            }
        }

        /** The update is over. */
        fun done(context: Context) {
            wanted = false
            runCatching { scheduler(context)?.cancel(ID) }
        }
    }
}

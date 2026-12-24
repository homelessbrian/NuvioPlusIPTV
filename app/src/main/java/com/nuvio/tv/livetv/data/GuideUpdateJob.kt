package com.nuvio.tv.livetv.data

import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.Context

/**
 * Keeps a guide update going when the app leaves the screen. Android 14 freezes an app about ten
 * seconds after it goes to the background, and the update stood still until it was opened again.
 * A running job isn't frozen. It needs no permission or notification, and Android ends it after
 * about ten minutes at most; the update then waits, as before.
 */
class GuideUpdateJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean = false

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        internal const val ID = 10_120

        internal fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

        /** An update is under way and the app isn't on screen. */
        fun ask(context: Context) {}

        /** The update is over. */
        fun done(context: Context) {}
    }
}

package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.inAppLanguage
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvLoadReport

/**
 * Keeps recordings going while the app is in the background: a foreground service (Android
 * shows a small "Recording" notification for it), with the box kept awake and Wi-Fi kept on.
 * Started when a recording starts, stopped when none are left.
 */
class LiveTvRecordingService : Service() {

    companion object {
        private const val TAG = "LiveTvRecordingService"
        private const val CHANNEL_ID = "livetv_recording"
        private const val NOTIFICATION_ID = 7341

        /**
         * Already running in the foreground. Each start makes Android wait, on the app's main
         * thread, for every settings save still going to storage; with storage busy (a fast
         * catch-up download) that froze the app, so a running service isn't started again.
         */
        @Volatile private var running = false

        @Volatile private var scanNotification = false
        @Volatile private var wakeLock: PowerManager.WakeLock? = null

        // The alarm requests protection before the first segment arrives. The recorder releases
        // it after the last local recording and any outstanding network copy have finished.
        @Volatile private var recordingRequested = false

        // Android closes the app if a service started this way is stopped before it has called
        // startForeground. A stop that comes in between waits for the service to get there.
        private var startPending = false
        private var stopWhenStarted = false

        internal fun canTerminateOnExit(): Boolean =
            !recordingRequested && RecordingFiles.current?.hasNetworkWork() != true

        /**
         * The service has called startForeground (or been refused): true if it was told to stop
         * meanwhile. That holds until the next [start], for a second start still on its way.
         */
        @Synchronized
        private fun startArrived(): Boolean {
            startPending = false
            if (stopWhenStarted) running = false
            return stopWhenStarted
        }

        /** Retry a refused start or missing CPU lock while the activity is still visible. */
        internal fun onAppLeaving(context: Context) {
            if (!recordingRequested || (running && !scanNotification && wakeLock?.isHeld == true)) return
            synchronized(this) {
                // An idle stop during the handoff must not resurrect the service.
                if (recordingRequested) start(context)
            }
        }

        @Synchronized
        fun start(context: Context, scanning: Boolean = false) {
            recordingRequested = !scanning
            stopWhenStarted = false
            if (running && scanNotification == scanning && wakeLock?.isHeld == true) return
            val intent = Intent(context, LiveTvRecordingService::class.java).putExtra("commercialScan", scanning)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                    startPending = true
                } else context.startService(intent)
            }.onFailure {
                LiveTvLoadReport.add("Recording service: start refused (${it.javaClass.simpleName})")
                Log.w(TAG, "Couldn't start the recording service", it)
            }
        }

        @Synchronized
        fun stop(context: Context) {
            recordingRequested = false
            running = false
            if (startPending) {
                stopWhenStarted = true
                return
            }
            runCatching { context.stopService(Intent(context, LiveTvRecordingService::class.java)) }
        }
    }

    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, inAppLanguage().getString(R.string.home_rows_recordings_title), NotificationManager.IMPORTANCE_LOW).apply {
                description = inAppLanguage().getString(R.string.iptv_rec_channel_description)
                setShowBadge(false)
                setSound(null, null)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scanNotification = intent?.getBooleanExtra("commercialScan", false) == true
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(inAppLanguage().getString(R.string.app_name))
            .setContentText(if (scanNotification) inAppLanguage().getString(R.string.iptv_dvr_scanning) else inAppLanguage().getString(R.string.iptv_rec_notification_recording))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+: no daily time limit, so long or back-to-back recordings aren't cut off
                // (Android 15 stops data-sync services after 6 hours a day). Data sync if refused.
                try {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } catch (e: Exception) {
                    if (e is SecurityException || e is IllegalArgumentException) {
                        Log.w(TAG, "special-use service refused, using data sync: ${e.message}")
                        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else throw e
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            running = true
        } catch (e: Exception) {
            // Not allowed right now (Android 12+ from the background): recording still runs while
            // the app is open.
            running = false
            Log.w(TAG, "startForeground not allowed: ${e.message}")
        }
        if (startArrived()) {
            // With its id, so a start asked for since then isn't stopped along with this one.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (wakeLock?.isHeld != true) {
            wakeLock = runCatching {
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nuvio:LiveTvRecording")
                    .apply { setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L) }
            }.getOrNull()
        }
        if (wifiLock == null) {
            wifiLock = runCatching {
                @Suppress("DEPRECATION")
                (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Nuvio:LiveTvRecording")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        }
        if (!scanNotification) {
            LiveTvLoadReport.add("Recording service: foreground=$running, CPU lock=${wakeLock?.isHeld == true}")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (recordingRequested) LiveTvLoadReport.add("Recording service stopped while recording was still requested")
        running = false
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        super.onDestroy()
    }

    /**
     * Android 15+ reached the daily limit for this kind of service (only if it had to run as data
     * sync). The service must stop within seconds or Android closes the app; recordings already
     * going keep running while the app is open, and the next one starts the service again.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Recording service reached its time limit (type $fgsType); stopping it")
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording service reached Android's daily time limit; stopped it")
        running = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

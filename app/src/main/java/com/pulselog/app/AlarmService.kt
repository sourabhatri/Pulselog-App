package com.pulselog.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class AlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioManager: AudioManager? = null
    private var vibrator: Vibrator? = null
    private var activeLabel: String = "PulseLog Check-in"
    private var stopped = false

    private val autoStopRunnable = Runnable {
        if (!stopped) {
            postMissedNotification(activeLabel)
            stopAlarmAndSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                stopped = false
                activeLabel = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL)
                    ?: "PulseLog Check-in"
                createNotificationChannels()

                val notification = buildAlarmNotification(activeLabel)
                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)

                acquireWakeLock()
                startAlarmAudio()
                startVibration()

                handler.removeCallbacks(autoStopRunnable)
                handler.postDelayed(autoStopRunnable, ALARM_DURATION_MS)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "PulseLog:AlarmServiceWakeLock"
        ).apply {
            acquire(ALARM_DURATION_MS + 5_000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun startAlarmAudio() {
        stopAlarmAudio()
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = am

        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(alarmAttrs)
            .setOnAudioFocusChangeListener { }
            .build()
        audioFocusRequest = focusReq
        am.requestAudioFocus(focusReq)

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        try {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(alarmAttrs)
                setDataSource(this@AlarmService, soundUri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            // Device may lack a default alarm URI; vibration + full-screen notification still run
        }
    }

    private fun stopAlarmAudio() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (_: Exception) {
        }
        mediaPlayer = null

        try {
            audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        } catch (_: Exception) {
        }
        audioFocusRequest = null
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        stopVibration()
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = vib

        if (!vib.hasVibrator()) return
        val pattern = longArrayOf(0L, 650L, 400L)
        val effect = VibrationEffect.createWaveform(pattern, 0)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            vib.vibrate(effect, attrs)
        } else {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            vib.vibrate(effect, attrs)
        }
    }

    private fun stopVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
    }

    private fun stopAlarmAndSelf() {
        if (stopped) return
        stopped = true
        cleanup()
        sendBroadcast(Intent(ACTION_ALARM_STOPPED).setPackage(packageName))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        handler.removeCallbacks(autoStopRunnable)
        stopAlarmAudio()
        stopVibration()
        releaseWakeLock()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val alarmChannel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.alarm_channel_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            // Sound & vibration are driven directly via USAGE_ALARM MediaPlayer + Vibrator
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(alarmChannel)

        val missedChannel = NotificationChannel(
            MISSED_CHANNEL_ID,
            getString(R.string.missed_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.missed_channel_desc)
        }
        nm.createNotificationChannel(missedChannel)
    }

    private fun buildAlarmNotification(label: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_STOP_ALARM, true)
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, AlarmService::class.java).apply {
            action = ACTION_STOP
        }
        val dismissPending = PendingIntent.getService(
            this,
            102,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val fullScreenIntent = Intent(this, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_LABEL, label)
        }
        val fullScreenPending = PendingIntent.getActivity(
            this,
            103,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("PulseLog Check-in")
            .setContentText(label)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(R.drawable.ic_alarm, getString(R.string.open_pulselog), openAppPending)
            .addAction(0, getString(R.string.dismiss), dismissPending)
            .build()
    }

    private fun postMissedNotification(label: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            104,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, MISSED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Missed PulseLog Check-in")
            .setContentText("$label — tap to open PulseLog")
            .setAutoCancel(true)
            .setContentIntent(openAppPending)
            .build()
        nm.notify(MISSED_NOTIFICATION_ID, notif)
    }

    companion object {
        const val ACTION_START = "com.pulselog.app.ACTION_START_ALARM"
        const val ACTION_STOP = "com.pulselog.app.ACTION_STOP_ALARM"
        const val ACTION_ALARM_STOPPED = "com.pulselog.app.ACTION_ALARM_STOPPED"
        const val ALARM_DURATION_MS = 30_000L
        const val CHANNEL_ID = "pulselog_alarm_channel"
        const val MISSED_CHANNEL_ID = "pulselog_missed_channel"
        private const val NOTIFICATION_ID = 7001
        private const val MISSED_NOTIFICATION_ID = 7002

        fun stop(context: Context) {
            val stopIntent = Intent(context, AlarmService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(stopIntent)
            } catch (_: Exception) {
                // Service may not be running
            }
        }
    }
}

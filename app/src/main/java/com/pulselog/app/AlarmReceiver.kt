package com.pulselog.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL) ?: "PulseLog Check-in"
        val type = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE) ?: PulseAlarm.TYPE_DAILY

        // Brief wake lock so CPU stays awake until AlarmService takes over
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "PulseLog:AlarmReceiverWakeLock"
        )
        wakeLock.acquire(5_000L)

        // Start 30-second alarm ForegroundService
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_LABEL, label)
        }
        ContextCompat.startForegroundService(context, serviceIntent)

        // Reschedule repeating alarms immediately; remove one-shot alarms
        if (alarmId != -1) {
            val saved = AlarmStore.findById(context, alarmId)
            when (type) {
                PulseAlarm.TYPE_DAILY -> {
                    if (saved != null && saved.enabled) {
                        AlarmScheduler.schedule(context, saved)
                    }
                }
                PulseAlarm.TYPE_INTERVAL -> {
                    if (saved != null && saved.enabled) {
                        val nextTrigger = System.currentTimeMillis() +
                            saved.intervalMinutes.coerceAtLeast(1) * 60_000L
                        AlarmScheduler.schedule(
                            context,
                            saved.copy(triggerAtMillis = nextTrigger)
                        )
                    }
                }
                PulseAlarm.TYPE_ONCE -> AlarmStore.remove(context, alarmId)
            }
        }
    }
}

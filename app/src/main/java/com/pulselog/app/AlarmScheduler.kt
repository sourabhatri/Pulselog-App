package com.pulselog.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object AlarmScheduler {

    const val EXTRA_ALARM_ID = "extra_alarm_id"
    const val EXTRA_LABEL = "extra_label"
    const val EXTRA_TYPE = "extra_type"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun schedule(context: Context, alarm: PulseAlarm): Long {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()

        val triggerAt = when (alarm.type) {
            PulseAlarm.TYPE_DAILY -> computeNextDailyTrigger(alarm.hour, alarm.minute, now)
            PulseAlarm.TYPE_INTERVAL -> {
                val intervalMs = alarm.intervalMinutes.coerceAtLeast(1) * 60_000L
                if (alarm.triggerAtMillis > now + 2_000L) alarm.triggerAtMillis else now + intervalMs
            }
            else -> alarm.triggerAtMillis
        }

        val updated = alarm.copy(triggerAtMillis = triggerAt, enabled = true)
        AlarmStore.upsert(appCtx, updated)

        val alarmPendingIntent = buildAlarmPendingIntent(appCtx, updated)
        val showIntent = Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPendingIntent = PendingIntent.getActivity(
            appCtx,
            updated.id,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (canScheduleExactAlarms(appCtx)) {
            try {
                val clockInfo = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent)
                am.setAlarmClock(clockInfo, alarmPendingIntent)
                return triggerAt
            } catch (_: SecurityException) {
                // Fall through to inexact idle-safe alarm below
            }
        }

        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmPendingIntent)
        return triggerAt
    }

    fun cancel(context: Context, alarmId: Int) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appCtx, AlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            appCtx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    fun scheduleTestAlarm(context: Context, delayMinutes: Int = 2): Long {
        val safeMinutes = delayMinutes.coerceAtLeast(1)
        val triggerAt = System.currentTimeMillis() + safeMinutes * 60_000L
        val testAlarm = PulseAlarm(
            id = AlarmStore.TEST_ALARM_ID,
            type = PulseAlarm.TYPE_ONCE,
            triggerAtMillis = triggerAt,
            label = "Test Lock-Screen Alarm (${safeMinutes}m)",
            enabled = true
        )
        cancel(context, AlarmStore.TEST_ALARM_ID)
        return schedule(context, testAlarm)
    }

    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        val alarms = AlarmStore.getAll(context)
        for (alarm in alarms) {
            if (!alarm.enabled) continue
            if (alarm.type == PulseAlarm.TYPE_ONCE && alarm.triggerAtMillis <= now) {
                AlarmStore.remove(context, alarm.id)
                continue
            }
            schedule(context, alarm)
        }
    }

    fun computeNextDailyTrigger(hour: Int, minute: Int, nowMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis + 1_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun buildAlarmPendingIntent(context: Context, alarm: PulseAlarm): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_LABEL, alarm.label)
            putExtra(EXTRA_TYPE, alarm.type)
        }
        return PendingIntent.getBroadcast(
            context,
            alarm.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

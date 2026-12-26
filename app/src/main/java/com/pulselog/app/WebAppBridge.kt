package com.pulselog.app

import android.webkit.JavascriptInterface
import android.widget.Toast
import java.util.Locale

class WebAppBridge(private val activity: MainActivity) {

    @JavascriptInterface
    fun openAlarmsDialog() {
        activity.runOnUiThread {
            AlarmsSheetDialog.show(activity)
        }
    }

    @JavascriptInterface
    fun scheduleTestAlarm(delayMinutes: Int) {
        val safeMinutes = delayMinutes.coerceAtLeast(1)
        AlarmScheduler.scheduleTestAlarm(activity, safeMinutes)
        activity.runOnUiThread {
            Toast.makeText(activity, "Test alarm scheduled in ${safeMinutes}m", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun scheduleDailyAlarm(hour: Int, minute: Int, label: String?) {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val finalLabel = if (label.isNullOrBlank()) {
            String.format(Locale.US, "PulseLog %02d:%02d Check-in", h, m)
        } else {
            label
        }
        val alarm = PulseAlarm(
            id = AlarmStore.nextId(activity),
            type = PulseAlarm.TYPE_DAILY,
            hour = h,
            minute = m,
            label = finalLabel,
            enabled = true
        )
        AlarmScheduler.schedule(activity, alarm)
    }

    @JavascriptInterface
    fun scheduleIntervalAlarm(intervalMinutes: Int, label: String?) {
        val safeInterval = intervalMinutes.coerceAtLeast(1)
        val alarm = PulseAlarm(
            id = AlarmStore.nextId(activity),
            type = PulseAlarm.TYPE_INTERVAL,
            intervalMinutes = safeInterval,
            triggerAtMillis = System.currentTimeMillis() + safeInterval * 60_000L,
            label = if (label.isNullOrBlank()) "PulseLog Check-in (Every ${safeInterval}m)" else label,
            enabled = true
        )
        AlarmScheduler.schedule(activity, alarm)
    }

    @JavascriptInterface
    fun getAlarmsJson(): String = AlarmStore.getRawJson(activity)

    @JavascriptInterface
    fun canScheduleExactAlarms(): Boolean = AlarmScheduler.canScheduleExactAlarms(activity)

    @JavascriptInterface
    fun saveTextFile(filename: String?, content: String?) {
        val safeName = if (filename.isNullOrBlank()) "pulselog-export.txt" else filename
        val safeContent = content ?: ""
        activity.runOnUiThread {
            activity.launchTextExport(safeName, safeContent)
        }
    }

    @JavascriptInterface
    fun showToast(message: String?) {
        if (!message.isNullOrBlank()) {
            activity.runOnUiThread {
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

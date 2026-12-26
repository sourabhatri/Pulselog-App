package com.pulselog.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class PulseAlarm(
    val id: Int,
    val type: String, // "daily", "interval", or "once"
    val hour: Int = 9,
    val minute: Int = 0,
    val intervalMinutes: Int = 0,
    val triggerAtMillis: Long = 0L,
    val label: String = "PulseLog Check-in",
    val enabled: Boolean = true
) {
    fun summary(): String {
        return when (type) {
            TYPE_DAILY -> String.format(Locale.US, "Daily at %02d:%02d", hour, minute)
            TYPE_INTERVAL -> {
                val hrs = intervalMinutes / 60
                val mins = intervalMinutes % 60
                when {
                    hrs > 0 && mins == 0 -> "Every ${hrs}h"
                    hrs > 0 -> "Every ${hrs}h ${mins}m"
                    else -> "Every ${intervalMinutes}m"
                }
            }
            TYPE_ONCE -> "One-time alarm"
            else -> label
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type)
        put("hour", hour)
        put("minute", minute)
        put("intervalMinutes", intervalMinutes)
        put("triggerAtMillis", triggerAtMillis)
        put("label", label)
        put("enabled", enabled)
    }

    companion object {
        const val TYPE_DAILY = "daily"
        const val TYPE_INTERVAL = "interval"
        const val TYPE_ONCE = "once"

        fun fromJson(obj: JSONObject): PulseAlarm = PulseAlarm(
            id = obj.getInt("id"),
            type = obj.optString("type", TYPE_DAILY),
            hour = obj.optInt("hour", 9),
            minute = obj.optInt("minute", 0),
            intervalMinutes = obj.optInt("intervalMinutes", 0),
            triggerAtMillis = obj.optLong("triggerAtMillis", 0L),
            label = obj.optString("label", "PulseLog Check-in"),
            enabled = obj.optBoolean("enabled", true)
        )
    }
}

object AlarmStore {
    private const val PREFS_NAME = "pulselog_alarms_prefs"
    private const val KEY_ALARMS = "alarms_json"
    private const val KEY_NEXT_ID = "next_alarm_id"
    const val TEST_ALARM_ID = 9001

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(context: Context): MutableList<PulseAlarm> {
        val raw = prefs(context).getString(KEY_ALARMS, "[]") ?: "[]"
        val list = mutableListOf<PulseAlarm>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                list.add(PulseAlarm.fromJson(arr.getJSONObject(i)))
            }
        } catch (_: Exception) {
            // Ignore malformed legacy entries and return empty list
        }
        return list
    }

    fun getRawJson(context: Context): String =
        prefs(context).getString(KEY_ALARMS, "[]") ?: "[]"

    fun saveAll(context: Context, alarms: List<PulseAlarm>) {
        val arr = JSONArray()
        alarms.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY_ALARMS, arr.toString()).apply()
    }

    fun upsert(context: Context, alarm: PulseAlarm) {
        val alarms = getAll(context)
        val idx = alarms.indexOfFirst { it.id == alarm.id }
        if (idx >= 0) {
            alarms[idx] = alarm
        } else {
            alarms.add(alarm)
        }
        saveAll(context, alarms)
    }

    fun findById(context: Context, id: Int): PulseAlarm? =
        getAll(context).firstOrNull { it.id == id }

    fun remove(context: Context, id: Int) {
        val alarms = getAll(context).filterNot { it.id == id }
        saveAll(context, alarms)
    }

    fun nextId(context: Context): Int {
        val p = prefs(context)
        val current = p.getInt(KEY_NEXT_ID, 1001)
        val next = if (current + 1 == TEST_ALARM_ID) current + 2 else current + 1
        p.edit().putInt(KEY_NEXT_ID, next).apply()
        return current
    }
}

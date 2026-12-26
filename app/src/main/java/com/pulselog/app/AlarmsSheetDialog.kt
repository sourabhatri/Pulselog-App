package com.pulselog.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AlarmsSheetDialog {

    fun show(activity: MainActivity) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_alarms, null)
        val listContainer = view.findViewById<LinearLayout>(R.id.alarmListContainer)
        val tvPermStatus = view.findViewById<TextView>(R.id.tvPermissionStatus)
        val btnNotifications = view.findViewById<Button>(R.id.btnNotifications)
        val btnExactAlarm = view.findViewById<Button>(R.id.btnExactAlarm)
        val btnFullScreen = view.findViewById<Button>(R.id.btnFullScreen)
        val btnBattery = view.findViewById<Button>(R.id.btnBattery)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .create()

        fun refresh() {
            renderAlarmsList(activity, listContainer, ::refresh)
            renderPermissions(activity, tvPermStatus, btnNotifications, btnExactAlarm, btnFullScreen, btnBattery)
        }

        view.findViewById<Button>(R.id.btnAddDaily).setOnClickListener {
            val now = Calendar.getInstance()
            TimePickerDialog(
                activity,
                { _, hour, minute ->
                    val alarm = PulseAlarm(
                        id = AlarmStore.nextId(activity),
                        type = PulseAlarm.TYPE_DAILY,
                        hour = hour,
                        minute = minute,
                        label = String.format(Locale.US, "PulseLog %02d:%02d Check-in", hour, minute),
                        enabled = true
                    )
                    val triggerAt = AlarmScheduler.schedule(activity, alarm)
                    val formatted = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(triggerAt))
                    Toast.makeText(activity, "Daily alarm set (next: $formatted)", Toast.LENGTH_SHORT).show()
                    refresh()
                },
                now.get(Calendar.HOUR_OF_DAY),
                now.get(Calendar.MINUTE),
                false
            ).show()
        }

        view.findViewById<Button>(R.id.btnAddInterval).setOnClickListener {
            val labels = arrayOf("Every 1 hour", "Every 2 hours", "Every 3 hours", "Every 4 hours", "Every 6 hours")
            val minutes = intArrayOf(60, 120, 180, 240, 360)
            MaterialAlertDialogBuilder(activity)
                .setTitle("Repeating Interval Alarm")
                .setItems(labels) { _, which ->
                    val intervalMin = minutes[which]
                    val alarm = PulseAlarm(
                        id = AlarmStore.nextId(activity),
                        type = PulseAlarm.TYPE_INTERVAL,
                        intervalMinutes = intervalMin,
                        triggerAtMillis = System.currentTimeMillis() + intervalMin * 60_000L,
                        label = "PulseLog Check-in (${labels[which]})",
                        enabled = true
                    )
                    AlarmScheduler.schedule(activity, alarm)
                    Toast.makeText(activity, "Scheduled: ${labels[which]}", Toast.LENGTH_SHORT).show()
                    refresh()
                }
                .show()
        }

        view.findViewById<Button>(R.id.btnTest2Min).setOnClickListener {
            val triggerAt = AlarmScheduler.scheduleTestAlarm(activity, 2)
            val formatted = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(triggerAt))
            Toast.makeText(
                activity,
                "Test alarm set for $formatted. Lock your phone to verify!",
                Toast.LENGTH_LONG
            ).show()
            refresh()
        }

        btnNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                activity.requestNotificationPermission()
            } else {
                openAppNotificationSettings(activity)
            }
        }

        btnExactAlarm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                openSafe(activity, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${activity.packageName}")
                }) {
                    openAppDetailsSettings(activity)
                }
            } else {
                Toast.makeText(activity, "Exact alarms are automatically allowed on this Android version.", Toast.LENGTH_SHORT).show()
            }
        }

        btnFullScreen.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                openSafe(activity, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = Uri.parse("package:${activity.packageName}")
                }) {
                    openAppNotificationSettings(activity)
                }
            } else {
                openAppNotificationSettings(activity)
            }
        }

        btnBattery.setOnClickListener {
            requestIgnoreBatteryOptimizations(activity)
        }

        view.findViewById<Button>(R.id.btnClose).setOnClickListener {
            dialog.dismiss()
        }

        dialog.setOnShowListener { refresh() }
        dialog.show()
    }

    private fun renderAlarmsList(
        context: Context,
        container: LinearLayout,
        onChanged: () -> Unit
    ) {
        container.removeAllViews()
        val alarms = AlarmStore.getAll(context)
        if (alarms.isEmpty()) {
            val empty = TextView(context).apply {
                text = "No alarms scheduled yet. Add a daily time, interval, or try the 2-minute test above."
                textSize = 13f
                alpha = 0.7f
                setPadding(0, 8, 0, 8)
            }
            container.addView(empty)
            return
        }

        for (alarm in alarms) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 10, 0, 10)
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val title = TextView(context).apply {
                text = alarm.summary()
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            }

            val subtitle = TextView(context).apply {
                val nextStr = if (alarm.enabled && alarm.triggerAtMillis > 0L) {
                    "Next: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(alarm.triggerAtMillis))
                } else {
                    "Paused"
                }
                text = "${alarm.label} • $nextStr"
                textSize = 12f
                alpha = 0.75f
            }

            textCol.addView(title)
            textCol.addView(subtitle)

            val toggle = MaterialSwitch(context).apply {
                isChecked = alarm.enabled
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        AlarmScheduler.schedule(context, alarm.copy(enabled = true))
                    } else {
                        AlarmScheduler.cancel(context, alarm.id)
                        AlarmStore.upsert(context, alarm.copy(enabled = false))
                    }
                    onChanged()
                }
            }

            val deleteBtn = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                text = "✕"
                minWidth = 0
                minimumWidth = 0
                setOnClickListener {
                    AlarmScheduler.cancel(context, alarm.id)
                    AlarmStore.remove(context, alarm.id)
                    onChanged()
                }
            }

            row.addView(textCol)
            row.addView(toggle)
            row.addView(deleteBtn)
            container.addView(row)
        }
    }

    private fun renderPermissions(
        context: Context,
        tvStatus: TextView,
        btnNotifications: Button,
        btnExactAlarm: Button,
        btnFullScreen: Button,
        btnBattery: Button
    ) {
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val exactOk = AlarmScheduler.canScheduleExactAlarms(context)

        val fullScreenOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.canUseFullScreenIntent()
        } else {
            true
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)

        fun mark(ok: Boolean) = if (ok) "✅" else "⚠️"

        tvStatus.text = buildString {
            append("${mark(notifOk)} Notifications: ${if (notifOk) "Allowed" else "Needed"}\n")
            append("${mark(exactOk)} Exact Alarms: ${if (exactOk) "Allowed" else "Needed"}\n")
            append("${mark(fullScreenOk)} Full-Screen Lock Alerts: ${if (fullScreenOk) "Allowed" else "Needed"}\n")
            append("${mark(batteryOk)} Battery Optimization: ${if (batteryOk) "Unrestricted" else "Restricted (tap below)"}")
        }

        btnNotifications.visibility = if (notifOk) View.GONE else View.VISIBLE
        btnExactAlarm.visibility = if (exactOk) View.GONE else View.VISIBLE
        btnFullScreen.visibility = if (fullScreenOk) View.GONE else View.VISIBLE
        btnBattery.text = if (batteryOk) "Open Battery Settings (Verify Unrestricted)" else "Set Battery to Unrestricted"
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
            openSafe(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }) {
                openSafe(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) {
                    openAppDetailsSettings(context)
                }
            }
        } else {
            openAppDetailsSettings(context)
        }
    }

    private fun openAppNotificationSettings(context: Context) {
        openSafe(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }) {
            openAppDetailsSettings(context)
        }
    }

    private fun openAppDetailsSettings(context: Context) {
        openSafe(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }) {
            Toast.makeText(context, "Open Settings > Apps > PulseLog manually.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSafe(context: Context, intent: Intent, fallback: () -> Unit) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            fallback()
        }
    }
}

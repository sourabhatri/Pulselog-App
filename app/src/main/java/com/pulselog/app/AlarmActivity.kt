package com.pulselog.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class AlarmActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var secondsLeft = 30
    private lateinit var tvCountdown: TextView

    private val stoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AlarmService.ACTION_ALARM_STOPPED) {
                finish()
            }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (secondsLeft <= 0) {
                finish()
                return
            }
            tvCountdown.text = "Auto-stops in ${secondsLeft}s"
            secondsLeft -= 1
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockScreenDisplay()
        setContentView(R.layout.activity_alarm)

        val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL)
            ?: "Time for your PulseLog check-in"

        findViewById<TextView>(R.id.tvAlarmLabel).text = label
        tvCountdown = findViewById(R.id.tvCountdown)

        findViewById<Button>(R.id.btnOpenPulseLog).setOnClickListener {
            AlarmService.stop(this)
            val mainIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_STOP_ALARM, true)
            }
            startActivity(mainIntent)
            finish()
        }

        findViewById<Button>(R.id.btnDismiss).setOnClickListener {
            AlarmService.stop(this)
            finish()
        }

        val filter = IntentFilter(AlarmService.ACTION_ALARM_STOPPED)
        ContextCompat.registerReceiver(
            this,
            stoppedReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        handler.post(tickRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        try {
            unregisterReceiver(stoppedReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun enableLockScreenDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

package com.bluesteps.pedometer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import kotlin.math.sqrt

class StepCounterService : Service(), SensorEventListener {

    companion object {
        const val CHANNEL_ID = "bluesteps_lock_v2"
        const val NOTIF_ID = 1001
        const val ACTION_STEPS_UPDATED = "com.bluesteps.pedometer.STEPS_UPDATED"
        const val ACTION_REFRESH_NOTIF = "com.bluesteps.pedometer.REFRESH_NOTIF"

        fun start(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            ContextCompat.startForegroundService(context, Intent(context, StepCounterService::class.java))
        }

        fun refreshNotification(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            val intent = Intent(context, StepCounterService::class.java).apply {
                action = ACTION_REFRESH_NOTIF
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private lateinit var sensorManager: SensorManager
    private lateinit var db: StepDatabaseHelper
    private lateinit var prefs: PrefsManager

    // 1 = TYPE_STEP_DETECTOR (мгновенно по 1 шагу), 2 = TYPE_STEP_COUNTER, 3 = ACCELEROMETER
    private var sensorMode = 0
    private var lastAccelPeakTime = 0L
    private var gravityFiltered = 9.81f

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        db = StepDatabaseHelper(this)
        prefs = PrefsManager(this)
        createNotificationChannel()
        registerStepSensor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification(db.getStepsForDate(StepUtils.todayKey()))
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        StepWidgetProvider.updateAllWidgets(this)
        return START_STICKY
    }

    private fun registerStepSensor() {
        val stepDetector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        if (stepDetector != null) {
            sensorMode = 1
            // maxReportLatencyUs = 0 — отключает пачки по 10 шагов, считает каждый шаг сразу (+1)
            sensorManager.registerListener(this, stepDetector, SensorManager.SENSOR_DELAY_FASTEST, 0)
            return
        }
        val stepCounter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (stepCounter != null) {
            sensorMode = 2
            sensorManager.registerListener(this, stepCounter, SensorManager.SENSOR_DELAY_FASTEST, 0)
            return
        }
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            sensorMode = 3
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME, 0)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (sensorMode == 1 && event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            db.addStepsForToday(1)
            updateNotificationAndWidget()
            sendBroadcast(Intent(ACTION_STEPS_UPDATED).setPackage(packageName))
        } else if (sensorMode == 2 && event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            val totalSinceBoot = event.values[0]
            val today = StepUtils.todayKey()
            val lastTotal = prefs.lastSensorTotal
            if (lastTotal < 0f || totalSinceBoot < lastTotal) {
                prefs.lastSensorTotal = totalSinceBoot
                prefs.lastSensorDate = today
                return
            }
            val delta = (totalSinceBoot - lastTotal).toInt()
            if (delta > 0) {
                prefs.lastSensorTotal = totalSinceBoot
                prefs.lastSensorDate = today
                db.addStepsForToday(delta)
                updateNotificationAndWidget()
                sendBroadcast(Intent(ACTION_STEPS_UPDATED).setPackage(packageName))
            }
        } else if (sensorMode == 3 && event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val mag = sqrt((x * x + y * y + z * z).toDouble()).toFloat()
            gravityFiltered = 0.85f * gravityFiltered + 0.15f * mag
            val linear = mag - gravityFiltered
            val now = System.currentTimeMillis()
            if (linear > 2.4f && now - lastAccelPeakTime > 340L) {
                lastAccelPeakTime = now
                db.addStepsForToday(1)
                updateNotificationAndWidget()
                sendBroadcast(Intent(ACTION_STEPS_UPDATED).setPackage(packageName))
            }
        }
    }

    private fun updateNotificationAndWidget() {
        val steps = db.getStepsForDate(StepUtils.todayKey())
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(steps))
        StepWidgetProvider.updateAllWidgets(this)
    }

    private fun buildNotification(steps: Int): Notification {
        val goal = prefs.dailyGoal
        val pct = ((steps.toFloat() / goal.toFloat()) * 100f).roundToInt().coerceIn(0, 100)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val customView = RemoteViews(packageName, R.layout.notif_lockscreen).apply {
            setTextViewText(R.id.notif_steps, StepUtils.formatNum(steps))
            setTextViewText(R.id.notif_goal, "из ${StepUtils.formatNum(goal)} шагов")
            setProgressBar(R.id.notif_progress, 100, pct, false)
        }

        val visibility = if (prefs.lockscreenEnabled) {
            NotificationCompat.VISIBILITY_PUBLIC
        } else {
            NotificationCompat.VISIBILITY_SECRET
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_steps_notif)
            .setColor(0xFF00D2FF.toInt())
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(customView)
            .setCustomBigContentView(customView)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(visibility)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(pi)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Шагомер на экране блокировки",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Показывает шаги и прогресс на экране блокировки"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

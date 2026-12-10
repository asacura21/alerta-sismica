package com.tuapp.alertasismica

import android.app.*
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import kotlin.math.sqrt

class SeismicMonitorService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var alarmRingtone: Ringtone? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var lastEventId = ""

    private val gravity = FloatArray(3)
    private var isStationary = true
    private var lastMovementTime = 0L
    private var tremorScore = 0

    // Coordenadas de referencia (Caracas / Miranda, Venezuela)
    private val myLat = 10.4806
    private val myLon = -66.9036
    private val radiusKm = 400.0

    companion object {
        const val ACTION_STOP_ALARM = "com.tuapp.alertasismica.ACTION_STOP_ALARM"
        var currentThreshold: Float = 0.18f
        var onMagnitudeUpdate: ((Float) -> Unit)? = null
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildForegroundNotification("Vigilancia sísmica activa (Sensores + Red)"))

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SismoApp::SeismicWakeLock"
        )
        wakeLock?.acquire()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        alarmRingtone = RingtoneManager.getRingtone(applicationContext, alarmUri)?.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
        }

        startNetworkMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        startForeground(1, buildForegroundNotification("Vigilancia sísmica activa (Sensores + Red)"))

        if (intent?.action == ACTION_STOP_ALARM) {
            stopAlarm()
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return

        val alpha = 0.8f
        gravity[0] = alpha * gravity[0] + (1 - alpha) * event.values[0]
        gravity[1] = alpha * gravity[1] + (1 - alpha) * event.values[1]
        gravity[2] = alpha * gravity[2] + (1 - alpha) * event.values[2]

        val linearX = event.values[0] - gravity[0]
        val linearY = event.values[1] - gravity[1]
        val linearZ = event.values[2] - gravity[2]

        val magnitude = sqrt(linearX * linearX + linearY * linearY + linearZ * linearZ)
        onMagnitudeUpdate?.invoke(magnitude)

        if (magnitude > 3.5f) {
            isStationary = false
            lastMovementTime = System.currentTimeMillis()
            tremorScore = 0
            return
        }

        if (!isStationary && System.currentTimeMillis() - lastMovementTime > 10_000) {
            isStationary = true
        }

        if (isStationary && magnitude in currentThreshold..1.8f) {
            tremorScore++
            if (tremorScore >= 35) {
                tremorScore = 0
                triggerSeismicAlarm("¡VIBRACIÓN SÍSMICA DETECTADA POR SENSOR LOCAL!")
            }
        } else if (tremorScore > 0) {
            tremorScore--
        }
    }

    private fun startNetworkMonitor() {
        serviceScope.launch {
            while (isActive) {
                try {
                    val urlStr = "https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson" +
                        "&latitude=$myLat&longitude=$myLon&maxradiuskm=$radiusKm&minmagnitude=3.5&limit=1"
                    val response = URL(urlStr).readText()
                    val json = JSONObject(response)
                    val features = json.getJSONArray("features")

                    if (features.length() > 0) {
                        val latest = features.getJSONObject(0)
                        val id = latest.getString("id")
                        val props = latest.getJSONObject("properties")
                        val mag = props.getDouble("mag")
                        val place = props.getString("place")
                        val time = props.getLong("time")

                        val isRecent = (System.currentTimeMillis() - time) < 180_000
                        if (id != lastEventId && isRecent) {
                            lastEventId = id
                            triggerSeismicAlarm("¡ALERTA DE RED! Sismo M$mag en $place")
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                delay(10_000)
            }
        }
    }

    private fun triggerSeismicAlarm(message: String) {
        if (alarmRingtone?.isPlaying == false) {
            alarmRingtone?.play()
        }

        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        val pattern = longArrayOf(0, 500, 200, 500, 200, 800)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 0)
        }

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(2, buildAlertNotification(message))
    }

    fun stopAlarm() {
        alarmRingtone?.stop()
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        vibrator.cancel()
    }

    private fun buildForegroundNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "SEISMIC_MONITOR_CHANNEL")
            .setContentTitle("Monitor Sísmico Activo")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setOngoing(true)
            .build()
    }

    private fun buildAlertNotification(alertText: String): Notification {
        return NotificationCompat.Builder(this, "SEISMIC_ALERT_CHANNEL")
            .setContentTitle("⚠️ ¡ALERTA SÍSMICA!")
            .setContentText(alertText)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val monitorChannel = NotificationChannel(
                "SEISMIC_MONITOR_CHANNEL",
                "Monitoreo en Segundo Plano",
                NotificationManager.IMPORTANCE_LOW
            )
            val alertChannel = NotificationChannel(
                "SEISMIC_ALERT_CHANNEL",
                "Alertas de Sismo",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(monitorChannel)
            manager.createNotificationChannel(alertChannel)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        sensorManager.unregisterListener(this)
        serviceScope.cancel()
        stopAlarm()
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
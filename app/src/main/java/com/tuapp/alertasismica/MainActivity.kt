package com.tuapp.alertasismica

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvMagnitude: TextView
    private lateinit var tvThreshold: TextView
    private lateinit var seekSensitivity: SeekBar
    private lateinit var seismographView: SeismographView

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        startSeismicService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvMagnitude = findViewById(R.id.tvMagnitude)
        tvThreshold = findViewById(R.id.tvThreshold)
        seekSensitivity = findViewById(R.id.seekSensitivity)
        seismographView = findViewById(R.id.seismographView)

        val btnStart = findViewById<Button>(R.id.btnStart)
        val btnStop = findViewById<Button>(R.id.btnStop)
        val btnMute = findViewById<Button>(R.id.btnMute)

        // Sincronizar umbral inicial (progress 13 + 5 = 18 -> 0.18 m/s²)
        val initialThreshold = (seekSensitivity.progress + 5) / 100f
        SeismicMonitorService.currentThreshold = initialThreshold
        seismographView.threshold = initialThreshold
        tvThreshold.text = String.format("Umbral de alerta: %.2f m/s²", initialThreshold)

        seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val threshold = (progress + 5) / 100f
                SeismicMonitorService.currentThreshold = threshold
                seismographView.threshold = threshold
                tvThreshold.text = String.format("Umbral de alerta: %.2f m/s²", threshold)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnStart.setOnClickListener {
            checkNotificationPermissionAndStart()
        }

        btnStop.setOnClickListener {
            stopSeismicService()
        }

        btnMute.setOnClickListener {
            val stopAlarmIntent = Intent(this, SeismicMonitorService::class.java).apply {
                action = SeismicMonitorService.ACTION_STOP_ALARM
            }
            startService(stopAlarmIntent)
        }
    }

    override fun onResume() {
        super.onResume()
        SeismicMonitorService.onMagnitudeUpdate = { magnitude ->
            runOnUiThread {
                seismographView.pushSample(magnitude)
                tvMagnitude.text = String.format("Vibración actual: %.2f m/s²", magnitude)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        SeismicMonitorService.onMagnitudeUpdate = null
    }

    private fun checkNotificationPermissionAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startSeismicService()
    }

    private fun startSeismicService() {
        val intent = Intent(this, SeismicMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
        tvStatus.text = "Estado: VIGILANDO (Servicio activo)"
    }

    private fun stopSeismicService() {
        val intent = Intent(this, SeismicMonitorService::class.java)
        stopService(intent)
        tvStatus.text = "Estado: DETENIDO"
    }
}
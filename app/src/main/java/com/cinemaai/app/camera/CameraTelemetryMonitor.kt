package com.cinemaai.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.content.Intent
import android.content.IntentFilter
import android.os.Environment
import android.annotation.SuppressLint
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Reads REAL device telemetry for Cinema Camera Pro:
 * - Free storage (GB)
 * - Battery percentage & temperature (°C)
 * - Android Thermal Status (API 29+)
 * - Real Horizon Level roll° & pitch° via Accelerometer
 * - Standby Audio Level Meter (dB / peak 0..1) when recorder is NOT holding the microphone!
 */
class CameraTelemetryMonitor(private val context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile var horizonRollDeg: Float = 0f
        private set
    @Volatile var pitchDeg: Float = 0f
        private set
    @Volatile var standbyAudioDb: Float = -60f
        private set
    @Volatile var standbyAudioPeak: Float = 0f
        private set

    private var meterThread: Thread? = null
    @Volatile private var meterRunning = false
    private var smoothRoll = 0f
    private var smoothPitch = 0f

    fun startSensors() {
        accelSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stopSensors() {
        sensorManager?.unregisterListener(this)
    }

    @SuppressLint("MissingPermission")
    fun startStandbyMicMeter() {
        if (meterRunning) return
        meterRunning = true
        meterThread = Thread({
            var rec: AudioRecord? = null
            try {
                val sr = 44100
                val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val bufSz = maxOf(minBuf, 4096)
                rec = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSz)
                if (rec.state != AudioRecord.STATE_INITIALIZED) return@Thread
                rec.startRecording()
                val buf = ByteArray(2048)
                while (meterRunning) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 1) {
                        var sumSq = 0.0
                        var peak = 0
                        var i = 0
                        while (i + 1 < read) {
                            val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toInt()
                            val av = if (s < 0) -s else s
                            if (av > peak) peak = av
                            sumSq += (s * s).toDouble()
                            i += 2
                        }
                        val rms = sqrt(sumSq / (read / 2)) / 32768.0
                        standbyAudioDb = (20.0 * Math.log10(rms.coerceAtLeast(1e-4))).toFloat().coerceIn(-60f, 0f)
                        standbyAudioPeak = (peak / 32768f).coerceIn(0f, 1f)
                    }
                    Thread.sleep(60L)
                }
            } catch (_: Exception) {
                // Silent fallback if mic permission missing or held by another session
            } finally {
                try { rec?.stop() } catch (_: Exception) {}
                try { rec?.release() } catch (_: Exception) {}
            }
        }, "CinemaStandbyMic").apply { start() }
    }

    fun stopStandbyMicMeter() {
        meterRunning = false
        try { meterThread?.join(350L) } catch (_: Exception) {}
        meterThread = null
    }

    fun readSystemSnapshot(): Triple<Float, Pair<Int, Float>, Pair<String, Boolean>> {
        // 1. Free storage in GB
        val freeGb = runCatching {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val stat = StatFs(dir.path)
            (stat.availableBytes / (1024.0 * 1024.0 * 1024.0)).toFloat()
        }.getOrDefault(0f)

        // 2. Battery % & temperature °C
        val battIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val battPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
        val tempTenths = battIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val battTempC = tempTenths / 10f

        // 3. Thermal status (API 29+)
        val (thermalAr, thermalWarn) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            when (pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) {
                PowerManager.THERMAL_STATUS_NONE -> "ممتازة" to false
                PowerManager.THERMAL_STATUS_LIGHT -> "دافئة قليلًا" to false
                PowerManager.THERMAL_STATUS_MODERATE -> "متوسطة" to true
                PowerManager.THERMAL_STATUS_SEVERE -> "مرتفعة" to true
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "حرجة!" to true
                else -> "عادية" to false
            }
        } else {
            if (battTempC >= 43f) "مرتفعة" to true else if (battTempC >= 38f) "دافئة" to false else "ممتازة" to false
        }

        return Triple(freeGb, battPct to battTempC, thermalAr to thermalWarn)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        val rawRoll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
        val rawPitch = Math.toDegrees(atan2(az.toDouble(), sqrt((ax * ax + ay * ay).toDouble()))).toFloat()
        smoothRoll = smoothRoll * 0.80f + rawRoll * 0.20f
        smoothPitch = smoothPitch * 0.80f + rawPitch * 0.20f
        horizonRollDeg = smoothRoll
        pitchDeg = smoothPitch
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

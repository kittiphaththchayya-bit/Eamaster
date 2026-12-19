package com.equalizer.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

class EqualizerService : Service() {

    companion object {
        private const val TAG = "EqualizerService"
        private const val CHANNEL_ID = "eq_service_channel"
        private const val NOTIFICATION_ID = 1001
        private const val PREFS_NAME = "eq_prefs"
    }

    private val binder = LocalBinder()
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var isEqEnabled = false

    inner class LocalBinder : Binder() {
        fun getService(): EqualizerService = this@EqualizerService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initAudioEffects()
        startForeground(NOTIFICATION_ID, buildNotification())
        loadSettings()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun initAudioEffects() {
        try {
            val sessionId = 0
            equalizer = Equalizer(0, sessionId).apply { enabled = false }
            bassBoost = BassBoost(0, sessionId).apply {
                enabled = false
                setStrength(0)
            }
            virtualizer = Virtualizer(0, sessionId).apply {
                enabled = false
                setStrength(0)
            }
            Log.i(TAG, "Audio effects initialized. Bands: ${equalizer?.numberOfBands}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init audio effects", e)
        }
    }

    fun setEnabled(enabled: Boolean) {
        isEqEnabled = enabled
        try {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled && (bassBoost?.roundedStrength ?: 0) > 0
            virtualizer?.enabled = enabled && (virtualizer?.roundedStrength ?: 0) > 0
            saveSettings()
            updateNotification()
        } catch (e: Exception) {
            Log.e(TAG, "setEnabled error", e)
        }
    }

    fun isEnabled(): Boolean = isEqEnabled
    fun getNumberOfBands(): Int = equalizer?.numberOfBands?.toInt() ?: 5
    fun getBandLevelRange(): ShortArray = equalizer?.bandLevelRange ?: shortArrayOf(-1500, 1500)

    fun getCenterFreq(band: Int): Int {
        return try { equalizer?.getCenterFreq(band.toShort()) ?: 0 } catch (e: Exception) { 0 }
    }

    fun getBandLevel(band: Int): Short {
        return try { equalizer?.getBandLevel(band.toShort()) ?: 0 } catch (e: Exception) { 0 }
    }

    fun setBandLevel(band: Int, level: Short) {
        try {
            equalizer?.setBandLevel(band.toShort(), level)
            saveSettings()
        } catch (e: Exception) {
            Log.e(TAG, "setBandLevel error", e)
        }
    }

    fun setBassBoost(strength: Int) {
        try {
            bassBoost?.setStrength(strength.toShort())
            if (isEqEnabled) bassBoost?.enabled = strength > 0
            saveSettings()
        } catch (e: Exception) {
            Log.e(TAG, "setBassBoost error", e)
        }
    }

    fun getBassBoostStrength(): Int = bassBoost?.roundedStrength?.toInt() ?: 0

    fun setVirtualizer(strength: Int) {
        try {
            virtualizer?.setStrength(strength.toShort())
            if (isEqEnabled) virtualizer?.enabled = strength > 0
            saveSettings()
        } catch (e: Exception) {
            Log.e(TAG, "setVirtualizer error", e)
        }
    }

    fun getVirtualizerStrength(): Int = virtualizer?.roundedStrength?.toInt() ?: 0

    fun getPresetNames(): List<String> {
        val names = mutableListOf("Custom")
        try {
            val eq = equalizer ?: return names
            for (i in 0 until eq.numberOfPresets) {
                names.add(eq.getPresetName(i.toShort()))
            }
        } catch (e: Exception) {
            names.addAll(listOf("Normal", "Classical", "Dance", "Flat", "Folk", "Heavy Metal", "Hip Hop", "Jazz", "Pop", "Rock"))
        }
        return names
    }

    fun applyPreset(presetIndex: Int) {
        try {
            equalizer?.usePreset(presetIndex.toShort())
            saveSettings()
        } catch (e: Exception) {
            Log.e(TAG, "applyPreset error", e)
        }
    }

    fun resetAll() {
        try {
            val range = getBandLevelRange()
            val mid = ((range[0] + range[1]) / 2).toShort()
            for (i in 0 until getNumberOfBands()) {
                equalizer?.setBandLevel(i.toShort(), mid)
            }
            bassBoost?.setStrength(0)
            virtualizer?.setStrength(0)
            setEnabled(false)
            saveSettings()
        } catch (e: Exception) {
            Log.e(TAG, "resetAll error", e)
        }
    }

    private fun saveSettings() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putBoolean("enabled", isEqEnabled)
        equalizer?.let { eq ->
            for (i in 0 until eq.numberOfBands.toInt()) {
                editor.putInt("band_$i", eq.getBandLevel(i.toShort()).toInt())
            }
        }
        editor.putInt("bass", getBassBoostStrength())
        editor.putInt("virtualizer", getVirtualizerStrength())
        editor.apply()
    }

    private fun loadSettings() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        isEqEnabled = prefs.getBoolean("enabled", false)
        equalizer?.let { eq ->
            val range = eq.bandLevelRange
            val mid = ((range[0] + range[1]) / 2)
            for (i in 0 until eq.numberOfBands.toInt()) {
                val level = prefs.getInt("band_$i", mid).toShort()
                try { eq.setBandLevel(i.toShort(), level) } catch (_: Exception) {}
            }
        }
        try {
            bassBoost?.setStrength(prefs.getInt("bass", 0).toShort())
            virtualizer?.setStrength(prefs.getInt("virtualizer", 0).toShort())
        } catch (_: Exception) {}
        setEnabled(isEqEnabled)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Equalizer Service", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "แสดงสถานะ Equalizer ที่ทำงานพื้นหลัง"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val status = if (isEqEnabled) "เปิดอยู่" else "ปิดอยู่"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("EQ Master")
            .setContentText("Equalizer $status • ทำงานพื้นหลัง")
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        try {
            equalizer?.release()
            bassBoost?.release()
            virtualizer?.release()
        } catch (_: Exception) {}
        super.onDestroy()
    }
}

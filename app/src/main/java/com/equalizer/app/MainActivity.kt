package com.equalizer.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.LayoutInflater
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.equalizer.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var equalizerService: EqualizerService? = null
    private var isBound = false
    private val bandViews = mutableListOf<BandViewHolder>()

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Toast.makeText(this, "ต้องการ permission เพื่อแสดง notification", Toast.LENGTH_SHORT).show()
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as EqualizerService.LocalBinder
            equalizerService = binder.getService()
            isBound = true
            setupUI()
            updateUIFromService()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            equalizerService = null
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        requestNotificationPermission()
        startAndBindService()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun startAndBindService() {
        val intent = Intent(this, EqualizerService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun setupUI() {
        val service = equalizerService ?: return

        binding.switchEnable.setOnCheckedChangeListener { _, isChecked ->
            service.setEnabled(isChecked)
            binding.tvStatus.text = if (isChecked) "Equalizer เปิดอยู่ • ทำงานพื้นหลัง" else "Equalizer ปิดอยู่"
        }

        val presets = service.getPresetNames()
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, presets)
        binding.spinnerPresets.adapter = adapter
        binding.spinnerPresets.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                if (position > 0) {
                    service.applyPreset(position - 1)
                    updateBandSliders()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        buildEqBands(service)

        binding.seekBassBoost.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) service.setBassBoost(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.seekVirtualizer.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) service.setVirtualizer(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.btnReset.setOnClickListener {
            service.resetAll()
            updateUIFromService()
            binding.spinnerPresets.setSelection(0)
            Toast.makeText(this, "รีเซ็ตเรียบร้อย", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildEqBands(service: EqualizerService) {
        binding.layoutEqBands.removeAllViews()
        bandViews.clear()
        val numberOfBands = service.getNumberOfBands()
        val minLevel = service.getBandLevelRange()[0]
        val maxLevel = service.getBandLevelRange()[1]
        val range = maxLevel - minLevel

        for (i in 0 until numberOfBands) {
            val bandView = LayoutInflater.from(this).inflate(R.layout.item_eq_band, binding.layoutEqBands, false)
            val tvFreq = bandView.findViewById<TextView>(R.id.tvFreq)
            val seekBand = bandView.findViewById<SeekBar>(R.id.seekBand)
            val tvGain = bandView.findViewById<TextView>(R.id.tvGain)

            tvFreq.text = formatFreq(service.getCenterFreq(i))
            seekBand.max = range
            val currentLevel = service.getBandLevel(i)
            seekBand.progress = currentLevel - minLevel
            tvGain.text = formatGain(currentLevel)

            val bandIndex = i
            seekBand.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val level = (progress + minLevel).toShort()
                        service.setBandLevel(bandIndex, level)
                        tvGain.text = formatGain(level)
                        binding.spinnerPresets.setSelection(0)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })

            bandViews.add(BandViewHolder(tvFreq, seekBand, tvGain, minLevel))
            binding.layoutEqBands.addView(bandView)
        }
    }

    private fun updateUIFromService() {
        val service = equalizerService ?: return
        binding.switchEnable.isChecked = service.isEnabled()
        binding.tvStatus.text = if (service.isEnabled()) "Equalizer เปิดอยู่ • ทำงานพื้นหลัง" else "Equalizer ปิดอยู่"
        binding.seekBassBoost.progress = service.getBassBoostStrength()
        binding.seekVirtualizer.progress = service.getVirtualizerStrength()
        updateBandSliders()
    }

    private fun updateBandSliders() {
        val service = equalizerService ?: return
        val minLevel = service.getBandLevelRange()[0]
        bandViews.forEachIndexed { index, holder ->
            val level = service.getBandLevel(index)
            holder.seekBar.progress = level - minLevel
            holder.tvGain.text = formatGain(level)
        }
    }

    private fun formatFreq(milliHz: Int): String {
        val hz = milliHz / 1000
        return if (hz >= 1000) String.format("%.1f kHz", hz / 1000.0) else "$hz Hz"
    }

    private fun formatGain(level: Short): String {
        return String.format("%+.1f dB", level / 100.0)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
    }

    data class BandViewHolder(
        val tvFreq: TextView,
        val seekBar: SeekBar,
        val tvGain: TextView,
        val minLevel: Short
    )
}

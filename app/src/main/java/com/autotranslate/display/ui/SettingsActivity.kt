package com.autotranslate.display.ui

import android.os.Bundle
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.autotranslate.display.R
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        loadCurrentValues()

        binding.seekOverlayAlpha.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvAlphaLabel.text = "Overlay Opacity: ${80 + progress}"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.btnSaveSettings.setOnClickListener {
            saveValues()
        }
    }

    private fun loadCurrentValues() {
        when (prefs.customApiProvider) {
            PrefsManager.PROVIDER_GEMINI -> binding.rbGemini.isChecked = true
            PrefsManager.PROVIDER_DEEPL -> binding.rbDeepL.isChecked = true
            else -> binding.rbOpenAi.isChecked = true
        }
        binding.etApiUrl.setText(prefs.customApiUrl)
        binding.etApiModel.setText(prefs.customApiModel)
        binding.etApiKey.setText(prefs.customApiKey)

        binding.switchHints.isChecked = prefs.translateHints
        binding.switchToasts.isChecked = prefs.translateToasts
        binding.switchWebView.isChecked = prefs.translateWebView
        binding.switchCustomLayouts.isChecked = prefs.translateCustomLayouts

        val alpha = prefs.overlayAlpha
        binding.seekOverlayAlpha.progress = (alpha - 80).coerceIn(0, 175)
        binding.tvAlphaLabel.text = "Overlay Opacity: $alpha"
        binding.etBridgePort.setText(prefs.bridgePort.toString())
    }

    private fun saveValues() {
        prefs.customApiProvider = when (binding.rgProvider.checkedRadioButtonId) {
            R.id.rbGemini -> PrefsManager.PROVIDER_GEMINI
            R.id.rbDeepL -> PrefsManager.PROVIDER_DEEPL
            else -> PrefsManager.PROVIDER_OPENAI
        }
        prefs.customApiUrl = binding.etApiUrl.text?.toString().orEmpty()
        prefs.customApiModel = binding.etApiModel.text?.toString().orEmpty()
        prefs.customApiKey = binding.etApiKey.text?.toString().orEmpty()

        prefs.translateHints = binding.switchHints.isChecked
        prefs.translateToasts = binding.switchToasts.isChecked
        prefs.translateWebView = binding.switchWebView.isChecked
        prefs.translateCustomLayouts = binding.switchCustomLayouts.isChecked

        prefs.overlayAlpha = 80 + binding.seekOverlayAlpha.progress
        val port = binding.etBridgePort.text?.toString()?.toIntOrNull()
        if (port != null && port in 1024..65535) {
            prefs.bridgePort = port
        }

        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}

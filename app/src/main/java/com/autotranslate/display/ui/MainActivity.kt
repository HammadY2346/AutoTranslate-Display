package com.autotranslate.display.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.autotranslate.display.BuildConfig
import com.autotranslate.display.R
import com.autotranslate.display.accessibility.ScreenTranslateAccessibilityService
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.databinding.ActivityMainBinding
import com.autotranslate.display.engine.TranslationRepository
import com.autotranslate.display.ipc.TranslationHubService
import com.autotranslate.display.overlay.FloatingAssistService
import com.autotranslate.display.util.LSPosedStatus
import com.autotranslate.display.util.RootHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var repo: TranslationRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        repo = TranslationRepository.getInstance(this)

        requestNotificationPermissionIfNeeded()
        setupControls()
    }

    override fun onResume() {
        super.onResume()
        refreshStatusCards()
    }

    private fun setupControls() {
        binding.switchMaster.isChecked = prefs.isEnabled
        binding.switchMaster.setOnCheckedChangeListener { _, isChecked ->
            prefs.isEnabled = isChecked
        }

        when (prefs.engineType) {
            PrefsManager.ENGINE_MLKIT_OFFLINE -> binding.rbMlKit.isChecked = true
            PrefsManager.ENGINE_CUSTOM_API -> binding.rbCustomApi.isChecked = true
            else -> binding.rbGoogleFree.isChecked = true
        }

        binding.rgEngine.setOnCheckedChangeListener { _, checkedId ->
            prefs.engineType = when (checkedId) {
                R.id.rbMlKit -> PrefsManager.ENGINE_MLKIT_OFFLINE
                R.id.rbCustomApi -> PrefsManager.ENGINE_CUSTOM_API
                else -> PrefsManager.ENGINE_GOOGLE_FREE
            }
        }

        binding.btnEnableAccessibilityRoot.setOnClickListener {
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    RootHelper.grantNotificationPermissionViaRoot(this@MainActivity)
                    RootHelper.grantOverlayPermissionViaRoot(this@MainActivity)
                    RootHelper.enableAccessibilityViaRoot(this@MainActivity)
                }
                val msg = if (res.success) {
                    "Accessibility & Overlay permissions enabled via Root!"
                } else {
                    "Root auto-enable failed: ${res.output}"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                refreshStatusCards()
            }
        }

        binding.btnOpenAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnToggleHub.setOnClickListener {
            if (TranslationHubService.isRunning) {
                startService(
                    Intent(this, TranslationHubService::class.java)
                        .setAction(TranslationHubService.ACTION_STOP)
                )
                binding.btnToggleHub.postDelayed({ refreshStatusCards() }, 300)
            } else {
                val intent = Intent(this, TranslationHubService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                binding.btnToggleHub.postDelayed({ refreshStatusCards() }, 300)
            }
        }

        binding.btnToggleFloatingAssist.setOnClickListener {
            if (FloatingAssistService.isRunning) {
                startService(
                    Intent(this, FloatingAssistService::class.java)
                        .setAction(FloatingAssistService.ACTION_STOP)
                )
                binding.btnToggleFloatingAssist.postDelayed({ refreshStatusCards() }, 300)
                return@setOnClickListener
            }

            lifecycleScope.launch {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    withContext(Dispatchers.IO) {
                        RootHelper.grantOverlayPermissionViaRoot(this@MainActivity)
                        RootHelper.grantNotificationPermissionViaRoot(this@MainActivity)
                    }
                }
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Enable 'Display over other apps' for AutoTranslate Display",
                        Toast.LENGTH_LONG
                    ).show()
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                    return@launch
                }

                val intent = Intent(this@MainActivity, FloatingAssistService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                binding.btnToggleFloatingAssist.postDelayed({ refreshStatusCards() }, 300)
            }
        }

        binding.btnMlKitAction.setOnClickListener {
            binding.btnMlKitAction.isEnabled = false
            repo.mlKitEngine.checkModelDownloaded { downloaded ->
                if (downloaded) {
                    repo.mlKitEngine.deleteModel {
                        binding.btnMlKitAction.isEnabled = true
                        refreshMlKitStatus()
                    }
                } else {
                    binding.tvMlKitStatus.text = "ML Kit Model: Downloading ZH->EN..."
                    repo.mlKitEngine.downloadModel { ok, err ->
                        binding.btnMlKitAction.isEnabled = true
                        if (!ok) {
                            Toast.makeText(this, err ?: "Download error", Toast.LENGTH_LONG).show()
                        }
                        refreshMlKitStatus()
                    }
                }
            }
        }

        binding.btnTargetApps.setOnClickListener {
            startActivity(Intent(this, AppListActivity::class.java))
        }

        binding.btnGlossary.setOnClickListener {
            startActivity(Intent(this, GlossaryActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnRunTest.setOnClickListener {
            val input = binding.etTestInput.text?.toString().orEmpty().trim()
            if (input.isEmpty()) return@setOnClickListener
            binding.tvTestOutput.text = "Translating..."
            lifecycleScope.launch {
                val start = System.currentTimeMillis()
                val out = withContext(Dispatchers.IO) {
                    repo.translateBatch(listOf(input))
                }
                val elapsed = System.currentTimeMillis() - start
                val translated = out[input] ?: "(Translation failed / offline?)"
                binding.tvTestOutput.text = "$translated\n[${elapsed}ms • Engine: ${prefs.engineType}]"
            }
        }
    }

    private fun refreshStatusCards() {
        val lsposedActive = LSPosedStatus.isModuleActive(this)
        binding.tvLsposedStatus.text = if (lsposedActive) {
            "LSPosed Module: ACTIVE (v${BuildConfig.VERSION_NAME} • In-Place Hook Ready)"
        } else {
            "LSPosed Module: Inactive (Enable in LSPosed Manager & select CoolApk)"
        }
        binding.tvLsposedStatus.setTextColor(
            ContextCompat.getColor(this, if (lsposedActive) R.color.accent_green else R.color.accent_amber)
        )

        val a11yRunning = ScreenTranslateAccessibilityService.isServiceConnected
        binding.tvAccessibilityStatus.text = if (a11yRunning) {
            "Accessibility Overlay: RUNNING"
        } else {
            "Accessibility Overlay: Off (Fallback mode)"
        }
        binding.tvAccessibilityStatus.setTextColor(
            ContextCompat.getColor(this, if (a11yRunning) R.color.accent_green else R.color.text_secondary)
        )

        val hubRunning = TranslationHubService.isRunning
        binding.tvHubStatus.text = if (hubRunning) {
            "Localhost Hub Bridge: RUNNING (127.0.0.1:${prefs.bridgePort})"
        } else {
            "Localhost Hub Bridge: Stopped"
        }
        binding.btnToggleHub.text = if (hubRunning) "Stop Hub Bridge Service" else "Start Hub Bridge Service"

        val assistRunning = FloatingAssistService.isRunning
        binding.tvFloatingAssistStatus.text = if (assistRunning) {
            "Floating Assist (Image OCR + Smart Search): RUNNING"
        } else {
            "Floating Assist (Image OCR + Smart Search): Stopped"
        }
        binding.tvFloatingAssistStatus.setTextColor(
            ContextCompat.getColor(this, if (assistRunning) R.color.accent_green else R.color.text_secondary)
        )
        binding.btnToggleFloatingAssist.text = if (assistRunning) {
            "Stop Floating Bubble"
        } else {
            "Start Floating Bubble (Image OCR & Search)"
        }

        lifecycleScope.launch {
            val rooted = withContext(Dispatchers.IO) { RootHelper.isRootAvailable() }
            binding.tvRootStatus.text = if (rooted) {
                "Root Access: GRANTED (su available)"
            } else {
                "Root Access: Not detected"
            }
            binding.tvRootStatus.setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    if (rooted) R.color.accent_green else R.color.text_secondary
                )
            )
            binding.btnEnableAccessibilityRoot.isEnabled = rooted
        }

        refreshMlKitStatus()
    }

    private fun refreshMlKitStatus() {
        repo.mlKitEngine.checkModelDownloaded { downloaded ->
            binding.tvMlKitStatus.text = if (downloaded) {
                "ML Kit Model: Downloaded (~30MB, Offline Ready)"
            } else {
                "ML Kit Model: Not downloaded"
            }
            binding.btnMlKitAction.text = if (downloaded) "Delete Model" else "Download Model"
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}

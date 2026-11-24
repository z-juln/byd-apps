package com.supershot.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var tutorialDone: Boolean
        get() = prefs.getBoolean(KEY_TUTORIAL, false)
        set(value) = prefs.edit().putBoolean(KEY_TUTORIAL, value).apply()

    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private lateinit var actionButton: Button

    private var captureLaunched = false
    private var waitingForOverlay = false
    private var notificationAsked: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATION, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATION, value).apply()

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            OverlayService.onReady = { ok ->
                if (!isDestroyed) {
                    if (ok) {
                        finish()
                    } else {
                        captureLaunched = false
                        showCapturePrompt()
                    }
                }
            }
            OverlayService.start(this, result.resultCode, data)
        } else {
            captureLaunched = false
            showCapturePrompt()
        }
    }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        launchCapture()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (OverlayService.isRunning) {
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        titleView = findViewById(R.id.title)
        bodyView = findViewById(R.id.body)
        actionButton = findViewById(R.id.action)
        actionButton.setOnClickListener { onAction() }
        if (tutorialDone) advance()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (OverlayService.isRunning) finish()
    }

    override fun onResume() {
        super.onResume()
        if (OverlayService.isRunning) {
            finish()
            return
        }
        if (!tutorialDone || !waitingForOverlay) return
        if (Settings.canDrawOverlays(this)) {
            waitingForOverlay = false
            advance()
        } else {
            showOverlayPrompt()
        }
    }

    private fun onAction() {
        if (!tutorialDone) {
            tutorialDone = true
            advance()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            return
        }
        launchCapture()
    }

    private fun advance() {
        if (!Settings.canDrawOverlays(this)) {
            showOverlayPrompt()
            openOverlaySettings()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            !notificationAsked &&
            ActivityCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationAsked = true
            notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        launchCapture()
    }

    private fun launchCapture() {
        if (captureLaunched || OverlayService.isRunning) return
        if (!Settings.canDrawOverlays(this)) {
            showOverlayPrompt()
            return
        }
        captureLaunched = true
        val manager = getSystemService(android.media.projection.MediaProjectionManager::class.java)
        captureLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun showOverlayPrompt() {
        titleView.setText(R.string.app_name)
        bodyView.setText(R.string.need_overlay)
        actionButton.setText(R.string.go_overlay)
    }

    private fun showCapturePrompt() {
        titleView.setText(R.string.app_name)
        bodyView.setText(R.string.need_capture)
        actionButton.setText(R.string.go_capture)
    }

    private fun openOverlaySettings() {
        waitingForOverlay = true
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    companion object {
        private const val PREFS = "supershot"
        private const val KEY_TUTORIAL = "tutorial_done"
        private const val KEY_NOTIFICATION = "notification_asked"
    }
}

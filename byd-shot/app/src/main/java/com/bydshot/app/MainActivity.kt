package com.bydshot.app

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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
    private var launchJson = ""
    private var launchReady = false
    private var launchGateOpen = false
    private var launchDialog: AlertDialog? = null
    private var launchText: TextView? = null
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
        setContentView(R.layout.activity_main)
        titleView = findViewById(R.id.title)
        bodyView = findViewById(R.id.body)
        actionButton = findViewById(R.id.action)
        actionButton.setOnClickListener { onAction() }
        bodyView.setText(R.string.tutorial_body)
        noteLaunch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        noteLaunch(intent)
    }

    override fun onResume() {
        super.onResume()
        if (launchDialog?.isShowing == true || !launchGateOpen) return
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

    private fun noteLaunch(intent: Intent) {
        launchGateOpen = false
        launchJson = LaunchIntent.describe(intent, referrer)
        Log.i(TAG, launchJson)
        if (LaunchIntent.openedByXiaodi(intent)) {
            // 确认小迪参数后，这里直接全屏截图并保存，不再走教程。
        }
        if (launchReady) showLaunchDialog()
    }

    private fun showLaunchDialog() {
        val showing = launchDialog
        if (showing?.isShowing == true) {
            launchText?.text = launchJson
            return
        }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val text = TextView(this).apply {
            this.text = launchJson
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        launchText = text
        val scroll = ScrollView(this).apply {
            addView(text, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.launch_params)
            .setView(scroll)
            .setCancelable(true)
            .setPositiveButton(R.string.launch_got_it) { _, _ -> continueAfterLaunch() }
            .setOnCancelListener { continueAfterLaunch() }
            .create()
        dialog.setOnShowListener {
            val max = (resources.displayMetrics.heightPixels * 0.62f).toInt()
            scroll.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, max)
            scroll.requestLayout()
        }
        launchDialog = dialog
        dialog.show()
    }

    private fun continueAfterLaunch() {
        if (launchGateOpen) return
        launchGateOpen = true
        if (OverlayService.isRunning) {
            finish()
            return
        }
        if (tutorialDone) advance()
    }

    override fun onPostResume() {
        super.onPostResume()
        launchReady = true
        if (launchJson.isNotEmpty() && !launchGateOpen) showLaunchDialog()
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

    override fun onDestroy() {
        launchDialog?.setOnCancelListener(null)
        launchDialog?.dismiss()
        launchDialog = null
        super.onDestroy()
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
        private const val TAG = "BYDShot"
        private const val PREFS = "bydshot"
        private const val KEY_TUTORIAL = "tutorial_done"
        private const val KEY_NOTIFICATION = "notification_asked"
    }
}

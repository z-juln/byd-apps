package com.supershot.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class OverlayService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    private var projection: MediaProjection? = null
    private var grabber: ScreenGrabber? = null
    private var bubbleView: BubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var editor: EditorOverlay? = null
    private var sourceRoot: FrameLayout? = null
    private val pins = mutableListOf<PinnedShot>()
    private var busy = false
    private var saving = false
    private var stopping = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                if (!stopping) {
                    toast(R.string.projection_stopped)
                    exit()
                }
            }
        }
    }

    private val callbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            val (width, height, dpi) = screenSize()
            grabber?.resize(width, height, dpi)
            clampBubble()
        }

        override fun onLowMemory() = Unit
    }

    override fun onCreate() {
        super.onCreate()
        registerComponentCallbacks(callbacks)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXIT) {
            exit()
            return START_NOT_STICKY
        }
        stopping = false
        startInForeground()
        if (isRunning && grabber != null) {
            notifyReady(true)
            return START_STICKY
        }
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (code != Activity.RESULT_OK || data == null) {
            failStart()
            return START_NOT_STICKY
        }
        val created = try {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        } catch (_: Exception) {
            null
        }
        if (created == null) {
            failStart()
            return START_NOT_STICKY
        }
        projection = created
        created.registerCallback(projectionCallback, mainHandler)
        val (width, height, dpi) = screenSize()
        grabber = ScreenGrabber(created, mainHandler).also { it.start(width, height, dpi) }
        if (!showBubble()) {
            toast(R.string.capture_failed)
            exit()
            notifyReady(false)
            return START_NOT_STICKY
        }
        isRunning = true
        notifyReady(true)
        return START_STICKY
    }

    override fun onDestroy() {
        exit()
        super.onDestroy()
    }

    private fun captureEdit() {
        if (busy || stopping || editor?.isShowing() == true) return
        busy = true
        setBubbleTouchable(false)
        setPinsVisible(false)
        grabber?.capture { bitmap ->
            busy = false
            setPinsVisible(true)
            if (stopping) {
                bitmap?.recycle()
                return@capture
            }
            if (bitmap == null) {
                setBubbleTouchable(true)
                toast(R.string.capture_failed)
                return@capture
            }
            openEditor(bitmap)
        } ?: run {
            busy = false
            setBubbleTouchable(true)
            setPinsVisible(true)
        }
    }

    private fun openEditor(bitmap: Bitmap) {
        val overlay = editor ?: EditorOverlay(
            context = this,
            windowManager = windowManager,
            onSave = { result -> onEditorSave(result) },
            onCancel = { closeEditor() },
            onPin = { result, bounds ->
                if (pinShot(result, bounds)) closeEditor()
            },
            onSaveFailed = { toast(R.string.save_failed) },
        ).also { editor = it }
        try {
            overlay.show(bitmap)
        } catch (_: Exception) {
            bitmap.recycle()
            setBubbleTouchable(true)
            toast(R.string.capture_failed)
        }
    }

    private fun onEditorSave(result: Bitmap) {
        if (saving || stopping) {
            result.recycle()
            return
        }
        saving = true
        io.execute {
            val file = File(cacheDir, ImageStore.fileName())
            val wrote = try {
                FileOutputStream(file).use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: Exception) {
                false
            }
            result.recycle()
            mainHandler.post {
                if (stopping) {
                    saving = false
                    file.delete()
                    return@post
                }
                if (!wrote) {
                    saving = false
                    file.delete()
                    toast(R.string.save_failed)
                    return@post
                }
                editor?.setWindowVisible(false)
                PendingSave.file = file
                PendingSave.listener = { status -> mainHandler.post { finishSave(status, file) } }
                try {
                    startActivity(
                        Intent(this, SaveLocationActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (_: Exception) {
                    PendingSave.listener = null
                    PendingSave.file = null
                    saving = false
                    file.delete()
                    editor?.setWindowVisible(true)
                    toast(R.string.save_failed)
                }
            }
        }
    }

    private fun finishSave(status: SaveStatus, file: File) {
        saving = false
        file.delete()
        if (stopping) return
        when (status) {
            SaveStatus.SAVED -> {
                closeEditor()
                toast(R.string.saved_folder)
            }
            SaveStatus.CANCELLED -> editor?.setWindowVisible(true)
            SaveStatus.FAILED -> {
                editor?.setWindowVisible(true)
                toast(R.string.save_failed)
            }
        }
    }

    private fun pinShot(bitmap: Bitmap, bounds: android.graphics.RectF): Boolean {
        val (screenWidth, screenHeight, _) = screenSize()
        val shot = PinnedShot(this, windowManager, bitmap) { pins.remove(it) }
        val shown = shot.show(bounds, screenWidth, screenHeight)
        if (!shown) {
            bitmap.recycle()
            toast(R.string.save_failed)
            return false
        }
        pins.add(shot)
        return true
    }

    private fun setPinsVisible(visible: Boolean) {
        pins.forEach { it.setVisible(visible) }
    }

    private fun closeEditor() {
        editor?.dismiss()
        if (!stopping) setBubbleTouchable(true)
    }

    private fun showBubble(): Boolean {
        if (bubbleView != null) {
            setBubbleTouchable(true)
            return true
        }
        val (screenWidth, screenHeight, _) = screenSize()
        val size = dp(76)
        val view = BubbleView(this).apply {
            onSingle = { captureEdit() }
            onLong = {
                if (editor?.isShowing() != true) showSource()
            }
            onDrag = { dx, dy -> moveBubble(dx, dy) }
            onDragEnd = { persistBubble() }
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            BUBBLE_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val savedX = prefs.getInt(KEY_X, Int.MIN_VALUE)
            x = if (savedX == Int.MIN_VALUE) screenWidth - size - dp(20) else savedX
            y = prefs.getInt(KEY_Y, (screenHeight - size) / 2)
        }
        return try {
            windowManager.addView(view, params)
            bubbleView = view
            bubbleParams = params
            clampBubble()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun moveBubble(distanceX: Float, distanceY: Float) {
        val params = bubbleParams ?: return
        val view = bubbleView ?: return
        params.x -= distanceX.toInt()
        params.y -= distanceY.toInt()
        clampBubble(update = false)
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun clampBubble(update: Boolean = true) {
        val params = bubbleParams ?: return
        val view = bubbleView ?: return
        val (screenWidth, screenHeight, _) = screenSize()
        params.x = params.x.coerceIn(0, (screenWidth - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenHeight - params.height).coerceAtLeast(0))
        if (!update) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun persistBubble() {
        val params = bubbleParams ?: return
        prefs.edit().putInt(KEY_X, params.x).putInt(KEY_Y, params.y).apply()
    }

    private fun setBubbleTouchable(touchable: Boolean) {
        val params = bubbleParams ?: return
        val view = bubbleView ?: return
        view.visibility = if (touchable) android.view.View.VISIBLE else android.view.View.INVISIBLE
        view.isEnabled = touchable
        params.flags = if (touchable) BUBBLE_FLAGS else BUBBLE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun startInForeground() {
        val channelId = "supershot"
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val exitIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_EXIT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .addAction(0, getString(R.string.notif_exit), exitIntent)
            .build()
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            // 32 == ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(NOTIFICATION_ID, notification, 32)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun failStart() {
        isRunning = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        notifyReady(false)
    }

    private fun notifyReady(ok: Boolean) {
        val callback = onReady
        onReady = null
        callback?.invoke(ok)
    }

    private fun exit() {
        if (stopping) return
        stopping = true
        saving = false
        isRunning = false
        try {
            unregisterComponentCallbacks(callbacks)
        } catch (_: Exception) {
        }
        editor?.dismiss()
        editor = null
        dismissSource()
        pins.toList().forEach { it.dismiss() }
        pins.clear()
        val view = bubbleView
        bubbleView = null
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        grabber?.release()
        grabber = null
        projection?.let { current ->
            try {
                current.unregisterCallback(projectionCallback)
            } catch (_: Exception) {
            }
            try {
                current.stop()
            } catch (_: Exception) {
            }
        }
        projection = null
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun showSource() {
        if (sourceRoot != null) {
            dismissSource()
            return
        }
        val (screenWidth, screenHeight) = screenPixels()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            isClickable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF01C1E24.toInt())
            }
        }
        card.addView(TextView(this).apply {
            text = getString(R.string.source_title)
            setTextColor(Color.WHITE)
            textSize = 20f
        })
        card.addView(sourceButton(R.string.source_author, "https://github.com/z-juln"))
        card.addView(sourceButton(R.string.source_code, "https://github.com/z-juln/byd-apps"))
        card.addView(sourceButton(R.string.source_close, null))
        val frame = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { dismissSource() }
            addView(card, FrameLayout.LayoutParams(
                dp(320),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ))
        }
        val params = WindowManager.LayoutParams(
            screenWidth,
            screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                setFitInsetsIgnoringVisibility(true)
            }
        }
        try {
            windowManager.addView(frame, params)
            sourceRoot = frame
        } catch (_: Exception) {
            toast(R.string.capture_failed)
        }
    }

    private fun sourceButton(label: Int, url: String?): Button {
        return Button(this).apply {
            text = getString(label)
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (url == null) 0xFF2A2E37.toInt() else 0xFF3D7EFF.toInt())
            }
            stateListAnimator = null
            setOnClickListener {
                if (url == null) dismissSource() else openLink(url)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            dismissSource()
        } catch (_: Exception) {
            toast(R.string.save_failed)
        }
    }

    private fun dismissSource() {
        val view = sourceRoot ?: return
        sourceRoot = null
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
    }

    private fun screenPixels(): Pair<Int, Int> {
        val (width, height, _) = screenSize()
        return width to height
    }

    private fun toast(message: Int) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Triple<Int, Int, Int> {
        val metrics = DisplayMetrics()
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        display?.getRealMetrics(metrics)
        return Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_EXIT = "com.supershot.app.EXIT"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val NOTIFICATION_ID = 7
        private const val PREFS = "supershot"
        private const val KEY_X = "bubble_x"
        private const val KEY_Y = "bubble_y"
        private const val BUBBLE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

        @Volatile
        var isRunning: Boolean = false

        var onReady: ((Boolean) -> Unit)? = null

        fun start(context: Context, code: Int, data: Intent) {
            val intent = Intent(context, OverlayService::class.java)
                .putExtra(EXTRA_CODE, code)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}

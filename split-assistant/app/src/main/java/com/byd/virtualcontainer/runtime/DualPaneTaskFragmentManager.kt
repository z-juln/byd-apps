package com.byd.virtualcontainer.runtime

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.window.TaskFragmentCreationParams
import android.window.TaskFragmentInfo
import android.window.TaskFragmentOrganizer
import android.window.TaskFragmentTransaction
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.WorkspaceRatio
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * Direct AOSP TaskFragmentOrganizer manager for Android 12L+ (API 32+).
 *
 * Unlike Jetpack SplitPairRule (which cannot match guest activities running in isolated
 * :p0 / :p1 processes), managing two explicit TaskFragments in the host process allows:
 * - primaryAppFragmentToken: hosts the first guest app
 * - otherPaneFragmentToken: hosts MainActivity (picker) and, when a second app is launched,
 *   hosts the second guest app directly on top of MainActivity in the opposite pane.
 */
class DualPaneTaskFragmentManager(
    private val hostActivity: Activity,
) {
    companion object {
        private const val TAG = "DualPaneTFManager"
        private const val WINDOWING_MODE_FULLSCREEN = 1
        private const val WINDOWING_MODE_MULTI_WINDOW = 6
        private const val TRANSIT_CHANGE = 6
        private const val TRANSIT_NONE = 0
    }

    private var organizer: TaskFragmentOrganizer? = null
    private var registered = false

    private var primaryAppFragmentToken: IBinder? = null
    private var otherPaneFragmentToken: IBinder? = null
    private val fragmentWcTokens = ConcurrentHashMap<IBinder, WindowContainerToken>()
    private val fragmentActivityCounts = ConcurrentHashMap<IBinder, Int>()
    @Volatile private var pendingSecondaryPlacement = false
    @Volatile private var pendingRestoreAdjacent = false
    private var pendingSide: SplitSide = SplitSide.LEFT
    private var pendingRatio: WorkspaceRatio = WorkspaceRatio.HALF

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 32

    fun register(): Boolean {
        if (!isSupported()) return false
        if (registered) return true
        return runCatching {
            val mainExecutor = Executor { runnable -> hostActivity.runOnUiThread(runnable) }
            val org = object : TaskFragmentOrganizer(mainExecutor) {
                override fun onTransactionReady(transaction: TaskFragmentTransaction) {
                    val followUp = WindowContainerTransaction()
                    var needFollowUp = false
                    runCatching {
                        transaction.changes?.forEach { change ->
                            val info: TaskFragmentInfo = change.taskFragmentInfo ?: return@forEach
                            val fToken = info.fragmentToken
                            val wcToken = info.token
                            if (fToken != null && wcToken != null) {
                                fragmentWcTokens[fToken] = wcToken
                            }
                            if (fToken != null) {
                                val activities = runCatching { info.getActivities() }.getOrNull().orEmpty()
                                Log.i(TAG, "TF change token=$fToken activities=${activities.size} pendingSecondary=$pendingSecondaryPlacement")
                                fragmentActivityCounts[fToken] = activities.size
                                if (pendingSecondaryPlacement && fToken == primaryAppFragmentToken && activities.size >= 2) {
                                    val otherToken = otherPaneFragmentToken
                                    val topActivity = activities.lastOrNull()
                                    if (otherToken != null && topActivity != null) {
                                        Log.w(TAG, "Reparenting mis-placed second app into other pane")
                                        followUp.reparentActivityToTaskFragment(otherToken, topActivity)
                                        needFollowUp = true
                                        pendingSecondaryPlacement = false
                                        pendingRestoreAdjacent = true
                                    }
                                } else if (pendingSecondaryPlacement && fToken == otherPaneFragmentToken && activities.size >= 1) {
                                    // other pane gained an activity (second app). MainActivity was already there;
                                    // after ProxyActivity finishes, guest stays here.
                                    val before = fragmentActivityCounts[fToken] ?: 0
                                    if (activities.size >= before || activities.isNotEmpty()) {
                                        pendingSecondaryPlacement = false
                                        pendingRestoreAdjacent = true
                                    }
                                }
                            }
                        }
                    }.onFailure {
                        Log.w(TAG, "onTransactionReady parse failed", it)
                    }
                    if (pendingRestoreAdjacent) {
                        val primaryToken = primaryAppFragmentToken
                        val otherToken = otherPaneFragmentToken
                        if (primaryToken != null && otherToken != null && !pendingRatio.isFullScreen) {
                            val taskBounds = getTaskBounds()
                            val (primaryRect, otherRect) = computeBounds(taskBounds, pendingSide, pendingRatio)
                            setFragmentBounds(followUp, primaryToken, primaryRect)
                            setFragmentBounds(followUp, otherToken, otherRect)
                            followUp.setAdjacentTaskFragments(primaryToken, otherToken, null)
                            needFollowUp = true
                        }
                        pendingRestoreAdjacent = false
                    }
                    runCatching {
                        onTransactionHandled(
                            transaction.transactionToken,
                            if (needFollowUp) followUp else WindowContainerTransaction(),
                            if (needFollowUp) TRANSIT_CHANGE else TRANSIT_NONE,
                            false,
                        )
                    }.onFailure {
                        Log.w(TAG, "onTransactionHandled failed", it)
                    }
                }
            }
            org.registerOrganizer()
            organizer = org
            registered = true
            true
        }.onFailure {
            Log.w(TAG, "Failed to register TaskFragmentOrganizer", it)
        }.getOrDefault(false)
    }

    fun unregister() {
        if (!registered) return
        runCatching {
            val org = organizer ?: return
            val wct = WindowContainerTransaction()
            primaryAppFragmentToken?.let { wct.deleteTaskFragment(it) }
            otherPaneFragmentToken?.let { wct.deleteTaskFragment(it) }
            applyWct(org, wct)
            org.unregisterOrganizer()
        }
        primaryAppFragmentToken = null
        otherPaneFragmentToken = null
        organizer = null
        registered = false
    }

    fun launchFirstApp(
        shadowIntent: Intent,
        side: SplitSide,
        ratio: WorkspaceRatio,
    ): Boolean {
        if (!register()) return false
        val org = organizer ?: return false
        val ownerToken = getHostActivityToken() ?: return false
        val taskBounds = getTaskBounds()

        return runCatching {
            val wct = WindowContainerTransaction()

            val needCreateOther = otherPaneFragmentToken == null
            val needCreatePrimary = primaryAppFragmentToken == null
            val otherToken = otherPaneFragmentToken ?: Binder().also { otherPaneFragmentToken = it }
            val primaryToken = primaryAppFragmentToken ?: Binder().also { primaryAppFragmentToken = it }

            val (primaryRect, otherRect) = computeBounds(taskBounds, side, ratio)
            val mode = if (ratio.isFullScreen) WINDOWING_MODE_FULLSCREEN else WINDOWING_MODE_MULTI_WINDOW

            if (needCreateOther) {
                wct.createTaskFragment(buildCreationParams(org, otherToken, ownerToken, otherRect, mode))
                wct.reparentActivityToTaskFragment(otherToken, ownerToken)
            } else {
                setFragmentBounds(wct, otherToken, otherRect)
            }

            if (needCreatePrimary) {
                wct.createTaskFragment(buildCreationParams(org, primaryToken, ownerToken, primaryRect, mode))
            } else {
                setFragmentBounds(wct, primaryToken, primaryRect)
            }

            wct.startActivityInTaskFragment(primaryToken, ownerToken, shadowIntent, null)

            if (!ratio.isFullScreen) {
                wct.setAdjacentTaskFragments(primaryToken, otherToken, null)
            }

            applyWct(org, wct)
            true
        }.onFailure {
            Log.e(TAG, "launchFirstApp failed", it)
        }.getOrDefault(false)
    }

    fun launchSecondApp(
        shadowIntent: Intent,
        firstSide: SplitSide,
        firstRatio: WorkspaceRatio,
    ): Boolean {
        val org = organizer ?: return false
        val ownerToken = getHostActivityToken() ?: return false
        val otherToken = otherPaneFragmentToken ?: return false
        val primaryToken = primaryAppFragmentToken ?: return false

        return runCatching {
            pendingSide = firstSide
            pendingRatio = firstRatio
            pendingSecondaryPlacement = true
            pendingRestoreAdjacent = false

            // Clear adjacent FIRST in its own transaction — never combine with startActivity,
            // otherwise AOSP adjacent routing still redirects the new activity into primaryToken.
            val clearWct = WindowContainerTransaction()
            clearWct.clearAdjacentTaskFragments(primaryToken)
            applyWct(org, clearWct)

            val cleanIntent = Intent(shadowIntent).apply {
                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT.inv()
            }
            val launchWct = WindowContainerTransaction()
            launchWct.startActivityInTaskFragment(otherToken, ownerToken, cleanIntent, null)
            applyWct(org, launchWct)

            // Safety: if onTransactionReady doesn't fire a reparent, restore adjacent after a short delay
            hostActivity.window.decorView.postDelayed({
                if (pendingSecondaryPlacement || pendingRestoreAdjacent) {
                    pendingSecondaryPlacement = false
                    pendingRestoreAdjacent = false
                    updateLayout(
                        side = firstSide,
                        ratio = firstRatio,
                        hasPrimaryApp = true,
                        hasSecondaryApp = true,
                    )
                }
            }, 600)
            true
        }.onFailure {
            pendingSecondaryPlacement = false
            Log.e(TAG, "launchSecondApp failed", it)
        }.getOrDefault(false)
    }

    fun hasPrimaryFragment(): Boolean = primaryAppFragmentToken != null

    fun promoteOtherPaneToFullScreen() {
        val org = organizer ?: return
        val primaryToken = primaryAppFragmentToken
        val otherToken = otherPaneFragmentToken ?: return
        val taskBounds = getTaskBounds()

        runCatching {
            val wct = WindowContainerTransaction()
            if (primaryToken != null) {
                wct.clearAdjacentTaskFragments(primaryToken)
                wct.deleteTaskFragment(primaryToken)
                primaryAppFragmentToken = null
            }
            setFragmentBounds(wct, otherToken, Rect(0, 0, taskBounds.width(), taskBounds.height()))
            applyWct(org, wct)
        }.onFailure {
            Log.w(TAG, "promoteOtherPaneToFullScreen failed", it)
        }
    }

    fun updateLayout(
        side: SplitSide,
        ratio: WorkspaceRatio,
        hasPrimaryApp: Boolean,
        hasSecondaryApp: Boolean,
    ) {
        val org = organizer ?: return
        val primaryToken = primaryAppFragmentToken ?: return
        val otherToken = otherPaneFragmentToken ?: return
        val taskBounds = getTaskBounds()

        runCatching {
            val wct = WindowContainerTransaction()
            if (!hasPrimaryApp && !hasSecondaryApp) {
                wct.clearAdjacentTaskFragments(primaryToken)
                wct.deleteTaskFragment(primaryToken)
                primaryAppFragmentToken = null
                setFragmentBounds(wct, otherToken, Rect(0, 0, taskBounds.width(), taskBounds.height()))
                applyWct(org, wct)
                return
            }

            val (primaryRect, otherRect) = computeBounds(taskBounds, side, ratio)
            if (ratio.isFullScreen) {
                wct.clearAdjacentTaskFragments(primaryToken)
                setFragmentBounds(wct, primaryToken, Rect(0, 0, taskBounds.width(), taskBounds.height()))
                setFragmentBounds(wct, otherToken, Rect(0, 0, taskBounds.width(), taskBounds.height()))
            } else {
                setFragmentBounds(wct, primaryToken, primaryRect)
                setFragmentBounds(wct, otherToken, otherRect)
                wct.setAdjacentTaskFragments(primaryToken, otherToken, null)
            }
            applyWct(org, wct)
        }.onFailure {
            Log.w(TAG, "updateLayout failed", it)
        }
    }

    private fun buildCreationParams(
        org: TaskFragmentOrganizer,
        fragmentToken: IBinder,
        ownerToken: IBinder,
        bounds: Rect,
        windowingMode: Int,
    ): TaskFragmentCreationParams {
        val builder = TaskFragmentCreationParams.Builder(org.organizerToken, fragmentToken, ownerToken)
            .setWindowingMode(windowingMode)
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching { builder.setInitialRelativeBounds(bounds) }
                .onFailure { builder.setInitialBounds(bounds) }
        } else {
            builder.setInitialBounds(bounds)
        }
        return builder.build()
    }

    private fun setFragmentBounds(wct: WindowContainerTransaction, token: IBinder, rect: Rect) {
        val wcToken = fragmentWcTokens[token] ?: return
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching { wct.setRelativeBounds(wcToken, rect) }
                .onFailure { runCatching { wct.setBounds(wcToken, rect) } }
        } else {
            runCatching { wct.setBounds(wcToken, rect) }
        }
    }

    private fun applyWct(org: TaskFragmentOrganizer, wct: WindowContainerTransaction) {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                org.applyTransaction(wct, TRANSIT_CHANGE, false)
            }.onFailure {
                org.applyTransaction(wct)
            }
        } else {
            org.applyTransaction(wct)
        }
    }

    private fun computeBounds(
        taskBounds: Rect,
        primarySide: SplitSide,
        primaryRatio: WorkspaceRatio,
    ): Pair<Rect, Rect> {
        val width = taskBounds.width().coerceAtLeast(1)
        val height = taskBounds.height().coerceAtLeast(1)
        if (primaryRatio.isFullScreen) {
            val full = Rect(0, 0, width, height)
            return full to full
        }

        val dividerPx = (2 * hostActivity.resources.displayMetrics.density).toInt().coerceAtLeast(2)
        val primaryWidth = (width * primaryRatio.fraction).toInt().coerceIn(width / 4, width * 3 / 4)

        return if (primarySide == SplitSide.LEFT) {
            val left = Rect(0, 0, primaryWidth - dividerPx / 2, height)
            val right = Rect(primaryWidth + dividerPx / 2, 0, width, height)
            left to right
        } else {
            val splitX = width - primaryWidth
            val left = Rect(0, 0, splitX - dividerPx / 2, height)
            val right = Rect(splitX + dividerPx / 2, 0, width, height)
            right to left
        }
    }

    private fun getTaskBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = hostActivity.windowManager.maximumWindowMetrics.bounds
            Rect(0, 0, b.width(), b.height())
        } else {
            val dm = hostActivity.resources.displayMetrics
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }

    private fun getHostActivityToken(): IBinder? {
        return runCatching {
            val method = Activity::class.java.getMethod("getActivityToken")
            method.invoke(hostActivity) as? IBinder
        }.getOrElse {
            runCatching {
                val field = Activity::class.java.getDeclaredField("mToken")
                field.isAccessible = true
                field.get(hostActivity) as? IBinder
            }.getOrNull()
        }
    }
}

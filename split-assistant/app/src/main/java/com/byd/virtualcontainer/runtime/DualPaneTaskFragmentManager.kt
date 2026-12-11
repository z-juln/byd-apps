package com.byd.virtualcontainer.runtime

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.window.TaskFragmentCreationParams
import android.window.TaskFragmentInfo
import android.window.TaskFragmentOrganizer
import android.window.TaskFragmentTransaction
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.byd.virtualcontainer.diagnostics.Diagnostics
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
    private val fragmentActivities = ConcurrentHashMap<IBinder, List<IBinder>>()
    @Volatile private var lastOtherGuestActivityToken: IBinder? = null
    @Volatile private var lastOtherGuestPackage: String? = null
    @Volatile private var primaryGuestPackage: String? = null
    @Volatile private var secondaryGuestPackage: String? = null
    @Volatile private var pendingSecondaryPlacement = false
    @Volatile private var pendingFirstPlacement = false
    @Volatile private var pendingRestoreAdjacent = false
    /** True only while a second guest is allowed to live in the picker pane. */
    @Volatile var allowGuestInOtherPane: Boolean = false

    fun noteGuestPackages(primaryPackage: String?, secondaryPackage: String?) {
        primaryGuestPackage = primaryPackage
        secondaryGuestPackage = secondaryPackage
        if (secondaryPackage == null) {
            lastOtherGuestPackage = null
        }
    }
    private var pendingSide: SplitSide = SplitSide.LEFT
    private var pendingRatio: WorkspaceRatio = WorkspaceRatio.HALF
    @Volatile private var lastPrimaryGuestActivityToken: IBinder? = null
    @Volatile private var lastFragmentCreateUptimeMs: Long = 0L
    private val lastTokenByPackage = ConcurrentHashMap<String, IBinder>()
    private val activityPackages = ConcurrentHashMap<IBinder, String>()

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 32

    fun register(): Boolean {
        if (!isSupported()) {
            Diagnostics.breadcrumb("tf.register", "unsupported sdk=${Build.VERSION.SDK_INT}")
            return false
        }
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
                            } else if (fToken != null && wcToken == null) {
                                // Organizer reported fragment without container token — treat as gone.
                                fragmentWcTokens.remove(fToken)
                                fragmentActivities.remove(fToken)
                                fragmentActivityCounts.remove(fToken)
                                if (fToken == primaryAppFragmentToken) primaryAppFragmentToken = null
                                if (fToken == otherPaneFragmentToken) otherPaneFragmentToken = null
                                Log.w(TAG, "TF lost wcToken, cleared token=$fToken")
                                return@forEach
                            }
                            if (fToken != null) {
                                val activities = runCatching { info.getActivities() }.getOrNull().orEmpty()
                                Diagnostics.breadcrumb(
                                    "tf.onTransactionReady",
                                    "token=$fToken activities=${activities.size} pendingFirst=$pendingFirstPlacement pendingSecondary=$pendingSecondaryPlacement",
                                )
                                Log.i(
                                    TAG,
                                    "TF change token=$fToken activities=${activities.size} " +
                                        "pendingFirst=$pendingFirstPlacement pendingSecondary=$pendingSecondaryPlacement",
                                )
                                fragmentActivityCounts[fToken] = activities.size
                                fragmentActivities[fToken] = activities
                                val owner = getHostActivityToken()
                                val guests = activities.filter { owner == null || it != owner }
                                if (fToken == otherPaneFragmentToken) {
                                    if (guests.isNotEmpty()) {
                                        lastOtherGuestActivityToken = guests.last()
                                    } else if (activities.isEmpty()) {
                                        lastOtherGuestActivityToken = null
                                    }
                                }
                                if (fToken == primaryAppFragmentToken) {
                                    if (guests.isNotEmpty()) {
                                        lastPrimaryGuestActivityToken = guests.last()
                                    } else if (activities.isEmpty()) {
                                        lastPrimaryGuestActivityToken = null
                                    }
                                }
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
                                    pendingSecondaryPlacement = false
                                    pendingRestoreAdjacent = true
                                }
                            }
                        }
                    }.onFailure {
                        Log.w(TAG, "onTransactionReady parse failed", it)
                    }

                    // Single-app mode: only reparent when we have a real guest token
                    // (ACTION_GUEST_ACTIVITY_READY). Do not guess from empty getActivities().
                    if (!allowGuestInOtherPane &&
                        lastPrimaryGuestActivityToken != null &&
                        repairMisplacedFirstGuest(followUp)
                    ) {
                        needFollowUp = true
                        pendingFirstPlacement = false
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
            Diagnostics.breadcrumb("tf.register", "ok sdk=${Build.VERSION.SDK_INT}")
            true
        }.onFailure {
            Diagnostics.breadcrumb("tf.register.fail", it.stackTraceToString().take(800))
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
            pendingSide = side
            pendingRatio = ratio
            pendingFirstPlacement = true
            pendingSecondaryPlacement = false

            val needCreateOther = otherPaneFragmentToken == null
            val needCreatePrimary = primaryAppFragmentToken == null
            val otherToken = otherPaneFragmentToken ?: Binder().also { otherPaneFragmentToken = it }
            val primaryToken = primaryAppFragmentToken ?: Binder().also { primaryAppFragmentToken = it }

            val (primaryRect, otherRect) = computeBounds(taskBounds, side, ratio)
            // Always MULTI_WINDOW — FULLSCREEN TF mode leaves the host window without a
            // surface after later shrinking bounds back to split (blank picker pane).
            val mode = WINDOWING_MODE_MULTI_WINDOW

            // Park the host first. An empty primary pane has no window to draw, so a
            // separate create transaction waits for the 5s BLAST sync timeout before
            // the guest can start. Create that pane together with the guest launch.
            // Never reparent MainActivity if it is already in the other pane — WM throws
            // "already child" and SystemUI transition pipeline crashes.
            val ownerAlreadyInOther = fragmentActivities[otherToken].orEmpty().contains(ownerToken)
            val setupWct = WindowContainerTransaction()
            if (needCreateOther) {
                setupWct.createTaskFragment(buildCreationParams(org, otherToken, ownerToken, otherRect, mode))
                setupWct.reparentActivityToTaskFragment(otherToken, ownerToken)
            } else {
                setFragmentWindowingMode(setupWct, otherToken, mode)
                setFragmentBounds(setupWct, otherToken, otherRect)
                if (!ownerAlreadyInOther) {
                    setupWct.reparentActivityToTaskFragment(otherToken, ownerToken)
                }
            }
            if (!needCreatePrimary) {
                setFragmentWindowingMode(setupWct, primaryToken, mode)
                setFragmentBounds(setupWct, primaryToken, primaryRect)
            }
            Diagnostics.breadcrumb(
                "tf.setup",
                "side=$side ratio=$ratio needCreatePrimary=$needCreatePrimary needCreateOther=$needCreateOther",
            )
            applyWct(org, setupWct)
            Diagnostics.breadcrumb("tf.applyWct", "phase=setup ok")
            lastFragmentCreateUptimeMs = SystemClock.uptimeMillis()

            val cleanIntent = Intent(shadowIntent).apply {
                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT.inv()
            }
            val launchWct = WindowContainerTransaction()
            if (needCreatePrimary) {
                launchWct.createTaskFragment(buildCreationParams(org, primaryToken, ownerToken, primaryRect, mode))
            }
            runCatching { launchWct.clearAdjacentTaskFragments(primaryToken) }
            launchWct.startActivityInTaskFragment(primaryToken, ownerToken, cleanIntent, null)
            Diagnostics.breadcrumb(
                "tf.startInTF",
                "component=${cleanIntent.component} primary=$primaryToken",
            )
            applyWct(org, launchWct)
            Diagnostics.breadcrumb("tf.applyWct", "phase=launch ok")

            hostActivity.window.decorView.postDelayed({
                if (pendingFirstPlacement) {
                    // Clear pending first so ensure/repair are allowed after the grace window.
                    pendingFirstPlacement = false
                    if (!allowGuestInOtherPane) {
                        Log.w(TAG, "launchFirstApp: deferred repair of pane separation")
                        repairMisplacedFirstGuestNow()
                    }
                }
            }, 700)
            true
        }.onFailure {
            pendingFirstPlacement = false
            Diagnostics.breadcrumb("tf.launchFirstApp.fail", it.message ?: it.javaClass.simpleName)
            Log.e(TAG, "launchFirstApp failed", it)
        }.getOrDefault(false)
    }

    /**
     * True when the TF should be treated as live.
     * During pending placement windows, always treat as alive so ensure* never recreates.
     */
    private fun isFragmentAlive(token: IBinder?): Boolean {
        if (token == null) return false
        if (pendingFirstPlacement || pendingSecondaryPlacement) return true
        if (fragmentWcTokens.containsKey(token)) return true
        // Token assigned but organizer callback not yet — avoid creating duplicate TFs.
        return SystemClock.uptimeMillis() - lastFragmentCreateUptimeMs < 2500L
    }

    /**
     * Confirmed dead: organizer no longer reports wcToken, and we are outside
     * the pending / grace window. Never true during pending placement.
     */
    private fun isFragmentConfirmedDead(token: IBinder?): Boolean {
        if (pendingFirstPlacement || pendingSecondaryPlacement) return false
        if (token == null) return true
        if (fragmentWcTokens.containsKey(token)) return false
        return SystemClock.uptimeMillis() - lastFragmentCreateUptimeMs >= 2500L
    }

    /**
     * Single-split only: if the first guest is in the picker TF, reparent onto primary.
     * Prefer the real token from [onGuestActivityReady]; do not invent guests from empty lists.
     */
    private fun repairMisplacedFirstGuest(wct: WindowContainerTransaction): Boolean {
        if (allowGuestInOtherPane || pendingSecondaryPlacement) return false
        val primary = primaryAppFragmentToken ?: return false
        val other = otherPaneFragmentToken ?: return false
        if (!isFragmentAlive(primary) || !isFragmentAlive(other)) return false
        val owner = getHostActivityToken()
        val primaryActs = fragmentActivities[primary].orEmpty()
        val otherActs = fragmentActivities[other].orEmpty()
        val primaryGuests = primaryActs.filter { owner == null || it != owner }
        // Only move guests actually listed (or last seen) in the picker TF.
        // Do NOT fall back to lastPrimaryGuestActivityToken — BlackBox tokens often
        // differ from ProxyActivity binders, which falsely reparents an already-correct guest.
        val otherGuests = otherActs.filter { owner == null || it != owner }
            .ifEmpty { listOfNotNull(lastOtherGuestActivityToken) }
        if (otherGuests.isEmpty()) return false
        if (primaryGuests.isNotEmpty() && otherGuests.all { primaryGuests.contains(it) }) {
            return false
        }

        Log.w(TAG, "repair: moving ${otherGuests.size} guest(s) from picker TF into primary TF")
        otherGuests.forEach { guest ->
            wct.reparentActivityToTaskFragment(primary, guest)
        }
        val ownerAlreadyInOther = owner != null && otherActs.contains(owner)
        if (owner != null && !ownerAlreadyInOther) {
            wct.reparentActivityToTaskFragment(other, owner)
        }
        lastPrimaryGuestActivityToken = otherGuests.last()
        lastOtherGuestActivityToken = null
        if (!pendingRatio.isFullScreen) {
            val taskBounds = getTaskBounds()
            val (primaryRect, otherRect) = computeBounds(taskBounds, pendingSide, pendingRatio)
            setFragmentBounds(wct, primary, primaryRect)
            setFragmentBounds(wct, other, otherRect)
            runCatching { wct.clearAdjacentTaskFragments(primary) }
        }
        return true
    }

    /**
     * Called when a guest Activity reports its token. In single-app mode, immediately
     * place it into the primary pane so the opposite side is not left black/blank.
     */
    fun onGuestActivityReady(activityToken: IBinder, packageName: String) {
        Log.i(TAG, "onGuestActivityReady pkg=$packageName allowOther=$allowGuestInOtherPane")
        if (packageName.isNotBlank()) {
            lastTokenByPackage[packageName] = activityToken
            activityPackages[activityToken] = packageName
        }
        if (allowGuestInOtherPane) {
            // A width change recreates the primary guest. That ready event must not replace
            // the other-pane token, or fullscreen promotion reparents the primary activity
            // onto the fragment that already owns it and WindowManager aborts the transition.
            val primaryPkg = primaryGuestPackage
            if (primaryPkg != null && packageName == primaryPkg) {
                lastPrimaryGuestActivityToken = activityToken
                Log.i(TAG, "onGuestActivityReady: keep other-pane token, primary pkg=$packageName")
                return
            }
            lastOtherGuestActivityToken = activityToken
            lastOtherGuestPackage = packageName
            return
        }
        lastPrimaryGuestActivityToken = activityToken
        if (primaryGuestPackage == null) primaryGuestPackage = packageName
        val primary = primaryAppFragmentToken ?: return
        val other = otherPaneFragmentToken ?: return
        val owner = getHostActivityToken() ?: return
        val otherActs = fragmentActivities[other].orEmpty()
        val otherGuests = otherActs.filter { it != owner }
            .ifEmpty { listOfNotNull(lastOtherGuestActivityToken) }
        pendingFirstPlacement = false

        runCatching {
            val org = organizer ?: return
            val taskBounds = getTaskBounds()
            val (primaryRect, otherRect) = computeBounds(taskBounds, pendingSide, pendingRatio)
            val wct = WindowContainerTransaction()
            // Only reparent when guest is visibly in the picker TF. launchFirstApp already
            // starts into primary — blindly reparenting the ready token throws
            // "already child of TaskFragment" (getActivities() is often empty/stale).
            if (otherGuests.isNotEmpty()) {
                Log.w(TAG, "onGuestActivityReady: moving ${otherGuests.size} stray guest(s) to primary")
                otherGuests.forEach { guest ->
                    wct.reparentActivityToTaskFragment(primary, guest)
                }
                val ownerAlreadyInOther = fragmentActivities[other].orEmpty().contains(owner)
                if (!ownerAlreadyInOther) {
                    wct.reparentActivityToTaskFragment(other, owner)
                }
                lastOtherGuestActivityToken = null
            }
            if (pendingRatio.isFullScreen) {
                val full = Rect(0, 0, taskBounds.width(), taskBounds.height())
                setFragmentBounds(wct, primary, full)
                setFragmentBounds(wct, other, full)
            } else {
                setFragmentBounds(wct, primary, primaryRect)
                setFragmentBounds(wct, other, otherRect)
                runCatching { wct.clearAdjacentTaskFragments(primary) }
            }
            applyWct(org, wct)
            hostActivity.window.decorView.visibility = View.VISIBLE
            hostActivity.window.decorView.requestLayout()
        }.onFailure {
            Log.w(TAG, "onGuestActivityReady layout failed", it)
        }
    }

    fun repairMisplacedFirstGuestNow() {
        if (pendingFirstPlacement || pendingSecondaryPlacement) {
            Log.i(TAG, "repairMisplacedFirstGuestNow: skip during pending placement")
            return
        }
        if (allowGuestInOtherPane) return
        val org = organizer ?: return
        val ownerToken = getHostActivityToken() ?: return
        val wct = WindowContainerTransaction()
        val taskBounds = getTaskBounds()
        val (primaryRect, otherRect) = computeBounds(taskBounds, pendingSide, pendingRatio)
        // Only recreate when TF is confirmed dead — never during pending grace.
        ensurePrimaryPane(wct, org, ownerToken, primaryRect)
        ensureOtherPane(wct, org, ownerToken, otherRect)
        repairMisplacedFirstGuest(wct)
        val primary = primaryAppFragmentToken
        val other = otherPaneFragmentToken
        if (primary != null && other != null) {
            setFragmentWindowingMode(wct, primary, WINDOWING_MODE_MULTI_WINDOW)
            setFragmentWindowingMode(wct, other, WINDOWING_MODE_MULTI_WINDOW)
            if (pendingRatio.isFullScreen) {
                val full = Rect(0, 0, taskBounds.width(), taskBounds.height())
                setFragmentBounds(wct, primary, full)
                setFragmentBounds(wct, other, full)
            } else {
                setFragmentBounds(wct, primary, primaryRect)
                setFragmentBounds(wct, other, otherRect)
                runCatching { wct.clearAdjacentTaskFragments(primary) }
            }
        }
        applyWct(org, wct)
        runCatching {
            hostActivity.window.decorView.visibility = View.VISIBLE
            hostActivity.window.decorView.requestLayout()
        }
    }

    /**
     * Recreate primary TF only when confirmed dead.
     * Forbidden during [pendingFirstPlacement] / [pendingSecondaryPlacement].
     */
    private fun ensurePrimaryPane(
        wct: WindowContainerTransaction,
        org: TaskFragmentOrganizer,
        ownerToken: IBinder,
        bounds: Rect,
    ): Boolean {
        if (!isFragmentConfirmedDead(primaryAppFragmentToken)) return false
        Log.w(TAG, "ensurePrimaryPane: recreating confirmed-dead primary TF")
        primaryAppFragmentToken?.let {
            fragmentWcTokens.remove(it)
            fragmentActivities.remove(it)
            fragmentActivityCounts.remove(it)
        }
        val token = Binder().also { primaryAppFragmentToken = it }
        wct.createTaskFragment(
            buildCreationParams(org, token, ownerToken, bounds, WINDOWING_MODE_MULTI_WINDOW),
        )
        lastFragmentCreateUptimeMs = SystemClock.uptimeMillis()
        return true
    }

    private fun ensureOtherPane(
        wct: WindowContainerTransaction,
        org: TaskFragmentOrganizer,
        ownerToken: IBinder,
        bounds: Rect,
    ): Boolean {
        if (!isFragmentConfirmedDead(otherPaneFragmentToken)) return false
        Log.w(TAG, "ensureOtherPane: recreating confirmed-dead other TF")
        otherPaneFragmentToken?.let {
            fragmentWcTokens.remove(it)
            fragmentActivities.remove(it)
            fragmentActivityCounts.remove(it)
        }
        val token = Binder().also { otherPaneFragmentToken = it }
        wct.createTaskFragment(
            buildCreationParams(org, token, ownerToken, bounds, WINDOWING_MODE_MULTI_WINDOW),
        )
        wct.reparentActivityToTaskFragment(token, ownerToken)
        lastFragmentCreateUptimeMs = SystemClock.uptimeMillis()
        return true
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
            Diagnostics.breadcrumb("tf.launchSecond.clearAdjacent", "ok")
            applyWct(org, clearWct)

            val cleanIntent = Intent(shadowIntent).apply {
                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT.inv()
            }
            val launchWct = WindowContainerTransaction()
            launchWct.startActivityInTaskFragment(otherToken, ownerToken, cleanIntent, null)
            Diagnostics.breadcrumb(
                "tf.startInTF.second",
                "component=${cleanIntent.component} other=$otherToken",
            )
            applyWct(org, launchWct)
            Diagnostics.breadcrumb("tf.launchSecond.submitted", "ok")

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

    /**
     * Keep the surviving guest (currently in the other pane) fullscreen.
     *
     * Never [WindowContainerTransaction.deleteTaskFragment] here — deleting a TF whose
     * activity list is stale can kill both guests. Prefer reparent when tokens are known;
     * otherwise swap TF roles and collapse the discarded pane to 1×1 until its guest
     * finishes via close broadcast.
     */
    fun promoteOtherPaneToFullScreen() {
        val org = organizer ?: return
        val oldPrimary = primaryAppFragmentToken
        val oldOther = otherPaneFragmentToken ?: return
        val ownerToken = getHostActivityToken() ?: return
        val taskBounds = getTaskBounds()
        val full = Rect(0, 0, taskBounds.width(), taskBounds.height())
        val collapsed = Rect(0, 0, 1, 1)

        runCatching {
            val wct = WindowContainerTransaction()
            if (oldPrimary != null) {
                wct.clearAdjacentTaskFragments(oldPrimary)
            }

            val primaryMembers = oldPrimary?.let { fragmentActivities[it].orEmpty() }.orEmpty()
            val otherGuests = fragmentActivities[oldOther].orEmpty()
                .filter { token ->
                    token != ownerToken &&
                        token != lastPrimaryGuestActivityToken &&
                        token !in primaryMembers
                }
                .ifEmpty {
                    val fallback = lastOtherGuestActivityToken
                    val fallbackIsPrimary = lastOtherGuestPackage != null &&
                        lastOtherGuestPackage == primaryGuestPackage
                    if (fallback == null ||
                        fallbackIsPrimary ||
                        fallback == lastPrimaryGuestActivityToken ||
                        fallback in primaryMembers
                    ) {
                        emptyList()
                    } else {
                        listOf(fallback)
                    }
                }

            if (oldPrimary != null && otherGuests.isNotEmpty()) {
                otherGuests.forEach { guestToken ->
                    Log.i(TAG, "promote: reparenting surviving guest onto primary TF")
                    wct.reparentActivityToTaskFragment(oldPrimary, guestToken)
                }
                lastPrimaryGuestActivityToken = otherGuests.last()
                lastOtherGuestActivityToken = null
                setFragmentBounds(wct, oldPrimary, full)
                setFragmentBounds(wct, oldOther, full)
            } else {
                // Survivor stays put in other pane. Collapse old primary (do NOT delete).
                Log.w(TAG, "promote: swap roles without deleteTaskFragment")
                if (oldPrimary != null) {
                    setFragmentBounds(wct, oldPrimary, collapsed)
                    runCatching { wct.reparentActivityToTaskFragment(oldPrimary, ownerToken) }
                    otherPaneFragmentToken = oldPrimary
                }
                setFragmentBounds(wct, oldOther, full)
                primaryAppFragmentToken = oldOther
                lastOtherGuestActivityToken = null
            }
            applyWct(org, wct)
        }.onFailure {
            Log.w(TAG, "promoteOtherPaneToFullScreen failed", it)
        }
    }

    /**
     * Restore split after fullscreen so the running guest stays on [side] and the opposite
     * pane shows MainActivity (picker) — never launch a second copy of the same app.
     *
     * Handles both cases:
     * - guest still in primary TF (common single-app fullscreen)
     * - guest living in other TF after [promoteOtherPaneToFullScreen]
     *
     * @return true if layout was applied (caller should not relaunch); false if no guest
     *         activity was found and the caller may need to launch one.
     */
    fun restoreSplitShowingPicker(
        side: SplitSide,
        ratio: WorkspaceRatio,
        keepPackage: String? = null,
    ): Boolean {
        if (ratio.isFullScreen) return false
        val org = organizer ?: return false
        val ownerToken = getHostActivityToken() ?: return false
        val otherToken = otherPaneFragmentToken ?: return false
        val taskBounds = getTaskBounds()
        val (primaryRect, otherRect) = computeBounds(taskBounds, side, ratio)

        return runCatching {
            val wct = WindowContainerTransaction()
            val needCreatePrimary = primaryAppFragmentToken == null
            val primaryToken = primaryAppFragmentToken ?: Binder().also { primaryAppFragmentToken = it }

            if (needCreatePrimary) {
                wct.createTaskFragment(
                    buildCreationParams(org, primaryToken, ownerToken, primaryRect, WINDOWING_MODE_MULTI_WINDOW),
                )
            } else {
                runCatching { wct.clearAdjacentTaskFragments(primaryToken) }
                setFragmentWindowingMode(wct, primaryToken, WINDOWING_MODE_MULTI_WINDOW)
                setFragmentBounds(wct, primaryToken, primaryRect)
            }
            setFragmentWindowingMode(wct, otherToken, WINDOWING_MODE_MULTI_WINDOW)

            val primaryMembers = fragmentActivities[primaryToken].orEmpty()
            val otherMembers = fragmentActivities[otherToken].orEmpty()
            val survivor = survivorToken(keepPackage)
            val strayGuests = if (survivor != null) {
                if (survivor in primaryMembers) emptyList() else listOf(survivor)
            } else {
                // Any non-host activity currently stacked on the picker pane must move back to primary.
                // Skip a token that belongs to a different package, which can be the pane that just closed.
                otherMembers
                    .filter { it != ownerToken && it !in primaryMembers }
                    .filter { token ->
                        val pkg = activityPackages[token]
                        keepPackage == null || pkg == null || pkg == keepPackage
                    }
                    .ifEmpty {
                        listOfNotNull(lastOtherGuestActivityToken).filter { token ->
                            token !in primaryMembers && (
                                keepPackage == null ||
                                    lastOtherGuestPackage == keepPackage ||
                                    activityPackages[token] == keepPackage
                                )
                        }
                    }
            }
            strayGuests.forEach { guestToken ->
                Log.i(TAG, "Reparenting guest from picker pane back to primary pkg=${activityPackages[guestToken]}")
                wct.reparentActivityToTaskFragment(primaryToken, guestToken)
            }
            if (strayGuests.isNotEmpty()) {
                lastPrimaryGuestActivityToken = strayGuests.last()
                lastOtherGuestActivityToken = null
            }

            // The picker must sit in the opposite pane. If the host is still under the
            // surviving guest, moving that guest away reveals it. If the host itself is
            // listed in the primary pane, put it back on the picker pane.
            if (ownerToken in primaryMembers && ownerToken !in otherMembers) {
                Log.i(TAG, "restoreSplitShowingPicker: moving picker back to the other pane")
                wct.reparentActivityToTaskFragment(otherToken, ownerToken)
            }

            setFragmentBounds(wct, otherToken, otherRect)
            // Picker on the opposite side — keep adjacent cleared until a second guest launches.
            runCatching { wct.clearAdjacentTaskFragments(primaryToken) }
            applyWct(org, wct)
            runCatching {
                hostActivity.window.decorView.visibility = View.VISIBLE
                hostActivity.window.decorView.requestLayout()
            }

            val primaryGuests = fragmentActivities[primaryToken].orEmpty().count { it != ownerToken }
            val hadGuest = strayGuests.isNotEmpty() || primaryGuests > 0 || !needCreatePrimary
            Log.i(
                TAG,
                "restoreSplitShowingPicker needCreate=$needCreatePrimary stray=${strayGuests.size} primaryGuests=$primaryGuests hadGuest=$hadGuest keep=$keepPackage",
            )
            hadGuest
        }.onFailure {
            Log.e(TAG, "restoreSplitShowingPicker failed", it)
        }.getOrDefault(false)
    }

    private fun survivorToken(keepPackage: String?): IBinder? {
        if (keepPackage.isNullOrBlank()) return null
        lastTokenByPackage[keepPackage]?.let { return it }
        if (lastOtherGuestPackage == keepPackage) return lastOtherGuestActivityToken
        if (primaryGuestPackage == keepPackage) return lastPrimaryGuestActivityToken
        return null
    }

    fun updateLayout(
        side: SplitSide,
        ratio: WorkspaceRatio,
        hasPrimaryApp: Boolean,
        hasSecondaryApp: Boolean,
    ) {
        val org = organizer ?: return
        val ownerToken = getHostActivityToken() ?: return
        val taskBounds = getTaskBounds()
        pendingSide = side
        pendingRatio = ratio

        runCatching {
            val wct = WindowContainerTransaction()
            val (primaryRect, otherRect) = computeBounds(taskBounds, side, ratio)
            val full = Rect(0, 0, taskBounds.width(), taskBounds.height())

            if (!hasPrimaryApp && !hasSecondaryApp) {
                val primaryToken = primaryAppFragmentToken
                if (primaryToken != null) {
                    runCatching { wct.clearAdjacentTaskFragments(primaryToken) }
                    if (isFragmentAlive(primaryToken)) {
                        wct.deleteTaskFragment(primaryToken)
                    }
                    primaryAppFragmentToken = null
                    fragmentActivities.remove(primaryToken)
                    fragmentActivityCounts.remove(primaryToken)
                    fragmentWcTokens.remove(primaryToken)
                }
                ensureOtherPane(wct, org, ownerToken, full)
                otherPaneFragmentToken?.let { setFragmentBounds(wct, it, full) }
                applyWct(org, wct)
                return
            }

            // Recreate only when TF is confirmed dead (never during pending placement).
            ensureOtherPane(wct, org, ownerToken, if (ratio.isFullScreen) full else otherRect)
            if (hasPrimaryApp) {
                val recreated = ensurePrimaryPane(
                    wct,
                    org,
                    ownerToken,
                    if (ratio.isFullScreen) full else primaryRect,
                )
                if (recreated && !hasSecondaryApp) {
                    val other = otherPaneFragmentToken
                    val primary = primaryAppFragmentToken
                    val known = lastPrimaryGuestActivityToken
                    if (other != null && primary != null && known != null) {
                        wct.reparentActivityToTaskFragment(primary, known)
                        wct.reparentActivityToTaskFragment(other, ownerToken)
                        lastOtherGuestActivityToken = null
                    }
                }
            }

            val primaryToken = primaryAppFragmentToken
            val otherToken = otherPaneFragmentToken
            if (primaryToken == null || otherToken == null) {
                applyWct(org, wct)
                return
            }

            setFragmentWindowingMode(wct, primaryToken, WINDOWING_MODE_MULTI_WINDOW)
            setFragmentWindowingMode(wct, otherToken, WINDOWING_MODE_MULTI_WINDOW)
            if (hasPrimaryApp && !hasSecondaryApp && lastPrimaryGuestActivityToken != null) {
                allowGuestInOtherPane = false
                repairMisplacedFirstGuest(wct)
            }
            if (ratio.isFullScreen) {
                runCatching { wct.clearAdjacentTaskFragments(primaryToken) }
                setFragmentBounds(wct, primaryToken, full)
                setFragmentBounds(wct, otherToken, full)
            } else {
                setFragmentBounds(wct, primaryToken, primaryRect)
                setFragmentBounds(wct, otherToken, otherRect)
                if (hasSecondaryApp) {
                    wct.setAdjacentTaskFragments(primaryToken, otherToken, null)
                } else {
                    runCatching { wct.clearAdjacentTaskFragments(primaryToken) }
                }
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
        val wcToken = fragmentWcTokens[token] ?: run {
            Log.w(TAG, "setFragmentBounds: missing wcToken for $token")
            return
        }
        // Apply both relative and absolute — after overlapping fullscreen, relative alone
        // can silently no-op on some API 34 builds.
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching { wct.setRelativeBounds(wcToken, rect) }
            runCatching { wct.setBounds(wcToken, rect) }
        } else {
            runCatching { wct.setBounds(wcToken, rect) }
        }
    }

    private fun setFragmentWindowingMode(wct: WindowContainerTransaction, token: IBinder, mode: Int) {
        val wcToken = fragmentWcTokens[token] ?: return
        runCatching { wct.setWindowingMode(wcToken, mode) }
    }

    private fun applyWct(org: TaskFragmentOrganizer, wct: WindowContainerTransaction) {
        // API 34+: app organizers must apply independently or WM throws "Not allowed!".
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                org.applyTransaction(wct, TRANSIT_NONE, /* shouldApplyIndependently= */ true)
            }.recoverCatching {
                org.applyTransaction(wct, TRANSIT_CHANGE, true)
            }.recoverCatching {
                org.applyTransaction(wct)
            }.onFailure {
                Diagnostics.breadcrumb("tf.applyWct.fail", it.message ?: it.javaClass.simpleName)
                Log.e(TAG, "applyWct failed", it)
                throw it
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

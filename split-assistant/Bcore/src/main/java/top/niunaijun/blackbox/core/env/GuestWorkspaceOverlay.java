package top.niunaijun.blackbox.core.env;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import black.android.app.BRActivity;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

/**
 * Floating drag handles + real-time skeleton preview attached to guest activities:
 * - Excludes handle regions from Android system edge back-gesture via setSystemGestureExclusionRects
 * - 1/1 full screen: left & right edge resize handles
 * - 1/3, 1/2, 2/3 split: center-border resize handle + top position-swap drag handle
 */
public final class GuestWorkspaceOverlay {
    private static final String OVERLAY_TAG = "byd_workspace_overlay_v3";
    private static final WeakHashMap<Activity, OverlayController> CONTROLLERS = new WeakHashMap<>();
    private static volatile String sLastLaunchToken;

    private GuestWorkspaceOverlay() {
    }

    public static void attachOrUpdate(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        String hostPkg = BlackBoxCore.getHostPkg();
        String guestPkg = resolveGuestPackage(activity);
        if (guestPkg == null || guestPkg.isEmpty() || guestPkg.equals(hostPkg)) {
            return;
        }
        reportGuestActivityReady(activity, guestPkg);
        OverlayController controller = CONTROLLERS.get(activity);
        if (controller == null) {
            controller = new OverlayController(activity, guestPkg);
            CONTROLLERS.put(activity, controller);
            controller.attach();
        }
        controller.refreshHandles();
    }

    /**
     * Tell the host the real guest Activity token so TaskFragment reparent can target it.
     * Organizer getActivities() is often empty/stale on these builds.
     */
    private static void reportGuestActivityReady(Activity activity, String guestPkg) {
        Context hostContext = BlackBoxCore.getContext();
        if (hostContext == null) return;
        try {
            java.lang.reflect.Method method = Activity.class.getMethod("getActivityToken");
            Object token = method.invoke(activity);
            if (!(token instanceof android.os.IBinder)) return;
            Intent intent = new Intent(WorkspaceOverlayState.ACTION_GUEST_ACTIVITY_READY);
            intent.setPackage(BlackBoxCore.getHostPkg());
            intent.putExtra(WorkspaceOverlayState.EXTRA_PACKAGE, guestPkg);
            android.os.Bundle extras = new android.os.Bundle();
            extras.putBinder(WorkspaceOverlayState.EXTRA_ACTIVITY_TOKEN, (android.os.IBinder) token);
            intent.putExtras(extras);
            hostContext.sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    public static void onDestroy(Activity activity) {
        if (activity == null) {
            return;
        }
        OverlayController controller = CONTROLLERS.remove(activity);
        if (controller != null) {
            boolean hasOtherAlive = false;
            for (java.util.Map.Entry<Activity, OverlayController> entry : CONTROLLERS.entrySet()) {
                Activity other = entry.getKey();
                OverlayController otherCtrl = entry.getValue();
                if (other != null && !other.isFinishing() && !other.isDestroyed()
                        && otherCtrl != null && controller.guestPackage.equals(otherCtrl.guestPackage)) {
                    hasOtherAlive = true;
                    break;
                }
            }
            controller.detach(activity.isFinishing() && !hasOtherAlive);
        }
    }

    private static String resolveGuestPackage(Activity activity) {
        try {
            String appPkg = BActivityThread.getAppPackageName();
            if (appPkg != null && !appPkg.isEmpty()) {
                return appPkg;
            }
        } catch (Throwable ignored) {
        }
        return activity.getPackageName();
    }

    private static final class OverlayController {
        private final WeakReference<Activity> activityRef;
        private final String guestPackage;
        private FrameLayout rootOverlay;
        private DragSkeletonOverlayView skeletonOverlay;
        private View leftResizeHandle;
        private View rightResizeHandle;
        private View topMoveHandle;
        private BroadcastReceiver stateReceiver;
        private boolean receiverRegistered = false;
        private boolean isFullScreen = false;
        private String currentSide = WorkspaceOverlayState.SIDE_LEFT;
        private String currentRatioId = WorkspaceOverlayState.RATIO_ONE_THIRD;
        private String lastBroadcastPreviewKey = null;
        private int initialScreenWidthDp = -1;
        private boolean recreatePending = false;

        OverlayController(Activity activity, String guestPackage) {
            this.activityRef = new WeakReference<>(activity);
            this.guestPackage = guestPackage;
        }

        void attach() {
            Activity activity = activityRef.get();
            if (activity == null) return;
            Window window = activity.getWindow();
            if (window == null) return;

            View content = activity.findViewById(android.R.id.content);
            ViewGroup targetGroup = (content instanceof ViewGroup)
                    ? (ViewGroup) content
                    : (window.getDecorView() instanceof ViewGroup ? (ViewGroup) window.getDecorView() : null);
            if (targetGroup == null) return;

            View existing = targetGroup.findViewWithTag(OVERLAY_TAG);
            if (existing instanceof FrameLayout) {
                targetGroup.removeView(existing);
            }

            Context ctx = activity;
            rootOverlay = new FrameLayout(ctx);
            rootOverlay.setTag(OVERLAY_TAG);
            rootOverlay.setClipChildren(false);
            rootOverlay.setClipToPadding(false);
            rootOverlay.setClickable(false);
            rootOverlay.setFocusable(false);
            rootOverlay.setElevation(120f);

            skeletonOverlay = new DragSkeletonOverlayView(ctx);
            // Absolute screen mapping: shrink previews (1/2→1/3) stay fully inside this
            // window; expand overflow is painted by the host task overlay.
            skeletonOverlay.setDrawInScreenCoordinates(true);
            rootOverlay.addView(
                    skeletonOverlay,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                    )
            );

            leftResizeHandle = createVerticalHandle(ctx, true);
            rightResizeHandle = createVerticalHandle(ctx, false);
            topMoveHandle = createTopMoveHandle(ctx);

            FrameLayout.LayoutParams leftLp = new FrameLayout.LayoutParams(dp(ctx, 40), dp(ctx, 128));
            leftLp.gravity = Gravity.START | Gravity.TOP;
            rootOverlay.addView(leftResizeHandle, leftLp);

            FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(dp(ctx, 40), dp(ctx, 128));
            rightLp.gravity = Gravity.END | Gravity.TOP;
            rootOverlay.addView(rightResizeHandle, rightLp);

            FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(dp(ctx, 136), dp(ctx, 32));
            topLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            topLp.topMargin = dp(ctx, 2);
            rootOverlay.addView(topMoveHandle, topLp);

            rootOverlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                alignSideHandlesToScreen();
                updateSystemGestureExclusion();
                checkResponsiveRecreate();
            });

            initialScreenWidthDp = activity.getResources().getConfiguration().screenWidthDp;

            FrameLayout.LayoutParams overlayLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
            targetGroup.addView(rootOverlay, overlayLp);

            registerReceiver(activity);
        }

        void refreshHandles() {
            if (rootOverlay == null) return;
            Context hostContext = BlackBoxCore.getContext();
            WorkspaceOverlayState state = WorkspaceOverlayState.load(hostContext);
            isFullScreen = state.isFullScreen();
            currentSide = state.getSideForPackage(guestPackage);
            // Preview before drag must match this pane's own width. The persisted
            // ratio is the primary pane; the secondary pane occupies the complement.
            currentRatioId = state.ratioIdForPackage(guestPackage);
            applyVisiblePaneLayout();

            if (isFullScreen) {
                leftResizeHandle.setVisibility(View.VISIBLE);
                rightResizeHandle.setVisibility(View.VISIBLE);
                applyHalfEdgeOffset(leftResizeHandle, true, false);
                applyHalfEdgeOffset(rightResizeHandle, false, false);
                topMoveHandle.setVisibility(View.GONE);
            } else {
                topMoveHandle.setVisibility(View.VISIBLE);
                if (WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)) {
                    leftResizeHandle.setVisibility(View.GONE);
                    rightResizeHandle.setVisibility(View.VISIBLE);
                    applyHalfEdgeOffset(rightResizeHandle, false, true);
                } else {
                    leftResizeHandle.setVisibility(View.VISIBLE);
                    rightResizeHandle.setVisibility(View.GONE);
                    applyHalfEdgeOffset(leftResizeHandle, true, true);
                }
            }
            rootOverlay.bringToFront();
            rootOverlay.post(() -> {
                alignSideHandlesToScreen();
                updateSystemGestureExclusion();
            });
        }

        /**
         * Use the pane's actual screen position and width for the landing preview.
         * Stored side can lag behind the visible pane, which made the right handle
         * show the left preview.
         */
        private void applyVisiblePaneLayout() {
            Activity activity = activityRef.get();
            if (activity == null || activity.getWindow() == null) {
                return;
            }
            View decor = activity.getWindow().getDecorView();
            if (decor == null || decor.getWidth() <= 0) {
                return;
            }
            int[] loc = new int[2];
            decor.getLocationOnScreen(loc);
            DisplayMetrics dm = new DisplayMetrics();
            activity.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            int screenWidth = dm.widthPixels;
            if (screenWidth <= 0) {
                return;
            }
            int paneWidth = decor.getWidth();
            int center = loc[0] + paneWidth / 2;
            currentSide = center >= screenWidth / 2
                    ? WorkspaceOverlayState.SIDE_RIGHT
                    : WorkspaceOverlayState.SIDE_LEFT;
            float fraction = paneWidth / (float) screenWidth;
            if (fraction >= 0.92f) {
                isFullScreen = true;
                currentRatioId = WorkspaceOverlayState.RATIO_FULL;
            } else {
                isFullScreen = false;
                currentRatioId = WorkspaceOverlayState.snapRatioFromFraction(fraction);
            }
        }

        /** Keep every side handle on the same screen center, even when this pane insets system bars. */
        private void alignSideHandlesToScreen() {
            if (rootOverlay == null || rootOverlay.getHeight() <= 0) {
                return;
            }
            Activity activity = activityRef.get();
            if (activity == null) {
                return;
            }
            DisplayMetrics dm = new DisplayMetrics();
            activity.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            int screenHeight = dm.heightPixels;
            if (screenHeight <= 0) {
                return;
            }
            int[] loc = new int[2];
            rootOverlay.getLocationOnScreen(loc);
            alignHandleToScreenCenter(leftResizeHandle, screenHeight, loc[1], rootOverlay.getPaddingTop());
            alignHandleToScreenCenter(rightResizeHandle, screenHeight, loc[1], rootOverlay.getPaddingTop());
        }

        private void alignHandleToScreenCenter(View handle, int screenHeight, int parentScreenY, int parentPaddingTop) {
            if (handle == null) {
                return;
            }
            ViewGroup.LayoutParams raw = handle.getLayoutParams();
            if (!(raw instanceof FrameLayout.LayoutParams)) {
                return;
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            int height = lp.height > 0 ? lp.height : handle.getHeight();
            if (height <= 0) {
                return;
            }
            int top = screenHeight / 2 - height / 2 - parentScreenY - parentPaddingTop;
            int gravity = (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) | Gravity.TOP;
            if (lp.topMargin == top && lp.gravity == gravity) {
                return;
            }
            lp.gravity = gravity;
            lp.topMargin = top;
            handle.setLayoutParams(lp);
        }

        private void applyHalfEdgeOffset(View handle, boolean isLeftEdge, boolean splitCenter) {
            if (!(handle instanceof ViewGroup)) return;
            Context ctx = handle.getContext();
            float shift = splitCenter ? (isLeftEdge ? -dp(ctx, 7) : dp(ctx, 7)) : 0f;
            ViewGroup vg = (ViewGroup) handle;
            for (int i = 0; i < vg.getChildCount(); i++) {
                vg.getChildAt(i).setTranslationX(shift);
            }
        }

        private void updateSystemGestureExclusion() {
            if (Build.VERSION.SDK_INT < 29 || rootOverlay == null) {
                return;
            }
            List<Rect> rects = new ArrayList<>();
            int pad = dp(rootOverlay.getContext(), 10);
            if (leftResizeHandle != null && leftResizeHandle.getVisibility() == View.VISIBLE
                    && leftResizeHandle.getWidth() > 0 && leftResizeHandle.getHeight() > 0) {
                rects.add(new Rect(
                        0,
                        Math.max(0, leftResizeHandle.getTop() - pad),
                        leftResizeHandle.getRight() + pad,
                        Math.min(rootOverlay.getHeight(), leftResizeHandle.getBottom() + pad)
                ));
            }
            if (rightResizeHandle != null && rightResizeHandle.getVisibility() == View.VISIBLE
                    && rightResizeHandle.getWidth() > 0 && rightResizeHandle.getHeight() > 0) {
                rects.add(new Rect(
                        Math.max(0, rightResizeHandle.getLeft() - pad),
                        Math.max(0, rightResizeHandle.getTop() - pad),
                        rootOverlay.getWidth(),
                        Math.min(rootOverlay.getHeight(), rightResizeHandle.getBottom() + pad)
                ));
            }
            try {
                rootOverlay.setSystemGestureExclusionRects(rects);
            } catch (Throwable ignored) {
            }
        }

        private void checkResponsiveRecreate() {
            Activity activity = activityRef.get();
            if (activity == null || activity.isFinishing() || recreatePending) {
                return;
            }
            int currentWidthDp = activity.getResources().getConfiguration().screenWidthDp;
            if (initialScreenWidthDp <= 0) {
                initialScreenWidthDp = currentWidthDp;
                return;
            }
            if (Math.abs(currentWidthDp - initialScreenWidthDp) < 24) {
                return;
            }
            // Only recreate when the guest activity did NOT declare configChanges="screenSize"
            int guestConfigChanges = 0;
            try {
                ActivityInfo info = BRActivity.get(activity).mActivityInfo();
                if (info != null) {
                    guestConfigChanges = info.configChanges;
                }
            } catch (Throwable ignored) {
            }
            if ((guestConfigChanges & ActivityInfo.CONFIG_SCREEN_SIZE) != 0) {
                initialScreenWidthDp = currentWidthDp;
                return;
            }
            recreatePending = true;
            initialScreenWidthDp = currentWidthDp;
            rootOverlay.post(() -> {
                Activity act = activityRef.get();
                if (act != null && !act.isFinishing()) {
                    try {
                        act.recreate();
                    } catch (Throwable ignored) {
                        recreatePending = false;
                    }
                }
            });
        }

        void detach(boolean finishing) {
            Activity activity = activityRef.get();
            if (activity != null && receiverRegistered && stateReceiver != null) {
                try {
                    activity.unregisterReceiver(stateReceiver);
                } catch (Throwable ignored) {
                }
                receiverRegistered = false;
            }
            if (finishing && isLastActivityOfGuest()) {
                sendCommandToHost(WorkspaceOverlayState.CMD_GUEST_CLOSED, null, null);
            }
        }

        private boolean isLastActivityOfGuest() {
            for (OverlayController c : CONTROLLERS.values()) {
                if (c != null && guestPackage.equals(c.guestPackage)) {
                    return false;
                }
            }
            return true;
        }

        private void registerReceiver(Activity activity) {
            if (receiverRegistered) return;
            stateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    String action = intent.getAction();
                    Activity act = activityRef.get();
                    if (act == null || act.isFinishing()) return;

                    if (WorkspaceOverlayState.ACTION_WORKSPACE_STATE_CHANGED.equals(action)) {
                        act.runOnUiThread(() -> {
                            if (skeletonOverlay != null) skeletonOverlay.hidePreview();
                            refreshHandles();
                        });
                    } else if (WorkspaceOverlayState.ACTION_CLOSE_GUEST.equals(action)) {
                        String targetPkg = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE);
                        if (guestPackage.equals(targetPkg)) {
                            act.runOnUiThread(() -> {
                                try {
                                    act.finish();
                                } catch (Throwable ignored) {
                                }
                            });
                        }
                    } else if (WorkspaceOverlayState.ACTION_LAUNCH_SECOND_APP.equals(action)) {
                        String targetPrimary = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE);
                        Intent launchIntent = intent.getParcelableExtra(WorkspaceOverlayState.EXTRA_LAUNCH_INTENT);
                        String launchToken = intent.getStringExtra("launch_token");
                        if (launchIntent != null && guestPackage.equals(targetPrimary)) {
                            if (launchToken != null && launchToken.equals(sLastLaunchToken)) {
                                return;
                            }
                            if (launchToken != null) {
                                sLastLaunchToken = launchToken;
                            }
                            act.runOnUiThread(() -> {
                                try {
                                    act.startActivity(launchIntent);
                                } catch (Throwable ignored) {
                                }
                            });
                        }
                    }
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(WorkspaceOverlayState.ACTION_WORKSPACE_STATE_CHANGED);
            filter.addAction(WorkspaceOverlayState.ACTION_LAUNCH_SECOND_APP);
            filter.addAction(WorkspaceOverlayState.ACTION_CLOSE_GUEST);
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    java.lang.reflect.Method method = Context.class.getMethod(
                            "registerReceiver",
                            BroadcastReceiver.class,
                            IntentFilter.class,
                            int.class
                    );
                    method.invoke(activity, stateReceiver, filter, 0x2);
                } else {
                    activity.registerReceiver(stateReceiver, filter);
                }
                receiverRegistered = true;
            } catch (Throwable ignored) {
            }
        }

        private View createVerticalHandle(Context ctx, final boolean isLeftEdge) {
            FrameLayout container = new FrameLayout(ctx);
            container.setClipChildren(false);
            container.setClipToPadding(false);

            // Subtle dark dock backing so the handle is clearly distinguishable from system edges
            View dock = new View(ctx);
            GradientDrawable dockBg = new GradientDrawable();
            dockBg.setColor(Color.parseColor("#B81E293B"));
            dockBg.setCornerRadius(dp(ctx, 10));
            dockBg.setStroke(dp(ctx, 1), Color.parseColor("#55FFFFFF"));
            dock.setBackground(dockBg);
            FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(dp(ctx, 14), dp(ctx, 74));
            dockLp.gravity = (isLeftEdge ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            dockLp.leftMargin = 0;
            dockLp.rightMargin = 0;
            container.addView(dock, dockLp);

            View pill = new View(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#EE3B82F6"));
            bg.setCornerRadius(dp(ctx, 4));
            bg.setStroke(dp(ctx, 1), Color.parseColor("#E6FFFFFF"));
            pill.setBackground(bg);

            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(ctx, 6), dp(ctx, 52));
            pillLp.gravity = (isLeftEdge ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            pillLp.leftMargin = isLeftEdge ? dp(ctx, 4) : 0;
            pillLp.rightMargin = isLeftEdge ? 0 : dp(ctx, 4);
            container.addView(pill, pillLp);

            container.setOnTouchListener(new View.OnTouchListener() {
                private float downRawX = 0f;
                private String pendingRatioId = null;
                private String pendingSideId = null;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    Activity act = activityRef.get();
                    if (act == null) return false;
                    int screenWidth = getScreenWidthPx(act);
                    if (screenWidth <= 0) return false;

                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN: {
                            ViewParent parent = v.getParent();
                            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                            downRawX = event.getRawX();
                            applyVisiblePaneLayout();
                            pendingRatioId = currentRatioId;
                            pendingSideId = currentSide;
                            String label = buildPreviewLabel(pendingRatioId, pendingSideId);
                            updateDragPreview(true, pendingRatioId, pendingSideId, label);
                            return true;
                        }
                        case MotionEvent.ACTION_MOVE: {
                            float rawX = event.getRawX();
                            float dx = rawX - downRawX;
                            if (isFullScreen) {
                                float fraction;
                                if (isLeftEdge) {
                                    fraction = Math.max(0.15f, Math.min(1f, (screenWidth - Math.max(0f, dx)) / (float) screenWidth));
                                    pendingSideId = WorkspaceOverlayState.SIDE_RIGHT;
                                } else {
                                    fraction = Math.max(0.15f, Math.min(1f, (screenWidth + Math.min(0f, dx)) / (float) screenWidth));
                                    pendingSideId = WorkspaceOverlayState.SIDE_LEFT;
                                }
                                pendingRatioId = WorkspaceOverlayState.snapRatioFromFraction(fraction);
                            } else {
                                float fraction;
                                if (WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)) {
                                    fraction = rawX / (float) screenWidth;
                                } else {
                                    fraction = (screenWidth - rawX) / (float) screenWidth;
                                }
                                WorkspaceOverlayState currentState = WorkspaceOverlayState.load(BlackBoxCore.getContext());
                                boolean hasSecondary = currentState.secondaryPackage != null && !currentState.secondaryPackage.isEmpty();
                                if (hasSecondary && fraction <= 0.16f) {
                                    // Dragged all the way to collapse primary app -> expand secondary app to full screen
                                    pendingRatioId = WorkspaceOverlayState.RATIO_FULL;
                                    pendingSideId = WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)
                                            ? WorkspaceOverlayState.SIDE_RIGHT
                                            : WorkspaceOverlayState.SIDE_LEFT;
                                } else {
                                    fraction = Math.max(0.15f, Math.min(1f, fraction));
                                    pendingRatioId = WorkspaceOverlayState.snapRatioFromFraction(fraction);
                                    pendingSideId = currentSide;
                                }
                            }
                            String label = buildPreviewLabel(pendingRatioId, pendingSideId);
                            updateDragPreview(true, pendingRatioId, pendingSideId, label);
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            updateDragPreview(false, null, null, null);
                            if (event.getActionMasked() == MotionEvent.ACTION_UP && pendingRatioId != null) {
                                sendCommandToHost(WorkspaceOverlayState.CMD_SET_LAYOUT, pendingRatioId, pendingSideId);
                            }
                            return true;
                        default:
                            return false;
                    }
                }
            });
            return container;
        }

        private View createTopMoveHandle(Context ctx) {
            FrameLayout container = new FrameLayout(ctx);

            View dock = new View(ctx);
            GradientDrawable dockBg = new GradientDrawable();
            dockBg.setColor(Color.parseColor("#880F172A"));
            dockBg.setCornerRadius(dp(ctx, 10));
            dock.setBackground(dockBg);
            FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(dp(ctx, 84), dp(ctx, 16));
            dockLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            dockLp.topMargin = dp(ctx, 2);
            container.addView(dock, dockLp);

            View pill = new View(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#EE3B82F6"));
            bg.setCornerRadius(dp(ctx, 4));
            bg.setStroke(dp(ctx, 1), Color.parseColor("#E6FFFFFF"));
            pill.setBackground(bg);

            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(ctx, 64), dp(ctx, 6));
            pillLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            pillLp.topMargin = dp(ctx, 7);
            container.addView(pill, pillLp);

            container.setOnTouchListener(new View.OnTouchListener() {
                private float downRawX = 0f;
                private float downRawY = 0f;
                private String targetSide = null;
                private boolean dismissPending = false;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    Activity act = activityRef.get();
                    if (act == null) return false;
                    int screenWidth = getScreenWidthPx(act);
                    int sideThreshold = dp(act, 40);
                    int dismissThreshold = dp(act, 56);

                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN: {
                            ViewParent parent = v.getParent();
                            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                            downRawX = event.getRawX();
                            downRawY = event.getRawY();
                            applyVisiblePaneLayout();
                            targetSide = currentSide;
                            dismissPending = false;
                            updateDragPreview(true, currentRatioId, currentSide, buildPreviewLabel(currentRatioId, currentSide));
                            return true;
                        }
                        case MotionEvent.ACTION_MOVE: {
                            float rawX = event.getRawX();
                            float rawY = event.getRawY();
                            float dx = rawX - downRawX;
                            float dy = rawY - downRawY;
                            // Vertical dismiss takes priority once past threshold.
                            if (dy > dismissThreshold && Math.abs(dy) > Math.abs(dx)) {
                                dismissPending = true;
                                targetSide = currentSide;
                                updateDragPreview(true, currentRatioId, currentSide, "关闭 · 添加应用");
                                return true;
                            }
                            dismissPending = false;
                            if (WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)) {
                                targetSide = (dx > sideThreshold || rawX > screenWidth * 0.55f)
                                        ? WorkspaceOverlayState.SIDE_RIGHT
                                        : WorkspaceOverlayState.SIDE_LEFT;
                            } else {
                                targetSide = (dx < -sideThreshold || rawX < screenWidth * 0.45f)
                                        ? WorkspaceOverlayState.SIDE_LEFT
                                        : WorkspaceOverlayState.SIDE_RIGHT;
                            }
                            updateDragPreview(true, currentRatioId, targetSide, buildPreviewLabel(currentRatioId, targetSide));
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            updateDragPreview(false, null, null, null);
                            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                                if (dismissPending) {
                                    sendCommandToHost(WorkspaceOverlayState.CMD_DISMISS_GUEST, null, null);
                                } else if (targetSide != null && !targetSide.equals(currentSide)) {
                                    sendCommandToHost(WorkspaceOverlayState.CMD_SWAP_SIDE, null, targetSide);
                                }
                            }
                            dismissPending = false;
                            return true;
                        default:
                            return false;
                    }
                }
            });
            return container;
        }

        private String buildPreviewLabel(String ratioId, String sideId) {
            if (WorkspaceOverlayState.RATIO_FULL.equals(ratioId)) {
                return "1/1 全屏";
            }
            String sideText = WorkspaceOverlayState.SIDE_RIGHT.equals(sideId) ? "右侧" : "左侧";
            return sideText + " · " + WorkspaceOverlayState.labelForRatio(ratioId);
        }

        private void updateDragPreview(boolean active, String ratioId, String sideId, String label) {
            // Host draws a SYSTEM overlay above every TaskFragment. Guest must not paint
            // a local card — it would sit under the sibling pane and look "clipped".
            if (skeletonOverlay != null) {
                skeletonOverlay.hidePreview();
            }
            String key = active ? (ratioId + "|" + sideId + "|" + label) : "OFF";
            if (key.equals(lastBroadcastPreviewKey)) {
                return;
            }
            lastBroadcastPreviewKey = key;

            Context hostContext = BlackBoxCore.getContext();
            if (hostContext == null) return;
            Intent intent = new Intent(WorkspaceOverlayState.ACTION_DRAG_PREVIEW);
            intent.setPackage(BlackBoxCore.getHostPkg());
            intent.putExtra(WorkspaceOverlayState.EXTRA_PREVIEW_ACTIVE, active);
            if (ratioId != null) intent.putExtra(WorkspaceOverlayState.EXTRA_RATIO_ID, ratioId);
            if (sideId != null) intent.putExtra(WorkspaceOverlayState.EXTRA_SIDE_ID, sideId);
            if (label != null) intent.putExtra(WorkspaceOverlayState.EXTRA_PREVIEW_LABEL, label);
            try {
                hostContext.sendBroadcast(intent);
            } catch (Throwable ignored) {
            }
        }

        private void sendCommandToHost(String command, String ratioId, String sideId) {
            Context hostContext = BlackBoxCore.getContext();
            if (hostContext == null) return;
            Intent intent = new Intent(WorkspaceOverlayState.ACTION_WORKSPACE_CONTROL);
            intent.setPackage(BlackBoxCore.getHostPkg());
            intent.putExtra(WorkspaceOverlayState.EXTRA_COMMAND, command);
            intent.putExtra(WorkspaceOverlayState.EXTRA_PACKAGE, guestPackage);
            if (ratioId != null) {
                intent.putExtra(WorkspaceOverlayState.EXTRA_RATIO_ID, ratioId);
            }
            if (sideId != null) {
                intent.putExtra(WorkspaceOverlayState.EXTRA_SIDE_ID, sideId);
            }
            try {
                hostContext.sendBroadcast(intent);
            } catch (Throwable ignored) {
            }
        }

        private int getScreenWidthPx(Activity activity) {
            DisplayMetrics dm = new DisplayMetrics();
            activity.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            return dm.widthPixels;
        }

        private int dp(Context ctx, int value) {
            float density = ctx.getResources().getDisplayMetrics().density;
            return Math.max(1, Math.round(value * density));
        }
    }
}

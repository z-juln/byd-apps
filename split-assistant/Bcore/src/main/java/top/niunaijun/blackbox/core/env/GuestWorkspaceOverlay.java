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
        OverlayController controller = CONTROLLERS.get(activity);
        if (controller == null) {
            controller = new OverlayController(activity, guestPkg);
            CONTROLLERS.put(activity, controller);
            controller.attach();
        }
        controller.refreshHandles();
    }

    public static void onDestroy(Activity activity) {
        if (activity == null) {
            return;
        }
        OverlayController controller = CONTROLLERS.remove(activity);
        if (controller != null) {
            controller.detach(activity.isFinishing());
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
            rootOverlay.setClickable(false);
            rootOverlay.setFocusable(false);
            rootOverlay.setElevation(120f);

            skeletonOverlay = new DragSkeletonOverlayView(ctx);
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
            leftLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            rootOverlay.addView(leftResizeHandle, leftLp);

            FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(dp(ctx, 40), dp(ctx, 128));
            rightLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            rootOverlay.addView(rightResizeHandle, rightLp);

            FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(dp(ctx, 136), dp(ctx, 32));
            topLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            topLp.topMargin = dp(ctx, 2);
            rootOverlay.addView(topMoveHandle, topLp);

            rootOverlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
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
            currentRatioId = state.ratioId;

            if (isFullScreen) {
                leftResizeHandle.setVisibility(View.VISIBLE);
                rightResizeHandle.setVisibility(View.VISIBLE);
                topMoveHandle.setVisibility(View.GONE);
            } else {
                topMoveHandle.setVisibility(View.VISIBLE);
                if (WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)) {
                    leftResizeHandle.setVisibility(View.GONE);
                    rightResizeHandle.setVisibility(View.VISIBLE);
                } else {
                    leftResizeHandle.setVisibility(View.VISIBLE);
                    rightResizeHandle.setVisibility(View.GONE);
                }
            }
            rootOverlay.bringToFront();
            rootOverlay.post(this::updateSystemGestureExclusion);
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
                    } else if (WorkspaceOverlayState.ACTION_DRAG_PREVIEW.equals(action)) {
                        boolean active = intent.getBooleanExtra(WorkspaceOverlayState.EXTRA_PREVIEW_ACTIVE, false);
                        String ratioId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_RATIO_ID);
                        String sideId = intent.getStringExtra(WorkspaceOverlayState.EXTRA_SIDE_ID);
                        String label = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PREVIEW_LABEL);
                        act.runOnUiThread(() -> {
                            if (skeletonOverlay == null) return;
                            if (active) {
                                skeletonOverlay.showPreview(ratioId, sideId, label);
                            } else {
                                skeletonOverlay.hidePreview();
                            }
                        });
                    } else if (WorkspaceOverlayState.ACTION_LAUNCH_SECOND_APP.equals(action)) {
                        String targetPrimary = intent.getStringExtra(WorkspaceOverlayState.EXTRA_PACKAGE);
                        Intent launchIntent = intent.getParcelableExtra(WorkspaceOverlayState.EXTRA_LAUNCH_INTENT);
                        if (launchIntent != null && guestPackage.equals(targetPrimary)) {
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
            filter.addAction(WorkspaceOverlayState.ACTION_DRAG_PREVIEW);
            filter.addAction(WorkspaceOverlayState.ACTION_LAUNCH_SECOND_APP);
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

            // Subtle dark dock backing so the handle is clearly distinguishable from system edges
            View dock = new View(ctx);
            GradientDrawable dockBg = new GradientDrawable();
            dockBg.setColor(Color.parseColor("#880F172A"));
            dockBg.setCornerRadius(dp(ctx, 10));
            dock.setBackground(dockBg);
            FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(dp(ctx, 18), dp(ctx, 74));
            dockLp.gravity = (isLeftEdge ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            dockLp.leftMargin = isLeftEdge ? dp(ctx, 6) : 0;
            dockLp.rightMargin = isLeftEdge ? 0 : dp(ctx, 6);
            container.addView(dock, dockLp);

            View pill = new View(ctx);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#EE3B82F6"));
            bg.setCornerRadius(dp(ctx, 4));
            bg.setStroke(dp(ctx, 1), Color.parseColor("#E6FFFFFF"));
            pill.setBackground(bg);

            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(ctx, 6), dp(ctx, 52));
            pillLp.gravity = (isLeftEdge ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            pillLp.leftMargin = isLeftEdge ? dp(ctx, 12) : 0;
            pillLp.rightMargin = isLeftEdge ? 0 : dp(ctx, 12);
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
                                fraction = Math.max(0.15f, Math.min(1f, fraction));
                                pendingRatioId = WorkspaceOverlayState.snapRatioFromFraction(fraction);
                                pendingSideId = currentSide;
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
                private String targetSide = null;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    Activity act = activityRef.get();
                    if (act == null) return false;
                    int screenWidth = getScreenWidthPx(act);
                    int threshold = dp(act, 40);

                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN: {
                            ViewParent parent = v.getParent();
                            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                            downRawX = event.getRawX();
                            targetSide = currentSide;
                            updateDragPreview(true, currentRatioId, currentSide, buildPreviewLabel(currentRatioId, currentSide));
                            return true;
                        }
                        case MotionEvent.ACTION_MOVE: {
                            float rawX = event.getRawX();
                            float dx = rawX - downRawX;
                            if (WorkspaceOverlayState.SIDE_LEFT.equals(currentSide)) {
                                targetSide = (dx > threshold || rawX > screenWidth * 0.55f)
                                        ? WorkspaceOverlayState.SIDE_RIGHT
                                        : WorkspaceOverlayState.SIDE_LEFT;
                            } else {
                                targetSide = (dx < -threshold || rawX < screenWidth * 0.45f)
                                        ? WorkspaceOverlayState.SIDE_LEFT
                                        : WorkspaceOverlayState.SIDE_RIGHT;
                            }
                            updateDragPreview(true, currentRatioId, targetSide, buildPreviewLabel(currentRatioId, targetSide));
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            updateDragPreview(false, null, null, null);
                            if (event.getActionMasked() == MotionEvent.ACTION_UP
                                    && targetSide != null
                                    && !targetSide.equals(currentSide)) {
                                sendCommandToHost(WorkspaceOverlayState.CMD_SWAP_SIDE, null, targetSide);
                            }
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
            if (skeletonOverlay != null) {
                if (active) {
                    skeletonOverlay.showPreview(ratioId, sideId, label);
                } else {
                    skeletonOverlay.hidePreview();
                }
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

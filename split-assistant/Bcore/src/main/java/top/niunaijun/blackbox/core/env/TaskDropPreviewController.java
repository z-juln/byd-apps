package top.niunaijun.blackbox.core.env;

import android.app.Activity;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Drop preview above every TaskFragment via TYPE_APPLICATION_OVERLAY.
 *
 * TYPE_APPLICATION_PANEL is cropped by embedding leashes — never use it as the
 * primary path. Overlay windows are not TF-cropped and sit above all app panes.
 */
public final class TaskDropPreviewController {
    private final Activity hostActivity;
    private final Context appContext;
    private final Context overlayContext;
    private final DragSkeletonOverlayView previewView;
    private final FrameLayout container;
    private boolean attached = false;
    private boolean attachedAsOverlay = false;

    public TaskDropPreviewController(Activity hostActivity) {
        this.hostActivity = hostActivity;
        this.appContext = hostActivity.getApplicationContext();
        this.overlayContext = createOverlayContext(hostActivity);
        // Window context keeps the overlay surface sized to the display, not the
        // embedded MainActivity window.
        this.container = new FrameLayout(overlayContext) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int[] size = resolveFullDisplaySize();
                super.onMeasure(
                        MeasureSpec.makeMeasureSpec(size[0], MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(size[1], MeasureSpec.EXACTLY)
                );
                setMeasuredDimension(size[0], size[1]);
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                int[] size = resolveFullDisplaySize();
                super.onLayout(changed, 0, 0, size[0], size[1]);
                previewView.measure(
                        MeasureSpec.makeMeasureSpec(size[0], MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(size[1], MeasureSpec.EXACTLY)
                );
                previewView.layout(0, 0, size[0], size[1]);
            }
        };
        this.container.setClickable(false);
        this.container.setFocusable(false);
        this.container.setClipChildren(false);
        this.container.setClipToPadding(false);
        // INVISIBLE (not GONE): must participate in layout while hidden, otherwise
        // first show() paints with 0×0 bounds and the card never appears on top.
        this.container.setVisibility(View.INVISIBLE);
        this.previewView = new DragSkeletonOverlayView(overlayContext);
        this.previewView.setDrawInScreenCoordinates(true);
        this.previewView.setFlushToTargetRange(true);
        this.container.setAlpha(1f);
        this.previewView.setAlpha(1f);
        this.container.addView(
                previewView,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                )
        );
    }

    public void show(String ratioId, String sideId, String label) {
        ensureAttached();
        int[] size = resolveFullDisplaySize();
        forceFullLayout(size[0], size[1]);
        previewView.showPreview(ratioId, sideId, label);
        container.setVisibility(View.VISIBLE);
        previewView.invalidate();
        tryUpdateLayout(size);
        container.bringToFront();
        container.post(() -> {
            int[] latest = resolveFullDisplaySize();
            forceFullLayout(latest[0], latest[1]);
            previewView.invalidate();
        });
    }

    public void hide() {
        previewView.hidePreview();
        // Keep INVISIBLE so next show already has valid measured size.
        container.setVisibility(View.INVISIBLE);
    }

    public void detach() {
        if (!attached) return;
        try {
            windowManager().removeViewImmediate(container);
        } catch (Throwable ignored) {
            try {
                android.view.ViewGroup parent = (android.view.ViewGroup) container.getParent();
                if (parent != null) parent.removeView(container);
            } catch (Throwable ignored2) {
            }
        }
        attached = false;
        attachedAsOverlay = false;
    }

    public static boolean canUseSystemOverlay(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT >= 23) {
            return Settings.canDrawOverlays(context);
        }
        return true;
    }

    private void ensureAttached() {
        if (attached || hostActivity.isFinishing()) return;
        int[] size = resolveFullDisplaySize();

        if (canUseSystemOverlay(appContext) && tryAttachOverlay(size)) {
            return;
        }
        tryAttachPanel(size);
    }

    private boolean tryAttachOverlay(int[] size) {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = baseParams(type);
        lp.token = null;
        try {
            windowManager().addView(container, lp);
            attached = true;
            attachedAsOverlay = true;
            forceFullLayout(size[0], size[1]);
            container.setVisibility(View.INVISIBLE);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void tryAttachPanel(int[] size) {
        WindowManager.LayoutParams lp = baseParams(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
        try {
            lp.token = hostActivity.getWindow().getDecorView().getWindowToken();
        } catch (Throwable ignored) {
            lp.token = null;
        }
        try {
            hostActivity.getWindowManager().addView(container, lp);
            attached = true;
            attachedAsOverlay = false;
            forceFullLayout(size[0], size[1]);
            container.setVisibility(View.INVISIBLE);
        } catch (Throwable ignored) {
            try {
                android.view.ViewGroup decor =
                        (android.view.ViewGroup) hostActivity.getWindow().getDecorView();
                if (container.getParent() == null) {
                    decor.addView(container, new FrameLayout.LayoutParams(size[0], size[1]));
                }
                attached = true;
                attachedAsOverlay = false;
                forceFullLayout(size[0], size[1]);
                container.setVisibility(View.INVISIBLE);
            } catch (Throwable ignored2) {
            }
        }
    }

    private void tryUpdateLayout(int[] size) {
        if (!attached) return;
        try {
            WindowManager.LayoutParams lp =
                    (WindowManager.LayoutParams) container.getLayoutParams();
            if (lp == null) return;
            lp.width = size[0];
            lp.height = size[1];
            lp.x = 0;
            lp.y = 0;
            lp.alpha = 1f;
            windowManager().updateViewLayout(container, lp);
            forceFullLayout(size[0], size[1]);
        } catch (Throwable ignored) {
        }
    }

    private void forceFullLayout(int width, int height) {
        int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        container.measure(wSpec, hSpec);
        container.layout(0, 0, width, height);
        previewView.measure(wSpec, hSpec);
        previewView.layout(0, 0, width, height);
        ViewGroup.LayoutParams previewLp = previewView.getLayoutParams();
        if (previewLp != null && (previewLp.width != width || previewLp.height != height)) {
            previewLp.width = width;
            previewLp.height = height;
            previewView.setLayoutParams(previewLp);
        }
    }

    private WindowManager.LayoutParams baseParams(int type) {
        int[] size = resolveFullDisplaySize();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size[0],
                size[1],
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        lp.alpha = 1f;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                lp.setFitInsetsTypes(0);
            } catch (Throwable ignored) {
            }
        }
        return lp;
    }

    private static Context createOverlayContext(Activity activity) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Context displayContext = activity.createDisplayContext(activity.getDisplay());
                return displayContext.createWindowContext(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        null
                );
            } catch (Throwable ignored) {
            }
        }
        return activity.getApplicationContext();
    }

    private WindowManager windowManager() {
        if (attachedAsOverlay) {
            WindowManager overlayWm = (WindowManager) overlayContext.getSystemService(Context.WINDOW_SERVICE);
            if (overlayWm != null) {
                return overlayWm;
            }
            return (WindowManager) appContext.getSystemService(Context.WINDOW_SERVICE);
        }
        return hostActivity.getWindowManager();
    }

    private int[] resolveFullDisplaySize() {
        DisplayMetrics dm = new DisplayMetrics();
        try {
            WindowManager wm = (WindowManager) overlayContext.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) {
                wm = (WindowManager) appContext.getSystemService(Context.WINDOW_SERVICE);
            }
            wm.getDefaultDisplay().getRealMetrics(dm);
        } catch (Throwable ignored) {
            dm = appContext.getResources().getDisplayMetrics();
        }
        return new int[]{Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels)};
    }
}

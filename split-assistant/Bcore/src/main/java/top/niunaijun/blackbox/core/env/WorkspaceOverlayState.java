package top.niunaijun.blackbox.core.env;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * Shared workspace layout state persisted in host private storage so guest processes
 * (:p0, :p1, ...) can render accurate resize/position drag handles in real time.
 */
public final class WorkspaceOverlayState {
    public static final String ACTION_WORKSPACE_CONTROL = "com.byd.virtualcontainer.ACTION_WORKSPACE_CONTROL";
    public static final String ACTION_WORKSPACE_STATE_CHANGED = "com.byd.virtualcontainer.ACTION_WORKSPACE_STATE_CHANGED";
    public static final String ACTION_LAUNCH_SECOND_APP = "com.byd.virtualcontainer.ACTION_LAUNCH_SECOND_APP";
    public static final String ACTION_CLOSE_GUEST = "com.byd.virtualcontainer.ACTION_CLOSE_GUEST";
    public static final String ACTION_DRAG_PREVIEW = "com.byd.virtualcontainer.ACTION_DRAG_PREVIEW";
    public static final String ACTION_GUEST_ACTIVITY_READY = "com.byd.virtualcontainer.ACTION_GUEST_ACTIVITY_READY";

    public static final String EXTRA_COMMAND = "command";
    public static final String EXTRA_PACKAGE = "package";
    public static final String EXTRA_RATIO_ID = "ratio_id";
    public static final String EXTRA_SIDE_ID = "side_id";
    public static final String EXTRA_LAUNCH_INTENT = "launch_intent";
    public static final String EXTRA_PREVIEW_ACTIVE = "preview_active";
    public static final String EXTRA_PREVIEW_LABEL = "preview_label";
    public static final String EXTRA_ACTIVITY_TOKEN = "activity_token";

    public static final String CMD_SET_LAYOUT = "set_layout";
    public static final String CMD_SWAP_SIDE = "swap_side";
    public static final String CMD_DISMISS_GUEST = "dismiss_guest";
    public static final String CMD_GUEST_CLOSED = "guest_closed";

    public static final String RATIO_FULL = "1_1";
    public static final String RATIO_ONE_THIRD = "1_3";
    public static final String RATIO_HALF = "1_2";
    public static final String RATIO_TWO_THIRDS = "2_3";

    public static final String SIDE_LEFT = "left";
    public static final String SIDE_RIGHT = "right";

    private static final String STATE_FILE = "workspace_overlay_state.properties";
    private static final String KEY_RATIO = "ratio";
    private static final String KEY_PRIMARY_PKG = "primary_pkg";
    private static final String KEY_PRIMARY_SIDE = "primary_side";
    private static final String KEY_SECONDARY_PKG = "secondary_pkg";

    public final String ratioId;
    public final String primaryPackage;
    public final String primarySide;
    public final String secondaryPackage;

    public WorkspaceOverlayState(
            String ratioId,
            String primaryPackage,
            String primarySide,
            String secondaryPackage
    ) {
        this.ratioId = ratioId != null ? ratioId : RATIO_ONE_THIRD;
        this.primaryPackage = primaryPackage != null ? primaryPackage : "";
        this.primarySide = primarySide != null ? primarySide : SIDE_LEFT;
        this.secondaryPackage = secondaryPackage != null ? secondaryPackage : "";
    }

    public boolean isFullScreen() {
        return RATIO_FULL.equals(ratioId);
    }

    public String getSideForPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return primarySide;
        }
        if (packageName.equals(secondaryPackage)) {
            return SIDE_LEFT.equals(primarySide) ? SIDE_RIGHT : SIDE_LEFT;
        }
        return primarySide;
    }

    public static void save(
            Context context,
            String ratioId,
            String primaryPackage,
            String primarySide,
            String secondaryPackage
    ) {
        if (context == null) {
            return;
        }
        Properties props = new Properties();
        props.setProperty(KEY_RATIO, ratioId != null ? ratioId : RATIO_ONE_THIRD);
        props.setProperty(KEY_PRIMARY_PKG, primaryPackage != null ? primaryPackage : "");
        props.setProperty(KEY_PRIMARY_SIDE, primarySide != null ? primarySide : SIDE_LEFT);
        props.setProperty(KEY_SECONDARY_PKG, secondaryPackage != null ? secondaryPackage : "");
        File file = new File(context.getFilesDir(), STATE_FILE);
        File tmp = new File(context.getFilesDir(), STATE_FILE + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            props.store(fos, null);
            fos.getFD().sync();
        } catch (Throwable ignored) {
            // Keep the previous state if this write cannot finish.
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (file.exists() && !file.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    public static WorkspaceOverlayState load(Context context) {
        if (context == null) {
            return new WorkspaceOverlayState(RATIO_ONE_THIRD, "", SIDE_LEFT, "");
        }
        File file = new File(context.getFilesDir(), STATE_FILE);
        if (!file.exists()) {
            return new WorkspaceOverlayState(RATIO_ONE_THIRD, "", SIDE_LEFT, "");
        }
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream(file)) {
            props.load(fis);
        } catch (Throwable ignored) {
            return new WorkspaceOverlayState(RATIO_ONE_THIRD, "", SIDE_LEFT, "");
        }
        return new WorkspaceOverlayState(
                props.getProperty(KEY_RATIO, RATIO_ONE_THIRD),
                props.getProperty(KEY_PRIMARY_PKG, ""),
                props.getProperty(KEY_PRIMARY_SIDE, SIDE_LEFT),
                props.getProperty(KEY_SECONDARY_PKG, "")
        );
    }

    public static String snapRatioFromFraction(float fraction) {
        if (fraction >= 0.84f) {
            return RATIO_FULL;
        } else if (fraction >= 0.58f) {
            return RATIO_TWO_THIRDS;
        } else if (fraction >= 0.42f) {
            return RATIO_HALF;
        } else {
            return RATIO_ONE_THIRD;
        }
    }

    public static String labelForRatio(String ratioId) {
        if (RATIO_FULL.equals(ratioId)) return "1/1 全屏";
        if (RATIO_TWO_THIRDS.equals(ratioId)) return "2/3";
        if (RATIO_HALF.equals(ratioId)) return "1/2";
        return "1/3";
    }

    public static float fractionForRatio(String ratioId) {
        if (RATIO_FULL.equals(ratioId)) return 1f;
        if (RATIO_TWO_THIRDS.equals(ratioId)) return 2f / 3f;
        if (RATIO_HALF.equals(ratioId)) return 0.5f;
        return 1f / 3f;
    }

    /** Ratio stored for the workspace is the primary pane width; the other pane uses the complement. */
    public static String complementRatio(String ratioId) {
        if (RATIO_ONE_THIRD.equals(ratioId)) return RATIO_TWO_THIRDS;
        if (RATIO_TWO_THIRDS.equals(ratioId)) return RATIO_ONE_THIRD;
        if (RATIO_HALF.equals(ratioId)) return RATIO_HALF;
        if (RATIO_FULL.equals(ratioId)) return RATIO_FULL;
        return RATIO_TWO_THIRDS;
    }

    public String ratioIdForPackage(String packageName) {
        if (packageName != null && !packageName.isEmpty() && packageName.equals(secondaryPackage)) {
            return complementRatio(ratioId);
        }
        return ratioId;
    }

    public static int[] computePreviewRangePx(String ratioId, String sideId, int screenWidthPx) {
        if (screenWidthPx <= 0) {
            return new int[]{0, 0};
        }
        if (RATIO_FULL.equals(ratioId)) {
            return new int[]{0, screenWidthPx};
        }
        int targetWidth = Math.round(screenWidthPx * fractionForRatio(ratioId));
        if (SIDE_RIGHT.equals(sideId)) {
            return new int[]{Math.max(0, screenWidthPx - targetWidth), screenWidthPx};
        }
        return new int[]{0, Math.min(screenWidthPx, targetWidth)};
    }
}

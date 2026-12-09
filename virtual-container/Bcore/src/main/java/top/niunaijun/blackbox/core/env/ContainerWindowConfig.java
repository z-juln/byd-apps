package top.niunaijun.blackbox.core.env;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * Window and resource configuration shared by the host and the virtual app.
 */
public final class ContainerWindowConfig {
    private static final String CONFIG_FILE = "virtual_container_window.properties";
    private static final String WIDTH_DP = "width_dp";
    private static final String HEIGHT_DP = "height_dp";
    private static final String DENSITY_DPI = "density_dpi";
    private static final String ORIENTATION = "orientation";
    private static final String SPLIT_EMBEDDED = "split_embedded";

    private ContainerWindowConfig() {
    }

    public static void save(
            Context context,
            int widthDp,
            int heightDp,
            int densityDpi,
            int orientation
    ) {
        save(context, widthDp, heightDp, densityDpi, orientation, false);
    }

    public static void save(
            Context context,
            int widthDp,
            int heightDp,
            int densityDpi,
            int orientation,
            boolean splitEmbedded
    ) {
        Properties props = new Properties();
        props.setProperty(WIDTH_DP, String.valueOf(widthDp));
        props.setProperty(HEIGHT_DP, String.valueOf(heightDp));
        props.setProperty(DENSITY_DPI, String.valueOf(densityDpi));
        props.setProperty(ORIENTATION, String.valueOf(orientation));
        props.setProperty(SPLIT_EMBEDDED, String.valueOf(splitEmbedded));
        File file = new File(context.getFilesDir(), CONFIG_FILE);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            props.store(fos, null);
            fos.getFD().sync();
        } catch (Throwable ignored) {
        }
    }

    public static boolean isSplitEmbedded(Context context) {
        if (context == null) {
            return false;
        }
        File file = new File(context.getFilesDir(), CONFIG_FILE);
        if (!file.exists()) {
            return false;
        }
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream(file)) {
            props.load(fis);
            return Boolean.parseBoolean(props.getProperty(SPLIT_EMBEDDED, "false"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void applyBeforeCreate(Activity activity) {
        WindowMetricsSpec spec = resolveSpec(activity);
        if (spec == null) {
            return;
        }
        applyResources(activity, spec);
        applyWindow(activity, spec);
    }

    public static void applyAfterCreate(Activity activity) {
        WindowMetricsSpec spec = resolveSpec(activity);
        if (spec == null) {
            return;
        }
        applyResources(activity, spec);
        applyWindow(activity, spec);
    }

    public static void apply(Activity activity) {
        applyBeforeCreate(activity);
    }

    private static WindowMetricsSpec resolveSpec(Activity activity) {
        Context context = top.niunaijun.blackbox.BlackBoxCore.getContext();
        if (context == null) {
            return null;
        }
        File file = new File(context.getFilesDir(), CONFIG_FILE);
        if (!file.exists()) {
            return null;
        }
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream(file)) {
            props.load(fis);
        } catch (Throwable ignored) {
            return null;
        }
        if (Boolean.parseBoolean(props.getProperty(SPLIT_EMBEDDED, "false"))) {
            return null;
        }
        String widthStr = props.getProperty(WIDTH_DP);
        String heightStr = props.getProperty(HEIGHT_DP);
        if (widthStr == null || heightStr == null) {
            return null;
        }

        int widthDp;
        int heightDp;
        int orientation;
        try {
            widthDp = Integer.parseInt(widthStr.trim());
            heightDp = Integer.parseInt(heightStr.trim());
            String orientationStr = props.getProperty(ORIENTATION);
            orientation = orientationStr != null
                    ? Integer.parseInt(orientationStr.trim())
                    : (widthDp <= heightDp
                            ? Configuration.ORIENTATION_PORTRAIT
                            : Configuration.ORIENTATION_LANDSCAPE);
        } catch (NumberFormatException ignored) {
            return null;
        }

        DisplayMetrics realMetrics = new DisplayMetrics();
        activity.getWindowManager().getDefaultDisplay().getRealMetrics(realMetrics);
        float displayDensity = realMetrics.density > 0f ? realMetrics.density : 1f;
        int requestedWidth = Math.max(1, Math.round(widthDp * displayDensity));
        int requestedHeight = Math.max(1, Math.round(heightDp * displayDensity));
        float scale = Math.min(
                1f,
                Math.min(
                        realMetrics.widthPixels / (float) requestedWidth,
                        realMetrics.heightPixels / (float) requestedHeight
                )
        );

        int windowWidthPx = Math.max(1, Math.round(requestedWidth * scale));
        int windowHeightPx = Math.max(1, Math.round(requestedHeight * scale));
        float effectiveDensity = Math.max(0.5f, displayDensity * scale);
        int effectiveDensityDpi = Math.max(120, Math.round(realMetrics.densityDpi * scale));

        DisplayMetrics targetMetrics = new DisplayMetrics();
        targetMetrics.setTo(realMetrics);
        targetMetrics.widthPixels = windowWidthPx;
        targetMetrics.heightPixels = windowHeightPx;
        targetMetrics.density = effectiveDensity;
        targetMetrics.scaledDensity = effectiveDensity;
        targetMetrics.densityDpi = effectiveDensityDpi;

        return new WindowMetricsSpec(
                widthDp,
                heightDp,
                orientation,
                windowWidthPx,
                windowHeightPx,
                effectiveDensityDpi,
                targetMetrics
        );
    }

    private static void applyResources(Activity activity, WindowMetricsSpec spec) {
        updateResources(activity.getResources(), spec);
        if (activity.getApplication() != null) {
            updateResources(activity.getApplication().getResources(), spec);
        }
    }

    private static void updateResources(
            android.content.res.Resources resources,
            WindowMetricsSpec spec
    ) {
        if (resources == null) {
            return;
        }
        Configuration configuration = new Configuration(resources.getConfiguration());
        configuration.screenWidthDp = spec.widthDp;
        configuration.screenHeightDp = spec.heightDp;
        configuration.smallestScreenWidthDp = Math.min(spec.widthDp, spec.heightDp);
        configuration.densityDpi = spec.effectiveDensityDpi;
        configuration.orientation = spec.orientation;
        resources.updateConfiguration(configuration, spec.metrics);
    }

    private static void applyWindow(Activity activity, WindowMetricsSpec spec) {
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        window.setLayout(spec.windowWidthPx, spec.windowHeightPx);
        WindowManager.LayoutParams attributes = window.getAttributes();
        attributes.width = spec.windowWidthPx;
        attributes.height = spec.windowHeightPx;
        attributes.gravity = Gravity.CENTER;
        window.setAttributes(attributes);
    }

    private static final class WindowMetricsSpec {
        final int widthDp;
        final int heightDp;
        final int orientation;
        final int windowWidthPx;
        final int windowHeightPx;
        final int effectiveDensityDpi;
        final DisplayMetrics metrics;

        WindowMetricsSpec(
                int widthDp,
                int heightDp,
                int orientation,
                int windowWidthPx,
                int windowHeightPx,
                int effectiveDensityDpi,
                DisplayMetrics metrics
        ) {
            this.widthDp = widthDp;
            this.heightDp = heightDp;
            this.orientation = orientation;
            this.windowWidthPx = windowWidthPx;
            this.windowHeightPx = windowHeightPx;
            this.effectiveDensityDpi = effectiveDensityDpi;
            this.metrics = metrics;
        }
    }
}

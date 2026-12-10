package top.niunaijun.blackbox.fake.frameworks;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

/**
 * Records virtual-service binder failures so the host launch path can surface them.
 */
public final class VirtualServiceFailure {
    private static final String TAG = "VirtualServiceFailure";
    public static final String FILE_NAME = "virtual_launch_fail.txt";

    private VirtualServiceFailure() {
    }

    public static void record(String serviceName, String packageName, String reason) {
        String process = currentProcessName();
        String pkg = packageName;
        if (pkg == null || pkg.isEmpty()) {
            try {
                pkg = BActivityThread.getAppPackageName();
            } catch (Throwable ignored) {
                pkg = "";
            }
        }
        String message = "process=" + process
                + " pid=" + Process.myPid()
                + " pkg=" + (pkg == null ? "" : pkg)
                + " service=" + serviceName
                + " reason=" + (reason == null ? "unknown" : reason);
        Log.e(TAG, message);
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) return;
            File dir = context.getExternalFilesDir("diagnostics");
            if (dir == null) dir = new File(context.getFilesDir(), "diagnostics");
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, FILE_NAME);
            FileOutputStream out = new FileOutputStream(file, false);
            out.write(message.getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable t) {
            Log.w(TAG, "persist failed", t);
        }
    }

    public static String consume(Context context) {
        File[] candidates = new File[]{
                context.getExternalFilesDir("diagnostics") == null
                        ? null
                        : new File(context.getExternalFilesDir("diagnostics"), FILE_NAME),
                new File(new File(context.getFilesDir(), "diagnostics"), FILE_NAME),
        };
        for (File file : candidates) {
            if (file == null || !file.exists()) continue;
            try {
                byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                file.delete();
                String text = new String(bytes, StandardCharsets.UTF_8).trim();
                if (!text.isEmpty()) return text;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String currentProcessName() {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return android.app.Application.getProcessName();
            } catch (Throwable ignored) {
            }
        }
        try {
            Context context = BlackBoxCore.getContext();
            if (context != null) return context.getPackageName();
        } catch (Throwable ignored) {
        }
        return "unknown";
    }
}

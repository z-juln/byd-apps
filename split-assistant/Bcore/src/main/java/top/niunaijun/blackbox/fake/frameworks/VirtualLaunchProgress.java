package top.niunaijun.blackbox.fake.frameworks;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Records that a guest activity reached resume, so the host can recover a launch
 * that stays blank instead of leaving the split unusable.
 */
public final class VirtualLaunchProgress {
    private VirtualLaunchProgress() {
    }

    public static void markShown(String packageName) {
        if (packageName == null || packageName.isEmpty()) return;
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) return;
            String stamp = Long.toString(System.currentTimeMillis());
            write(new File(new File(context.getFilesDir(), "diagnostics"), fileName(packageName)), stamp);
            int userId = 0;
            try {
                userId = BlackBoxCore.getHostUserId();
            } catch (Throwable ignored) {
            }
            String pkg = context.getPackageName();
            if (pkg == null || pkg.length() == 0) pkg = "com.byd.splitassistant";
            write(new File(
                    "/storage/emulated/" + userId + "/Android/data/" + pkg + "/files/diagnostics",
                    fileName(packageName)
            ), stamp);
        } catch (Throwable ignored) {
        }
    }

    public static void clear(Context context, String packageName) {
        if (context == null || packageName == null) return;
        for (File file : candidates(context, packageName)) {
            if (file != null && file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    public static boolean shownSince(Context context, String packageName, long since) {
        if (context == null || packageName == null) return false;
        for (File file : candidates(context, packageName)) {
            if (file == null || !file.exists()) continue;
            if (file.lastModified() + 2_000L >= since) return true;
        }
        return false;
    }

    private static File[] candidates(Context context, String packageName) {
        File external = context.getExternalFilesDir("diagnostics");
        int userId = 0;
        try {
            userId = BlackBoxCore.getHostUserId();
        } catch (Throwable ignored) {
        }
        return new File[]{
                external == null ? null : new File(external, fileName(packageName)),
                new File(new File(context.getFilesDir(), "diagnostics"), fileName(packageName)),
                new File(
                        "/storage/emulated/" + userId + "/Android/data/com.byd.splitassistant/files/diagnostics",
                        fileName(packageName)
                ),
                marker(context, packageName),
        };
    }

    private static void write(File file, String stamp) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(file, false);
            out.write(stamp.getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    private static File marker(Context context, String packageName) {
        return new File(new File(context.getFilesDir(), "diagnostics"), fileName(packageName));
    }

    private static String fileName(String packageName) {
        return "launch_shown_" + packageName.replace('/', '_') + ".txt";
    }
}

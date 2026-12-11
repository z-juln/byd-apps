package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Guest / server process breadcrumbs for devices without adb.
 */
public final class GuestDiagLog {
    private static final String TAG = "GuestDiagLog";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_STACK = 4000;

    private GuestDiagLog() {
    }

    public static void log(String step, String detail) {
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) return;
            String process = context.getPackageName();
            try {
                process = android.app.Application.getProcessName();
            } catch (Throwable ignored) {
            }
            String safeDetail = detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ');
            if (safeDetail.length() > 6000) {
                safeDetail = safeDetail.substring(0, 6000);
            }
            String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                    + " [" + process + " pid=" + Process.myPid() + "] "
                    + step
                    + (safeDetail.isEmpty() ? "" : " | " + safeDetail)
                    + "\n";
            // filesDir first. getExternalFilesDir queries storage volumes and can
            // fail or block before the guest process config is ready.
            File internal = null;
            try {
                File filesDir = context.getFilesDir();
                if (filesDir != null) {
                    internal = new File(filesDir, "diagnostics");
                    append(internal, line);
                }
            } catch (Throwable t) {
                Log.w(TAG, "internal write failed", t);
            }
            try {
                File external = externalDiagnosticsDir(context);
                if (external != null && (internal == null || !sameDir(external, internal))) {
                    append(external, line);
                }
            } catch (Throwable t) {
                Log.w(TAG, "external write failed", t);
            }
        } catch (Throwable t) {
            Log.w(TAG, "write failed", t);
        }
    }

    public static void logFailure(String step, String detail, Throwable error) {
        StringBuilder sb = new StringBuilder();
        if (detail != null && !detail.isEmpty()) {
            sb.append(detail);
        }
        if (error != null) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(error.getClass().getName()).append(": ").append(error.getMessage());
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            String stack = sw.toString().replace('\n', ' ').replace('\r', ' ');
            if (stack.length() > MAX_STACK) {
                stack = stack.substring(0, MAX_STACK);
            }
            sb.append(" stack=").append(stack);
            Throwable cause = error.getCause();
            if (cause != null && cause != error) {
                sb.append(" cause=").append(cause.getClass().getName()).append(": ").append(cause.getMessage());
            }
        }
        log(step, sb.toString());
    }

    private static File externalDiagnosticsDir(Context context) {
        int userId = 0;
        try {
            userId = BlackBoxCore.getHostUserId();
        } catch (Throwable ignored) {
        }
        String pkg = context.getPackageName();
        if (pkg == null || pkg.length() == 0) {
            pkg = "com.byd.splitassistant";
        }
        return new File("/storage/emulated/" + userId + "/Android/data/" + pkg + "/files/diagnostics");
    }

    private static boolean sameDir(File left, File right) {
        try {
            return left.getCanonicalPath().equals(right.getCanonicalPath());
        } catch (Throwable ignored) {
            return left.getAbsolutePath().equals(right.getAbsolutePath());
        }
    }

    private static void append(File dir, String line) {
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            writeOne(new File(dir, "breadcrumb.log"), line);
            writeOne(new File(dir, "guest.log"), line);
        } catch (Throwable t) {
            Log.w(TAG, "append failed " + dir, t);
        }
    }

    private static void writeOne(File file, String line) throws Exception {
        synchronized (GuestDiagLog.class) {
            if (file.exists() && file.length() > MAX_BYTES) {
                File previous = new File(file.getParentFile(), file.getName().replace(".log", ".prev.log"));
                if (previous.exists()) {
                    previous.delete();
                }
                file.renameTo(previous);
            }
            FileOutputStream out = new FileOutputStream(file, true);
            out.write(line.getBytes("UTF-8"));
            out.getFD().sync();
            out.close();
        }
    }
}

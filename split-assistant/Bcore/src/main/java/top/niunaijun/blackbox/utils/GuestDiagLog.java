package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Guest / server process breadcrumbs for devices without adb.
 */
public final class GuestDiagLog {
    private static final String TAG = "GuestDiagLog";

    private GuestDiagLog() {
    }

    public static void log(String step, String detail) {
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) return;
            File dir = context.getExternalFilesDir("diagnostics");
            if (dir == null) dir = new File(context.getFilesDir(), "diagnostics");
            if (!dir.exists()) dir.mkdirs();
            String process = context.getPackageName();
            try {
                process = android.app.Application.getProcessName();
            } catch (Throwable ignored) {
            }
            String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                    + " [" + process + " pid=" + Process.myPid() + "] "
                    + step
                    + (detail == null || detail.isEmpty() ? "" : " | " + detail)
                    + "\n";
            File file = new File(dir, "breadcrumb.log");
            synchronized (GuestDiagLog.class) {
                FileOutputStream out = new FileOutputStream(file, true);
                out.write(line.getBytes("UTF-8"));
                out.getFD().sync();
                out.close();
            }
            File guest = new File(dir, "guest.log");
            synchronized (GuestDiagLog.class) {
                FileOutputStream out = new FileOutputStream(guest, true);
                out.write(line.getBytes("UTF-8"));
                out.getFD().sync();
                out.close();
            }
        } catch (Throwable t) {
            Log.w(TAG, "write failed", t);
        }
    }
}

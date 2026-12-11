package top.niunaijun.blackbox.core;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Created by Milk on 4/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class CrashHandler implements Thread.UncaughtExceptionHandler {
    private Thread.UncaughtExceptionHandler mDefaultHandler;

    public static void create() {
        new CrashHandler();
    }

    public CrashHandler() {
        mDefaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(this);
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            if (BlackBoxCore.get().isBlackProcess()) {
                String pkg = null;
                try {
                    pkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
                } catch (Throwable ignored) {
                }
                boolean mainThread = t == null || t == android.os.Looper.getMainLooper().getThread();
                top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                        "guest.uncaught",
                        "thread=" + (t == null ? "null" : t.getName()) + " main=" + mainThread + " pkg=" + pkg,
                        e
                );
                if (!mainThread) {
                    // Background failures should not take down the guest process or the split UI.
                    return;
                }
                top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.record(
                        "guest",
                        pkg,
                        e == null ? "crash" : e.getClass().getSimpleName() + ": " + e.getMessage()
                );
            }
        } catch (Throwable ignored) {
        }
        if (BlackBoxCore.get().getExceptionHandler() != null) {
            BlackBoxCore.get().getExceptionHandler().uncaughtException(t, e);
        }
        if (mDefaultHandler != null) {
            mDefaultHandler.uncaughtException(t, e);
        }
    }
}

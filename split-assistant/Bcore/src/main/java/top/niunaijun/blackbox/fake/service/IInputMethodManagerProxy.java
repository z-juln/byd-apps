package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;
import android.view.inputmethod.EditorInfo;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.utils.GuestDiagLog;

/**
 * Car IMM rejects focus when the guest window/user identity does not match the
 * host process user. Rewrite the user id and recover from
 * {@code INTERACT_ACROSS_USERS_FULL} so the guest does not die on focus.
 */
public class IInputMethodManagerProxy extends BinderInvocationStub {
    private static final String SERVICE = Context.INPUT_METHOD_SERVICE;

    public IInputMethodManagerProxy() {
        super(BRServiceManager.get().getService(SERVICE));
    }

    @Override
    public void injectHook() {
        if (BRServiceManager.get().getService(SERVICE) == null) {
            return;
        }
        try {
            super.injectHook();
        } catch (Throwable error) {
            GuestDiagLog.log(
                    "guest.ime.hook.fail",
                    error.getClass().getSimpleName() + ": " + error.getMessage()
            );
        }
    }

    @Override
    protected Object getWho() {
        IBinder binder = BRServiceManager.get().getService(SERVICE);
        if (binder == null) {
            return null;
        }
        try {
            Class<?> stub = Class.forName("com.android.internal.view.IInputMethodManager$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, binder);
        } catch (Throwable error) {
            GuestDiagLog.log(
                    "guest.ime.hook.fail",
                    error.getClass().getSimpleName() + ": " + error.getMessage()
            );
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        rewrite(method, args);
        try {
            return super.invoke(proxy, method, args);
        } catch (Throwable error) {
            Throwable cause = unwrap(error);
            if (isAcrossUsers(cause)) {
                GuestDiagLog.log(
                        "guest.ime.recover",
                        method.getName() + " " + cause.getClass().getSimpleName()
                                + ": " + cause.getMessage()
                );
                return fallback(method);
            }
            throw cause;
        }
    }

    private static void rewrite(Method method, Object[] args) {
        if (args == null) {
            return;
        }
        int hostUser = BlackBoxCore.getHostUserId();
        String hostPkg = BlackBoxCore.getHostPkg();
        String guest = null;
        try {
            guest = BActivityThread.getAppPackageName();
        } catch (Throwable ignored) {
        }
        int editorIndex = -1;
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof EditorInfo) {
                editorIndex = i;
                EditorInfo info = (EditorInfo) arg;
                if (guest != null && guest.equals(info.packageName)) {
                    info.packageName = hostPkg;
                }
            }
        }
        String name = method == null ? "" : method.getName();
        if (!(name.contains("Input") || name.contains("Focus") || name.contains("User"))) {
            return;
        }
        // startInput*: EditorInfo, connection, a11yConnection, targetSdk, userId
        if (editorIndex >= 0) {
            int userIndex = editorIndex + 4;
            if (userIndex < args.length && args[userIndex] instanceof Integer) {
                replaceUserId(args, userIndex, hostUser);
                return;
            }
        }
        for (int i = args.length - 1; i >= 0; i--) {
            if (args[i] instanceof Integer) {
                replaceUserId(args, i, hostUser);
                return;
            }
        }
    }

    private static void replaceUserId(Object[] args, int index, int hostUser) {
        int value = (Integer) args[index];
        if (value != hostUser && (value == 0 || value == -2 || value == -3)) {
            args[index] = hostUser;
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static boolean isAcrossUsers(Throwable error) {
        if (!(error instanceof SecurityException)) {
            return false;
        }
        String message = error.getMessage();
        return message != null && message.contains("INTERACT_ACROSS_USERS");
    }

    private static Object fallback(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class) {
            return null;
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == int.class || type == Integer.class) {
            return 0;
        }
        if (type == long.class || type == Long.class) {
            return 0L;
        }
        return null;
    }
}
package top.niunaijun.blackbox.fake.service;

import android.os.Build;
import android.os.IBinder;
import android.os.LocaleList;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.utils.GuestDiagLog;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * LocaleManager queries the guest package name. The system does not know that
 * package, so setApplicationLocales throws and the guest process dies.
 */
public class ILocaleManagerProxy extends BinderInvocationStub {
    private static final String LOCALE_SERVICE = "locale";

    public ILocaleManagerProxy() {
        super(BRServiceManager.get().getService(LOCALE_SERVICE));
    }

    @Override
    public void injectHook() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (BRServiceManager.get().getService(LOCALE_SERVICE) == null) return;
        try {
            super.injectHook();
        } catch (Throwable error) {
            GuestDiagLog.log(
                    "guest.locale.hook.fail",
                    error.getClass().getSimpleName() + ": " + error.getMessage()
            );
        }
    }

    @Override
    protected Object getWho() {
        IBinder binder = BRServiceManager.get().getService(LOCALE_SERVICE);
        if (binder == null) return null;
        try {
            Class<?> stub = Class.forName("android.app.ILocaleManager$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, binder);
        } catch (Throwable error) {
            GuestDiagLog.log(
                    "guest.locale.hook.fail",
                    error.getClass().getSimpleName() + ": " + error.getMessage()
            );
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(LOCALE_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        rewriteGuestIdentity(args);
        try {
            return super.invoke(proxy, method, args);
        } catch (Throwable error) {
            Throwable cause = error;
            while (cause.getCause() != null && cause.getCause() != cause) {
                cause = cause.getCause();
            }
            GuestDiagLog.log(
                    "guest.locale.recover",
                    method.getName() + " " + cause.getClass().getSimpleName() + ": " + cause.getMessage()
            );
            return fallback(method);
        }
    }

    private static void rewriteGuestIdentity(Object[] args) {
        if (args == null) return;
        MethodParameterUtils.replaceFirstAppPkg(args);
        String guest = null;
        try {
            guest = BActivityThread.getAppPackageName();
        } catch (Throwable ignored) {
        }
        String host = BlackBoxCore.getHostPkg();
        int hostUser = BlackBoxCore.getHostUserId();
        int virtualUser = 0;
        try {
            virtualUser = BActivityThread.getUserId();
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof String && guest != null && guest.equals(args[i])) {
                args[i] = host;
            } else if (args[i] instanceof Integer) {
                int value = (Integer) args[i];
                if (value != hostUser && (value == virtualUser || value == 0)) {
                    args[i] = hostUser;
                }
            }
        }
    }

    private static Object fallback(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class) return null;
        if (LocaleList.class.isAssignableFrom(type)) {
            return LocaleList.getEmptyLocaleList();
        }
        if (type == boolean.class || type == Boolean.class) return false;
        if (type == int.class || type == Integer.class) return 0;
        return null;
    }
}

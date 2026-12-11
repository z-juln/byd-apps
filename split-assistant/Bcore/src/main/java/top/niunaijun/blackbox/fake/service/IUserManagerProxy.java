package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import black.android.content.pm.BRUserInfo;
import black.android.os.BRIUserManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.GuestDiagLog;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IUserManagerProxy extends BinderInvocationStub {
    public IUserManagerProxy() {
        super(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIUserManagerStub.get().asInterface(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.USER_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        rewriteVirtualUser(method, args);
        try {
            return super.invoke(proxy, method, args);
        } catch (SecurityException error) {
            GuestDiagLog.log(
                    "guest.user.query.recover",
                    method.getName() + " " + error.getClass().getSimpleName() + ": " + error.getMessage()
            );
            return fallback(method);
        }
    }

    /**
     * Guest processes run as the host user, while virtual packages are installed for user 0.
     * Querying that virtual user from another Android user is rejected on the car.
     */
    private static void rewriteVirtualUser(Method method, Object[] args) {
        if (args == null || method == null) return;
        String name = method.getName();
        if (!(name.contains("User") || name.contains("Profile") || name.contains("Unlock"))) {
            return;
        }
        int hostUser = BlackBoxCore.getHostUserId();
        int virtualUser = BActivityThread.getUserId();
        for (int i = 0; i < args.length; i++) {
            if (!(args[i] instanceof Integer)) continue;
            int value = (Integer) args[i];
            if (value == hostUser) continue;
            if (value == virtualUser || value == 0) {
                args[i] = hostUser;
            }
        }
    }

    private static Object fallback(Method method) {
        Class<?> type = method.getReturnType();
        String name = method.getName();
        if (type == boolean.class || type == Boolean.class) {
            return name.contains("Unlock") || name.contains("Running");
        }
        if (type == int.class || type == Integer.class) return 0;
        if (type == long.class || type == Long.class) return 0L;
        if (List.class.isAssignableFrom(type)) return new ArrayList<>();
        return null;
    }

    private static Object queryHostUnlockState(Object who, Method method, Object[] args) {
        rewriteVirtualUser(method, args);
        try {
            return method.invoke(who, args);
        } catch (Throwable error) {
            Throwable cause = error;
            if (cause instanceof InvocationTargetException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            GuestDiagLog.log(
                    "guest.user.query.fallback",
                    method.getName() + " " + cause.getClass().getSimpleName() + ": " + cause.getMessage()
            );
            return true;
        }
    }

    @ProxyMethod("isUserUnlocked")
    public static class IsUserUnlocked extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return queryHostUnlockState(who, method, args);
        }
    }

    @ProxyMethod("isUserUnlockingOrUnlocked")
    public static class IsUserUnlockingOrUnlocked extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return queryHostUnlockState(who, method, args);
        }
    }

    @ProxyMethod("getApplicationRestrictions")
    public static class GetApplicationRestrictions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            args[0] = BlackBoxCore.getHostPkg();
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProfileParent")
    public static class GetProfileParent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object blackBox = BRUserInfo.get()._new(BActivityThread.getUserId(), "BlackBox", BRUserInfo.get().FLAG_PRIMARY());
            return blackBox;
        }
    }

    @ProxyMethod("getUsers")
    public static class getUsers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }
}

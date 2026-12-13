package top.niunaijun.blackbox.fake.service;

import android.os.IInterface;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import black.android.os.BRServiceManager;
import black.android.view.BRIWindowManagerStub;
import black.android.view.BRWindowManagerGlobal;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Created by Milk on 4/6/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IWindowManagerProxy extends BinderInvocationStub {
    public static final String TAG = "WindowManagerStub";

    public IWindowManagerProxy() {
        super(BRServiceManager.get().getService("window"));
    }

    @Override
    protected Object getWho() {
        return BRIWindowManagerStub.get().asInterface(BRServiceManager.get().getService("window"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("window");
        BRWindowManagerGlobal.get()._set_sWindowManagerService(null);
        clearCachedWindowSession();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        Object result = super.invoke(proxy, method, args);
        if (method != null && method.getName() != null && method.getName().contains("Session")) {
            return wrapSession(result);
        }
        return result;
    }

    /**
     * A session opened before the window service hook stays raw, so addToDisplayAsUser
     * never sees the user rewrite. Drop the cache and wrap every later session.
     */
    private static void clearCachedWindowSession() {
        try {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            Field session = global.getDeclaredField("sWindowSession");
            session.setAccessible(true);
            session.set(null, null);
        } catch (Throwable ignored) {
        }
    }

    static Object wrapSession(Object result) {
        if (!(result instanceof IInterface)) {
            return result;
        }
        if (Proxy.isProxyClass(result.getClass())
                && Proxy.getInvocationHandler(result) instanceof IWindowSessionProxy) {
            return result;
        }
        boolean windowSession = false;
        for (Class<?> iface : result.getClass().getInterfaces()) {
            if ("android.view.IWindowSession".equals(iface.getName())) {
                windowSession = true;
                break;
            }
        }
        if (!windowSession) {
            return result;
        }
        IWindowSessionProxy sessionProxy = new IWindowSessionProxy((IInterface) result);
        sessionProxy.injectHook();
        return sessionProxy.getProxyInvocation();
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("openSession")
    public static class OpenSession extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return wrapSession(method.invoke(who, args));
        }
    }
}

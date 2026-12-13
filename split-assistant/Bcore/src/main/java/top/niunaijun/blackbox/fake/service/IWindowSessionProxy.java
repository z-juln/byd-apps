package top.niunaijun.blackbox.fake.service;

import android.os.IInterface;
import android.view.WindowManager;

import java.lang.reflect.Method;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.GuestDiagLog;
import top.niunaijun.blackbox.utils.WindowSessionArgs;


/**
 * Created by Milk on 4/6/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IWindowSessionProxy extends BinderInvocationStub {
    public static final String TAG = "WindowSessionStub";

    private IInterface mSession;

    public IWindowSessionProxy(IInterface session) {
        super(session.asBinder());
        mSession = session;
    }

    @Override
    protected Object getWho() {
        return mSession;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object getProxyInvocation() {
        return super.getProxyInvocation();
    }

    private static void rewritePackageName(Object[] args) {
        if (args == null) {
            return;
        }
        for (Object arg : args) {
            if (arg instanceof WindowManager.LayoutParams) {
                ((WindowManager.LayoutParams) arg).packageName = BlackBoxCore.getHostPkg();
            }
        }
    }

    @ProxyMethod("addToDisplay")
    public static class AddToDisplay extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewritePackageName(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("addToDisplayAsUser")
    public static class AddToDisplayAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewritePackageName(args);
            int hostUser = BlackBoxCore.getHostUserId();
            String before = WindowSessionArgs.summarize(args);
            Integer previous = WindowSessionArgs.rewriteAddToDisplayAsUserId(args, hostUser);
            GuestDiagLog.log(
                    "guest.window.user.rewrite",
                    "host=" + hostUser
                            + " before=" + before
                            + " after=" + WindowSessionArgs.summarize(args)
                            + " changed=" + previous
            );
            return method.invoke(who, args);
        }
    }
}

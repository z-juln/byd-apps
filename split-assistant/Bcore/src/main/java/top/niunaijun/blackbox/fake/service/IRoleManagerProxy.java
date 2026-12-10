package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import black.android.app.role.BRIRoleManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.VirtualRoleRequest;
import top.niunaijun.blackbox.core.env.VirtualRoleStore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Virtual apps cannot hold system roles such as the default browser.
 * RoleManager.isRoleHeld sends the guest package name, and the system rejects it
 * because that package belongs to another uid.
 */
public class IRoleManagerProxy extends BinderInvocationStub {
    private static final String ROLE_SERVICE = "role";

    public IRoleManagerProxy() {
        super(BRServiceManager.get().getService(ROLE_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder binder = BRServiceManager.get().getService(ROLE_SERVICE);
        IInterface service = BRIRoleManagerStub.get().asInterface(binder);
        return service;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(ROLE_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("isRoleHeld")
    public static class IsRoleHeld extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return holdsVirtualRole(args);
        }
    }

    @ProxyMethod("isRoleHeldAsUser")
    public static class IsRoleHeldAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return holdsVirtualRole(args);
        }
    }

    @ProxyMethod("getRoleHolders")
    public static class GetRoleHolders extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return roleHolders(args);
        }
    }

    @ProxyMethod("getRoleHoldersAsUser")
    public static class GetRoleHoldersAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return roleHolders(args);
        }
    }

    private static List<String> roleHolders(Object[] args) {
        if (args == null || args.length == 0 || !(args[0] instanceof String)) {
            return Collections.emptyList();
        }
        if (!VirtualRoleStore.ROLE_BROWSER.equals(args[0])) {
            return Collections.emptyList();
        }
        String browser = VirtualRoleRequest.currentBrowserPackage();
        if (browser == null) {
            return Collections.emptyList();
        }
        List<String> holders = new ArrayList<>();
        holders.add(browser);
        return holders;
    }

    private static boolean holdsVirtualRole(Object[] args) {
        if (args == null || args.length == 0 || !(args[0] instanceof String)) {
            return false;
        }
        if (!VirtualRoleStore.ROLE_BROWSER.equals(args[0])) {
            return false;
        }
        String packageName = null;
        if (args.length > 1 && args[1] instanceof String) {
            packageName = (String) args[1];
        }
        if (packageName == null) {
            packageName = BActivityThread.getAppPackageName();
        }
        return VirtualRoleStore.holdsBrowserRole(packageName);
    }
}

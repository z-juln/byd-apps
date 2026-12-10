package top.niunaijun.blackbox.fake.frameworks;

import android.os.RemoteException;

import java.util.Collections;
import java.util.List;

import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.pm.IBXposedManagerService;
import top.niunaijun.blackbox.entity.pm.InstalledModule;

/**
 * Created by Milk on 5/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BXposedManager extends BlackManager<IBXposedManagerService> {
    private static final BXposedManager sXposedManager = new BXposedManager();

    public static BXposedManager get() {
        return sXposedManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.XPOSED_MANAGER;
    }

    private IBXposedManagerService serviceOrNull() {
        try {
            return getService();
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        }
    }

    public boolean isXPEnable() {
        try {
            IBXposedManagerService service = serviceOrNull();
            if (service == null) return false;
            return service.isXPEnable();
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return false;
    }

    public void setXPEnable(boolean enable) {
        try {
            IBXposedManagerService service = serviceOrNull();
            if (service == null) return;
            service.setXPEnable(enable);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public boolean isModuleEnable(String packageName) {
        try {
            IBXposedManagerService service = serviceOrNull();
            if (service == null) return false;
            return service.isModuleEnable(packageName);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return false;
    }

    public void setModuleEnable(String packageName, boolean enable) {
        try {
            IBXposedManagerService service = serviceOrNull();
            if (service == null) return;
            service.setModuleEnable(packageName, enable);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public List<InstalledModule> getInstalledModules() {
        try {
            IBXposedManagerService service = serviceOrNull();
            if (service == null) return Collections.emptyList();
            List<InstalledModule> modules = service.getInstalledModules();
            return modules == null ? Collections.emptyList() : modules;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return Collections.emptyList();
    }
}

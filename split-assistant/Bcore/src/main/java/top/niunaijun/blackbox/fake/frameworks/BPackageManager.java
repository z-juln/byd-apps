package top.niunaijun.blackbox.fake.frameworks;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.RemoteException;

import java.util.Collections;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.pm.IBPackageManagerService;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.entity.pm.InstalledPackage;

/**
 * Created by Milk on 4/14/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BPackageManager extends BlackManager<IBPackageManagerService> {
    private static final BPackageManager sPackageManager = new BPackageManager();

    public static BPackageManager get() {
        return sPackageManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.PACKAGE_MANAGER;
    }

    public boolean isServiceAvailable() {
        return pm(null) != null;
    }

    public String unavailableReason() {
        String err = getLastAcquireError();
        return err == null ? "package_manager unavailable" : err;
    }

    private IBPackageManagerService pm(String packageName) {
        IBPackageManagerService service = getService();
        if (service == null) {
            VirtualServiceFailure.record(
                    ServiceManager.PACKAGE_MANAGER,
                    packageName,
                    unavailableReason()
            );
        }
        return service;
    }

    public Intent getLaunchIntentForPackage(String packageName, int userId) {
        Intent intentToResolve = new Intent(Intent.ACTION_MAIN);
        intentToResolve.addCategory(Intent.CATEGORY_INFO);
        intentToResolve.setPackage(packageName);
        List<ResolveInfo> ris = queryIntentActivities(intentToResolve,
                0,
                intentToResolve.resolveTypeIfNeeded(BlackBoxCore.getContext().getContentResolver()),
                userId);

        if (ris == null || ris.size() <= 0) {
            intentToResolve.removeCategory(Intent.CATEGORY_INFO);
            intentToResolve.addCategory(Intent.CATEGORY_LAUNCHER);
            intentToResolve.setPackage(packageName);
            ris = queryIntentActivities(intentToResolve,
                    0,
                    intentToResolve.resolveTypeIfNeeded(BlackBoxCore.getContext().getContentResolver()),
                    userId);
        }
        if (ris == null || ris.size() <= 0) {
            return null;
        }
        Intent intent = new Intent(intentToResolve);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setClassName(ris.get(0).activityInfo.packageName,
                ris.get(0).activityInfo.name);
        return intent;
    }

    public ResolveInfo resolveService(Intent intent, int flags, String resolvedType, int userId) {
        try {
            IBPackageManagerService service = pm(intent == null ? null : intent.getPackage());
            if (service == null) return null;
            return service.resolveService(intent, flags, resolvedType, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ResolveInfo resolveActivity(Intent intent, int flags, String resolvedType, int userId) {
        try {
            IBPackageManagerService service = pm(intent == null ? null : intent.getPackage());
            if (service == null) return null;
            return service.resolveActivity(intent, flags, resolvedType, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ProviderInfo resolveContentProvider(String authority, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(authority);
            if (service == null) return null;
            return service.resolveContentProvider(authority, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ResolveInfo resolveIntent(Intent intent, String resolvedType, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(intent == null ? null : intent.getPackage());
            if (service == null) return null;
            return service.resolveIntent(intent, resolvedType, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ApplicationInfo getApplicationInfo(String packageName, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return null;
            return service.getApplicationInfo(packageName, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public PackageInfo getPackageInfo(String packageName, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return null;
            return service.getPackageInfo(packageName, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ServiceInfo getServiceInfo(ComponentName component, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(component == null ? null : component.getPackageName());
            if (service == null) return null;
            return service.getServiceInfo(component, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ActivityInfo getReceiverInfo(ComponentName componentName, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(componentName == null ? null : componentName.getPackageName());
            if (service == null) return null;
            return service.getReceiverInfo(componentName, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ActivityInfo getActivityInfo(ComponentName component, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(component == null ? null : component.getPackageName());
            if (service == null) return null;
            return service.getActivityInfo(component, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public ProviderInfo getProviderInfo(ComponentName component, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(component == null ? null : component.getPackageName());
            if (service == null) return null;
            return service.getProviderInfo(component, flags, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return null;
    }

    public List<ResolveInfo> queryIntentActivities(Intent intent, int flags, String resolvedType, int userId) {
        try {
            IBPackageManagerService service = pm(intent == null ? null : intent.getPackage());
            if (service == null) return Collections.emptyList();
            List<ResolveInfo> result = service.queryIntentActivities(intent, flags, resolvedType, userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            crash(e);
        }
        return Collections.emptyList();
    }

    public List<ResolveInfo> queryBroadcastReceivers(Intent intent, int flags, String resolvedType, int userId) {
        try {
            IBPackageManagerService service = pm(intent == null ? null : intent.getPackage());
            if (service == null) return Collections.emptyList();
            List<ResolveInfo> result = service.queryBroadcastReceivers(intent, flags, resolvedType, userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            crash(e);
        }
        return Collections.emptyList();
    }

    public List<ProviderInfo> queryContentProviders(String processName, int uid, int flags, int userId) {
        try {
            IBPackageManagerService service = pm(processName);
            if (service == null) return Collections.emptyList();
            List<ProviderInfo> result = service.queryContentProviders(processName, uid, flags, userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            crash(e);
        }
        return Collections.emptyList();
    }

    public InstallResult installPackageAsUser(String file, InstallOption option, int userId) {
        try {
            IBPackageManagerService service = pm(file);
            if (service == null) {
                return new InstallResult().installError("虚拟包服务不可用：" + unavailableReason());
            }
            return service.installPackageAsUser(file, option, userId);
        } catch (RemoteException e) {
            crash(e);
        }
        return new InstallResult().installError("虚拟安装失败");
    }

    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        try {
            IBPackageManagerService service = pm(null);
            if (service == null) return Collections.emptyList();
            List<ApplicationInfo> result = service.getInstalledApplications(flags, userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return Collections.emptyList();
    }

    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        try {
            IBPackageManagerService service = pm(null);
            if (service == null) return Collections.emptyList();
            List<PackageInfo> result = service.getInstalledPackages(flags, userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return Collections.emptyList();
    }

    public void clearPackage(String packageName, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return;
            service.clearPackage(packageName, userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void stopPackage(String packageName, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return;
            service.stopPackage(packageName, userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void uninstallPackageAsUser(String packageName, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return;
            service.uninstallPackageAsUser(packageName, userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void uninstallPackage(String packageName) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return;
            service.uninstallPackage(packageName);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public boolean isInstalled(String packageName, int userId) {
        try {
            IBPackageManagerService service = pm(packageName);
            if (service == null) return false;
            return service.isInstalled(packageName, userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return false;
    }

    public List<InstalledPackage> getInstalledPackagesAsUser(int userId) {
        try {
            IBPackageManagerService service = pm(null);
            if (service == null) return Collections.emptyList();
            List<InstalledPackage> result = service.getInstalledPackagesAsUser(userId);
            return result == null ? Collections.emptyList() : result;
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return Collections.emptyList();
    }

    public String[] getPackagesForUid(int uid) {
        try {
            IBPackageManagerService service = pm(null);
            if (service == null) return new String[]{};
            String[] result = service.getPackagesForUid(uid, BActivityThread.getUserId());
            return result == null ? new String[]{} : result;
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new String[]{};
    }

    private void crash(Throwable e) {
        e.printStackTrace();
    }
}

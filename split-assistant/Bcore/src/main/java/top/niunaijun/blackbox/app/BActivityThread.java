package top.niunaijun.blackbox.app;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.Service;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.ConditionVariable;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.RemoteException;
import android.os.StrictMode;
import android.text.TextUtils;
import android.webkit.WebView;

import java.io.File;
import java.lang.reflect.Method;
import java.security.Security;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import black.android.app.ActivityThreadAppBindDataContext;
import black.android.app.BRActivity;
import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityThread;
import black.android.app.BRActivityThreadActivityClientRecord;
import black.android.app.BRActivityThreadAppBindData;
import black.android.app.BRActivityThreadNMR1;
import black.android.app.BRActivityThreadQ;
import black.android.app.BRContextImpl;
import black.android.app.BRLoadedApk;
import black.android.app.BRService;
import black.android.content.BRBroadcastReceiver;
import black.android.content.BRContentProviderClient;
import black.android.graphics.BRCompatibility;
import black.android.security.net.config.BRNetworkSecurityConfigProvider;
import black.com.android.internal.content.BRReferrerIntent;
import black.dalvik.system.BRVMRuntime;
import top.canyie.pine.xposed.PineXposed;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.app.dispatcher.AppServiceDispatcher;
import top.niunaijun.blackbox.core.CrashHandler;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.core.NativeCore;
import top.niunaijun.blackbox.core.env.VirtualRuntime;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.am.ReceiverData;
import top.niunaijun.blackbox.entity.pm.InstalledModule;
import top.niunaijun.blackbox.fake.delegate.AppInstrumentation;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.frameworks.BXposedManager;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;
import top.niunaijun.blackbox.utils.compat.StrictModeCompat;

/**
 * Created by Milk on 3/31/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BActivityThread extends IBActivityThread.Stub {
    public static final String TAG = "BActivityThread";

    private static BActivityThread sBActivityThread;
    private AppBindData mBoundApplication;
    private Application mInitialApplication;
    private static Context sGuestContext;

    public static Context getGuestContext() {
        if (currentActivityThread().mInitialApplication != null) {
            return currentActivityThread().mInitialApplication;
        }
        return sGuestContext;
    }
    private AppConfig mAppConfig;
    private final List<ProviderInfo> mProviders = new ArrayList<>();
    private final Handler mH = BlackBoxCore.get().getHandler();
    private static final Object mConfigLock = new Object();

    public static boolean isThreadInit() {
        return sBActivityThread != null;
    }

    public static BActivityThread currentActivityThread() {
        if (sBActivityThread == null) {
            synchronized (BActivityThread.class) {
                if (sBActivityThread == null) {
                    sBActivityThread = new BActivityThread();
                }
            }
        }
        return sBActivityThread;
    }

    public static AppConfig getAppConfig() {
        synchronized (mConfigLock) {
            return currentActivityThread().mAppConfig;
        }
    }

    public static List<ProviderInfo> getProviders() {
        return currentActivityThread().mProviders;
    }

    public static String getAppProcessName() {
        if (getAppConfig() != null) {
            return getAppConfig().processName;
        } else if (currentActivityThread().mBoundApplication != null) {
            return currentActivityThread().mBoundApplication.processName;
        } else {
            return null;
        }
    }

    public static String getAppPackageName() {
        if (getAppConfig() != null) {
            return getAppConfig().packageName;
        } else if (currentActivityThread().mInitialApplication != null) {
            return currentActivityThread().mInitialApplication.getPackageName();
        } else {
            return null;
        }
    }

    public static Application getApplication() {
        return currentActivityThread().mInitialApplication;
    }

    public static int getAppPid() {
        return getAppConfig() == null ? -1 : getAppConfig().bpid;
    }

    public static int getBUid() {
        return getAppConfig() == null ? BUserHandle.AID_APP_START : getAppConfig().buid;
    }

    public static int getBAppId() {
        return BUserHandle.getAppId(getBUid());
    }

    public static int getCallingBUid() {
        return getAppConfig() == null ? BlackBoxCore.getHostUid() : getAppConfig().callingBUid;
    }

    public static int getUid() {
        return getAppConfig() == null ? -1 : getAppConfig().uid;
    }

    public static int getUserId() {
        return getAppConfig() == null ? 0 : getAppConfig().userId;
    }

    public void initProcess(AppConfig appConfig) {
        String rejectDetail = null;
        String rejectMessage = null;
        synchronized (mConfigLock) {
            if (this.mAppConfig != null && !this.mAppConfig.packageName.equals(appConfig.packageName)) {
                // 该进程已被attach
                rejectDetail = "request=" + appConfig.processName + " current=" + this.mAppConfig.processName;
                rejectMessage = "reject init process: " + appConfig.processName + ", this process is : " + this.mAppConfig.processName;
            } else {
                this.mAppConfig = appConfig;
                IBinder iBinder = asBinder();
                try {
                    iBinder.linkToDeath(new DeathRecipient() {
                        @Override
                        public void binderDied() {
                            synchronized (mConfigLock) {
                                try {
                                    iBinder.linkToDeath(this, 0);
                                } catch (RemoteException ignored) {
                                }
                                mAppConfig = null;
                            }
                        }
                    }, 0);
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }
        }
        if (rejectMessage != null) {
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.initProcess.reject", rejectDetail);
            throw new RuntimeException(rejectMessage);
        }
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "guest.initProcess",
                "pkg=" + appConfig.packageName + " process=" + appConfig.processName
                        + " userId=" + appConfig.userId + " bpid=" + appConfig.bpid
        );
    }

    public boolean isInit() {
        return mBoundApplication != null;
    }

    public Service createService(ServiceInfo serviceInfo, IBinder token) {
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "guest.service.create.begin",
                "name=" + (serviceInfo == null ? "null" : serviceInfo.name)
                        + " process=" + (serviceInfo == null ? "null" : serviceInfo.processName)
        );
        if (!BActivityThread.currentActivityThread().isInit()) {
            BActivityThread.currentActivityThread().bindApplication(serviceInfo.packageName, serviceInfo.processName);
        }
        ClassLoader classLoader = BRLoadedApk.get(mBoundApplication.info).getClassLoader();
        Service service;
        try {
            service = (Service) classLoader.loadClass(serviceInfo.name).newInstance();
        } catch (Exception e) {
            e.printStackTrace();
            Slog.e(TAG, "Unable to instantiate service " + serviceInfo.name
                    + ": " + e.toString());
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                    "guest.service.instantiate.fail",
                    "name=" + serviceInfo.name,
                    e
            );
            return null;
        }

        try {
            Context context = BlackBoxCore.getContext().createPackageContext(
                    serviceInfo.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY
            );
            BRContextImpl.get(context).setOuterContext(service);
            BRService.get(service).attach(
                    context,
                    BlackBoxCore.mainThread(),
                    serviceInfo.name,
                    token,
                    mInitialApplication,
                    BRActivityManagerNative.get().getDefault()
            );
            ContextCompat.fix(context);
            service.onCreate();
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.service.create.ok", "name=" + serviceInfo.name);
            return service;
        } catch (Exception e) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                    "guest.service.create.fail",
                    "name=" + serviceInfo.name,
                    e
            );
            throw new RuntimeException(
                    "Unable to create service " + serviceInfo.name
                            + ": " + e.toString(), e);
        }
    }

    public JobService createJobService(ServiceInfo serviceInfo) {
        if (!BActivityThread.currentActivityThread().isInit()) {
            BActivityThread.currentActivityThread().bindApplication(serviceInfo.packageName, serviceInfo.processName);
        }
        ClassLoader classLoader = BRLoadedApk.get(mBoundApplication.info).getClassLoader();
        JobService service;
        try {
            service = (JobService) classLoader.loadClass(serviceInfo.name).newInstance();
        } catch (Exception e) {
            e.printStackTrace();
            Slog.e(TAG, "Unable to create JobService " + serviceInfo.name
                    + ": " + e.toString());
            return null;
        }

        try {
            Context context = BlackBoxCore.getContext().createPackageContext(
                    serviceInfo.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY
            );
            BRContextImpl.get(context).setOuterContext(service);
            BRService.get(service).attach(
                    context,
                    BlackBoxCore.mainThread(),
                    serviceInfo.name,
                    BActivityThread.currentActivityThread().getActivityThread(),
                    mInitialApplication,
                    BRActivityManagerNative.get().getDefault()
            );
            ContextCompat.fix(context);
            service.onCreate();
            service.onBind(null);
            return service;
        } catch (Exception e) {
            throw new RuntimeException(
                    "Unable to create JobService " + serviceInfo.name
                            + ": " + e.toString(), e);
        }
    }

    public void bindApplication(final String packageName, final String processName) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final ConditionVariable conditionVariable = new ConditionVariable();
            BlackBoxCore.get().getHandler().post(() -> {
                handleBindApplication(packageName, processName);
                conditionVariable.open();
            });
            conditionVariable.block();
        } else {
            handleBindApplication(packageName, processName);
        }
    }

    public synchronized void handleBindApplication(String packageName, String processName) {
        if (isInit()) {
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.skip",
                    "already bound pkg=" + packageName + " process=" + processName
            );
            return;
        }
        try {
            CrashHandler.create();
        } catch (Throwable ignored) {
        }

        String step = "guest.bind.begin";
        try {
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.begin",
                    "pkg=" + packageName + " process=" + processName
                            + " pmAvailable=" + BlackBoxCore.getBPackageManager().isServiceAvailable()
                            + " pmReason=" + BlackBoxCore.getBPackageManager().unavailableReason()
            );
            step = "guest.bind.package";
            PackageInfo packageInfo = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, PackageManager.GET_PROVIDERS, BActivityThread.getUserId());
            if (packageInfo == null || packageInfo.applicationInfo == null) {
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.bind.fail",
                        "packageInfo missing pkg=" + packageName
                );
                top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.record(
                        "package_manager",
                        packageName,
                        "getPackageInfo returned null during bind"
                );
                return;
            }
            ApplicationInfo applicationInfo = packageInfo.applicationInfo;
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.package",
                    "pkg=" + packageName + " sourceDir=" + applicationInfo.sourceDir
                            + " nativeLib=" + applicationInfo.nativeLibraryDir
                            + " className=" + applicationInfo.className
                            + " targetSdk=" + applicationInfo.targetSdkVersion
                            + " flags=" + applicationInfo.flags
            );
            if (packageInfo.providers == null) {
                packageInfo.providers = new ProviderInfo[]{};
            }
            mProviders.addAll(Arrays.asList(packageInfo.providers));
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.providers",
                    "pkg=" + packageName + " count=" + mProviders.size()
            );

            step = "guest.bind.boundApplication";
            Object boundApplication = BRActivityThread.get(BlackBoxCore.mainThread()).mBoundApplication();
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.boundApplication",
                    "pkg=" + packageName + " present=" + (boundApplication != null)
            );

            step = "guest.bind.readonly";
            ensureReadOnlyCodePaths(applicationInfo);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.readonly", "pkg=" + packageName);

            step = "guest.bind.context";
            Context packageContext = createPackageContext(applicationInfo);
            sGuestContext = packageContext;
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.context",
                    "pkg=" + packageName + " created=" + (packageContext != null)
                            + " class=" + (packageContext == null ? "null" : packageContext.getClass().getName())
            );
            if (packageContext == null) {
                throw new IllegalStateException("createPackageContext returned null pkg=" + packageName);
            }
            step = "guest.bind.loadedApk";
            Object loadedApk = BRContextImpl.get(packageContext).mPackageInfo();
            BRLoadedApk.get(loadedApk)._set_mSecurityViolation(false);
            // fix applicationInfo
            BRLoadedApk.get(loadedApk)._set_mApplicationInfo(applicationInfo);
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.loadedApk",
                    "pkg=" + packageName + " present=" + (loadedApk != null)
            );

            int targetSdkVersion = applicationInfo.targetSdkVersion;
            if (targetSdkVersion < Build.VERSION_CODES.GINGERBREAD) {
                StrictMode.ThreadPolicy newPolicy = new StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy()).permitNetwork().build();
                StrictMode.setThreadPolicy(newPolicy);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (targetSdkVersion < Build.VERSION_CODES.N) {
                    StrictModeCompat.disableDeathOnFileUriExposure();
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                step = "guest.bind.webview";
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.bind.webview.begin",
                        "pkg=" + packageName + " suffix=" + getUserId() + ":" + packageName + ":" + processName
                );
                WebView.setDataDirectorySuffix(getUserId() + ":" + packageName + ":" + processName);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.webview.ok", "pkg=" + packageName);
            }

            step = "guest.bind.runtime";
            VirtualRuntime.setupRuntime(processName, applicationInfo);
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.runtime",
                    "pkg=" + packageName + " process=" + processName
            );

            step = "guest.bind.targetSdk";
            BRVMRuntime.get(BRVMRuntime.get().getRuntime()).setTargetSdkVersion(applicationInfo.targetSdkVersion);
            if (BuildCompat.isS()) {
                BRCompatibility.get().setTargetSdkVersion(applicationInfo.targetSdkVersion);
            }
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.targetSdk",
                    "pkg=" + packageName + " targetSdk=" + applicationInfo.targetSdkVersion
            );

            step = "guest.bind.native";
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.native.begin", "pkg=" + packageName + " sdk=" + Build.VERSION.SDK_INT);
            NativeCore.init(Build.VERSION.SDK_INT);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.native.ok", "pkg=" + packageName);

            step = "guest.bind.redirect";
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.redirect.begin", "pkg=" + packageName);
            IOCore.get().enableRedirect(packageContext);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.redirect.ok", "pkg=" + packageName);

            step = "guest.bind.bindData";
            AppBindData bindData = new AppBindData();
            bindData.appInfo = applicationInfo;
            bindData.processName = processName;
            bindData.info = loadedApk;
            bindData.providers = providersForProcess(processName, mProviders);

            ActivityThreadAppBindDataContext activityThreadAppBindData = BRActivityThreadAppBindData.get(boundApplication);
            activityThreadAppBindData._set_instrumentationName(new ComponentName(bindData.appInfo.packageName, Instrumentation.class.getName()));
            activityThreadAppBindData._set_appInfo(bindData.appInfo);
            activityThreadAppBindData._set_info(bindData.info);
            activityThreadAppBindData._set_processName(bindData.processName);
            activityThreadAppBindData._set_providers(bindData.providers);

            mBoundApplication = bindData;
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.bind.bindData",
                    "pkg=" + packageName + " processProviders=" + bindData.providers.size()
            );

            //ssl适配
            if (BRNetworkSecurityConfigProvider.getRealClass() != null) {
                step = "guest.bind.ssl";
                Security.removeProvider("AndroidNSSP");
                BRNetworkSecurityConfigProvider.get().install(packageContext);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.ssl", "pkg=" + packageName);
            }
            Application application;
            try {
                step = "guest.bind.beforeCreateApplication";
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.beforeCreateApplication", "pkg=" + packageName);
                onBeforeCreateApplication(packageName, processName, packageContext);
                step = "guest.bind.makeApplication";
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.bind.makeApplication.begin",
                        "pkg=" + packageName + " className=" + applicationInfo.className
                );
                AppInstrumentation.get().clearCreatedApplication();
                application = BRLoadedApk.get(loadedApk).makeApplication(false, null);
                if (application == null) {
                    application = recoverGuestApplication(loadedApk, packageName);
                }
                if (application == null) {
                    throw new IllegalStateException("makeApplication returned null pkg=" + packageName);
                }
                mInitialApplication = application;
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.bind.makeApplication.ok",
                        "pkg=" + packageName + " app=" + (application == null ? "null" : application.getClass().getName())
                );
                BRActivityThread.get(BlackBoxCore.mainThread())._set_mInitialApplication(mInitialApplication);
                ContextCompat.fix((Context) BRActivityThread.get(BlackBoxCore.mainThread()).getSystemContext());
                ContextCompat.fix(mInitialApplication);
                step = "guest.bind.installProviders";
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.bind.installProviders.begin",
                        "pkg=" + packageName + " count=" + bindData.providers.size()
                );
                installProviders(mInitialApplication, bindData.processName, bindData.providers);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.installProviders.ok", "pkg=" + packageName);

                step = "guest.bind.applicationOnCreate";
                onBeforeApplicationOnCreate(packageName, processName, application);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.applicationOnCreate.begin", "pkg=" + packageName);
                AppInstrumentation.get().callApplicationOnCreate(application);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.applicationOnCreate.ok", "pkg=" + packageName);
                onAfterApplicationOnCreate(packageName, processName, application);

                step = "guest.bind.checkEnv";
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.checkEnv.begin", "pkg=" + packageName);
                HookManager.get().checkEnv(HCallbackProxy.class);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.checkEnv.ok", "pkg=" + packageName);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.bind.done", "pkg=" + packageName + " process=" + processName);
            } catch (Exception e) {
                e.printStackTrace();
                top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                        "guest.bind.fail",
                        "step=" + step + " pkg=" + packageName + " process=" + processName,
                        e
                );
                top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.record(
                        "guest.bind",
                        packageName,
                        e.getClass().getSimpleName() + ": " + e.getMessage()
                );
                throw new RuntimeException("Unable to makeApplication", e);
            }
        } catch (RuntimeException e) {
            if (e.getMessage() == null || !e.getMessage().startsWith("Unable to makeApplication")) {
                top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                        "guest.bind.fail",
                        "step=" + step + " pkg=" + packageName + " process=" + processName,
                        e
                );
            }
            throw e;
        } catch (Throwable e) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                    "guest.bind.fail",
                    "step=" + step + " pkg=" + packageName + " process=" + processName,
                    e
            );
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            if (e instanceof Error) {
                throw (Error) e;
            }
            throw new RuntimeException("Unable to bind application at " + step, e);
        }
    }

    private static void ensureReadOnlyCodePaths(ApplicationInfo info) {
        if (info == null) {
            return;
        }
        if (info.sourceDir != null) {
            File base = new File(info.sourceDir);
            if (base.exists() && base.canWrite()) {
                base.setReadOnly();
            }
        }
        if (info.splitSourceDirs != null) {
            for (String splitPath : info.splitSourceDirs) {
                if (splitPath != null) {
                    File split = new File(splitPath);
                    if (split.exists() && split.canWrite()) {
                        split.setReadOnly();
                    }
                }
            }
        }
    }

    public static Context createPackageContext(ApplicationInfo info) {
        try {
            Context context = BlackBoxCore.getContext().createPackageContext(info.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            top.niunaijun.blackbox.utils.HostWindowUser.align(context);
            return context;
        } catch (Exception e) {
            e.printStackTrace();
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                    "guest.bind.context.fail",
                    "pkg=" + (info == null ? "null" : info.packageName),
                    e
            );
        }
        return null;
    }

    private void installProviders(Context context, String processName, List<ProviderInfo> provider) {
        long origId = Binder.clearCallingIdentity();
        try {
            for (ProviderInfo providerInfo : provider) {
                try {
                    if (shouldInstallProvider(processName, providerInfo)) {
                        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                                "guest.bind.provider.begin",
                                "process=" + processName + " name=" + providerInfo.name
                                        + " authority=" + providerInfo.authority
                        );
                        installProvider(BlackBoxCore.mainThread(), context, providerInfo, null);
                        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                                "guest.bind.provider.ok",
                                "process=" + processName + " name=" + providerInfo.name
                        );
                    }
                } catch (Throwable error) {
                    top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                            "guest.bind.provider.fail",
                            "process=" + processName + " name=" + (providerInfo == null ? "null" : providerInfo.name),
                            error
                    );
                }
            }
        } finally {
            Binder.restoreCallingIdentity(origId);
            ContentProviderDelegate.init();
        }
    }

    private Application recoverGuestApplication(Object loadedApk, String packageName) {
        Application saved = null;
        try {
            saved = BRLoadedApk.get(loadedApk).mApplication();
        } catch (Throwable error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                    "guest.bind.makeApplication.recover.saved",
                    "pkg=" + packageName,
                    error
            );
        }
        Application created = AppInstrumentation.get().createdApplication();
        Application recovered = saved != null ? saved : created;
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "guest.bind.makeApplication.recover",
                "pkg=" + packageName
                        + " saved=" + (saved == null ? "null" : saved.getClass().getName())
                        + " created=" + (created == null ? "null" : created.getClass().getName())
                        + " used=" + (recovered == null ? "null" : recovered.getClass().getName())
        );
        if (recovered != null && saved == null) {
            try {
                BRLoadedApk.get(loadedApk)._set_mApplication(recovered);
            } catch (Throwable ignored) {
            }
        }
        return recovered;
    }

    private static List<ProviderInfo> providersForProcess(String processName, List<ProviderInfo> providers) {
        List<ProviderInfo> selected = new ArrayList<>();
        if (providers == null) {
            return selected;
        }
        for (ProviderInfo providerInfo : providers) {
            if (shouldInstallProvider(processName, providerInfo)) {
                selected.add(providerInfo);
            }
        }
        return selected;
    }

    public static boolean shouldInstallProvider(String processName, ProviderInfo providerInfo) {
        if (processName == null || providerInfo == null) {
            return false;
        }
        if (providerInfo.multiprocess) {
            return true;
        }
        String providerProcess = providerInfo.processName;
        if (providerProcess == null || providerProcess.length() == 0) {
            providerProcess = providerInfo.packageName;
        }
        if (processName.equals(providerProcess)) {
            return true;
        }
        // Providers without an explicit process belong to the main process only.
        // Installing them in a secondary process makes local calls run there.
        return processName.equals(providerInfo.packageName)
                && providerProcess != null
                && providerProcess.equals(providerInfo.packageName);
    }

    public Object getPackageInfo() {
        return mBoundApplication.info;
    }

    public static void installProvider(Object mainThread, Context context, ProviderInfo providerInfo, Object holder) throws Throwable {
        Method installProvider = Reflector.findMethodByFirstName(mainThread.getClass(), "installProvider");
        if (installProvider != null) {
            installProvider.setAccessible(true);
            installProvider.invoke(mainThread, context, holder, providerInfo, false, true, true);
        }
    }

    public void loadXposed(Context context) {
        try {
            loadXposedInternal(context);
        } catch (Throwable t) {
            t.printStackTrace();
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.xposed.skip",
                    t.getClass().getSimpleName() + ": " + t.getMessage()
            );
        }
    }

    private void loadXposedInternal(Context context) {
        String vPackageName = getAppPackageName();
        String vProcessName = getAppProcessName();
        if (!TextUtils.isEmpty(vPackageName) && !TextUtils.isEmpty(vProcessName) && BXposedManager.get().isXPEnable()) {
            assert vPackageName != null;
            assert vProcessName != null;

            boolean isFirstApplication = vPackageName.equals(vProcessName);

            List<InstalledModule> installedModules = BXposedManager.get().getInstalledModules();
            for (InstalledModule installedModule : installedModules) {
                if (!installedModule.enable) {
                    continue;
                }
                try {
                    PineXposed.loadModule(new File(installedModule.getApplication().sourceDir));
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
            try {
                PineXposed.onPackageLoad(vPackageName, vProcessName, context.getApplicationInfo(), isFirstApplication, context.getClassLoader());
            } catch (Throwable ignored) {
            }
        }
        if (BlackBoxCore.get().isHideXposed()) {
            NativeCore.hideXposed();
        }
    }

    @Override
    public IBinder getActivityThread() {
        return BRActivityThread.get(BlackBoxCore.mainThread()).getApplicationThread();
    }

    @Override
    public void bindApplication() {
        if (!isInit()) {
            bindApplication(getAppPackageName(), getAppProcessName());
        }
    }

    @Override
    public void stopService(Intent intent) {
        AppServiceDispatcher.get().stopService(intent);
    }

    @Override
    public void restartJobService(String selfId) throws RemoteException {

    }

    @Override
    public IBinder acquireContentProviderClient(ProviderInfo providerInfo) throws RemoteException {
        if (!isInit()) {
            bindApplication(BActivityThread.getAppConfig().packageName, BActivityThread.getAppConfig().processName);
        }
        String[] split = providerInfo.authority.split(";");
        for (String auth : split) {
            ContentProviderClient contentProviderClient = BlackBoxCore.getContext()
                    .getContentResolver().acquireContentProviderClient(auth);
            IInterface iInterface = BRContentProviderClient.get(contentProviderClient).mContentProvider();
            if (iInterface == null)
                continue;
            return iInterface.asBinder();
        }
        return null;
    }

    @Override
    public IBinder peekService(Intent intent) {
        return AppServiceDispatcher.get().peekService(intent);
    }

    @Override
    public void finishActivity(final IBinder token) {
        mH.post(() -> {
            Map<IBinder, Object> activities = BRActivityThread.get(BlackBoxCore.mainThread()).mActivities();
            if (activities.isEmpty())
                return;
            Object clientRecord = activities.get(token);
            if (clientRecord == null)
                return;
            Activity activity = getActivityByToken(token);

            while (activity.getParent() != null) {
                activity = activity.getParent();
            }

            int resultCode = BRActivity.get(activity).mResultCode();
            Intent resultData = BRActivity.get(activity).mResultData();
            ActivityManagerCompat.finishActivity(token, resultCode, resultData);
            BRActivity.get(activity)._set_mFinished(true);
        });
    }

    @Override
    public void handleNewIntent(final IBinder token, final Intent intent) {
        mH.post(() -> {
            Intent newIntent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                newIntent = BRReferrerIntent.get()._new(intent, BlackBoxCore.getHostPkg());
            } else {
                newIntent = intent;
            }
            Object mainThread = BlackBoxCore.mainThread();
            if (BRActivityThread.get(BlackBoxCore.mainThread())._check_performNewIntents(null, null) != null) {
                BRActivityThread.get(mainThread).performNewIntents(
                        token,
                        Collections.singletonList(newIntent)
                );
            } else if (BRActivityThreadNMR1.get(mainThread)._check_performNewIntents(null, null, false) != null) {
                BRActivityThreadNMR1.get(mainThread).performNewIntents(
                        token,
                        Collections.singletonList(newIntent),
                        true);
            } else if (BRActivityThreadQ.get(mainThread)._check_handleNewIntent(null, null) != null) {
                BRActivityThreadQ.get(mainThread).handleNewIntent(token, Collections.singletonList(newIntent));
            }
        });
    }

    @Override
    public void scheduleReceiver(ReceiverData data) throws RemoteException {
        if (!isInit()) {
            bindApplication();
        }
        mH.post(() -> {
            BroadcastReceiver mReceiver = null;
            Intent intent = data.intent;
            ActivityInfo activityInfo = data.activityInfo;
            BroadcastReceiver.PendingResult pendingResult = data.data.build();

            try {
                Context baseContext = mInitialApplication.getBaseContext();
                ClassLoader classLoader = baseContext.getClassLoader();
                intent.setExtrasClassLoader(classLoader);

                mReceiver = (BroadcastReceiver) classLoader.loadClass(activityInfo.name).newInstance();
                BRBroadcastReceiver.get(mReceiver).setPendingResult(pendingResult);
                mReceiver.onReceive(baseContext, intent);
                BroadcastReceiver.PendingResult finish = BRBroadcastReceiver.get(mReceiver).getPendingResult();
                if (finish != null) {
                    finish.finish();
                }
                BlackBoxCore.getBActivityManager().finishBroadcast(data.data);
            } catch (Throwable throwable) {
                throwable.printStackTrace();
                Slog.e(TAG,
                        "Error receiving broadcast " + intent
                                + " in " + mReceiver);
            }
        });
    }

    public static Activity getActivityByToken(IBinder token) {
        Map<IBinder, Object> iBinderObjectMap =
                BRActivityThread.get(BlackBoxCore.mainThread()).mActivities();
        return BRActivityThreadActivityClientRecord.get(iBinderObjectMap.get(token)).activity();
    }

    private void onBeforeCreateApplication(String packageName, String processName, Context context) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeCreateApplication(packageName, processName, context, BActivityThread.getUserId());
        }
    }

    private void onBeforeApplicationOnCreate(String packageName, String processName, Application application) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.beforeApplicationOnCreate(packageName, processName, application, BActivityThread.getUserId());
        }
    }

    private void onAfterApplicationOnCreate(String packageName, String processName, Application application) {
        for (AppLifecycleCallback appLifecycleCallback : BlackBoxCore.get().getAppLifecycleCallbacks()) {
            appLifecycleCallback.afterApplicationOnCreate(packageName, processName, application, BActivityThread.getUserId());
        }
    }

    public static class AppBindData {
        String processName;
        ApplicationInfo appInfo;
        List<ProviderInfo> providers;
        Object info;
    }
}

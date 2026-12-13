package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.Log;

import java.lang.reflect.Field;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.core.env.ContainerWindowConfig;
import top.niunaijun.blackbox.core.env.GuestWorkspaceOverlay;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.HostWindowUser;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();

    private static AppInstrumentation sAppInstrumentation;
    private Application mCreatedApplication;

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    public void clearCreatedApplication() {
        mCreatedApplication = null;
    }

    public Application createdApplication() {
        return mCreatedApplication;
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation))
                return;
            mBaseInstrumentation = (Instrumentation) mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Exception e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        ActivityCompat.fix(activity);
        if (info.theme != 0) {
            activity.getTheme().applyStyle(info.theme, true);
        }
        ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.app.new.begin", "class=" + className);
        try {
            ContextCompat.fix(context);
            BActivityThread.currentActivityThread().loadXposed(context);
            Application application = super.newApplication(cl, className, context);
            mCreatedApplication = application;
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.app.new.ok",
                    "class=" + className + " app=" + (application == null ? "null" : application.getClass().getName())
            );
            return application;
        } catch (InstantiationException | IllegalAccessException | ClassNotFoundException | RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.app.new.fail", "class=" + className, error);
            throw error;
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.app.new.fail", "class=" + className, error);
            throw error;
        }
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        String name = activity == null ? "null" : activity.getClass().getName();
        top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.create.begin", "activity=" + name);
        try {
            HostWindowUser.align(activity);
            checkActivity(activity);
            ContainerWindowConfig.applyBeforeCreate(activity);
            super.callActivityOnCreate(activity, icicle, persistentState);
            ContainerWindowConfig.applyAfterCreate(activity);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.create.ok", "activity=" + name);
        } catch (RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.create.fail", "activity=" + name, error);
            containActivityFailure(activity, error);
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.create.fail", "activity=" + name, error);
            containActivityFailure(activity, error);
        }
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        String name = activity == null ? "null" : activity.getClass().getName();
        top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.create.begin", "activity=" + name);
        try {
            HostWindowUser.align(activity);
            checkActivity(activity);
            ContainerWindowConfig.applyBeforeCreate(activity);
            super.callActivityOnCreate(activity, icicle);
            ContainerWindowConfig.applyAfterCreate(activity);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.create.ok", "activity=" + name);
        } catch (RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.create.fail", "activity=" + name, error);
            containActivityFailure(activity, error);
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.create.fail", "activity=" + name, error);
            containActivityFailure(activity, error);
        }
    }

    private void containActivityFailure(Activity activity, Throwable error) {
        try {
            top.niunaijun.blackbox.fake.frameworks.VirtualServiceFailure.record(
                    "guest.activity",
                    activity == null ? null : activity.getPackageName(),
                    error == null ? "activity failed" : error.getClass().getSimpleName() + ": " + error.getMessage()
            );
        } catch (Throwable ignored) {
        }
        try {
            if (activity != null && !activity.isFinishing()) {
                activity.finish();
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        String name = activity == null ? "null" : activity.getClass().getName();
        top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.resume.begin", "activity=" + name);
        try {
            HostWindowUser.align(activity);
            super.callActivityOnResume(activity);
            ContainerWindowConfig.applyAfterCreate(activity);
            GuestWorkspaceOverlay.attachOrUpdate(activity);
            top.niunaijun.blackbox.fake.frameworks.VirtualLaunchProgress.markShown(
                    activity == null ? null : activity.getPackageName()
            );
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.resume.ok", "activity=" + name);
        } catch (RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.resume.fail", "activity=" + name, error);
            throw error;
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.resume.fail", "activity=" + name, error);
            throw error;
        }
    }

    @Override
    public void callActivityOnDestroy(Activity activity) {
        GuestWorkspaceOverlay.onDestroy(activity);
        super.callActivityOnDestroy(activity);
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        String name = app == null ? "null" : app.getClass().getName();
        top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.app.onCreate.begin", "app=" + name);
        try {
            checkHCallback();
            super.callApplicationOnCreate(app);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.app.onCreate.ok", "app=" + name);
        } catch (RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.app.onCreate.fail", "app=" + name, error);
            throw error;
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.app.onCreate.fail", "app=" + name, error);
            throw error;
        }
    }

    public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "guest.activity.new.begin",
                "class=" + className + " intent=" + (intent == null ? "null" : intent.getComponent())
        );
        try {
            Activity activity = super.newActivity(cl, className, intent);
            top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.new.ok", "class=" + className);
            return activity;
        } catch (ClassNotFoundException e) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.new.fallback", "class=" + className, e);
            try {
                Activity activity = mBaseInstrumentation.newActivity(cl, className, intent);
                top.niunaijun.blackbox.utils.GuestDiagLog.log("guest.activity.new.ok", "class=" + className + " fallback=true");
                return activity;
            } catch (Throwable fallbackError) {
                top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.new.fail", "class=" + className, fallbackError);
                if (fallbackError instanceof InstantiationException) throw (InstantiationException) fallbackError;
                if (fallbackError instanceof IllegalAccessException) throw (IllegalAccessException) fallbackError;
                if (fallbackError instanceof ClassNotFoundException) throw (ClassNotFoundException) fallbackError;
                if (fallbackError instanceof RuntimeException) throw (RuntimeException) fallbackError;
                if (fallbackError instanceof Error) throw (Error) fallbackError;
                throw new RuntimeException(fallbackError);
            }
        } catch (InstantiationException | IllegalAccessException | RuntimeException error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.new.fail", "class=" + className, error);
            throw error;
        } catch (Error error) {
            top.niunaijun.blackbox.utils.GuestDiagLog.logFailure("guest.activity.new.fail", "class=" + className, error);
            throw error;
        }
    }
}

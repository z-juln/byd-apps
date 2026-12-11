package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Message;

import androidx.annotation.NonNull;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import black.android.app.ActivityThreadActivityClientRecordContext;
import black.android.app.BRActivityClient;
import black.android.app.BRActivityClientActivityClientControllerSingleton;
import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityThread;
import black.android.app.BRActivityThreadActivityClientRecord;
import black.android.app.BRActivityThreadCreateServiceData;
import black.android.app.BRActivityThreadH;
import black.android.app.BRIActivityManager;
import black.android.app.servertransaction.BRClientTransaction;
import black.android.app.servertransaction.BRLaunchActivityItem;
import black.android.app.servertransaction.LaunchActivityItemContext;
import black.android.os.BRHandler;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyActivityRecord;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


/**
 * Created by Milk on 3/31/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class HCallbackProxy implements IInjectHook, Handler.Callback {
    public static final String TAG = "HCallbackStub";
    private Handler.Callback mOtherCallback;
    private AtomicBoolean mBeing = new AtomicBoolean(false);

    private Handler.Callback getHCallback() {
        return BRHandler.get(getH()).mCallback();
    }

    private Handler getH() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mH();
    }

    @Override
    public void injectHook() {
        mOtherCallback = getHCallback();
        if (mOtherCallback != null && (mOtherCallback == this || mOtherCallback.getClass().getName().equals(this.getClass().getName()))) {
            mOtherCallback = null;
        }
        BRHandler.get(getH())._set_mCallback(this);
    }

    @Override
    public boolean isBadEnv() {
        Handler.Callback hCallback = getHCallback();
        return hCallback != null && hCallback != this;
    }

    @Override
    public boolean handleMessage(@NonNull Message msg) {
        if (!mBeing.getAndSet(true)) {
            try {
                if (BuildCompat.isPie()) {
                    if (matchesHandlerMessage(BRActivityThreadH.get().EXECUTE_TRANSACTION(), msg.what)) {
                        if (handleLaunchActivity(msg.obj)) {
                            getH().sendMessageAtFrontOfQueue(Message.obtain(msg));
                            return true;
                        }
                    }
                } else {
                    if (matchesHandlerMessage(BRActivityThreadH.get().LAUNCH_ACTIVITY(), msg.what)) {
                        if (handleLaunchActivity(msg.obj)) {
                            getH().sendMessageAtFrontOfQueue(Message.obtain(msg));
                            return true;
                        }
                    }
                }
                if (matchesHandlerMessage(BRActivityThreadH.get().CREATE_SERVICE(), msg.what)) {
                    return handleCreateService(msg.obj);
                }
                if (mOtherCallback != null) {
                    return mOtherCallback.handleMessage(msg);
                }
                return false;
            } catch (Throwable t) {
                t.printStackTrace();
                top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                        "guest.handler.fail",
                        "what=" + msg.what,
                        t
                );
                return false;
            } finally {
                mBeing.set(false);
            }
        }
        return false;
    }

    private static boolean matchesHandlerMessage(Integer expected, int what) {
        return expected != null && what == expected;
    }

    private Object getLaunchActivityItem(Object clientTransaction) {
        List<Object> mActivityCallbacks = BRClientTransaction.get(clientTransaction).mActivityCallbacks();

        for (Object obj : mActivityCallbacks) {
            if (BRLaunchActivityItem.getRealClass().getName().equals(obj.getClass().getCanonicalName())) {
                return obj;
            }
        }
        return null;
    }

    private boolean handleLaunchActivity(Object client) {
        Object r;
        if (BuildCompat.isPie()) {
            // ClientTransaction
            r = getLaunchActivityItem(client);
        } else {
            // ActivityClientRecord
            r = client;
        }
        if (r == null)
            return false;

        Intent intent;
        IBinder token;
        if (BuildCompat.isPie()) {
            intent = BRLaunchActivityItem.get(r).mIntent();
            token = BRClientTransaction.get(client).mActivityToken();
        } else {
            ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
            intent = clientRecordContext.intent();
            token = clientRecordContext.token();
        }

        if (intent == null)
            return false;

        ProxyActivityRecord stubRecord = ProxyActivityRecord.create(intent);
        ActivityInfo activityInfo = stubRecord.mActivityInfo;
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "guest.launch.handle",
                "component=" + intent.getComponent()
                        + " target=" + (stubRecord.mTarget == null ? "null" : stubRecord.mTarget.getComponent())
                        + " activity=" + (activityInfo == null ? "null" : activityInfo.name)
                        + " process=" + (activityInfo == null ? "null" : activityInfo.processName)
                        + " appConfig=" + (BActivityThread.getAppConfig() != null)
                        + " bound=" + BActivityThread.currentActivityThread().isInit()
        );
        if (activityInfo != null) {
            if (BActivityThread.getAppConfig() == null) {
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.restart",
                        "pkg=" + activityInfo.packageName + " process=" + activityInfo.processName
                                + " userId=" + stubRecord.mUserId
                );
                BlackBoxCore.getBActivityManager().restartProcess(activityInfo.packageName, activityInfo.processName, stubRecord.mUserId);

                Intent launchIntentForPackage = BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(activityInfo.packageName, stubRecord.mUserId);
                intent.setExtrasClassLoader(this.getClass().getClassLoader());
                ProxyActivityRecord.saveStub(intent, launchIntentForPackage, stubRecord.mActivityInfo, stubRecord.mActivityRecord, stubRecord.mUserId);
                if (BuildCompat.isPie()) {
                    LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                    launchActivityItemContext._set_mIntent(intent);
                    launchActivityItemContext._set_mInfo(activityInfo);
                } else {
                    ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
                    clientRecordContext._set_intent(intent);
                    clientRecordContext._set_activityInfo(activityInfo);
                }
                return true;
            }
            // bind
            if (!BActivityThread.currentActivityThread().isInit()) {
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.bind",
                        "pkg=" + activityInfo.packageName + " process=" + activityInfo.processName
                );
                BActivityThread.currentActivityThread().bindApplication(activityInfo.packageName,
                        activityInfo.processName);
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.bind.return",
                        "pkg=" + activityInfo.packageName + " bound=" + BActivityThread.currentActivityThread().isInit()
                );
                return true;
            }

            int taskId = BRIActivityManager.get(BRActivityManagerNative.get().getDefault()).getTaskForActivity(token, false);
            top.niunaijun.blackbox.utils.GuestDiagLog.log(
                    "guest.launch.rewrite",
                    "pkg=" + activityInfo.packageName + " activity=" + activityInfo.name
                            + " taskId=" + taskId + " target=" + (stubRecord.mTarget == null ? "null" : stubRecord.mTarget.getComponent())
            );
            BlackBoxCore.getBActivityManager().onActivityCreated(taskId, token, stubRecord.mActivityRecord);

            if (BuildCompat.isS()) {
                Object record = BRActivityThread.get(BlackBoxCore.mainThread()).getLaunchingActivity(token);
                if (record != null) {
                    ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(record);
                    clientRecordContext._set_intent(stubRecord.mTarget);
                    clientRecordContext._set_activityInfo(activityInfo);
                    clientRecordContext._set_packageInfo(BActivityThread.currentActivityThread().getPackageInfo());
                }
                LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                launchActivityItemContext._set_mIntent(stubRecord.mTarget);
                launchActivityItemContext._set_mInfo(activityInfo);

                checkActivityClient();
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.rewrite.ok",
                        "pkg=" + activityInfo.packageName + " activity=" + activityInfo.name
                );
            } else if (BuildCompat.isPie()) {
                LaunchActivityItemContext launchActivityItemContext = BRLaunchActivityItem.get(r);
                launchActivityItemContext._set_mIntent(stubRecord.mTarget);
                launchActivityItemContext._set_mInfo(activityInfo);
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.rewrite.ok",
                        "pkg=" + activityInfo.packageName + " activity=" + activityInfo.name + " sdk=pie"
                );
            } else {
                ActivityThreadActivityClientRecordContext clientRecordContext = BRActivityThreadActivityClientRecord.get(r);
                clientRecordContext._set_intent(stubRecord.mTarget);
                clientRecordContext._set_activityInfo(activityInfo);
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.launch.rewrite.ok",
                        "pkg=" + activityInfo.packageName + " activity=" + activityInfo.name + " sdk=legacy"
                );
            }
        }
        return false;
    }

    private boolean handleCreateService(Object data) {
        if (BActivityThread.getAppConfig() != null) {
            String appPackageName = BActivityThread.getAppPackageName();
            assert appPackageName != null;

            ServiceInfo serviceInfo = BRActivityThreadCreateServiceData.get(data).info();
            if (!serviceInfo.name.equals(ProxyManifest.getProxyService(BActivityThread.getAppPid()))
                    && !serviceInfo.name.equals(ProxyManifest.getProxyJobService(BActivityThread.getAppPid()))) {
                Slog.d(TAG, "handleCreateService: " + data);
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(appPackageName, serviceInfo.name));
                top.niunaijun.blackbox.utils.GuestDiagLog.log(
                        "guest.service.handle",
                        "pkg=" + appPackageName + " name=" + serviceInfo.name + " process=" + serviceInfo.processName
                );
                try {
                    BlackBoxCore.getBActivityManager().startService(intent, null, false, BActivityThread.getUserId());
                    top.niunaijun.blackbox.utils.GuestDiagLog.log(
                            "guest.service.handle.ok",
                            "pkg=" + appPackageName + " name=" + serviceInfo.name
                    );
                } catch (RuntimeException error) {
                    top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                            "guest.service.handle.fail",
                            "pkg=" + appPackageName + " name=" + serviceInfo.name,
                            error
                    );
                    throw error;
                } catch (Error error) {
                    top.niunaijun.blackbox.utils.GuestDiagLog.logFailure(
                            "guest.service.handle.fail",
                            "pkg=" + appPackageName + " name=" + serviceInfo.name,
                            error
                    );
                    throw error;
                }
                return true;
            }
        }
        return false;
    }

    private void checkActivityClient() {
        try {
            Object activityClientController = BRActivityClient.get().getActivityClientController();
            if (!(activityClientController instanceof Proxy)) {
                IActivityClientProxy iActivityClientProxy = new IActivityClientProxy(activityClientController);
                iActivityClientProxy.onlyProxy(true);
                iActivityClientProxy.injectHook();
                Object instance = BRActivityClient.get().getInstance();
                Object o = BRActivityClient.get(instance).INTERFACE_SINGLETON();
                BRActivityClientActivityClientControllerSingleton.get(o)._set_mKnownInstance(iActivityClientProxy.getProxyInvocation());
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }
}

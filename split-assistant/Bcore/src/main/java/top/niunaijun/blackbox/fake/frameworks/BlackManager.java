package top.niunaijun.blackbox.fake.frameworks;

import android.os.IBinder;
import android.os.IInterface;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.ParameterizedType;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Reflector;

/**
 * Created by BlackBox on 2022/3/23.
 */
public abstract class BlackManager<Service extends IInterface> {
    public static final String TAG = "BlackManager";
    private static final int ACQUIRE_RETRIES = 5;
    private static final long ACQUIRE_RETRY_DELAY_MS = 80L;

    private Service mService;
    private String lastAcquireError = "not acquired";

    protected abstract String getServiceName();

    public String getLastAcquireError() {
        return lastAcquireError;
    }

    public Service getService() {
        if (isAlive(mService)) {
            return mService;
        }
        String lastError = "unknown";
        for (int attempt = 1; attempt <= ACQUIRE_RETRIES; attempt++) {
            try {
                IBinder binder = BlackBoxCore.get().getService(getServiceName());
                if (binder == null) {
                    lastError = "binder null on attempt " + attempt;
                } else if (!binder.isBinderAlive()) {
                    lastError = "binder dead on attempt " + attempt;
                } else {
                    Service service = Reflector.on(getTClass().getName() + "$Stub")
                            .method("asInterface", IBinder.class)
                            .call(binder);
                    if (service == null) {
                        lastError = "asInterface returned null on attempt " + attempt;
                    } else {
                        mService = service;
                        try {
                            mService.asBinder().linkToDeath(new IBinder.DeathRecipient() {
                                @Override
                                public void binderDied() {
                                    try {
                                        mService.asBinder().unlinkToDeath(this, 0);
                                    } catch (Throwable ignored) {
                                    }
                                    mService = null;
                                }
                            }, 0);
                        } catch (Throwable linkError) {
                            lastError = "linkToDeath failed: " + linkError.getMessage();
                        }
                        if (isAlive(mService)) {
                            lastAcquireError = null;
                            return mService;
                        }
                        lastError = "service not alive after bind on attempt " + attempt;
                    }
                }
            } catch (Throwable e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage() + " on attempt " + attempt;
                Log.w(TAG, "getService " + getServiceName() + " failed", e);
            }
            if (attempt < ACQUIRE_RETRIES) {
                SystemClock.sleep(ACQUIRE_RETRY_DELAY_MS);
            }
        }
        mService = null;
        lastAcquireError = lastError;
        VirtualServiceFailure.record(getServiceName(), null, lastError);
        top.niunaijun.blackbox.utils.GuestDiagLog.log(
                "binder.acquire.fail",
                "service=" + getServiceName() + " reason=" + lastError
        );
        return null;
    }

    private boolean isAlive(Service service) {
        try {
            return service != null
                    && service.asBinder() != null
                    && service.asBinder().pingBinder()
                    && service.asBinder().isBinderAlive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Class<Service> getTClass() {
        return (Class<Service>) ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
    }
}

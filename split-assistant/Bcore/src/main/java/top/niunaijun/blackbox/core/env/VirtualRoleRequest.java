package top.niunaijun.blackbox.core.env;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcelable;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import black.android.app.BRActivityThread;
import black.android.app.BRActivityThreadActivityClientRecord;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

/**
 * Handles role requests that the system would reject for a virtual package.
 * Browser role is granted only inside the container.
 */
public final class VirtualRoleRequest {
    public static final String ACTION_REQUEST_ROLE = "android.app.role.action.REQUEST_ROLE";
    private static final String EXTRA_ROLE_NAME = "android.intent.extra.ROLE_NAME";
    private static final String EXTRA_ROLE_NAME_ALT = "android.app.role.extra.ROLE_NAME";

    private VirtualRoleRequest() {
    }

    private static String readRole(Intent intent) {
        if (intent == null) {
            return null;
        }
        String role = intent.getStringExtra(EXTRA_ROLE_NAME);
        if (role != null) {
            return role;
        }
        role = intent.getStringExtra(EXTRA_ROLE_NAME_ALT);
        if (role != null) {
            return role;
        }
        if (intent.getExtras() == null) {
            return null;
        }
        for (String key : intent.getExtras().keySet()) {
            Object value = intent.getExtras().get(key);
            if (value instanceof String && ((String) value).startsWith("android.app.role.")) {
                return (String) value;
            }
        }
        return null;
    }

    public static boolean isRoleRequest(Intent intent) {
        return intent != null && ACTION_REQUEST_ROLE.equals(intent.getAction());
    }

    public static void handle(Intent intent, IBinder resultTo, String resultWho, int requestCode) {
        if (intent != null) {
            intent.setExtrasClassLoader(VirtualRoleRequest.class.getClassLoader());
        }
        final String role = readRole(intent);
        final String packageName = BActivityThread.getAppPackageName();
        Runnable show = () -> showPrompt(role, packageName, resultTo, resultWho, requestCode);
        if (Looper.myLooper() == Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(show);
        } else {
            new Handler(Looper.getMainLooper()).post(show);
        }
    }

    public static String currentBrowserPackage() {
        String browser = VirtualRoleStore.getBrowserPackage();
        if (browser == null) {
            return null;
        }
        try {
            if (BlackBoxCore.getBPackageManager().getPackageInfo(browser, 0, BActivityThread.getUserId()) == null) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return browser;
    }

    public static ResolveInfo resolveDefaultBrowser(Intent intent, String resolvedType, int flags) {
        List<ResolveInfo> matches = queryDefaultBrowser(intent, resolvedType, flags);
        if (matches == null || matches.isEmpty()) {
            return null;
        }
        return matches.get(0);
    }

    public static List<ResolveInfo> queryDefaultBrowser(Intent intent, String resolvedType, int flags) {
        if (!isBrowserQuery(intent)) {
            return null;
        }
        String browser = currentBrowserPackage();
        if (browser == null) {
            return null;
        }
        if (intent.getPackage() != null && !browser.equals(intent.getPackage())) {
            return null;
        }
        Intent targeted = new Intent(intent);
        targeted.setPackage(browser);
        targeted.setComponent(null);
        List<ResolveInfo> matches = BlackBoxCore.getBPackageManager().queryIntentActivities(
                targeted, flags, resolvedType, BActivityThread.getUserId());
        if (matches == null || matches.isEmpty()) {
            return null;
        }
        return new ArrayList<>(matches);
    }

    public static boolean isBrowserQuery(Intent intent) {
        if (intent == null || intent.getComponent() != null) {
            return false;
        }
        if (intent.hasCategory(Intent.CATEGORY_APP_BROWSER)) {
            return true;
        }
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) {
            return false;
        }
        Uri data = intent.getData();
        if (data != null && data.getScheme() != null) {
            String scheme = data.getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                return true;
            }
        }
        return intent.hasCategory(Intent.CATEGORY_BROWSABLE) && data == null;
    }

    public static boolean routeWebIntent(Intent intent) {
        if (intent == null) {
            return false;
        }
        Intent target = intent;
        if (Intent.ACTION_CHOOSER.equals(intent.getAction())) {
            Parcelable extra = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (!(extra instanceof Intent)) {
                return false;
            }
            target = (Intent) extra;
            if (!applyBrowserTarget(target)) {
                return false;
            }
            intent.setAction(target.getAction());
            intent.setDataAndType(target.getData(), target.getType());
            intent.setPackage(target.getPackage());
            intent.setComponent(null);
            if (target.getCategories() != null) {
                for (String category : target.getCategories()) {
                    intent.addCategory(category);
                }
            }
            return true;
        }
        return applyBrowserTarget(intent);
    }

    private static boolean applyBrowserTarget(Intent intent) {
        if (intent.getComponent() != null) {
            return false;
        }
        if (!Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return false;
        }
        Uri data = intent.getData();
        String scheme = data.getScheme();
        if (scheme == null) {
            return false;
        }
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return false;
        }
        String browser = VirtualRoleStore.getBrowserPackage();
        if (browser == null) {
            return false;
        }
        if (intent.getPackage() != null && !browser.equals(intent.getPackage())) {
            return false;
        }
        try {
            if (BlackBoxCore.getBPackageManager().getPackageInfo(browser, 0, BActivityThread.getUserId()) == null) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
        intent.setPackage(browser);
        return true;
    }

    private static void showPrompt(String role, String packageName, IBinder resultTo, String resultWho, int requestCode) {
        Activity activity = findActivity(resultTo);
        if (!VirtualRoleStore.ROLE_BROWSER.equals(role)) {
            toast(activity, "系统角色只能由已安装到系统的应用持有，容器内无法授予。");
            deliver(resultTo, resultWho, requestCode, Activity.RESULT_CANCELED);
            return;
        }
        if (activity == null || activity.isFinishing()) {
            VirtualRoleStore.setBrowserPackage(packageName);
            toast(null, "已在分屏容器内设为默认浏览器。其他应用打开网页时会使用它，系统默认浏览器不变。");
            deliver(resultTo, resultWho, requestCode, Activity.RESULT_OK);
            return;
        }
        final boolean[] decided = {false};
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("设为容器默认浏览器")
                .setMessage("只能在分屏容器内生效。其他子应用打开网页时会使用这个应用。系统默认浏览器不会改变。")
                .setPositiveButton("设为默认", (d, which) -> {
                    decided[0] = true;
                    VirtualRoleStore.setBrowserPackage(packageName);
                    toast(activity, "已在分屏容器内设为默认浏览器。");
                    deliver(resultTo, resultWho, requestCode, Activity.RESULT_OK);
                })
                .setNegativeButton("取消", (d, which) -> {
                    decided[0] = true;
                    deliver(resultTo, resultWho, requestCode, Activity.RESULT_CANCELED);
                })
                .setOnDismissListener(d -> {
                    if (!decided[0]) {
                        decided[0] = true;
                        deliver(resultTo, resultWho, requestCode, Activity.RESULT_CANCELED);
                    }
                })
                .create();
        try {
            dialog.show();
        } catch (Throwable ignored) {
            VirtualRoleStore.setBrowserPackage(packageName);
            toast(activity, "已在分屏容器内设为默认浏览器。其他应用打开网页时会使用它，系统默认浏览器不变。");
            deliver(resultTo, resultWho, requestCode, Activity.RESULT_OK);
        }
    }

    private static void deliver(IBinder resultTo, String resultWho, int requestCode, int resultCode) {
        if (resultTo == null || requestCode < 0) {
            return;
        }
        try {
            BRActivityThread.get(BlackBoxCore.mainThread()).sendActivityResult(
                    resultTo, resultWho, requestCode, resultCode, null);
        } catch (Throwable ignored) {
        }
    }

    private static Activity findActivity(IBinder resultTo) {
        try {
            if (resultTo != null) {
                Activity byToken = BActivityThread.getActivityByToken(resultTo);
                if (byToken != null) {
                    return byToken;
                }
            }
            Map<IBinder, Object> activities = BRActivityThread.get(BlackBoxCore.mainThread()).mActivities();
            if (activities == null) {
                return null;
            }
            Activity fallback = null;
            for (Object record : activities.values()) {
                Activity activity = BRActivityThreadActivityClientRecord.get(record).activity();
                if (activity == null || activity.isFinishing()) {
                    continue;
                }
                fallback = activity;
                if (activity.hasWindowFocus()) {
                    return activity;
                }
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void toast(Activity activity, String message) {
        try {
            android.content.Context context = activity != null ? activity : BActivityThread.getApplication();
            if (context == null) {
                context = BlackBoxCore.getContext();
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }
}

package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.UserHandle;

import java.lang.reflect.Field;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Guest windows are added with {@code Context.getUserId()}. On the car that value
 * can be the virtual user 0 while the process belongs to the host user, and
 * WindowManager rejects the add.
 */
public final class HostWindowUser {
    private HostWindowUser() {
    }

    public static void align(Context context) {
        if (context == null) {
            return;
        }
        int hostUserId;
        try {
            hostUserId = BlackBoxCore.getHostUserId();
        } catch (Throwable error) {
            return;
        }
        Context current = context;
        alignOne(current, hostUserId);
        int guard = 0;
        while (current instanceof ContextWrapper && guard < 8) {
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == null || base == current) {
                break;
            }
            alignOne(base, hostUserId);
            current = base;
            guard++;
        }
    }

    private static void alignOne(Context context, int hostUserId) {
        Class<?> type = context.getClass();
        while (type != null) {
            Field field;
            try {
                field = type.getDeclaredField("mUser");
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
                continue;
            }
            try {
                field.setAccessible(true);
                Object value = field.get(context);
                if (!(value instanceof UserHandle)) {
                    return;
                }
                int current = (Integer) value.getClass().getMethod("getIdentifier").invoke(value);
                if (current == hostUserId) {
                    return;
                }
                field.set(context, UserHandle.class.getMethod("of", int.class).invoke(null, hostUserId));
                GuestDiagLog.log(
                        "guest.window.user.context",
                        "from=" + current + " to=" + hostUserId
                                + " class=" + context.getClass().getName()
                );
            } catch (Throwable error) {
                GuestDiagLog.log(
                        "guest.window.user.context.fail",
                        error.getClass().getSimpleName() + ": " + error.getMessage()
                );
            }
            return;
        }
    }
}

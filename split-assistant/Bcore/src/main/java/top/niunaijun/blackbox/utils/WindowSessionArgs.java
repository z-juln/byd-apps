package top.niunaijun.blackbox.utils;

/**
 * Rewrites {@code IWindowSession.addToDisplayAsUser} so the guest window is added
 * as the real Android host user. Virtual user 0 is rejected on a car whose process
 * runs as another user ({@code ADD_INVALID_USER}).
 *
 * AOSP signature (API 30+):
 * {@code (IWindow, LayoutParams, viewVisibility, displayId, userId, requestedVisibleTypes, ...)}
 *
 * Only the userId slot (3rd int after LayoutParams) is rewritten. Later ints such as
 * {@code requestedVisibleTypes} must not be touched.
 */
public final class WindowSessionArgs {
    /** Offset of userId after the LayoutParams argument. */
    public static final int USER_ID_OFFSET_AFTER_LAYOUT_PARAMS = 3;

    private WindowSessionArgs() {
    }

    public static int indexOfLayoutParams(Object[] args) {
        if (args == null) {
            return -1;
        }
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg == null) {
                continue;
            }
            String name = arg.getClass().getName();
            String simple = arg.getClass().getSimpleName();
            if ("android.view.WindowManager$LayoutParams".equals(name)
                    || name.endsWith("WindowManager$LayoutParams")
                    || "LayoutParamsMarker".equals(simple)) {
                return i;
            }
        }
        return -1;
    }

    public static int indexOfUserId(Object[] args) {
        int layoutParamsIndex = indexOfLayoutParams(args);
        if (layoutParamsIndex < 0) {
            return -1;
        }
        return layoutParamsIndex + USER_ID_OFFSET_AFTER_LAYOUT_PARAMS;
    }

    public static String summarize(Object[] args) {
        int layoutParamsIndex = indexOfLayoutParams(args);
        if (layoutParamsIndex < 0 || args == null) {
            return "no-layout";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = layoutParamsIndex + 1; i < args.length; i++) {
            if (!(args[i] instanceof Integer)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(args[i]);
        }
        return builder.toString();
    }

    /**
     * @return previous userId, or null when not rewritten
     */
    public static Integer rewriteAddToDisplayAsUserId(Object[] args, int hostUserId) {
        int userIdIndex = indexOfUserId(args);
        if (userIdIndex < 0 || args == null || userIdIndex >= args.length) {
            return null;
        }
        if (!(args[userIdIndex] instanceof Integer)) {
            return null;
        }
        int previous = (Integer) args[userIdIndex];
        if (previous == hostUserId) {
            return previous;
        }
        // Only rewrite virtual / current-user placeholders, never OEM control flags.
        if (previous == 0 || previous == -2 || previous == -3) {
            args[userIdIndex] = hostUserId;
            return previous;
        }
        return null;
    }
}

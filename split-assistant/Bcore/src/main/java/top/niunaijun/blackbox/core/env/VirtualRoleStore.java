package top.niunaijun.blackbox.core.env;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/**
 * Container-local roles. A virtual package cannot hold a system role,
 * so the container remembers which guest acts as the default browser.
 */
public final class VirtualRoleStore {
    public static final String ROLE_BROWSER = "android.app.role.BROWSER";
    private static final String BROWSER_KEY = "browser=";

    private VirtualRoleStore() {
    }

    public static synchronized String getBrowserPackage() {
        File file = roleFile();
        if (!file.isFile()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(BROWSER_KEY)) {
                    String pkg = line.substring(BROWSER_KEY.length()).trim();
                    return pkg.isEmpty() ? null : pkg;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static synchronized void setBrowserPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        File file = roleFile();
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(file.getAbsolutePath() + ".tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            writer.write(BROWSER_KEY);
            writer.write(packageName);
            writer.write('\n');
            writer.flush();
        } catch (Throwable ignored) {
            return;
        }
        if (file.exists() && !file.delete()) {
            return;
        }
        tmp.renameTo(file);
    }

    public static boolean holdsBrowserRole(String packageName) {
        if (packageName == null) {
            return false;
        }
        String holder = getBrowserPackage();
        return packageName.equals(holder);
    }

    private static File roleFile() {
        return new File(BEnvironment.getSystemDir(), "virtual-roles.conf");
    }
}

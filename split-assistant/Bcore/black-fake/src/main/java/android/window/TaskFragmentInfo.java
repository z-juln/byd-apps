package android.window;

import android.os.IBinder;

import java.util.Collections;
import java.util.List;

public final class TaskFragmentInfo {
    private TaskFragmentInfo() {
        throw new RuntimeException("Stub!");
    }

    public IBinder getFragmentToken() {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerToken getToken() {
        throw new RuntimeException("Stub!");
    }

    public List<IBinder> getActivities() {
        return Collections.emptyList();
    }
}

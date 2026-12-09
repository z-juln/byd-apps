package android.window;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;

public final class WindowContainerTransaction {
    public WindowContainerTransaction() {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction createTaskFragment(TaskFragmentCreationParams params) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction deleteTaskFragment(IBinder fragmentToken) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction reparentActivityToTaskFragment(IBinder fragmentToken, IBinder activityToken) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction startActivityInTaskFragment(IBinder fragmentToken, IBinder callerToken, Intent activityIntent, Bundle activityOptions) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setAdjacentTaskFragments(IBinder fragmentToken1, IBinder fragmentToken2, TaskFragmentAdjacentParams params) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction clearAdjacentTaskFragments(IBinder fragmentToken) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setRelativeBounds(WindowContainerToken container, Rect bounds) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setBounds(WindowContainerToken container, Rect bounds) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setWindowingMode(WindowContainerToken container, int windowingMode) {
        throw new RuntimeException("Stub!");
    }

    public static final class TaskFragmentAdjacentParams {
        public TaskFragmentAdjacentParams() {
            throw new RuntimeException("Stub!");
        }
    }
}

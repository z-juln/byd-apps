package android.window;

import android.os.IBinder;

import java.util.List;

public final class TaskFragmentTransaction {
    private TaskFragmentTransaction() {
        throw new RuntimeException("Stub!");
    }

    public IBinder getTransactionToken() {
        throw new RuntimeException("Stub!");
    }

    public List<Change> getChanges() {
        throw new RuntimeException("Stub!");
    }

    public static final class Change {
        private Change() {
            throw new RuntimeException("Stub!");
        }

        public TaskFragmentInfo getTaskFragmentInfo() {
            throw new RuntimeException("Stub!");
        }
    }
}

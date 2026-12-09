package android.window;

import android.graphics.Rect;
import android.os.IBinder;

public final class TaskFragmentCreationParams {
    private TaskFragmentCreationParams() {
        throw new RuntimeException("Stub!");
    }

    public static final class Builder {
        public Builder(TaskFragmentOrganizerToken organizer, IBinder fragmentToken, IBinder ownerToken) {
            throw new RuntimeException("Stub!");
        }

        public Builder setInitialBounds(Rect bounds) {
            throw new RuntimeException("Stub!");
        }

        public Builder setInitialRelativeBounds(Rect bounds) {
            throw new RuntimeException("Stub!");
        }

        public Builder setWindowingMode(int windowingMode) {
            throw new RuntimeException("Stub!");
        }

        public TaskFragmentCreationParams build() {
            throw new RuntimeException("Stub!");
        }
    }
}

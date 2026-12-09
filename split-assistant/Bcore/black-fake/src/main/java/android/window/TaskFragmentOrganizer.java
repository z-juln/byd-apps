package android.window;

import android.os.IBinder;

import java.util.concurrent.Executor;

public class TaskFragmentOrganizer {
    public TaskFragmentOrganizer(Executor executor) {
        throw new RuntimeException("Stub!");
    }

    public void registerOrganizer() {
        throw new RuntimeException("Stub!");
    }

    public void unregisterOrganizer() {
        throw new RuntimeException("Stub!");
    }

    public TaskFragmentOrganizerToken getOrganizerToken() {
        throw new RuntimeException("Stub!");
    }

    public void applyTransaction(WindowContainerTransaction wct) {
        throw new RuntimeException("Stub!");
    }

    public void applyTransaction(WindowContainerTransaction wct, int transitionType, boolean shouldApplyIndependently) {
        throw new RuntimeException("Stub!");
    }

    public void onTransactionReady(TaskFragmentTransaction transaction) {
        throw new RuntimeException("Stub!");
    }

    public void onTransactionHandled(IBinder transactionToken, WindowContainerTransaction wct, int transitionType, boolean shouldApplyIndependently) {
        throw new RuntimeException("Stub!");
    }
}

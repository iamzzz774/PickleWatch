package com.iamzz.picklewatch.core;

/** Result value for one watch-to-phone BLE synchronization attempt. */
public final class BleSyncResult {
    public enum State {
        SUCCESS,
        IN_PROGRESS,
        PAIRING_REQUIRED,
        RETRYABLE_FAILURE,
        INVALID_LOCAL_SUMMARY
    }

    public final State state;
    public final String message;

    public BleSyncResult(State state, String message) {
        this.state = state;
        this.message = message == null ? "" : message;
    }

    public boolean isSuccess() {
        return state == State.SUCCESS;
    }
}

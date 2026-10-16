package com.iamzz.picklewatch.core;

/** Timing for bounded packed BLE groups. Failures stop; only explicit user retry starts again. */
public final class BatchSyncRetryPolicy {
    public static final int MAX_ATTEMPTS_PER_RECORD = 1;
    public static final long INTER_RECORD_DELAY_MS = 3_500L;

    private BatchSyncRetryPolicy() { }

    public static boolean stopBatchAfterFailure() { return true; }

    public static boolean canRetry(int completedAttempts) {
        return completedAttempts > 0 && completedAttempts < MAX_ATTEMPTS_PER_RECORD;
    }

    public static long retryDelayMs(int completedAttempts) {
        if (!canRetry(completedAttempts)) return 0L;
        return INTER_RECORD_DELAY_MS * completedAttempts;
    }
}

package com.iamzz.picklewatch.protocol;
/** Handler-owned session identity. Invalidate before closing transport or cancelling tasks. */
public final class BleSessionEpoch {
    private long value;
    public long next() { return ++value; }
    public long current() { return value; }
    public boolean isCurrent(long candidate) { return candidate == value; }
    public boolean matches(long candidate, Object callbackTarget, Object currentTarget) {
        return isCurrent(candidate) && callbackTarget != null && callbackTarget == currentTarget;
    }
    public Runnable guard(final long candidate, final Runnable task) {
        return new Runnable() { @Override public void run() { if (isCurrent(candidate)) task.run(); }};
    }
}

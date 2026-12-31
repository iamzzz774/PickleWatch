package com.iamzz.picklewatch.core;

/** A short foreground discovery grace period, not a permanent Home wake lock. */
public final class SyncDisplay {
    public static final long GRACE_MS = 30000L;
    /** Only this firmware family has the verified wrist-down window-title hint. */
    public static boolean usesWristHint(String model) { return "OWW261".equalsIgnoreCase(model); }
    private long until;
    private boolean home;
    public boolean hold(long now, boolean visibleIdle, boolean onHome, boolean busy) {
        boolean entered = visibleIdle && onHome && !home;
        home = visibleIdle && onHome;
        if (entered) until = now + GRACE_MS;
        if (!home || busy) until = 0;
        return visibleIdle && (busy || (home && now < until));
    }
    public long remaining(long now) { return Math.max(0L, until - now); }
}

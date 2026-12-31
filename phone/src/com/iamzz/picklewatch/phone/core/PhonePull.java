package com.iamzz.picklewatch.phone.core;

import com.iamzz.picklewatch.protocol.BleTransferPolicy;

public final class PhonePull {
    public static final class Window {
        private long until;
        public boolean active(long now) { return now < until; }
        public boolean open(long now) {
            if (active(now)) return false;
            until = now + BleTransferPolicy.DISCOVERY_MS;
            return true;
        }
        public void close() { until = 0; }
        public boolean expire(long now) {
            if (until == 0 || active(now)) return false;
            close();
            return true;
        }
    }

    private boolean eligible, dragging, ready;
    private float startX, startY, distance;
    private static final float TRIGGER = 64f;
    public float fraction() { return Math.min(1f, distance / TRIGGER); }
    public float offset() {
        float extra = Math.max(0f, distance - TRIGGER);
        return 28f * fraction() + 16f * extra / (extra + 64f);
    }
    public static float recoil(float t) {
        float left = 1f - Math.max(0f, Math.min(1f,t));
        return left * left * left;
    }
    public static float sweep(float progress) { return 320f * progress + 16f; }
    public void down(boolean top, float x, float y) {
        cancel(); eligible = top; startX = x; startY = y;
    }
    public boolean move(float x, float y) {
        if (!eligible) return false;
        float dy = y - startY, dx = Math.abs(x - startX);
        if (Math.max(Math.abs(dy), dx) < 8 && !dragging) return false;
        if (dy <= 0 || dy < dx * 1.5f) { cancel(); return false; }
        dragging = true;
        distance = dy;
        ready = dy >= TRIGGER;
        return true;
    }
    public boolean ready() { return ready; }
    public boolean release(float x, float y) {
        boolean send = dragging && move(x,y) && ready;
        cancel(); return send;
    }
    public void cancel() { distance = 0; eligible = dragging = ready = false; }
}
package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.core.RoundScreen.Frame;
import com.iamzz.picklewatch.core.RoundScreen.PlacedCell;

/** Shared executable pointer policy. Every hit uses the renderer's current
 * viewport rectangles and dp coordinates, including a scrolled row. */
public final class RoundInteraction {
    public enum Kind { NONE, ACTION, LONG, HOLD_COMPLETE, HOLD_CANCEL, ARMED, SWIPE_LEFT, SWIPE_RIGHT, PULL_DOWN }
    public static final class Result {
        public final Kind kind; public final String id;
        Result(Kind kind, String id) { this.kind = kind; this.id = id; }
    }
    public static final double LONG_PRESS_SLOP_DP = 16.0;
    private static final Result NONE = new Result(Kind.NONE, "");
    private PlacedCell pressed;
    private double downX, downY, downScroll;
    private long downTime;
    private boolean active, dragging, horizontal, longFired, cancelled, armed;
    private boolean pullAllowed;
    private double pullDistance;
    public double pullDistance() { return pullDistance; }
    public boolean pullReady() { return HomeSyncFeedback.ready(pullDistance); }
    public double scroll, progress;
    public String holdingId() { return pressed == null ? "" : pressed.cell.id; }
    public boolean timed() { return pressed != null && (pressed.cell.hold || pressed.cell.longPress) && !dragging && !cancelled; }
    public void down(Frame frame, double x, double y, long now) {
        down(frame, x, y, now, false);
    }
    public void down(Frame frame, double x, double y, long now, boolean allowPull) {
        cancel(); downX = x; downY = y; downTime = now;
        // Only an opted-in Home at its top can consume downward overscroll.
        pullAllowed = allowPull && frame.scroll <= .5 && y >= 12 && frame.circle.contains(x, y);
        downScroll = scroll = frame.scroll;
        active = true; pressed = frame.hit(x,y); dragging = horizontal = longFired = cancelled = armed = false;
    }
    public Result tick(long now, long longTimeout) {
        if (!timed()) return NONE;
        long elapsed = Math.max(0, now - downTime);
        if (pressed.cell.hold) {
            progress = Math.min(1, elapsed / (double) HoldCompletionPolicy.DURATION_MS);
            if (progress >= 1 && !armed) { armed = true; return new Result(Kind.ARMED, pressed.cell.id); }
        } else if (pressed.cell.longPress) {
            progress = longTimeout <= 0 ? 1 : Math.min(1, elapsed / (double) longTimeout);
            if (!longFired && elapsed >= longTimeout) {
                longFired = true; return new Result(Kind.LONG, pressed.cell.id);
            }
        }
        return NONE;
    }
    private PlacedCell current(Frame f) {
        if (pressed == null) return null;
        for (PlacedCell c : f.cells) if (c.key.equals(pressed.key) && c.cell.id.equals(pressed.cell.id) && c.cell.enabled
                && c.cell.hold == pressed.cell.hold && c.cell.longPress == pressed.cell.longPress) return c;
        return null;
    }
    private boolean holdInside(Frame frame, double x, double y) {
        return current(frame) != null && frame.circle.contains(x,y)
            && HoldCompletionPolicy.inside(x,y,pressed.box.left,pressed.box.top,pressed.box.right,pressed.box.bottom,HoldCompletionPolicy.TOUCH_SLOP_DP);
    }
    public Result move(Frame frame, double x, double y, double slop) {
        if (!active) return NONE;
        // A hold captures its original target; hand jitter is not a scroll.
        if (pressed != null && pressed.cell.hold) {
            if (holdInside(frame,x,y)) return NONE;
            clearPressed(); dragging = true;
            horizontal = Math.abs(x-downX) > Math.abs(y-downY)*1.2;
            if (!horizontal) scroll = Math.max(0,Math.min(frame.maxScroll,downScroll-(y-downY)));
            return new Result(Kind.HOLD_CANCEL, "");
        }
        double effectiveSlop = (pressed != null && pressed.cell.longPress)
                ? Math.max(slop, LONG_PRESS_SLOP_DP) : slop;
        double dx = x - downX, dy = y - downY;
        if (!dragging && Math.hypot(dx,dy) > effectiveSlop) {
            boolean hold = pressed != null && pressed.cell.hold;
            clearPressed(); dragging = true; horizontal = Math.abs(dx) > Math.abs(dy) * 1.2;
            if (!horizontal) scroll = Math.max(0,Math.min(frame.maxScroll,downScroll-dy));
            updatePull(frame,x,y);
            return hold ? new Result(Kind.HOLD_CANCEL, "") : NONE;
        }
        if (dragging && !horizontal) scroll = Math.max(0,Math.min(frame.maxScroll,downScroll-dy));
        else if (pressed != null) {
            PlacedCell current = current(frame);
            if (current == null || !current.contains(x,y) || !frame.circle.contains(x,y)) {
                boolean hold = pressed.cell.hold; clearPressed();
                return hold ? new Result(Kind.HOLD_CANCEL, "") : NONE;
            }
        }
        updatePull(frame,x,y);
        return NONE;
    }
    private void updatePull(Frame frame, double x, double y) {
        double dy=y-downY;
        pullDistance = active && dragging && !horizontal && pullAllowed
                && dy >= Math.abs(x-downX)*1.5 && frame.circle.contains(x,y) ? Math.max(0,dy) : 0;
    }
    /** Release is authoritative for elapsed hold time: a busy UI thread may
     * deliver UP between the 840ms frame and the next scheduled ticker. */
    public Result up(Frame frame, double x, double y, long now) {
        if (active && !dragging && !cancelled && pressed != null && pressed.cell.hold) {
            PlacedCell c = current(frame);
            if (holdInside(frame,x,y)) tick(now, 500);
        }
        return up(frame,x,y);
    }
    public Result up(Frame frame, double x, double y) {
        if (!active) return NONE;
        Result result = NONE;
        if (dragging) {
            if (horizontal && Math.abs(x-downX) > 40) result = new Result(x<downX?Kind.SWIPE_LEFT:Kind.SWIPE_RIGHT, "");
            else if (pullAllowed && HomeSyncFeedback.ready(y-downY) && y-downY >= Math.abs(x-downX)*1.5
                    && frame.circle.contains(x,y)) result = new Result(Kind.PULL_DOWN, "sync_all");
        } else if (pressed != null) {
            PlacedCell c = current(frame);
            boolean inside = pressed.cell.hold ? holdInside(frame,x,y) : c != null && c.contains(x,y) && frame.circle.contains(x,y);
            if (pressed.cell.hold) {
                result = HoldCompletionPolicy.completesOnRelease(!cancelled,armed,inside)
                        ? new Result(Kind.HOLD_COMPLETE,pressed.cell.id) : new Result(Kind.HOLD_CANCEL, "");
            } else if (inside && !longFired && !cancelled) result = new Result(Kind.ACTION,pressed.cell.id);
        }
        cancel(); return result;
    }
    /** CANCEL, multi-touch, resize, detachment and page transitions never fire. */
    private void clearPressed() { pressed = null; progress = 0; armed = false; cancelled = true; }
    public void cancel() { clearPressed(); active = false; dragging = horizontal = pullAllowed = false; pullDistance = 0; }
}

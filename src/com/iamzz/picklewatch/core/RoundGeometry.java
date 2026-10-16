package com.iamzz.picklewatch.core;

/** All coordinates are logical dp. No reference resolution or Canvas scale. */
public final class RoundGeometry {
    public final double width, height, cx, cy, radius;

    public RoundGeometry(double width, double height, double margin) {
        if (Double.isNaN(width) || Double.isInfinite(width)
                || Double.isNaN(height) || Double.isInfinite(height)
                || width <= 0 || height <= 0) throw new IllegalArgumentException("viewport");
        this.width = width;
        this.height = height;
        cx = width / 2;
        cy = height / 2;
        radius = Math.max(0, Math.min(width, height) / 2 - Math.max(0, margin));
    }

    /** Use the farther edge, not the row midpoint: all four corners must fit. */
    public double chord(double top, double bottom) {
        double dy = Math.max(Math.abs(top - cy), Math.abs(bottom - cy));
        return dy >= radius ? 0 : 2 * Math.sqrt(radius * radius - dy * dy);
    }

    public Box row(double top, double bottom, double maxWidth) {
        double w = Math.min(Math.max(0, maxWidth), chord(top, bottom));
        return new Box(cx - w / 2, top, cx + w / 2, bottom);
    }

    public boolean contains(double x, double y) {
        return Math.hypot(x - cx, y - cy) <= radius + 1e-6;
    }

    public boolean contains(Box b) {
        return contains(b.left, b.top) && contains(b.right, b.top)
                && contains(b.left, b.bottom) && contains(b.right, b.bottom);
    }

    public static final class Box {
        public final double left, top, right, bottom;
        public Box(double left, double top, double right, double bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        public double width() { return right - left; }
        public double height() { return bottom - top; }
        public boolean contains(double x, double y) {
            return x >= left && x <= right && y >= top && y <= bottom;
        }
    }
}

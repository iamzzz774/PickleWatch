package com.iamzz.picklewatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.iamzz.picklewatch.core.HoldCompletionPolicy;

/** Rounded workout action that fires only after its border progress reaches one turn. */
public final class HoldProgressButton extends View {
    public interface OnHoldCompleteListener {
        void onHoldComplete(HoldProgressButton button);
    }

    public interface OnHoldCancelledListener {
        void onHoldCancelled(HoldProgressButton button);
    }

    private static final long DEFAULT_HOLD_DURATION_MS = HoldCompletionPolicy.DURATION_MS;
    private static final long FRAME_DELAY_MS = 16L;
    private static final long COMPLETION_DISPATCH_DELAY_MS = 100L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF borderBounds = new RectF();
    private final Path borderPath = new Path();
    private final Path progressPath = new Path();

    private String label = "";
    private final long holdDurationMs = DEFAULT_HOLD_DURATION_MS;
    private long holdStartedAtMs;
    private float progress;
    private boolean holding;
    private int gestureGeneration;
    private boolean completed;
    private OnHoldCompleteListener completeListener;
    private OnHoldCancelledListener cancelledListener;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (!holding || completed) return;
            long elapsed = Math.max(0L, SystemClock.uptimeMillis() - holdStartedAtMs);
            progress = Math.min(1.0f, elapsed / (float) holdDurationMs);
            invalidate();
            if (progress >= 1.0f) {
                completed = true;
                handler.removeCallbacks(this);
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            } else {
                handler.postDelayed(this, FRAME_DELAY_MS);
            }
        }
    };

    public HoldProgressButton(Context context) {
        this(context, null);
    }

    public HoldProgressButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        setFocusable(true);
        fillPaint.setStyle(Paint.Style.FILL);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        configure(0xff171b16, 0xfff7fbef, 0xff596157, 0xffdfff3f);
        setTextSizeSp(20.0f);
    }

    public void setLabel(String label) {
        this.label = label == null ? "" : label;
        setContentDescription(this.label + "，按住直到边框进度完成");
        invalidate();
    }

    public void setTextSizeSp(float sp) {
        textPaint.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
        invalidate();
    }

    public void configure(int fillColor, int textColor, int trackColor, int progressColor) {
        fillPaint.setColor(fillColor);
        textPaint.setColor(textColor);
        trackPaint.setColor(trackColor);
        progressPaint.setColor(progressColor);
        invalidate();
    }

    public void setOnHoldCompleteListener(OnHoldCompleteListener listener) {
        completeListener = listener;
    }

    public void setOnHoldCancelledListener(OnHoldCancelledListener listener) {
        cancelledListener = listener;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float inset = 2.5f * density;
        borderBounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        float radius = Math.min(16.0f * density, borderBounds.height() / 2.0f);

        canvas.drawRoundRect(borderBounds, radius, radius, fillPaint);
        trackPaint.setStrokeWidth(1.4f * density);
        canvas.drawRoundRect(borderBounds, radius, radius, trackPaint);

        if (progress > 0.0f) {
            progressPaint.setStrokeWidth(3.2f * density);
            buildClockwiseBorderPath(borderPath, borderBounds, radius);
            android.graphics.PathMeasure measure = new android.graphics.PathMeasure(borderPath, false);
            progressPath.reset();
            measure.getSegment(0.0f, measure.getLength() * progress, progressPath, true);
            canvas.drawPath(progressPath, progressPaint);
        }

        Paint.FontMetrics metrics = textPaint.getFontMetrics();
        float baseline = getHeight() / 2.0f - (metrics.ascent + metrics.descent) / 2.0f;
        canvas.drawText(label, getWidth() / 2.0f, baseline, textPaint);
    }

    private static void buildClockwiseBorderPath(Path path, RectF box, float radius) {
        path.reset();
        float centerX = box.centerX();
        path.moveTo(centerX, box.top);
        path.lineTo(box.right - radius, box.top);
        path.arcTo(new RectF(box.right - 2 * radius, box.top,
                box.right, box.top + 2 * radius), -90, 90, false);
        path.lineTo(box.right, box.bottom - radius);
        path.arcTo(new RectF(box.right - 2 * radius, box.bottom - 2 * radius,
                box.right, box.bottom), 0, 90, false);
        path.lineTo(box.left + radius, box.bottom);
        path.arcTo(new RectF(box.left, box.bottom - 2 * radius,
                box.left + 2 * radius, box.bottom), 90, 90, false);
        path.lineTo(box.left, box.top + radius);
        path.arcTo(new RectF(box.left, box.top,
                box.left + 2 * radius, box.top + 2 * radius), 180, 90, false);
        path.lineTo(centerX, box.top);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                gestureGeneration++; completed = false;
                holding = true;
                progress = 0.0f;
                holdStartedAtMs = SystemClock.uptimeMillis();
                handler.removeCallbacks(progressTicker);
                handler.post(progressTicker);
                setPressed(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!pointerInside(event)) {
                    cancelHold(true);
                }
                return true;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                // UP time is authoritative even if the final ticker was delayed.
                if (holding && SystemClock.uptimeMillis()-holdStartedAtMs >= holdDurationMs) completed = true;
                boolean fireCompletion = HoldCompletionPolicy.completesOnRelease(
                        holding, completed, pointerInside(event));
                if (!fireCompletion) {
                    cancelHold(true);
                } else {
                    holding = false;
                    handler.removeCallbacks(progressTicker);
                }
                setPressed(false);
                performClick();
                if (fireCompletion && completeListener != null) {
                    // OWW202 can route the terminating ACTION_UP into a dialog
                    // created synchronously by this callback. Dispatch on a
                    // later message so the initiating gesture is fully gone.
                    final int generation = gestureGeneration;
                    final OnHoldCompleteListener listener = completeListener;
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (generation == gestureGeneration && isAttachedToWindow() && hasWindowFocus()) listener.onHoldComplete(HoldProgressButton.this);
                        }
                    }, COMPLETION_DISPATCH_DELAY_MS);
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                cancelHold(false);
                setPressed(false);
                return true;
            default:
                return true;
        }
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) cancelHold(false);
    }
    private boolean pointerInside(MotionEvent event) {
        double slop=HoldCompletionPolicy.TOUCH_SLOP_DP*getResources().getDisplayMetrics().density;
        return HoldCompletionPolicy.inside(event.getX(),event.getY(),0,0,getWidth(),getHeight(),slop);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) cancelHold(false);
    }
    private void cancelHold(boolean notify) {
        gestureGeneration++;
        if (getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
        boolean hadProgress = holding && progress < 1.0f;
        holding = false;
        completed = false;
        handler.removeCallbacks(progressTicker);
        progress = 0.0f;
        invalidate();
        if (notify && hadProgress && cancelledListener != null) {
            cancelledListener.onHoldCancelled(this);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        holding = false;
        super.onDetachedFromWindow();
    }
}

package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import com.iamzz.picklewatch.phone.core.SwingEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded Canvas trend for normalized per-swing intensity and estimated speed. */
public final class SwingTrendView extends View {
    private static final int MAX_DRAWN_EVENTS = 256;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<SwingEvent> events = Collections.emptyList();

    public SwingTrendView(Context context) {
        super(context);
        setContentDescription("逐拍强度和拍速趋势图");
        setMinimumHeight(dp(150));
    }

    public void setEvents(List<SwingEvent> source) {
        if (source == null || source.isEmpty()) {
            events = Collections.emptyList();
        } else {
            int count = Math.min(MAX_DRAWN_EVENTS, source.size());
            events = Collections.unmodifiableList(
                    new ArrayList<SwingEvent>(source.subList(0, count)));
        }
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredHeight = dp(176);
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        int size = MeasureSpec.getSize(heightMeasureSpec);
        int height = mode == MeasureSpec.EXACTLY ? size
                : mode == MeasureSpec.AT_MOST ? Math.min(desiredHeight, size) : desiredHeight;
        height = Math.max(dp(140), Math.min(dp(220), height));
        setMeasuredDimension(resolveSize(dp(240), widthMeasureSpec), height);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(12);
        float right = getWidth() - dp(12);
        float top = dp(34);
        float bottom = getHeight() - dp(16);

        paint.setTextSize(dp(11));
        paint.setStrokeWidth(dp(2));
        paint.setColor(PhoneUi.COLOR_GREEN);
        canvas.drawLine(left, dp(14), left + dp(18), dp(14), paint);
        canvas.drawText("强度", left + dp(24), dp(18), paint);
        paint.setColor(PhoneUi.COLOR_ORANGE);
        canvas.drawLine(left + dp(78), dp(14), left + dp(96), dp(14), paint);
        canvas.drawText("拍速", left + dp(102), dp(18), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(PhoneUi.COLOR_BORDER);
        canvas.drawLine(left, bottom, right, bottom, paint);
        canvas.drawLine(left, top, left, bottom, paint);
        if (events.isEmpty()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(dp(12));
            paint.setColor(PhoneUi.COLOR_MUTED);
            canvas.drawText("暂无逐拍趋势", left + dp(8), (top + bottom) / 2f, paint);
            return;
        }
        drawSeries(canvas, left, top, right, bottom, true, PhoneUi.COLOR_GREEN);
        drawSeries(canvas, left, top, right, bottom, false, PhoneUi.COLOR_ORANGE);
    }

    private void drawSeries(Canvas canvas, float left, float top, float right, float bottom,
            boolean intensity, int color) {
        Path path = new Path();
        int count = events.size();
        for (int index = 0; index < count; index++) {
            SwingEvent event = events.get(index);
            double raw = intensity ? event.intensity : event.estimatedSpeedKmh;
            double maximum = intensity ? 100d : 160d;
            float normalized = (float) Math.max(0d, Math.min(1d, raw / maximum));
            float x = count == 1 ? (left + right) / 2f
                    : left + (right - left) * index / (count - 1f);
            float y = bottom - (bottom - top) * normalized;
            if (index == 0) path.moveTo(x, y); else path.lineTo(x, y);
            if (count == 1) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawCircle(x, y, dp(3), paint);
            }
        }
        if (count > 1) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
            canvas.drawPath(path, paint);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

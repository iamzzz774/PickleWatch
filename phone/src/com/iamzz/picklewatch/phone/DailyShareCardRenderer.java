package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.iamzz.picklewatch.phone.core.PhoneFormatter;
import com.iamzz.picklewatch.phone.core.SessionDayGroup;
import com.iamzz.picklewatch.phone.core.SessionSummary;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Creates one combined local-day battle card containing every session in that day group. */
final class DailyShareCardRenderer {
    static final int WIDTH = 1080;
    private static final int BG = Color.rgb(4, 5, 4);
    private static final int SURFACE = Color.rgb(17, 21, 15);
    private static final int PALE = Color.rgb(31, 42, 20);
    private static final int TEXT = Color.rgb(247, 251, 239);
    private static final int MUTED = Color.rgb(169, 177, 162);
    private static final int GREEN = Color.rgb(223, 255, 63);
    private static final int ORANGE = Color.rgb(255, 202, 58);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);

    File render(Context context, SessionDayGroup day) throws IOException {
        if (day == null || day.sessions.isEmpty()) throw new IOException("当天没有可分享记录");
        int height = Math.max(1440, 760 + day.sessions.size() * 112 + 180);
        if (height > 8192) throw new IOException("当天记录过多，无法生成单张分享图");
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BG);
        drawHeader(canvas, day);
        drawTotals(canvas, day);
        drawAverages(canvas, day);
        drawSessions(canvas, day.sessions);
        drawFooter(canvas, height);

        File directory = new File(context.getCacheDir(), "shared_cards");
        if ((!directory.exists() && !directory.mkdirs()) || !directory.isDirectory()) {
            bitmap.recycle(); throw new IOException("无法创建分享图目录");
        }
        prune(directory);
        String key = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(day.dayStartMs));
        File output = new File(directory, "day-" + key + "-" + day.sessions.size() + ".png");
        File temporary = new File(directory, output.getName() + ".tmp");
        FileOutputStream stream = new FileOutputStream(temporary);
        boolean encoded;
        try {
            encoded = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
            stream.flush();
            stream.getFD().sync();
        } finally {
            stream.close(); bitmap.recycle();
        }
        if (!encoded) throw new IOException("分享图编码失败");
        if (output.exists() && !output.delete()) throw new IOException("无法覆盖分享图");
        if (!temporary.renameTo(output)) throw new IOException("无法保存分享图");
        return output;
    }

    private void drawHeader(Canvas canvas, SessionDayGroup day) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(GREEN); canvas.drawCircle(112, 103, 43, paint);
        paint.setColor(Color.rgb(10, 12, 7));
        for (int index = 0; index < 8; index++) {
            double angle = index * Math.PI / 4.0;
            canvas.drawCircle(112 + (float) Math.cos(angle) * 24,
                    103 + (float) Math.sin(angle) * 24, 4.5f, paint);
        }
        text(canvas, "PICKLEWATCH", 172, 91, 28, GREEN, true, Paint.Align.LEFT);
        text(canvas, "匹克球每日战报", 172, 136, 42, TEXT, true, Paint.Align.LEFT);
        String date = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA)
                .format(new Date(day.dayStartMs));
        text(canvas, date, 1008, 110, 28, MUTED, false, Paint.Align.RIGHT);
    }

    private void drawTotals(Canvas canvas, SessionDayGroup day) {
        box(canvas, 72, 180, 1008, 390, 34, PALE, GREEN, 3);
        text(canvas, "当天合计", 108, 235, 30, GREEN, true, Paint.Align.LEFT);
        metric(canvas, "局数", day.sessions.size() + " 局", 205, 305);
        metric(canvas, "活跃", PhoneFormatter.formatDuration(day.totalActiveMs), 430, 305);
        metric(canvas, "挥拍", day.totalSwings + " 次", 655, 305);
        metric(canvas, "热量", String.format(Locale.CHINA, "%.1f kcal", day.totalCaloriesKcal), 880, 305);
    }

    private void drawAverages(Canvas canvas, SessionDayGroup day) {
        box(canvas, 72, 420, 1008, 625, 30, SURFACE, 0, 0);
        text(canvas, "当天表现", 108, 475, 30, TEXT, true, Paint.Align.LEFT);
        metric(canvas, "节奏", String.format(Locale.CHINA, "%.1f 次/分", day.cadencePerMinute), 205, 555);
        metric(canvas, "强度", String.format(Locale.CHINA, "%.1f 分", day.averageIntensity), 430, 555);
        metric(canvas, "均拍速", String.format(Locale.CHINA, "%.0f km/h", day.averageEstimatedSpeedKmh), 655, 555);
        metric(canvas, "最快", String.format(Locale.CHINA, "%.0f km/h", day.maxEstimatedSpeedKmh), 880, 555);
    }

    private void drawSessions(Canvas canvas, List<SessionSummary> sessions) {
        text(canvas, "各局记录", 72, 700, 31, TEXT, true, Paint.Align.LEFT);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.CHINA);
        time.setTimeZone(TimeZone.getDefault());
        float top = 730;
        for (int display = 0; display < sessions.size(); display++) {
            SessionSummary session = sessions.get(sessions.size() - 1 - display);
            float y = top + display * 112;
            box(canvas, 72, y, 1008, y + 92, 22, SURFACE, Color.rgb(48, 60, 42), 1);
            text(canvas, time.format(new Date(session.startedAtMs)), 106, y + 57,
                    28, MUTED, true, Paint.Align.LEFT);
            text(canvas, session.scoreUs + " : " + session.scoreOpponent, 330, y + 60,
                    40, GREEN, true, Paint.Align.CENTER);
            text(canvas, PhoneFormatter.formatDuration(session.activeMs), 545, y + 57,
                    27, TEXT, false, Paint.Align.CENTER);
            text(canvas, session.swings + " 次", 720, y + 57,
                    27, TEXT, false, Paint.Align.CENTER);
            text(canvas, String.format(Locale.CHINA, "%.0f km/h", session.averageEstimatedSpeedKmh),
                    965, y + 57, 27, ORANGE, true, Paint.Align.RIGHT);
        }
    }

    private void drawFooter(Canvas canvas, int height) {
        paint.setColor(Color.rgb(48, 57, 44));
        canvas.drawRect(72, height - 120, 1008, height - 118, paint);
        text(canvas, "一天多局，一张战报", 72, height - 58, 34, GREEN, true, Paint.Align.LEFT);
        text(canvas, "数据仅保存在你的设备中", 1008, height - 58,
                23, MUTED, false, Paint.Align.RIGHT);
    }

    private void metric(Canvas canvas, String label, String value, float x, float baseline) {
        text(canvas, label, x, baseline - 40, 22, MUTED, false, Paint.Align.CENTER);
        text(canvas, value, x, baseline + 8, 29, TEXT, true, Paint.Align.CENTER);
    }

    private void box(Canvas canvas, float left, float top, float right, float bottom,
                     float radius, int fill, int stroke, float strokeWidth) {
        RectF rect = new RectF(left, top, right, bottom);
        paint.setStyle(Paint.Style.FILL); paint.setColor(fill); canvas.drawRoundRect(rect, radius, radius, paint);
        if (stroke != 0 && strokeWidth > 0) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(strokeWidth); paint.setColor(stroke);
            canvas.drawRoundRect(rect, radius, radius, paint); paint.setStyle(Paint.Style.FILL);
        }
    }

    private void text(Canvas canvas, String value, float x, float baseline, float size,
                      int color, boolean isBold, Paint.Align align) {
        paint.setColor(color); paint.setTextSize(size); paint.setTextAlign(align);
        paint.setTypeface(isBold ? bold : regular); paint.setStyle(Paint.Style.FILL);
        canvas.drawText(value == null ? "" : value, x, baseline, paint);
    }

    private static void prune(File directory) {
        File[] files = directory.listFiles();
        if (files == null || files.length < 12) return;
        java.util.Arrays.sort(files, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int index = 11; index < files.length; index++) files[index].delete();
    }
}

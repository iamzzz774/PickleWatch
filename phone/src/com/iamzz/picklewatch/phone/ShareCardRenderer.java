package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import com.iamzz.picklewatch.phone.core.PhoneFormatter;
import com.iamzz.picklewatch.phone.core.PhoneCalorieEstimator;
import com.iamzz.picklewatch.phone.core.SessionSummary;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.TimeZone;

/** Creates a fixed-size private PNG battle card from one session. */
final class ShareCardRenderer {
    static final int WIDTH = 1080, HEIGHT = 1440;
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

    File render(Context context, SessionSummary s) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bitmap); c.drawColor(BG);
        header(c, s); score(c, s); core(c, s); overview(c, s, context); actions(c, s); footer(c);
        File dir = new File(context.getCacheDir(), "shared_cards");
        if ((!dir.exists() && !dir.mkdirs()) || !dir.isDirectory()) {
            bitmap.recycle(); throw new IOException("无法创建分享图目录");
        }
        prune(dir);
        File out = new File(dir, safeId(s.id) + ".png");
        File tmp = new File(dir, out.getName() + ".tmp");
        FileOutputStream stream = new FileOutputStream(tmp);
        boolean ok;
        try { ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream); stream.flush(); }
        finally { stream.close(); bitmap.recycle(); }
        if (!ok) throw new IOException("分享图编码失败");
        if (out.exists() && !out.delete()) throw new IOException("无法覆盖分享图");
        if (!tmp.renameTo(out)) throw new IOException("无法保存分享图");
        return out;
    }

    private void header(Canvas c, SessionSummary s) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(GREEN); c.drawCircle(112, 103, 43, paint);
        paint.setColor(Color.rgb(10, 12, 7));
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4.0;
            c.drawCircle(112 + (float) Math.cos(a) * 24, 103 + (float) Math.sin(a) * 24, 4.5f, paint);
        }
        text(c, "PICKLEWATCH", 172, 91, 28, GREEN, true, Paint.Align.LEFT);
        text(c, "匹克球运动记录", 172, 132, 42, TEXT, true, Paint.Align.LEFT);
        text(c, PhoneFormatter.formatDate(s.startedAtMs, TimeZone.getDefault()),
                1008, 108, 27, MUTED, false, Paint.Align.RIGHT);
    }

    private void score(Canvas c, SessionSummary s) {
        box(c, 72, 180, 1008, 380, 38, PALE, GREEN, 3);
        text(c, "我方", 330, 240, 28, GREEN, true, Paint.Align.CENTER);
        text(c, Integer.toString(s.scoreUs), 330, 335, 86, GREEN, true, Paint.Align.CENTER);
        text(c, ":", 540, 322, 72, MUTED, true, Paint.Align.CENTER);
        text(c, "对方", 750, 240, 28, ORANGE, true, Paint.Align.CENTER);
        text(c, Integer.toString(s.scoreOpponent), 750, 335, 86, ORANGE, true, Paint.Align.CENTER);
    }

    private void core(Canvas c, SessionSummary s) {
        String[] labels = {"挥拍", "节奏", "强度", "拍速"};
        String[] values = {Integer.toString(s.swings), f1(s.cadencePerMinute),
                f1(s.averageIntensity), String.format(Locale.CHINA, "%.0f", s.averageEstimatedSpeedKmh)};
        String[] units = {"次", "次/分", "分", "km/h"};
        float gap = 16, left = 72, width = (936 - gap * 3) / 4f;
        for (int i = 0; i < 4; i++) {
            float x = left + i * (width + gap);
            box(c, x, 410, x + width, 626, 28, SURFACE,
                    i == 3 ? GREEN : Color.rgb(59, 70, 53), 2);
            text(c, labels[i], x + width / 2, 464, 27, MUTED, false, Paint.Align.CENTER);
            text(c, values[i], x + width / 2, 553, 58, i == 3 ? GREEN : TEXT, true, Paint.Align.CENTER);
            text(c, units[i], x + width / 2, 600, 22, i == 3 ? GREEN : MUTED, false, Paint.Align.CENTER);
        }
    }

    private void overview(Canvas c, SessionSummary s, Context context) {
        box(c, 72, 660, 1008, 850, 30, SURFACE, 0, 0);
        text(c, "本局概览", 108, 715, 30, TEXT, true, Paint.Align.LEFT);
        overviewItem(c, "活跃时间", PhoneFormatter.formatDuration(s.activeMs), 205);
        overviewItem(c, "最快拍速", String.format(Locale.CHINA, "%.0f km/h", s.maxEstimatedSpeedKmh), 430);
        overviewItem(c, "平均心率", PhoneFormatter.heart(s.heartAverage) + " bpm", 655);
        overviewItem(c, "估算热量", String.format(Locale.CHINA, "%.1f kcal", PhoneCalorieEstimator.estimate(
                s.activeMs, PhoneSettingsStore.weight(context))), 880);
    }

    private void overviewItem(Canvas c, String label, String value, float x) {
        text(c, label, x, 761, 22, MUTED, false, Paint.Align.CENTER);
        text(c, value, x, 813, 30, TEXT, true, Paint.Align.CENTER);
    }

    private void actions(Canvas c, SessionSummary s) {
        box(c, 72, 882, 1008, 1160, 30, SURFACE, 0, 0);
        text(c, "动作与回合", 108, 940, 30, TEXT, true, Paint.Align.LEFT);
        text(c, String.format(Locale.CHINA, "正手 %d     反手 %d     其他 %d",
                s.forehand, s.backhand, s.other), 540, 1015, 31, TEXT, true, Paint.Align.CENTER);
        text(c, String.format(Locale.CHINA, "回合 %d 个  ·  最长 %d 拍  ·  最大强度 %.1f 分",
                s.rallyCount, s.longestRallySwings, s.maxIntensity),
                540, 1087, 28, GREEN, false, Paint.Align.CENTER);
    }

    private void footer(Canvas c) {
        paint.setColor(Color.rgb(48, 57, 44)); c.drawRect(72, 1230, 1008, 1232, paint);
        text(c, "运动由你定义", 72, 1305, 38, GREEN, true, Paint.Align.LEFT);
        text(c, "PickleWatch", 1008, 1305, 25, MUTED, false, Paint.Align.RIGHT);
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius,
            int fill, int stroke, float strokeWidth) {
        RectF rect = new RectF(l, t, r, b); paint.setStyle(Paint.Style.FILL); paint.setColor(fill);
        c.drawRoundRect(rect, radius, radius, paint);
        if (stroke != 0 && strokeWidth > 0) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(strokeWidth); paint.setColor(stroke);
            c.drawRoundRect(rect, radius, radius, paint); paint.setStyle(Paint.Style.FILL);
        }
    }

    private void text(Canvas c, String value, float x, float baseline, float size,
            int color, boolean isBold, Paint.Align align) {
        paint.setColor(color); paint.setTextSize(size); paint.setTextAlign(align);
        paint.setTypeface(isBold ? bold : regular); paint.setStyle(Paint.Style.FILL);
        c.drawText(value == null ? "" : value, x, baseline, paint);
    }

    private static String f1(double value) { return String.format(Locale.CHINA, "%.1f", value); }
    private static String safeId(String id) {
        return id != null && id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") ? id : "session";
    }
    private static void prune(File dir) {
        File[] files = dir.listFiles(); if (files == null || files.length < 10) return;
        java.util.Arrays.sort(files, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int i = 9; i < files.length; i++) files[i].delete();
    }
}

package com.iamzz.picklewatch.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Width-bounded formatting used by the 372 x 430 square watch UI. */
public final class WatchUiFormat {
    private WatchUiFormat() {
    }

    public static String compactCount(int value) {
        int safe = Math.max(0, value);
        if (safe < 1_000) {
            return Integer.toString(safe);
        }
        if (safe < 10_000) {
            if (safe >= 9_950) return "10k";
            return String.format(Locale.US, "%.1fk", safe / 1_000.0);
        }
        if (safe < 1_000_000) {
            return Math.round(safe / 1_000.0) + "k";
        }
        if (safe < 1_000_000_000) {
            return String.format(Locale.US, "%.1fm", safe / 1_000_000.0);
        }
        return "999m+";
    }

    public static String compactDecimal(double value) {
        double safe = Double.isNaN(value) || Double.isInfinite(value)
                ? 0.0 : Math.max(0.0, value);
        if (safe < 100.0) {
            return String.format(Locale.US, "%.1f", safe);
        }
        if (safe < 1_000.0) {
            return String.format(Locale.US, "%.0f", safe);
        }
        return compactCount((int) Math.min(Integer.MAX_VALUE, Math.round(safe)));
    }

    public static String speed(double value) {
        double safe = Double.isNaN(value) || Double.isInfinite(value)
                ? 0.0 : Math.max(0.0, value);
        if (safe < 1_000.0) {
            return String.format(Locale.US, "%.0f", safe);
        }
        return compactCount((int) Math.min(Integer.MAX_VALUE, Math.round(safe)));
    }

    public static String recordingDetails(
            double maxSpeedKmh,
            int rallyCount,
            int forehandCount,
            int backhandCount,
            int otherCount) {
        return String.format(Locale.CHINA,
                "最快 %skm/h · 回合 %s\n正 %s  反 %s  其他 %s",
                speed(maxSpeedKmh),
                compactCount(rallyCount),
                compactCount(forehandCount),
                compactCount(backhandCount),
                compactCount(otherCount));
    }

    public static float metricValueTextSizeSp(String value) {
        int length = value == null ? 2 : value.length();
        if (length <= 3) return 16.0f;
        if (length == 4) return 15.0f;
        if (length == 5) return 13.0f;
        return 11.0f;
    }

    public static String systemTime(long epochMillis, TimeZone timeZone) {
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.CHINA);
        format.setTimeZone(timeZone == null ? TimeZone.getDefault() : timeZone);
        return format.format(new Date(Math.max(0L, epochMillis)));
    }
}

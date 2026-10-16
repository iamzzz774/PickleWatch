package com.iamzz.picklewatch.phone.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Pure-Java formatting used by the phone UI and unit tests. */
public final class PhoneFormatter {
    private PhoneFormatter() {
    }

    public static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = totalSeconds % 3600L / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.CHINA, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.CHINA, "%02d:%02d", minutes, seconds);
    }

    public static String formatDate(long epochMs, TimeZone timeZone) {
        SimpleDateFormat format =
                new SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA);
        format.setTimeZone(timeZone == null ? TimeZone.getDefault() : timeZone);
        return format.format(new Date(epochMs));
    }

    public static String heart(int value) {
        return value > 0 ? Integer.toString(value) : "--";
    }
}

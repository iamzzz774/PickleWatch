package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.content.SharedPreferences;

final class PhoneSettingsStore {
    static final int MIN_WEIGHT_KG = 40;
    static final int MAX_WEIGHT_KG = 150;
    static final int DEFAULT_WEIGHT_KG = 70;
    private static final String PREFS = "phone_settings";
    private static final String WEIGHT = "body_weight_kg";
    private static final String WEIGHT_UPDATED = "body_weight_updated_at";
    private static final String DAV_URL = "webdav_file_url";
    private static final String DAV_USER = "webdav_user";
    private static final String DAV_PASSWORD = "webdav_password";

    private PhoneSettingsStore() { }

    static int weight(Context context) {
        return sanitizeWeight(preferences(context).getInt(WEIGHT, DEFAULT_WEIGHT_KG));
    }

    static long weightUpdatedAt(Context context) {
        return preferences(context).getLong(WEIGHT_UPDATED, 0L);
    }

    static void saveWeight(Context context, int weight, long updatedAt) {
        preferences(context).edit().putInt(WEIGHT, sanitizeWeight(weight))
                .putLong(WEIGHT_UPDATED, Math.max(0L, updatedAt)).apply();
    }

    static String webDavUrl(Context context) { return preferences(context).getString(DAV_URL, ""); }
    static String webDavUser(Context context) { return preferences(context).getString(DAV_USER, ""); }
    static String webDavPassword(Context context) { return preferences(context).getString(DAV_PASSWORD, ""); }

    static void saveWebDav(Context context, String url, String user, String password) {
        preferences(context).edit().putString(DAV_URL, safe(url).trim())
                .putString(DAV_USER, safe(user).trim()).putString(DAV_PASSWORD, safe(password)).apply();
    }

    static int sanitizeWeight(int value) {
        return Math.max(MIN_WEIGHT_KG, Math.min(MAX_WEIGHT_KG, value));
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String safe(String value) { return value == null ? "" : value; }
}

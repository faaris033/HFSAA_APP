package com.faaris.hfsaaapplication;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** App-wide preferences: onboarding, near-me radius, theme. */
public final class AppPrefs {

    static final String PREFS_NAME = "hfsaa_app";

    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_NEAR_ME_RADIUS_MI = "near_me_radius_mi";
    private static final String KEY_THEME_MODE = "theme_mode";

    public static final int NEAR_ME_RADIUS_DEFAULT = 50;
    public static final int NEAR_ME_RADIUS_MIN = 5;
    public static final int NEAR_ME_RADIUS_MAX = 75;

    public static final String THEME_FOLLOW = "follow";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    private AppPrefs() {}

    public static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isOnboardingDone(Context context) {
        return prefs(context).getBoolean(KEY_ONBOARDING_DONE, false);
    }

    public static void setOnboardingDone(Context context) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, true).apply();
    }

    public static int getNearMeRadiusMiles(Context context) {
        int v = prefs(context).getInt(KEY_NEAR_ME_RADIUS_MI, NEAR_ME_RADIUS_DEFAULT);
        v = Math.round(v / 5f) * 5;
        return Math.max(NEAR_ME_RADIUS_MIN, Math.min(NEAR_ME_RADIUS_MAX, v));
    }

    public static void setNearMeRadiusMiles(Context context, int miles) {
        int v = Math.round(miles / 5f) * 5;
        v = Math.max(NEAR_ME_RADIUS_MIN, Math.min(NEAR_ME_RADIUS_MAX, v));
        prefs(context).edit().putInt(KEY_NEAR_ME_RADIUS_MI, v).apply();
    }

    public static int getNightMode(Context context) {
        String mode = prefs(context).getString(KEY_THEME_MODE, THEME_FOLLOW);
        if (THEME_LIGHT.equals(mode)) {
            return AppCompatDelegate.MODE_NIGHT_NO;
        }
        if (THEME_DARK.equals(mode)) {
            return AppCompatDelegate.MODE_NIGHT_YES;
        }
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    public static void setThemeMode(Context context, String mode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode).apply();
    }

    public static String getThemeModeString(Context context) {
        return prefs(context).getString(KEY_THEME_MODE, THEME_FOLLOW);
    }

    public static void applyThemeFromPrefs(Context context) {
        AppCompatDelegate.setDefaultNightMode(getNightMode(context));
    }
}

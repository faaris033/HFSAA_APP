package com.faaris.hfsaaapplication;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists per-restaurant star ratings (1–5) locally; keyed by listing identity. */
public final class RestaurantRatingStore {

    private static final String PREFS = "restaurant_ratings";

    private final SharedPreferences prefs;

    public RestaurantRatingStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public float getRating(CertifiedEntity entity) {
        return prefs.getFloat(keyFor(entity), 0f);
    }

    public void saveRating(CertifiedEntity entity, float stars) {
        String k = keyFor(entity);
        if (stars <= 0f) {
            prefs.edit().remove(k).apply();
        } else {
            prefs.edit().putFloat(k, stars).apply();
        }
    }

    private static String keyFor(CertifiedEntity entity) {
        return "r_" + EntityIdentity.stableStorageKey(entity);
    }
}

package com.faaris.hfsaaapplication;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists favorite (heart) flags locally per listing. */
public final class FavoriteStore {

    private static final String PREFS = "restaurant_favorites";

    private final SharedPreferences prefs;

    public FavoriteStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isFavorite(CertifiedEntity entity) {
        return prefs.getBoolean(keyFor(entity), false);
    }

    public void setFavorite(CertifiedEntity entity, boolean favorite) {
        String k = keyFor(entity);
        if (favorite) {
            prefs.edit().putBoolean(k, true).apply();
        } else {
            prefs.edit().remove(k).apply();
        }
    }

    private static String keyFor(CertifiedEntity entity) {
        return "f_" + EntityIdentity.stableStorageKey(entity);
    }
}

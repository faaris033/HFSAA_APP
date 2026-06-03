package com.faaris.hfsaaapplication;

import android.app.Application;

public class HfsaaApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppPrefs.applyThemeFromPrefs(this);
    }
}

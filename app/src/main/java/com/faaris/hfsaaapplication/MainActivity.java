package com.faaris.hfsaaapplication;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.tabs.TabLayout;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EntityAdapter adapter;
    private SwipeRefreshLayout swipeRefresh;
    private TextView statusText;
    private TextView lastUpdatedText;
    private TextView nearMeDriveHint;
    private SwitchMaterial nearMeSwitch;
    private AutoCompleteTextView chapterDropdown;
    private View settingsPanel;
    private TextView settingsRadiusSummary;
    private Slider settingsRadiusSlider;
    private RadioGroup themeRadioGroup;

    private float nearMeRadiusMiles = AppPrefs.NEAR_ME_RADIUS_DEFAULT;
    private double lastNearMeLat = Double.NaN;
    private double lastNearMeLng = Double.NaN;
    private int lastRestaurantTotal = 0;
    private long lastLoadSuccessMillis;
    /** True when the last {@link #loadRestaurants()} finished without throwing (list may be empty). */
    private boolean lastFetchCompletedOk;

    private final androidx.activity.result.ActivityResultLauncher<String> locationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    nearMeSwitch.setOnCheckedChangeListener(null);
                    nearMeSwitch.setChecked(true);
                    nearMeSwitch.setOnCheckedChangeListener(this::onNearMeToggled);
                } else {
                    Toast.makeText(this, R.string.location_permission_denied, Toast.LENGTH_LONG).show();
                    if (nearMeSwitch != null) {
                        nearMeSwitch.setOnCheckedChangeListener(null);
                        nearMeSwitch.setChecked(false);
                        nearMeSwitch.setOnCheckedChangeListener(this::onNearMeToggled);
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(AppPrefs.getNightMode(this));
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        nearMeRadiusMiles = AppPrefs.getNearMeRadiusMiles(this);

        swipeRefresh = findViewById(R.id.swipe_refresh);
        statusText = findViewById(R.id.status_text);
        lastUpdatedText = findViewById(R.id.last_updated_text);
        nearMeDriveHint = findViewById(R.id.near_me_drive_hint);
        nearMeSwitch = findViewById(R.id.near_me_switch);
        settingsPanel = findViewById(R.id.settings_panel);
        settingsRadiusSummary = findViewById(R.id.settings_radius_summary);
        settingsRadiusSlider = findViewById(R.id.settings_radius_slider);
        themeRadioGroup = findViewById(R.id.theme_radio_group);

        refreshNearMeLabels();

        RecyclerView recyclerView = findViewById(R.id.entities_recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new EntityAdapter(this);
        adapter.setOnListChangeListener(this::updateStatusAfterFilter);
        recyclerView.setAdapter(adapter);

        chapterDropdown = findViewById(R.id.chapter_filter_dropdown);
        chapterDropdown.setThreshold(0);
        chapterDropdown.setOnItemClickListener((parent, view, position, id) -> {
            String selected = (String) parent.getItemAtPosition(position);
            if (position == 0 || getString(R.string.filter_all_chapters).contentEquals(selected)) {
                adapter.setChapterFilter(null);
            } else {
                adapter.setChapterFilter(selected);
            }
        });

        swipeRefresh.setOnRefreshListener(this::loadRestaurants);
        swipeRefresh.setColorSchemeColors(
                ContextCompat.getColor(this, R.color.hfsaa_tab_green),
                ContextCompat.getColor(this, R.color.hfsaa_background_lime));

        nearMeSwitch.setOnCheckedChangeListener(this::onNearMeToggled);

        TabLayout mainTabs = findViewById(R.id.main_tabs);
        mainTabs.addTab(mainTabs.newTab().setText(R.string.tab_all_listings));
        mainTabs.addTab(mainTabs.newTab().setText(R.string.tab_favorites));
        mainTabs.addTab(mainTabs.newTab().setText(R.string.tab_settings));
        mainTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                applyMainTab(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });

        setupSettingsControls();

        ImageButton supportButton = findViewById(R.id.support_button);
        supportButton.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, SupportActivity.class)));

        ImageButton aboutButton = findViewById(R.id.about_button);
        aboutButton.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, AboutActivity.class)));

        EditText searchInput = findViewById(R.id.search_input);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.filter(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        updateLastUpdatedLabel();
        maybeShowOnboarding();
        loadRestaurants();
    }

    private void setupSettingsControls() {
        settingsRadiusSlider.setValueFrom(AppPrefs.NEAR_ME_RADIUS_MIN);
        settingsRadiusSlider.setValueTo(AppPrefs.NEAR_ME_RADIUS_MAX);
        settingsRadiusSlider.setStepSize(5f);
        settingsRadiusSlider.setValue(nearMeRadiusMiles);
        settingsRadiusSlider.addOnChangeListener(
                (slider, value, fromUser) -> {
                    if (!fromUser) {
                        return;
                    }
                    int mi = Math.round(value);
                    AppPrefs.setNearMeRadiusMiles(this, mi);
                    nearMeRadiusMiles = mi;
                    refreshNearMeLabels();
                    reapplyNearMeIfOn();
                    updateStatusAfterFilter();
                });

        String theme = AppPrefs.getThemeModeString(this);
        int checkId = R.id.theme_radio_system;
        if (AppPrefs.THEME_LIGHT.equals(theme)) {
            checkId = R.id.theme_radio_light;
        } else if (AppPrefs.THEME_DARK.equals(theme)) {
            checkId = R.id.theme_radio_dark;
        }
        themeRadioGroup.check(checkId);
        themeRadioGroup.setOnCheckedChangeListener(
                (group, checkedId) -> {
                    if (checkedId == View.NO_ID) {
                        return;
                    }
                    String mode = AppPrefs.THEME_FOLLOW;
                    if (checkedId == R.id.theme_radio_light) {
                        mode = AppPrefs.THEME_LIGHT;
                    } else if (checkedId == R.id.theme_radio_dark) {
                        mode = AppPrefs.THEME_DARK;
                    }
                    if (mode.equals(AppPrefs.getThemeModeString(MainActivity.this))) {
                        return;
                    }
                    AppPrefs.setThemeMode(MainActivity.this, mode);
                    AppCompatDelegate.setDefaultNightMode(AppPrefs.getNightMode(MainActivity.this));
                    recreate();
                });
    }

    private void applyMainTab(int position) {
        boolean settings = position == 2;
        settingsPanel.setVisibility(settings ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(settings ? View.GONE : View.VISIBLE);
        adapter.setFavoritesOnly(position == 1);
    }

    private void refreshNearMeLabels() {
        int mi = Math.round(nearMeRadiusMiles);
        nearMeSwitch.setText(getString(R.string.near_me_label, mi));
        nearMeDriveHint.setText(getString(R.string.near_me_drive_hint, mi));
        settingsRadiusSummary.setText(getString(R.string.settings_near_me_summary, mi));
    }

    private void reapplyNearMeIfOn() {
        if (nearMeSwitch.isChecked() && !Double.isNaN(lastNearMeLat)) {
            adapter.setNearMeSort(true, lastNearMeLat, lastNearMeLng, nearMeRadiusMiles);
        }
    }

    private void maybeShowOnboarding() {
        if (AppPrefs.isOnboardingDone(this)) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.onboarding_title)
                .setMessage(R.string.onboarding_message)
                .setPositiveButton(R.string.onboarding_got_it, (d, w) -> AppPrefs.setOnboardingDone(MainActivity.this))
                .setCancelable(false)
                .show();
    }

    private void updateLastUpdatedLabel() {
        if (lastLoadSuccessMillis <= 0) {
            lastUpdatedText.setText(R.string.last_updated_never);
            return;
        }
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault());
        lastUpdatedText.setText(getString(R.string.last_updated, df.format(new Date(lastLoadSuccessMillis))));
    }

    private void updateStatusAfterFilter() {
        if (swipeRefresh.isRefreshing()) {
            return;
        }
        int shown = adapter.getFilteredCount();
        if (lastRestaurantTotal == 0) {
            if (!lastFetchCompletedOk) {
                statusText.setText(R.string.status_error);
            } else {
                statusText.setText(getString(R.string.status_loaded, shown));
            }
            return;
        }
        if (adapter.isFavoritesOnly() && shown == 0) {
            boolean narrowed =
                    !adapter.getLastQuery().trim().isEmpty()
                            || adapter.hasChapterFilter()
                            || nearMeSwitch.isChecked();
            statusText.setText(
                    narrowed ? R.string.status_favorites_none_match : R.string.status_favorites_empty);
            return;
        }
        if (nearMeSwitch.isChecked()) {
            int r = Math.round(nearMeRadiusMiles);
            if (shown == 0) {
                statusText.setText(getString(R.string.status_near_me_empty, r));
            } else {
                statusText.setText(getString(R.string.status_near_me_showing, shown, r));
            }
            return;
        }
        boolean narrowed =
                !adapter.getLastQuery().trim().isEmpty() || adapter.hasChapterFilter();
        if (narrowed && lastRestaurantTotal > 0) {
            statusText.setText(getString(R.string.status_loaded_filtered, shown, lastRestaurantTotal));
        } else {
            statusText.setText(getString(R.string.status_loaded, shown));
        }
    }

    private void onNearMeToggled(@NonNull CompoundButton button, boolean isChecked) {
        if (!isChecked) {
            adapter.setNearMeSort(false, Double.NaN, Double.NaN, nearMeRadiusMiles);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            nearMeSwitch.setOnCheckedChangeListener(null);
            nearMeSwitch.setChecked(false);
            nearMeSwitch.setOnCheckedChangeListener(this::onNearMeToggled);
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION);
            return;
        }
        fetchLocationAndApplyNearMe();
    }

    private void fetchLocationAndApplyNearMe() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        FusedLocationProviderClient fused = LocationServices.getFusedLocationProviderClient(this);
        CancellationTokenSource cts = new CancellationTokenSource();
        fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.getToken())
                .addOnSuccessListener(this, location -> {
                    if (location != null) {
                        lastNearMeLat = location.getLatitude();
                        lastNearMeLng = location.getLongitude();
                        adapter.setNearMeSort(
                                true, lastNearMeLat, lastNearMeLng, nearMeRadiusMiles);
                    } else {
                        fused.getLastLocation().addOnSuccessListener(this, last -> {
                            if (last != null) {
                                lastNearMeLat = last.getLatitude();
                                lastNearMeLng = last.getLongitude();
                                adapter.setNearMeSort(
                                        true, lastNearMeLat, lastNearMeLng, nearMeRadiusMiles);
                            } else {
                                Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_LONG).show();
                                resetNearMeSwitch();
                            }
                        });
                    }
                })
                .addOnFailureListener(e -> {
                    Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_LONG).show();
                    resetNearMeSwitch();
                });
    }

    private void resetNearMeSwitch() {
        nearMeSwitch.setOnCheckedChangeListener(null);
        nearMeSwitch.setChecked(false);
        nearMeSwitch.setOnCheckedChangeListener(this::onNearMeToggled);
    }

    private void loadRestaurants() {
        swipeRefresh.setRefreshing(true);
        statusText.setText(R.string.status_loading);

        Context appCtx = getApplicationContext();
        executor.execute(() -> {
            try {
                List<CertifiedEntity> fetched = HfsaaRestaurantRepository.fetchAllRestaurants();
                List<CertifiedEntity> restaurants =
                        CoordinateFill.fillMissingCoordinates(appCtx, fetched);
                mainHandler.post(() -> applyLoaded(restaurants, null));
            } catch (Exception e) {
                mainHandler.post(() -> applyLoaded(null, e));
            }
        });
    }

    private void applyLoaded(List<CertifiedEntity> restaurants, Exception error) {
        swipeRefresh.setRefreshing(false);
        lastRestaurantTotal = restaurants != null ? restaurants.size() : 0;
        lastFetchCompletedOk = restaurants != null;
        if (restaurants != null) {
            lastLoadSuccessMillis = System.currentTimeMillis();
            updateLastUpdatedLabel();
            adapter.replaceData(restaurants);
            populateChapterDropdown(restaurants);
        } else {
            adapter.replaceData(null);
            populateChapterDropdown(Collections.emptyList());
            if (error != null) {
                Toast.makeText(this, R.string.status_error, Toast.LENGTH_LONG).show();
            }
        }
        updateStatusAfterFilter();
    }

    private void populateChapterDropdown(List<CertifiedEntity> restaurants) {
        TreeSet<String> chapters = new TreeSet<>();
        chapters.addAll(HfsaaRestaurantRepository.getLastDiscoveredChapterLabels());
        for (CertifiedEntity e : restaurants) {
            String label = e.getAreaLabel();
            if (label != null && !label.trim().isEmpty()) {
                chapters.add(label.trim());
            }
        }
        List<String> items = new ArrayList<>();
        items.add(getString(R.string.filter_all_chapters));
        items.addAll(chapters);
        ArrayAdapter<String> spinnerAdapter =
                new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, items);
        chapterDropdown.setAdapter(spinnerAdapter);
        chapterDropdown.setText(items.get(0), false);
        adapter.setChapterFilter(null);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}

# HFSAA Application

Native Android client for browsing HFSAA-certified restaurant listings. The app ingests public chapter pages from [hfsaa.org](https://www.hfsaa.org), normalizes location data client-side, and exposes search, filtering, favorites, and optional proximity sorting in a single-module Material 3 UI.

## Architecture

| Layer | Responsibility |
|--------|----------------|
| **UI** | `MainActivity` (tabs, filters, settings), `AboutActivity`, `SupportActivity`; XML layouts + Material components |
| **Presentation logic** | `EntityAdapter` (filtering, near-me sort, favorites, list actions) |
| **Data acquisition** | `HfsaaRestaurantRepository` — HTTP fetch + HTML/JSON parsing (Jsoup, Elfsight widget JSON, Squarespace list blocks) |
| **Enrichment** | `CoordinateFill` — `Geocoder` with Nominatim fallback for rows missing lat/lng |
| **Persistence** | `SharedPreferences` via `AppPrefs`, `FavoriteStore`, `RestaurantRatingStore`; stable keys from `EntityIdentity` (MD5 of details URL) |
| **Domain** | `CertifiedEntity` — immutable row model (name, chapter, address, maps URL, optional phone, coordinates, state) |

No backend service: all network I/O runs on a background `ExecutorService` in `MainActivity`; results are applied on the main thread.

## Data pipeline

1. Discover chapter URLs from the national restaurants index page.
2. For each chapter, parse either:
   - **Elfsight** store-locator JSON embedded in the page, or
   - **Squarespace** `li.list-item` blocks when no widget is present.
3. Deduplicate by `(chapter, name, address)`; prefer Elfsight rows on collision.
4. Geocode entries without coordinates (rate-limited external lookup).
5. Replace in-memory list in `EntityAdapter`; chapter dropdown rebuilt from discovered labels.

Parsing is defensive (empty lists on malformed JSON/HTML). Restaurant-only filtering excludes butcher/market categories where configured in the repository.

## Features (implementation notes)

- **Search** — case-insensitive substring over name, chapter label, and address (`EntityAdapter#filter`).
- **Chapter filter** — exact match on `CertifiedEntity#getAreaLabel()` after normalization.
- **Near me** — `FusedLocationProviderClient`; haversine distance via `DistanceUtils`; radius from `AppPrefs` (5–75 mi, step 5). Requires `ACCESS_FINE_LOCATION`.
- **Favorites / ratings** — local-only; not synced across devices.
- **List actions** — `ACTION_DIAL` when phone or `tel:` link exists; `ACTION_VIEW` for http(s) details URL; clipboard copy for address.
- **Theme** — `AppCompatDelegate` night mode (system / light / dark) applied in `HfsaaApplication` and settings tab.
- **Refresh** — `SwipeRefreshLayout` triggers full re-fetch; timestamp shown after successful load.

## Tech stack

- **Language:** Java 11  
- **Min SDK:** 24 · **Target SDK:** 36  
- **UI:** AndroidX, Material 3, ConstraintLayout, RecyclerView, SplashScreen API  
- **Location:** Play Services Location  
- **HTTP / parse:** Jsoup  
- **Build:** Gradle (Kotlin DSL version catalog in `gradle/libs.versions.toml`), AGP 9.x  

## Project layout

```
app/src/main/java/com/faaris/hfsaaapplication/
  MainActivity.java          # shell, tabs, load orchestration
  HfsaaRestaurantRepository.java
  EntityAdapter.java
  CertifiedEntity.java
  CoordinateFill.java
  AppPrefs.java
  ...
app/src/main/res/            # layouts, themes, drawables
```

## Build and run

Requirements: Android Studio (or JDK 11+ and Android SDK), with `local.properties` pointing at your SDK (not committed).

```bash
# Windows
.\gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

Install the debug APK from `app/build/outputs/apk/debug/` or run from Android Studio on an emulator/device.

## Permissions

| Permission | Use |
|------------|-----|
| `INTERNET` | Fetch hfsaa.org chapter pages and geocoding fallback |
| `ACCESS_FINE_LOCATION` | Near me sorting only (runtime prompt) |

## Limitations

- Listing data quality depends on upstream HTML/JSON structure; scraper breakage is possible without code changes.
- Geocoding and Nominatim are best-effort; some addresses may lack coordinates and be omitted from near-me results.
- No offline cache of the full catalog beyond the in-memory session state after last successful fetch.
- iOS is not supported (Android-only codebase).

## License

Add a license file if you intend to open-source or share the repository publicly.

package com.faaris.hfsaaapplication;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fills missing lat/lng for chapter listings parsed from Squarespace (no Elfsight coordinates).
 * Uses Android {@link Geocoder} first, then OpenStreetMap Nominatim as a fallback (rate-limited).
 */
final class CoordinateFill {

    private static final String NOMINATIM_ENDPOINT =
            "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=";
    /** OSM fair-use: avoid hammering the public endpoint. */
    private static final int NOMINATIM_DELAY_MS = 1100;
    private static final int MAX_NOMINATIM_LOOKUPS = 80;
    private static final int GEOCODE_TIMEOUT_MS = 18_000;

    private static final String HTTP_USER_AGENT =
            "Mozilla/5.0 (compatible; HFSAA-Android/1.0; +https://www.hfsaa.org/)";

    private CoordinateFill() {}

    static List<CertifiedEntity> fillMissingCoordinates(Context context, List<CertifiedEntity> input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        Geocoder geocoder = null;
        if (Geocoder.isPresent()) {
            geocoder = new Geocoder(context.getApplicationContext(), Locale.US);
        }
        List<CertifiedEntity> out = new ArrayList<>(input.size());
        int nominatimUsed = 0;
        for (CertifiedEntity e : input) {
            if (e.hasCoordinates()) {
                out.add(e);
                continue;
            }

            String queryPrimary = buildPrimaryAddressQuery(e);
            String queryFallback = buildFallbackLocationQuery(e);

            double lat = Double.NaN;
            double lng = Double.NaN;

            if (geocoder != null) {
                double[] ll = tryGeocoder(geocoder, queryPrimary);
                if (ll == null) {
                    ll = tryGeocoder(geocoder, queryFallback);
                }
                if (ll != null) {
                    lat = ll[0];
                    lng = ll[1];
                }
            }

            if ((Double.isNaN(lat) || Double.isNaN(lng))
                    && nominatimUsed < MAX_NOMINATIM_LOOKUPS) {
                double[] ll = null;
                if (!queryPrimary.isEmpty()) {
                    try {
                        Thread.sleep(NOMINATIM_DELAY_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        out.add(e);
                        continue;
                    }
                    ll = geocodeNominatim(queryPrimary);
                    nominatimUsed++;
                }
                if (ll == null && !queryFallback.isEmpty()
                        && !queryFallback.equals(queryPrimary)
                        && nominatimUsed < MAX_NOMINATIM_LOOKUPS) {
                    try {
                        Thread.sleep(NOMINATIM_DELAY_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        out.add(e);
                        continue;
                    }
                    ll = geocodeNominatim(queryFallback);
                    nominatimUsed++;
                }
                if (ll != null) {
                    lat = ll[0];
                    lng = ll[1];
                }
            }

            if (!Double.isNaN(lat) && !Double.isNaN(lng)) {
                out.add(e.withCoordinates(lat, lng));
            } else {
                out.add(e);
            }
        }
        return out;
    }

    private static String buildPrimaryAddressQuery(CertifiedEntity e) {
        String a = e.getAddress();
        return a == null ? "" : a.trim();
    }

    private static String buildFallbackLocationQuery(CertifiedEntity e) {
        String name = e.getName() == null ? "" : e.getName().trim();
        String area = e.getAreaLabel() == null ? "" : e.getAreaLabel().trim();
        String state = e.getStateCode();
        StringBuilder sb = new StringBuilder();
        if (!name.isEmpty()) {
            sb.append(name);
        }
        if (!area.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(area);
        }
        if (state != null && !state.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(state);
        }
        if (sb.length() == 0) {
            return "";
        }
        sb.append(", USA");
        return sb.toString();
    }

    @SuppressWarnings("deprecation")
    private static double[] tryGeocoder(Geocoder geocoder, String query) {
        if (query == null || query.trim().isEmpty()) {
            return null;
        }
        try {
            List<Address> results = geocoder.getFromLocationName(query.trim(), 1);
            if (results == null || results.isEmpty()) {
                return null;
            }
            Address a = results.get(0);
            if (a.hasLatitude() && a.hasLongitude()) {
                return new double[]{a.getLatitude(), a.getLongitude()};
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static double[] geocodeNominatim(String query) {
        if (query == null || query.trim().isEmpty()) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            String urlStr =
                    NOMINATIM_ENDPOINT + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(GEOCODE_TIMEOUT_MS);
            conn.setReadTimeout(GEOCODE_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", HTTP_USER_AGENT);
            conn.setRequestProperty("Accept-Language", "en-US");
            int code = conn.getResponseCode();
            if (code != 200) {
                return null;
            }
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    body.append(line);
                }
            }
            JSONArray arr = new JSONArray(body.toString());
            if (arr.length() == 0) {
                return null;
            }
            JSONObject o = arr.getJSONObject(0);
            double lat = Double.parseDouble(o.getString("lat"));
            double lon = Double.parseDouble(o.getString("lon"));
            return new double[]{lat, lon};
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}

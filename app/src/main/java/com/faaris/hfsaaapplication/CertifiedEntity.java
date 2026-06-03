package com.faaris.hfsaaapplication;

import android.content.Intent;
import android.net.Uri;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** One HFSAA-certified physical location (restaurant, butcher, market, etc.). */
public class CertifiedEntity {

    private static final String GOOGLE_MAPS_APP_ID = "com.google.android.apps.maps";

    private final String name;
    private final String areaLabel;
    private final String address;
    private final String category;
    private final String detailsUrl;
    private final double latitude;
    private final double longitude;
    /** US state abbreviation when parsed from address; null if unknown. */
    private final String stateCode;
    /** Optional phone for dialing; may include formatting characters. */
    private final String phone;

    public CertifiedEntity(
            String name,
            String areaLabel,
            String address,
            String category,
            String detailsUrl,
            double latitude,
            double longitude,
            String stateCode,
            String phone) {
        this.name = name;
        this.areaLabel = areaLabel;
        this.address = address;
        this.category = category;
        this.detailsUrl = detailsUrl;
        this.latitude = latitude;
        this.longitude = longitude;
        this.stateCode = stateCode;
        this.phone = phone;
    }

    public String getName() {
        return name;
    }

    public String getAreaLabel() {
        return areaLabel;
    }

    public String getAddress() {
        return address;
    }

    public String getCategory() {
        return category;
    }

    public String getDetailsUrl() {
        return detailsUrl;
    }

    /** Two-letter US state code or null. */
    public String getStateCode() {
        return stateCode;
    }

    /** Raw phone string from listings, or null if unknown. */
    public String getPhone() {
        return phone;
    }

    public boolean hasPhone() {
        return phone != null && !phone.trim().isEmpty();
    }

    /** Listing page URL suitable for opening in a browser. */
    public boolean hasWebsiteUrl() {
        if (detailsUrl == null || detailsUrl.trim().isEmpty()) {
            return false;
        }
        String u = detailsUrl.trim();
        return u.startsWith("http://") || u.startsWith("https://");
    }

    public boolean hasCoordinates() {
        return !Double.isNaN(latitude) && !Double.isNaN(longitude);
    }

    /**
     * URI for opening this place in Google Maps when the user taps the listing.
     * Uses coordinates or street address when possible; otherwise falls back to the scraped link.
     */
    public Uri resolveGoogleMapsUri() {
        if (hasCoordinates()) {
            return Uri.parse("https://www.google.com/maps/search/?api=1&query="
                    + latitude + "," + longitude);
        }
        if (address != null && !address.trim().isEmpty()) {
            String q = URLEncoder.encode(address.trim(), StandardCharsets.UTF_8);
            return Uri.parse("https://www.google.com/maps/search/?api=1&query=" + q);
        }
        if (detailsUrl != null && !detailsUrl.trim().isEmpty()) {
            return Uri.parse(detailsUrl);
        }
        String label = name == null ? "" : name.trim();
        String area = areaLabel == null ? "" : areaLabel.trim();
        String guess = label + (area.isEmpty() ? "" : ", " + area) + ", USA";
        String q = URLEncoder.encode(guess.trim(), StandardCharsets.UTF_8);
        return Uri.parse("https://www.google.com/maps/search/?api=1&query=" + q);
    }

    /**
     * Intent targeted at the Google Maps app only (avoids “Open with…” browser/maps chooser).
     * Callers should fall back to {@link #resolveGoogleMapsUri()} if nothing resolves.
     */
    Intent buildGoogleMapsAppIntent() {
        Intent intent = new Intent(Intent.ACTION_VIEW, primaryUriForMapsApp());
        intent.setPackage(GOOGLE_MAPS_APP_ID);
        return intent;
    }

    /**
     * Prefer {@code geo:} URIs so only the Maps app matches; otherwise https Maps URLs still work
     * when {@link Intent#setPackage(String)} is set.
     */
    private Uri primaryUriForMapsApp() {
        if (hasCoordinates()) {
            return Uri.parse("geo:" + latitude + "," + longitude + "?q="
                    + Uri.encode(latitude + "," + longitude));
        }
        if (address != null && !address.trim().isEmpty()) {
            return Uri.parse("geo:0,0?q=" + Uri.encode(address.trim()));
        }
        return resolveGoogleMapsUri();
    }

    /** Same listing with resolved coordinates (for geocoding Squarespace-only rows). */
    public CertifiedEntity withCoordinates(double lat, double lng) {
        return new CertifiedEntity(name, areaLabel, address, category, detailsUrl, lat, lng, stateCode, phone);
    }

    public double distanceMilesTo(double userLat, double userLon) {
        if (!hasCoordinates()) {
            return Double.NaN;
        }
        return DistanceUtils.haversineMiles(latitude, longitude, userLat, userLon);
    }
}

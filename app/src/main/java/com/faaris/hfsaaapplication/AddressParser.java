package com.faaris.hfsaaapplication;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Best-effort US state extraction from a single-line mailing address. */
public final class AddressParser {

    private static final Pattern COMMA_STATE_ZIP =
            Pattern.compile(",\\s*([A-Za-z]{2})\\s+(?:\\d{5})(?:-\\d{4})?(?:\\s*,?\\s*USA)?\\s*$");
    private static final Pattern CITY_STATE_ZIP =
            Pattern.compile("\\b([A-Za-z]{2})\\s+(?:\\d{5})(?:-\\d{4})?\\b");
    /** e.g. "Springfield, VA" without ZIP */
    private static final Pattern COMMA_STATE_TAIL =
            Pattern.compile(",\\s*([A-Za-z]{2})\\s*$");

    private static final Set<String> US_DC = Set.of(
            "AL", "AK", "AZ", "AR", "CA", "CO", "CT", "DE", "FL", "GA",
            "HI", "ID", "IL", "IN", "IA", "KS", "KY", "LA", "ME", "MD",
            "MA", "MI", "MN", "MS", "MO", "MT", "NE", "NV", "NH", "NJ",
            "NM", "NY", "NC", "ND", "OH", "OK", "OR", "PA", "RI", "SC",
            "SD", "TN", "TX", "UT", "VT", "VA", "WA", "WV", "WI", "WY",
            "DC", "PR");

    private AddressParser() {}

    /** Two-letter state code, or null if not detected. */
    public static String extractUsStateCode(String address) {
        if (address == null || address.trim().isEmpty()) {
            return null;
        }
        String line = address.trim();
        Matcher m = COMMA_STATE_ZIP.matcher(line);
        if (m.find()) {
            return normalizeState(m.group(1));
        }
        m = CITY_STATE_ZIP.matcher(line);
        String last = null;
        while (m.find()) {
            last = normalizeState(m.group(1));
        }
        if (last != null) {
            return last;
        }
        m = COMMA_STATE_TAIL.matcher(line);
        if (m.find()) {
            return normalizeState(m.group(1));
        }
        return null;
    }

    private static String normalizeState(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.toUpperCase(Locale.US);
        return US_DC.contains(code) ? code : null;
    }
}

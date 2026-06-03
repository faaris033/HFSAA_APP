package com.faaris.hfsaaapplication;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import android.net.Uri;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads chapter city pages from hfsaa.org, reads Elfsight Store Locator widget data,
 * and returns restaurant rows (excludes butcher-only and typical market/grocery listings).
 */
public final class HfsaaRestaurantRepository {

    private static final String BASE = "https://www.hfsaa.org";
    private static final String CHAPTERS = BASE + "/chapters";
    /** Browser-like UA so Squarespace serves full HTML (list blocks), not a minimal shell. */
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Safari/537.36 HFSAA-Android/1.0";
    private static final int TIMEOUT_MS = 45_000;

    private static final Pattern ELFSIGHT_WIDGET = Pattern.compile(
            "elfsight-app-([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> SKIP_SLUGS = Set.of(
            "",
            "cart",
            "certified-entities",
            "about",
            "resources",
            "articles",
            "donate",
            "faqs",
            "contact",
            "apply",
            "chapters");

    /** Display label for listings (restaurants, butchers, markets — not packaged products). */
    private static final String CATEGORY_CERTIFIED_LOCATION = "Certified location";

    /** When an address has no parseable state, infer from HFSAA chapter slug (dropdown + filters). */
    private static final Map<String, String> CHAPTER_SLUG_TO_STATE = buildChapterSlugToStateMap();

    private static Map<String, String> buildChapterSlugToStateMap() {
        Map<String, String> m = new HashMap<>();
        m.put("virginia", "VA");
        m.put("maryland", "MD");
        m.put("pennsylvania", "PA");
        m.put("newyork", "NY");
        m.put("orlando", "FL");
        m.put("miami", "FL");
        m.put("tampabay", "FL");
        m.put("dallas", "TX");
        m.put("detroit", "MI");
        m.put("cleveland", "OH");
        m.put("columbus", "OH");
        m.put("chicago", "IL");
        m.put("milwaukee", "WI");
        m.put("losangeles", "CA");
        m.put("sandiego", "CA");
        m.put("sacramento", "CA");
        m.put("bayarea", "CA");
        m.put("seattle", "WA");
        m.put("stl", "MO");
        return Collections.unmodifiableMap(m);
    }

    private HfsaaRestaurantRepository() {}

    /**
     * Labels from the last successful {@link #discoverCitySlugs()} inside {@link #fetchAllRestaurants()}.
     * Used so the chapter dropdown lists every HFSAA region even if a chapter returned zero rows (e.g. parse timeout).
     */
    private static volatile List<String> lastDiscoveredChapterLabels = Collections.emptyList();

    /** Sorted chapter/region names from hfsaa.org/chapters (may be empty before first successful fetch). */
    public static List<String> getLastDiscoveredChapterLabels() {
        return lastDiscoveredChapterLabels;
    }

    public static List<CertifiedEntity> fetchAllRestaurants() throws IOException {
        Map<String, String> slugToLabel = discoverCitySlugs();
        TreeSet<String> sortedLabels = new TreeSet<>();
        for (String label : slugToLabel.values()) {
            if (label != null && !label.trim().isEmpty()) {
                sortedLabels.add(label.trim());
            }
        }
        lastDiscoveredChapterLabels = Collections.unmodifiableList(new ArrayList<>(sortedLabels));
        if (slugToLabel.isEmpty()) {
            return Collections.emptyList();
        }

        int cities = slugToLabel.size();
        int threads = Math.min(12, Math.max(2, cities));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<List<CertifiedEntity>>> futures = new ArrayList<>(cities);

        try {
            for (Map.Entry<String, String> e : slugToLabel.entrySet()) {
                final String slug = e.getKey();
                final String areaLabel = e.getValue();
                futures.add(pool.submit(() -> {
                    try {
                        return fetchRestaurantsForCity(slug, areaLabel);
                    } catch (IOException ex) {
                        return Collections.emptyList();
                    }
                }));
            }

            List<CertifiedEntity> out = new ArrayList<>();
            for (Future<List<CertifiedEntity>> future : futures) {
                try {
                    out.addAll(future.get(180, TimeUnit.SECONDS));
                } catch (Exception ignored) {
                    // Skip cities that time out or fail; keep results from others.
                }
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Discover (/slug, display label) pairs from the chapters hub. */
    static Map<String, String> discoverCitySlugs() throws IOException {
        Document doc = Jsoup.connect(CHAPTERS)
                .userAgent(USER_AGENT)
                .timeout(TIMEOUT_MS)
                .header("Accept-Language", "en-US")
                .referrer(BASE + "/")
                .get();

        Map<String, String> slugToLabel = new LinkedHashMap<>();
        Elements links = doc.select("a[href]");
        for (Element a : links) {
            String href = a.attr("href");
            if (href == null || href.isEmpty()) {
                continue;
            }
            String slug = null;
            if (href.startsWith("/")) {
                String path = href.substring(1);
                if (!path.contains("/")) {
                    slug = path.toLowerCase(Locale.US);
                }
            } else if (href.startsWith("http://www.hfsaa.org/")
                    || href.startsWith("https://www.hfsaa.org/")
                    || href.startsWith("http://hfsaa.org/")
                    || href.startsWith("https://hfsaa.org/")) {
                int idx = href.indexOf(".org/");
                if (idx >= 0) {
                    String rest = href.substring(idx + 5);
                    int q = rest.indexOf('?');
                    if (q >= 0) {
                        rest = rest.substring(0, q);
                    }
                    rest = rest.replaceFirst("/+$", "");
                    if (!rest.contains("/")) {
                        slug = rest.toLowerCase(Locale.US);
                    }
                }
            }
            if (slug == null || SKIP_SLUGS.contains(slug)) {
                continue;
            }
            String label = a.text().trim();
            if (label.isEmpty()) {
                continue;
            }
            slugToLabel.putIfAbsent(slug, label);
        }
        return slugToLabel;
    }

    static List<CertifiedEntity> fetchRestaurantsForCity(String slug, String areaLabel) throws IOException {
        String pageUrl = BASE + "/" + slug;
        Document doc = fetchChapterDocument(pageUrl);

        String html = doc.outerHtml();
        List<CertifiedEntity> fromElf = new ArrayList<>();
        Matcher m = ELFSIGHT_WIDGET.matcher(html);
        if (m.find()) {
            String widgetId = m.group(1);
            String json = Jsoup.connect("https://apps.elfsight.com/p/boot/e/?w=" + widgetId)
                    .userAgent(USER_AGENT)
                    .timeout(TIMEOUT_MS)
                    .header("Accept-Language", "en-US")
                    .referrer(pageUrl)
                    .ignoreContentType(true)
                    .execute()
                    .body();
            fromElf.addAll(parseElfsightLocations(json, widgetId, areaLabel, pageUrl, slug));
        }
        List<CertifiedEntity> fromSq = parseSquarespaceRestaurantList(doc, areaLabel, pageUrl, slug);
        // Many chapters use Squarespace list blocks (e.g. Seattle/WA) while others use Elfsight only.
        // Merge both when present so we never drop manually curated lists behind a partial widget result.
        return mergeDedupeRestaurants(fromElf, fromSq);
    }

    private static Document fetchChapterDocument(String pageUrl) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return Jsoup.connect(pageUrl)
                        .userAgent(USER_AGENT)
                        .timeout(TIMEOUT_MS)
                        .header("Accept-Language", "en-US")
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .referrer(BASE + "/chapters")
                        .followRedirects(true)
                        .get();
            } catch (IOException e) {
                last = e;
                if (attempt == 0) {
                    try {
                        Thread.sleep(450);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException(ie);
                    }
                }
            }
        }
        throw last != null ? last : new IOException("fetch failed");
    }

    /** Prefer Elfsight row when duplicate; keeps Squarespace-only rows (typical for WA / Virginia-style pages). */
    private static List<CertifiedEntity> mergeDedupeRestaurants(
            List<CertifiedEntity> fromElfsight, List<CertifiedEntity> fromSquarespace) {
        LinkedHashMap<String, CertifiedEntity> byKey = new LinkedHashMap<>();
        for (CertifiedEntity e : fromElfsight) {
            byKey.put(dedupRestaurantKey(e), e);
        }
        for (CertifiedEntity e : fromSquarespace) {
            byKey.putIfAbsent(dedupRestaurantKey(e), e);
        }
        return new ArrayList<>(byKey.values());
    }

    private static String dedupRestaurantKey(CertifiedEntity e) {
        String ch = e.getAreaLabel() == null ? "" : e.getAreaLabel().trim().toLowerCase(Locale.US);
        String n = e.getName() == null ? "" : e.getName().trim().toLowerCase(Locale.US);
        String a = e.getAddress() == null ? "" : e.getAddress().trim().toLowerCase(Locale.US);
        return ch + "|" + n + "|" + a;
    }

    static List<CertifiedEntity> parseElfsightLocations(
            String json, String widgetId, String areaLabel, String fallbackUrl, String chapterSlug) {
        List<CertifiedEntity> list = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject widget = root.getJSONObject("data")
                    .getJSONObject("widgets")
                    .getJSONObject(widgetId);
            JSONObject settings = widget.getJSONObject("data").getJSONObject("settings");
            JSONArray locations = settings.getJSONArray("locations");
            for (int i = 0; i < locations.length(); i++) {
                JSONObject loc = locations.getJSONObject(i);
                JSONObject place = loc.optJSONObject("place");
                if (place == null) {
                    continue;
                }
                String name = firstNonEmpty(loc.optString("name", ""), place.optString("name", ""));
                name = name.trim();
                if (name.isEmpty()) {
                    continue;
                }
                String address = firstNonEmpty(loc.optString("address", ""), place.optString("address", ""));
                address = address == null ? "" : address.trim();
                String mapsUrl = buildMapsUrl(place, address);
                if (mapsUrl == null) {
                    mapsUrl = fallbackUrl;
                }
                double lat = Double.NaN;
                double lng = Double.NaN;
                JSONObject coords = place.optJSONObject("coordinates");
                if (coords != null) {
                    lat = coords.optDouble("lat", Double.NaN);
                    lng = coords.optDouble("lng", Double.NaN);
                }
                String stateCode = AddressParser.extractUsStateCode(address);
                if (stateCode == null) {
                    stateCode = inferStateFromChapterSlug(chapterSlug);
                }
                String phone = phoneFromElfsight(loc, place);
                list.add(new CertifiedEntity(
                        name, areaLabel, address, CATEGORY_CERTIFIED_LOCATION, mapsUrl, lat, lng, stateCode, phone));
            }
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
        return list;
    }

    static String inferStateFromChapterSlug(String slug) {
        if (slug == null) {
            return null;
        }
        return CHAPTER_SLUG_TO_STATE.get(slug.toLowerCase(Locale.US));
    }

    /**
     * Some chapter pages use Squarespace list blocks instead of an Elfsight embed (e.g. Virginia).
     */
    static List<CertifiedEntity> parseSquarespaceRestaurantList(
            Document doc, String areaLabel, String fallbackUrl, String chapterSlug) {
        List<CertifiedEntity> list = new ArrayList<>();
        String inferredState = inferStateFromChapterSlug(chapterSlug);
        Elements items = doc.select("li.list-item");
        if (items.isEmpty()) {
            items = doc.select(".user-items-list li.list-item, section.user-items-list li.list-item");
        }
        for (Element li : items) {
            Element titleEl = li.selectFirst("h2.list-item-content__title, h3.list-item-content__title, .list-item-content__title");
            if (titleEl == null) {
                continue;
            }
            String name = titleEl.text().trim();
            if (name.isEmpty()) {
                continue;
            }
            Element desc = li.selectFirst(".list-item-content__description");
            String address = "";
            String mapsUrl = fallbackUrl;
            if (desc != null) {
                for (Element a : desc.select("p a[href]")) {
                    String t = normalizeListAnchorText(a.text());
                    if (t.matches(".*,\\s*[A-Za-z]{2}\\s+\\d{5}.*") || (t.contains(",") && t.matches(".*\\d{5}.*"))) {
                        address = t;
                        String href = a.attr("href");
                        if (href != null && href.startsWith("http")) {
                            mapsUrl = href;
                        }
                        break;
                    }
                }
                if (address.isEmpty()) {
                    for (Element a : desc.select("a[href]")) {
                        String t = normalizeListAnchorText(a.text());
                        if (t.matches(".*\\b\\d{5}(-\\d{4})?\\b.*")) {
                            address = t;
                            String href = a.attr("href");
                            if (href != null && href.startsWith("http")) {
                                mapsUrl = href;
                            }
                            break;
                        }
                    }
                }
                if (address.isEmpty()) {
                    Element p = desc.selectFirst("p");
                    if (p != null) {
                        address = normalizeListAnchorText(p.text());
                    }
                }
            }
            String stateCode = AddressParser.extractUsStateCode(address);
            if (stateCode == null) {
                stateCode = inferredState;
            }
            String phone = extractPhoneFromSquarespaceDesc(desc);
            list.add(new CertifiedEntity(
                    name, areaLabel, address, CATEGORY_CERTIFIED_LOCATION, mapsUrl,
                    Double.NaN, Double.NaN, stateCode, phone));
        }
        return list;
    }

    private static String phoneFromElfsight(JSONObject loc, JSONObject place) {
        String[] keys = {"phone", "telephone", "phoneNumber", "formattedPhone"};
        for (String k : keys) {
            String s = loc.optString(k, "").trim();
            if (!s.isEmpty()) {
                return s;
            }
            if (place != null) {
                s = place.optString(k, "").trim();
                if (!s.isEmpty()) {
                    return s;
                }
            }
        }
        return null;
    }

    private static String extractPhoneFromSquarespaceDesc(Element desc) {
        if (desc == null) {
            return null;
        }
        for (Element a : desc.select("a[href]")) {
            String href = a.attr("href");
            if (href == null) {
                continue;
            }
            String h = href.trim();
            if (h.toLowerCase(Locale.US).startsWith("tel:")) {
                String n = h.substring(4).trim();
                if (!n.isEmpty()) {
                    return Uri.decode(n);
                }
            }
        }
        return null;
    }

    private static String normalizeListAnchorText(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace('\u00A0', ' ')
                .replace('\n', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.trim().isEmpty()) {
            return a;
        }
        return b != null ? b : "";
    }

    private static String buildMapsUrl(JSONObject place, String address) {
        try {
            JSONObject coords = place.optJSONObject("coordinates");
            if (coords != null) {
                double lat = coords.getDouble("lat");
                double lng = coords.getDouble("lng");
                return "https://www.google.com/maps/search/?api=1&query=" + lat + "," + lng;
            }
        } catch (Exception ignored) {
        }
        if (address != null && !address.isEmpty()) {
            String q = URLEncoder.encode(address, StandardCharsets.UTF_8);
            return "https://www.google.com/maps/search/?api=1&query=" + q;
        }
        return null;
    }
}

package com.animeswipe.data;

import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Anime, Dizi ve Filmler için devam sezonu / gelecek bölüm yayın takvimini canlı API'lerden
 * (AniList GraphQL & Cinemeta) ücretsiz ve API anahtarsız çözen servis.
 */
public class ReleaseScheduleResolver {
    private static final String ANILIST_URL = "https://graphql.anilist.co/";
    private static final String CINEMETA_BASE = "https://v3-cinemeta.strem.io";
    private static final okhttp3.MediaType JSON_TYPE = okhttp3.MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_CACHE = 180;
    private static final String[] TR_MONTHS = {
            "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
            "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"
    };

    private static final String ANILIST_SCHEDULE_QUERY =
            "query ($id: Int) {"
                    + " Media(id: $id, type: ANIME) {"
                    + "   status"
                    + "   startDate { year month day }"
                    + "   nextAiringEpisode { episode airingAt }"
                    + "   relations {"
                    + "     edges {"
                    + "       relationType"
                    + "       node {"
                    + "         id type format status"
                    + "         title { romaji english }"
                    + "         startDate { year month day }"
                    + "         nextAiringEpisode { episode airingAt }"
                    + "       }"
                    + "     }"
                    + "   }"
                    + " }"
                    + "}";

    public enum State {
        AIRING_NOW,
        UPCOMING_SEASON,
        UPCOMING_RELEASE,
        CONTINUING,
        FINISHED,
        UNKNOWN
    }

    public static final class SeasonScheduleInfo {
        public static final SeasonScheduleInfo EMPTY = new SeasonScheduleInfo(State.UNKNOWN, "", "");

        private final State state;
        private final String badgeText;
        private final String detailText;

        public SeasonScheduleInfo(State state, String badgeText, String detailText) {
            this.state = state == null ? State.UNKNOWN : state;
            this.badgeText = badgeText == null ? "" : badgeText.trim();
            this.detailText = detailText == null ? "" : detailText.trim();
        }

        public State getState() { return state; }
        public String getBadgeText() { return badgeText; }
        public String getDetailText() { return detailText; }
        public boolean hasInfo() { return !detailText.isEmpty(); }

        public boolean shouldShowOnCard() {
            return !badgeText.isEmpty() && (state == State.AIRING_NOW
                    || state == State.UPCOMING_SEASON
                    || state == State.UPCOMING_RELEASE
                    || state == State.CONTINUING);
        }
    }

    public interface Callback {
        void onResolved(int itemId, SeasonScheduleInfo info);
    }

    private final OkHttpClient client;
    private final Map<Integer, SeasonScheduleInfo> cache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, SeasonScheduleInfo>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, SeasonScheduleInfo> eldest) {
                    return size() > MAX_CACHE;
                }
            });

    public ReleaseScheduleResolver() {
        this(new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(7, TimeUnit.SECONDS)
                .build());
    }

    public ReleaseScheduleResolver(OkHttpClient client) {
        this.client = client;
    }

    public SeasonScheduleInfo getCached(int itemId) {
        return cache.get(itemId);
    }

    public void resolveAsync(Anime item, ExecutorService executor, Callback callback) {
        if (item == null || executor == null) return;
        SeasonScheduleInfo cached = cache.get(item.getId());
        if (cached != null) {
            if (callback != null) callback.onResolved(item.getId(), cached);
            return;
        }
        executor.execute(() -> {
            SeasonScheduleInfo info = resolveBlocking(item);
            if (callback != null) callback.onResolved(item.getId(), info);
        });
    }

    public SeasonScheduleInfo resolveBlocking(Anime item) {
        if (item == null) return SeasonScheduleInfo.EMPTY;
        SeasonScheduleInfo cached = cache.get(item.getId());
        if (cached != null) return cached;

        SeasonScheduleInfo resolved = SeasonScheduleInfo.EMPTY;
        if (item.getMediaType() == MediaType.ANIME) {
            resolved = fetchAniListSchedule(item.getId());
        } else if (item.getMediaType() == MediaType.SERIES) {
            resolved = fetchCinemetaSeriesSchedule(item);
        } else if (item.getMediaType() == MediaType.MOVIE) {
            int currentYear = Calendar.getInstance().get(Calendar.YEAR);
            if (item.getYear() > currentYear) {
                resolved = new SeasonScheduleInfo(
                        State.UPCOMING_RELEASE,
                        "📅 Vizyon: " + item.getYear(),
                        "📅 Vizyon Tarihi: " + item.getYear());
            }
        }
        cache.put(item.getId(), resolved);
        return resolved;
    }

    private SeasonScheduleInfo fetchAniListSchedule(int animeId) {
        if (animeId <= 0 || animeId >= 1_000_000_000) return SeasonScheduleInfo.EMPTY;
        JsonObject vars = new JsonObject();
        vars.addProperty("id", animeId);
        JsonObject payload = new JsonObject();
        payload.addProperty("query", ANILIST_SCHEDULE_QUERY);
        payload.add("variables", vars);

        Request request = new Request.Builder()
                .url(ANILIST_URL)
                .post(RequestBody.create(JSON_TYPE, payload.toString()))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return SeasonScheduleInfo.EMPTY;
            return parseAniListSchedule(response.body().string(), System.currentTimeMillis() / 1000L);
        } catch (IOException | RuntimeException e) {
            return SeasonScheduleInfo.EMPTY;
        }
    }

    private SeasonScheduleInfo fetchCinemetaSeriesSchedule(Anime item) {
        String imdbId = item.getImdbId();
        if (imdbId == null || !imdbId.startsWith("tt")) {
            imdbId = lookupCinemetaSeriesImdbId(item.getTitle());
        }
        if (imdbId == null || !imdbId.startsWith("tt")) {
            return SeasonScheduleInfo.EMPTY;
        }
        String json = httpGet(CINEMETA_BASE + "/meta/series/" + imdbId + ".json");
        return parseCinemetaSeriesSchedule(json, System.currentTimeMillis());
    }

    private String lookupCinemetaSeriesImdbId(String title) {
        if (title == null || title.trim().length() < 2) return null;
        try {
            String encoded = URLEncoder.encode(title.trim(), StandardCharsets.UTF_8.name());
            String json = httpGet(CINEMETA_BASE + "/catalog/series/top/search=" + encoded + ".json");
            if (json == null || json.isEmpty()) return null;
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("metas") || !root.get("metas").isJsonArray()) return null;
            for (JsonElement el : root.getAsJsonArray("metas")) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                if (obj.has("id") && !obj.get("id").isJsonNull()) {
                    String id = obj.get("id").getAsString().trim();
                    if (id.startsWith("tt")) return id;
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private String httpGet(String url) {
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            return response.body().string();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static SeasonScheduleInfo parseAniListSchedule(String json, long nowEpochSec) {
        if (json == null || json.trim().isEmpty()) return SeasonScheduleInfo.EMPTY;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonObject()) return SeasonScheduleInfo.EMPTY;
            JsonObject data = root.getAsJsonObject("data");
            if (!data.has("Media") || !data.get("Media").isJsonObject()) return SeasonScheduleInfo.EMPTY;
            JsonObject media = data.getAsJsonObject("Media");

            String status = getString(media, "status");
            String finishedSequelTitle = "";

            // 1) Devam sezonu (SEQUEL) ilişkilerini incele
            if (media.has("relations") && media.get("relations").isJsonObject()) {
                JsonObject rel = media.getAsJsonObject("relations");
                if (rel.has("edges") && rel.get("edges").isJsonArray()) {
                    for (JsonElement el : rel.getAsJsonArray("edges")) {
                        if (!el.isJsonObject()) continue;
                        JsonObject edge = el.getAsJsonObject();
                        if (!"SEQUEL".equalsIgnoreCase(getString(edge, "relationType"))) continue;
                        if (!edge.has("node") || !edge.get("node").isJsonObject()) continue;
                        JsonObject node = edge.getAsJsonObject("node");
                        if (!"ANIME".equalsIgnoreCase(getString(node, "type"))) continue;
                        String fmt = getString(node, "format");
                        if (!"TV".equalsIgnoreCase(fmt) && !"TV_SHORT".equalsIgnoreCase(fmt)
                                && !"ONA".equalsIgnoreCase(fmt) && !"MOVIE".equalsIgnoreCase(fmt)) {
                            continue;
                        }
                        String seqStatus = getString(node, "status");
                        String seqTitle = extractAniListTitle(node);
                        if ("NOT_YET_RELEASED".equalsIgnoreCase(seqStatus)) {
                            String dateStr = formatFuzzyDateJson(node.getAsJsonObject("startDate"));
                            String dateOrTba = dateStr.isEmpty() ? "Tarih Bekleniyor" : dateStr;
                            String badge = "📅 Devam Sezonu: " + dateOrTba;
                            String detail = seqTitle.isEmpty()
                                    ? "📅 Devam Sezonu: " + dateOrTba
                                    : "📅 Devam Sezonu (" + seqTitle + "): " + dateOrTba;
                            return new SeasonScheduleInfo(State.UPCOMING_SEASON, badge, detail);
                        } else if ("RELEASING".equalsIgnoreCase(seqStatus)) {
                            int nextEp = extractNextEpisode(node);
                            String badge = nextEp > 0
                                    ? "🔥 Yeni Sezon Yayında • " + nextEp + ". Blm"
                                    : "🔥 Yeni Sezon Yayında";
                            String detail = seqTitle.isEmpty()
                                    ? "🔥 Devam Sezonu Şu An Yayında!"
                                    : "🔥 Devam Sezonu Yayında: " + seqTitle;
                            return new SeasonScheduleInfo(State.AIRING_NOW, badge, detail);
                        } else if ("FINISHED".equalsIgnoreCase(seqStatus) && finishedSequelTitle.isEmpty()) {
                            finishedSequelTitle = seqTitle;
                        }
                    }
                }
            }

            // 2) Yapımın kendisi şu an yayındaysa
            if (media.has("nextAiringEpisode") && media.get("nextAiringEpisode").isJsonObject()) {
                JsonObject next = media.getAsJsonObject("nextAiringEpisode");
                int ep = getInt(next, "episode");
                long airingAt = getLong(next, "airingAt");
                if (ep > 0) {
                    String dateStr = airingAt > nowEpochSec ? formatTurkishEpochMs(airingAt * 1000L) : "Yakında";
                    return new SeasonScheduleInfo(
                            State.AIRING_NOW,
                            "🔥 Yayında • " + ep + ". Blm",
                            "🔥 Yayında — " + ep + ". Bölüm: " + dateStr);
                }
            }

            // 3) Yapımın kendisi henüz çıkmadıysa
            if ("NOT_YET_RELEASED".equalsIgnoreCase(status)) {
                String dateStr = formatFuzzyDateJson(media.has("startDate") && media.get("startDate").isJsonObject()
                        ? media.getAsJsonObject("startDate") : null);
                String dateOrTba = dateStr.isEmpty() ? "Tarih Bekleniyor" : dateStr;
                return new SeasonScheduleInfo(
                        State.UPCOMING_RELEASE,
                        "📅 Yakında: " + dateOrTba,
                        "📅 Çıkış Tarihi: " + dateOrTba);
            }

            // 4) Tamamlanmış devam sezonu varsa belirt
            if (!finishedSequelTitle.isEmpty()) {
                return new SeasonScheduleInfo(
                        State.FINISHED,
                        "▶ Devam Sezonu Var",
                        "▶ Devam Sezonu Mevcut: " + finishedSequelTitle);
            }

            if ("FINISHED".equalsIgnoreCase(status)) {
                return new SeasonScheduleInfo(State.FINISHED, "", "✓ Tamamlandı");
            }
            return SeasonScheduleInfo.EMPTY;
        } catch (RuntimeException e) {
            return SeasonScheduleInfo.EMPTY;
        }
    }

    public static SeasonScheduleInfo parseCinemetaSeriesSchedule(String json, long nowEpochMs) {
        if (json == null || json.trim().isEmpty()) return SeasonScheduleInfo.EMPTY;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("meta") || !root.get("meta").isJsonObject()) return SeasonScheduleInfo.EMPTY;
            JsonObject meta = root.getAsJsonObject("meta");
            String status = getString(meta, "status");
            String releaseInfo = getString(meta, "releaseInfo");

            int maxSeason = 0;
            int nextSeason = 0;
            int nextEpisode = 0;
            long earliestFutureMs = Long.MAX_VALUE;

            if (meta.has("videos") && meta.get("videos").isJsonArray()) {
                JsonArray videos = meta.getAsJsonArray("videos");
                for (JsonElement el : videos) {
                    if (!el.isJsonObject()) continue;
                    JsonObject vid = el.getAsJsonObject();
                    int season = getInt(vid, "season");
                    int ep = getInt(vid, "episode");
                    if (season <= 0) continue;
                    if (season > maxSeason) maxSeason = season;

                    long relMs = parseIsoDateMs(getString(vid, "released"));
                    if (relMs > nowEpochMs && relMs < earliestFutureMs) {
                        earliestFutureMs = relMs;
                        nextSeason = season;
                        nextEpisode = ep;
                    }
                }
            }

            if (earliestFutureMs < Long.MAX_VALUE && nextSeason > 0) {
                String dateStr = formatTurkishEpochMs(earliestFutureMs);
                if (nextEpisode <= 1 && nextSeason > 1) {
                    return new SeasonScheduleInfo(
                            State.UPCOMING_SEASON,
                            "📅 " + nextSeason + ". Sezon: " + dateStr,
                            "📅 " + nextSeason + ". Sezon Çıkış Tarihi: " + dateStr);
                }
                return new SeasonScheduleInfo(
                        State.AIRING_NOW,
                        "🔥 " + nextSeason + ". Sezon • " + nextEpisode + ". Blm",
                        "🔥 " + nextSeason + ". Sezon Yayında — " + nextEpisode + ". Bölüm: " + dateStr);
            }

            boolean continuing = "Continuing".equalsIgnoreCase(status)
                    || releaseInfo.endsWith("–") || releaseInfo.endsWith("-");
            if (continuing) {
                String detail = maxSeason > 0
                        ? "🔄 Devam Ediyor (" + maxSeason + " Sezon — Yeni sezon bekleniyor)"
                        : "🔄 Devam Ediyor (Yeni sezon bekleniyor)";
                return new SeasonScheduleInfo(State.CONTINUING, "🔄 Devam Ediyor", detail);
            }

            if ("Ended".equalsIgnoreCase(status)) {
                String detail = maxSeason > 0
                        ? "✓ Final Yaptı (" + maxSeason + " Sezon)"
                        : "✓ Final Yaptı";
                return new SeasonScheduleInfo(State.FINISHED, "", detail);
            }
            return SeasonScheduleInfo.EMPTY;
        } catch (RuntimeException e) {
            return SeasonScheduleInfo.EMPTY;
        }
    }

    public static String formatTurkishDate(Integer year, Integer month, Integer day) {
        if (year == null || year <= 0) return "";
        if (month != null && month >= 1 && month <= 12) {
            String monthName = TR_MONTHS[month - 1];
            if (day != null && day >= 1 && day <= 31) {
                return day + " " + monthName + " " + year;
            }
            return monthName + " " + year;
        }
        return String.valueOf(year);
    }

    public static String formatTurkishEpochMs(long epochMs) {
        if (epochMs <= 0L) return "";
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Istanbul"));
        cal.setTimeInMillis(epochMs);
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int month = cal.get(Calendar.MONTH);
        int year = cal.get(Calendar.YEAR);
        String monthName = (month >= 0 && month < TR_MONTHS.length) ? TR_MONTHS[month] : "";
        return day + " " + monthName + " " + year;
    }

    static long parseIsoDateMs(String iso) {
        if (iso == null || iso.length() < 10) return 0L;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date parsed = sdf.parse(iso.substring(0, 10));
            return parsed == null ? 0L : parsed.getTime();
        } catch (ParseException e) {
            return 0L;
        }
    }

    private static String formatFuzzyDateJson(JsonObject dateObj) {
        if (dateObj == null) return "";
        Integer y = dateObj.has("year") && !dateObj.get("year").isJsonNull() ? dateObj.get("year").getAsInt() : null;
        Integer m = dateObj.has("month") && !dateObj.get("month").isJsonNull() ? dateObj.get("month").getAsInt() : null;
        Integer d = dateObj.has("day") && !dateObj.get("day").isJsonNull() ? dateObj.get("day").getAsInt() : null;
        return formatTurkishDate(y, m, d);
    }

    private static String extractAniListTitle(JsonObject node) {
        if (node == null || !node.has("title") || !node.get("title").isJsonObject()) return "";
        JsonObject t = node.getAsJsonObject("title");
        String romaji = getString(t, "romaji");
        return !romaji.isEmpty() ? romaji : getString(t, "english");
    }

    private static int extractNextEpisode(JsonObject node) {
        if (node == null || !node.has("nextAiringEpisode") || !node.get("nextAiringEpisode").isJsonObject()) {
            return 0;
        }
        return getInt(node.getAsJsonObject("nextAiringEpisode"), "episode");
    }

    private static String getString(JsonObject obj, String key) {
        return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsString().trim() : "";
    }

    private static int getInt(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? obj.get(key).getAsInt() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long getLong(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? obj.get(key).getAsLong() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }
}

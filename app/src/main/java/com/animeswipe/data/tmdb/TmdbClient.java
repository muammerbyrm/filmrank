package com.animeswipe.data.tmdb;

import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Review;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * TMDB v3 Resmi API istemcisi:
 * <ul>
 *   <li>Google Play güvenli {@code TMDB_PROXY_BASE_URL} (Cloudflare Worker) veya yerel test için
 *       doğrudan {@code TMDB_API_KEY} destekler. İkisi de boşsa hiçbir ağ isteği atmaz.</li>
 *   <li>IMDb ID ({@code tt...}) üzerinden birebir TMDB ID eşleşmesi yapar ve <b>sıfır yanlış video</b>
 *       riskiyle resmi Türkçe YouTube fragmanlarını ({@code language=tr-TR}) çeker.</li>
 *   <li>Film ve Diziler için yönetmen, oyuncu kadrosu, süre ve canlı topluluk yorumlarını getirir.</li>
 * </ul>
 */
public class TmdbClient {
    private static final String DIRECT_BASE_URL = "https://api.themoviedb.org/3";
    private static final int MAX_CACHE = 120;

    public static final class TmdbRichDetails {
        public static final TmdbRichDetails EMPTY = new TmdbRichDetails(
                0, "", "", "", Collections.emptyList(), 0, Collections.emptyList(), null);

        private final int tmdbId;
        private final String turkishTitle;
        private final String turkishOverview;
        private final String director;
        private final List<String> cast;
        private final int runtimeMinutes;
        private final List<Review> reviews;
        private final String turkishTrailerYoutubeId;

        public TmdbRichDetails(int tmdbId, String turkishTitle, String turkishOverview,
                               String director, List<String> cast, int runtimeMinutes,
                               List<Review> reviews, String turkishTrailerYoutubeId) {
            this.tmdbId = tmdbId;
            this.turkishTitle = turkishTitle == null ? "" : turkishTitle.trim();
            this.turkishOverview = turkishOverview == null ? "" : turkishOverview.trim();
            this.director = director == null ? "" : director.trim();
            this.cast = cast == null ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(cast));
            this.runtimeMinutes = Math.max(0, runtimeMinutes);
            this.reviews = reviews == null ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(reviews));
            this.turkishTrailerYoutubeId = (turkishTrailerYoutubeId == null || turkishTrailerYoutubeId.trim().isEmpty())
                    ? null : turkishTrailerYoutubeId.trim();
        }

        public int getTmdbId() { return tmdbId; }
        public String getTurkishTitle() { return turkishTitle; }
        public String getTurkishOverview() { return turkishOverview; }
        public String getDirector() { return director; }
        public List<String> getCast() { return cast; }
        public int getRuntimeMinutes() { return runtimeMinutes; }
        public List<Review> getReviews() { return reviews; }
        public String getTurkishTrailerYoutubeId() { return turkishTrailerYoutubeId; }

        public boolean hasCredits() {
            return !director.isEmpty() || !cast.isEmpty();
        }
    }

    private final String apiKey;
    private final String proxyBaseUrl;
    private final OkHttpClient client;
    private final Map<Integer, Integer> tmdbIdCache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, Integer>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, Integer> eldest) {
                    return size() > MAX_CACHE;
                }
            });
    private final Map<Integer, TmdbRichDetails> detailsCache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, TmdbRichDetails>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, TmdbRichDetails> eldest) {
                    return size() > MAX_CACHE;
                }
            });

    public TmdbClient(String apiKey, String proxyBaseUrl) {
        this(apiKey, proxyBaseUrl, new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(7, TimeUnit.SECONDS)
                .build());
    }

    public TmdbClient(String apiKey, String proxyBaseUrl, OkHttpClient client) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        String proxy = proxyBaseUrl == null ? "" : proxyBaseUrl.trim();
        while (proxy.endsWith("/")) {
            proxy = proxy.substring(0, proxy.length() - 1);
        }
        this.proxyBaseUrl = proxy;
        this.client = client;
    }

    public boolean isConfigured() {
        return !proxyBaseUrl.isEmpty() || !apiKey.isEmpty();
    }

    /**
     * Yapımın TMDB üzerindeki resmi Türkçe YouTube fragman ID'sini döndürür (yoksa null).
     */
    public String fetchTurkishTrailerYoutubeId(Anime item, TrailerLanguagePreference pref) {
        if (!isConfigured() || item == null || item.getMediaType() == MediaType.ANIME) {
            return null;
        }
        TmdbRichDetails cached = detailsCache.get(item.getId());
        if (cached != null && cached.getTurkishTrailerYoutubeId() != null) {
            return cached.getTurkishTrailerYoutubeId();
        }
        int tmdbId = resolveTmdbId(item);
        if (tmdbId <= 0) {
            return null;
        }
        String typePath = item.getMediaType() == MediaType.MOVIE ? "movie" : "tv";
        String json = get("/" + typePath + "/" + tmdbId + "/videos?language=tr-TR");
        if (json == null) {
            return null;
        }
        return parseVideosFromJson(json, pref);
    }

    /**
     * Film/Dizi için yönetmen, oyuncu kadrosu, süre ve canlı TMDB yorumlarını çeker (önbellekli).
     */
    public TmdbRichDetails fetchRichDetails(Anime item) {
        if (!isConfigured() || item == null || item.getMediaType() == MediaType.ANIME) {
            return TmdbRichDetails.EMPTY;
        }
        TmdbRichDetails cached = detailsCache.get(item.getId());
        if (cached != null) {
            return cached;
        }
        int tmdbId = resolveTmdbId(item);
        if (tmdbId <= 0) {
            detailsCache.put(item.getId(), TmdbRichDetails.EMPTY);
            return TmdbRichDetails.EMPTY;
        }
        String typePath = item.getMediaType() == MediaType.MOVIE ? "movie" : "tv";
        String json = get("/" + typePath + "/" + tmdbId
                + "?language=tr-TR&append_to_response=credits,videos,reviews");
        if (json == null) {
            return TmdbRichDetails.EMPTY;
        }
        TmdbRichDetails parsed = parseRichDetailsFromJson(item.getId(), json);
        // Türkçe yorum boşsa İngilizce TMDB yorumlarını da çek (DetailSheet gerekirse Türkçeye çevirir)
        if (parsed.getReviews().isEmpty()) {
            String enReviewsJson = get("/" + typePath + "/" + tmdbId + "/reviews?language=en-US");
            List<Review> enReviews = parseReviewsArray(item.getId(), extractResultsArray(enReviewsJson));
            if (!enReviews.isEmpty()) {
                parsed = new TmdbRichDetails(
                        parsed.getTmdbId(),
                        parsed.getTurkishTitle(),
                        parsed.getTurkishOverview(),
                        parsed.getDirector(),
                        parsed.getCast(),
                        parsed.getRuntimeMinutes(),
                        enReviews,
                        parsed.getTurkishTrailerYoutubeId()
                );
            }
        }
        detailsCache.put(item.getId(), parsed);
        return parsed;
    }

    public int resolveTmdbId(Anime item) {
        if (!isConfigured() || item == null) return 0;
        Integer cached = tmdbIdCache.get(item.getId());
        if (cached != null) return cached;

        boolean isMovie = item.getMediaType() == MediaType.MOVIE;
        int found = 0;

        // 1) En kesin yol: IMDb ID (tt...) ile birebir eşleştirme
        if (!item.getImdbId().isEmpty()) {
            String json = get("/find/" + encode(item.getImdbId()) + "?external_source=imdb_id");
            found = parseTmdbIdFromFind(json, isMovie);
        }

        // 2) IMDb ID yoksa başlık + yıl araması
        if (found <= 0) {
            String typePath = isMovie ? "movie" : "tv";
            String yearParam = item.getYear() > 1950
                    ? (isMovie ? "&year=" + item.getYear() : "&first_air_date_year=" + item.getYear())
                    : "";
            String json = get("/search/" + typePath + "?query=" + encode(item.getTitle())
                    + "&language=tr-TR" + yearParam);
            found = parseFirstResultId(json);
        }

        tmdbIdCache.put(item.getId(), found);
        return found;
    }

    private String get(String pathAndQuery) {
        String base = !proxyBaseUrl.isEmpty() ? proxyBaseUrl : DIRECT_BASE_URL;
        String url = base + pathAndQuery;
        if (proxyBaseUrl.isEmpty() && !apiKey.isEmpty()) {
            url += (url.contains("?") ? "&" : "?") + "api_key=" + encode(apiKey);
        }
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            return response.body().string();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** TMDB {@code /videos?language=tr-TR} yanıtından en uygun resmi Türkçe YouTube fragmanını seçer. */
    public static String parseVideosFromJson(String json, TrailerLanguagePreference pref) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray results = root.has("results") && root.get("results").isJsonArray()
                    ? root.getAsJsonArray("results") : null;
            return pickBestYoutubeFromVideosArray(results, pref);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String pickBestYoutubeFromVideosArray(JsonArray results, TrailerLanguagePreference pref) {
        if (results == null || results.size() == 0) return null;
        String bestKey = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonElement el : results) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String site = getString(obj, "site");
            String key = getString(obj, "key");
            String type = getString(obj, "type");
            String name = getString(obj, "name").toLowerCase(new Locale("tr", "TR"));
            boolean official = obj.has("official") && !obj.get("official").isJsonNull()
                    && obj.get("official").getAsBoolean();

            if (!"YouTube".equalsIgnoreCase(site) || !key.matches("[a-zA-Z0-9_-]{11}")) continue;
            if (!"Trailer".equalsIgnoreCase(type) && !"Teaser".equalsIgnoreCase(type)) continue;

            boolean isDub = name.contains("dublaj");
            boolean isSub = name.contains("altyaz") || name.contains("alt yaz");
            if (pref == TrailerLanguagePreference.TR_SUB && isDub) {
                continue;
            }

            int score = official ? 50 : 20;
            if ("Trailer".equalsIgnoreCase(type)) score += 20;
            if (pref == TrailerLanguagePreference.TR_DUB) {
                if (isDub) score += 35;
                else if (!isSub) score += 15;
            } else if (pref == TrailerLanguagePreference.TR_SUB) {
                if (isSub) score += 35;
                else score += 15;
            }
            if (score > bestScore) {
                bestScore = score;
                bestKey = key;
            }
        }
        return bestKey;
    }

    /** TMDB detay + credits + videos + reviews JSON yanıtını domain {@link TmdbRichDetails} nesnesine çevirir. */
    public static TmdbRichDetails parseRichDetailsFromJson(int itemId, String json) {
        if (json == null || json.trim().isEmpty()) {
            return TmdbRichDetails.EMPTY;
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            int tmdbId = getInt(root, "id");
            String trTitle = getString(root, "title");
            if (trTitle.isEmpty()) trTitle = getString(root, "name");
            String trOverview = getString(root, "overview");
            int runtime = getInt(root, "runtime");
            if (runtime <= 0 && root.has("episode_run_time") && root.get("episode_run_time").isJsonArray()) {
                JsonArray ert = root.getAsJsonArray("episode_run_time");
                if (ert.size() > 0 && ert.get(0).isJsonPrimitive()) {
                    runtime = ert.get(0).getAsInt();
                }
            }

            String director = "";
            List<String> cast = new ArrayList<>();
            if (root.has("credits") && root.get("credits").isJsonObject()) {
                JsonObject credits = root.getAsJsonObject("credits");
                if (credits.has("crew") && credits.get("crew").isJsonArray()) {
                    for (JsonElement el : credits.getAsJsonArray("crew")) {
                        if (!el.isJsonObject()) continue;
                        JsonObject crew = el.getAsJsonObject();
                        if ("Director".equalsIgnoreCase(getString(crew, "job"))) {
                            director = getString(crew, "name");
                            break;
                        }
                    }
                }
                if (credits.has("cast") && credits.get("cast").isJsonArray()) {
                    for (JsonElement el : credits.getAsJsonArray("cast")) {
                        if (cast.size() >= 6) break;
                        if (!el.isJsonObject()) continue;
                        String actor = getString(el.getAsJsonObject(), "name");
                        if (!actor.isEmpty()) cast.add(actor);
                    }
                }
            }
            // Dizilerde yönetmen yerine created_by kullan
            if (director.isEmpty() && root.has("created_by") && root.get("created_by").isJsonArray()) {
                JsonArray creators = root.getAsJsonArray("created_by");
                if (creators.size() > 0 && creators.get(0).isJsonObject()) {
                    director = getString(creators.get(0).getAsJsonObject(), "name");
                }
            }

            String trVideoId = null;
            if (root.has("videos") && root.get("videos").isJsonObject()) {
                trVideoId = pickBestYoutubeFromVideosArray(
                        root.getAsJsonObject("videos").getAsJsonArray("results"),
                        TrailerLanguagePreference.TR_DUB);
            }

            List<Review> reviews = Collections.emptyList();
            if (root.has("reviews") && root.get("reviews").isJsonObject()) {
                reviews = parseReviewsArray(itemId, root.getAsJsonObject("reviews").getAsJsonArray("results"));
            }

            return new TmdbRichDetails(tmdbId, trTitle, trOverview, director, cast, runtime, reviews, trVideoId);
        } catch (RuntimeException e) {
            return TmdbRichDetails.EMPTY;
        }
    }

    private static List<Review> parseReviewsArray(int itemId, JsonArray arr) {
        if (arr == null || arr.size() == 0) return Collections.emptyList();
        List<Review> list = new ArrayList<>();
        for (JsonElement el : arr) {
            if (list.size() >= 5) break;
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String content = getString(obj, "content").replaceAll("\\s+", " ");
            if (content.isEmpty()) continue;
            if (content.length() > 360) {
                content = content.substring(0, 357) + "...";
            }
            String author = getString(obj, "author");
            if (author.isEmpty()) author = "TMDB Üyesi";
            else author = author + " (TMDB)";
            int rating = 8;
            if (obj.has("author_details") && obj.get("author_details").isJsonObject()) {
                int r = getInt(obj.getAsJsonObject("author_details"), "rating");
                if (r >= 1 && r <= 10) rating = r;
            }
            String id = "tmdb-" + getString(obj, "id");
            list.add(new Review(id, itemId, author, content, rating, false));
        }
        return list;
    }

    private static int parseTmdbIdFromFind(String json, boolean isMovie) {
        if (json == null || json.isEmpty()) return 0;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            String key = isMovie ? "movie_results" : "tv_results";
            if (root.has(key) && root.get(key).isJsonArray()) {
                JsonArray arr = root.getAsJsonArray(key);
                if (arr.size() > 0 && arr.get(0).isJsonObject()) {
                    return getInt(arr.get(0).getAsJsonObject(), "id");
                }
            }
        } catch (RuntimeException ignored) {
            return 0;
        }
        return 0;
    }

    private static int parseFirstResultId(String json) {
        JsonArray arr = extractResultsArray(json);
        if (arr != null && arr.size() > 0 && arr.get(0).isJsonObject()) {
            return getInt(arr.get(0).getAsJsonObject(), "id");
        }
        return 0;
    }

    private static JsonArray extractResultsArray(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            return root.has("results") && root.get("results").isJsonArray()
                    ? root.getAsJsonArray("results") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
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
}

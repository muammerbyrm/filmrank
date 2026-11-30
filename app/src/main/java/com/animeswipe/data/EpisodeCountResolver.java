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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Dizi ve Animeler için gerçek toplam bölüm sayısını canlı API'lerden çeken çözümleyici:
 * <ul>
 *   <li><b>Dizi ({@link MediaType#SERIES}):</b> Ücretsiz Cinemeta {@code /meta/series/{imdbId}.json}
 *       uç noktasından {@code season > 0} olan gerçek bölümleri sayar (IMDb ID eksikse önce başlıkla
 *       Cinemeta araması yaparak {@code tt...} kimliğini çözer).</li>
 *   <li><b>Anime ({@link MediaType#ANIME}):</b> AniList GraphQL {@code Media.episodes} veya
 *       devam eden animeler için {@code nextAiringEpisode.episode - 1} değerini çeker.</li>
 *   <li><b>Film ({@link MediaType#MOVIE}):</b> Her zaman {@code 0} döner (bölüm takibi uygulanmaz).</li>
 * </ul>
 */
public class EpisodeCountResolver {
    private static final String CINEMETA_BASE = "https://v3-cinemeta.strem.io";
    private static final String ANILIST_URL = "https://graphql.anilist.co/";
    private static final okhttp3.MediaType JSON_TYPE = okhttp3.MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_CACHE = 180;
    private static final String ANILIST_EPISODES_QUERY =
            "query ($id: Int) {"
                    + " Media(id: $id, type: ANIME) {"
                    + "   episodes"
                    + "   nextAiringEpisode { episode }"
                    + " }"
                    + "}";

    private final OkHttpClient client;
    private final Map<Integer, Integer> cache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, Integer>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, Integer> eldest) {
                    return size() > MAX_CACHE;
                }
            });

    public EpisodeCountResolver() {
        this(new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(7, TimeUnit.SECONDS)
                .build());
    }

    public EpisodeCountResolver(OkHttpClient client) {
        this.client = client;
    }

    public int resolveTotalEpisodes(Anime item) {
        if (item == null || item.getMediaType() == MediaType.MOVIE) {
            return 0;
        }
        if (item.getEpisodeCount() > 0) {
            cache.put(item.getId(), item.getEpisodeCount());
            return item.getEpisodeCount();
        }
        Integer cached = cache.get(item.getId());
        if (cached != null) {
            return cached;
        }

        int resolved = 0;
        if (item.getMediaType() == MediaType.SERIES) {
            resolved = fetchSeriesEpisodeCountFromCinemeta(item);
        } else if (item.getMediaType() == MediaType.ANIME) {
            resolved = fetchAnimeEpisodeCountFromAniList(item.getId());
        }
        if (resolved > 0) {
            cache.put(item.getId(), resolved);
        }
        return resolved;
    }

    private int fetchSeriesEpisodeCountFromCinemeta(Anime item) {
        String imdbId = item.getImdbId();
        if (imdbId == null || !imdbId.startsWith("tt")) {
            imdbId = lookupCinemetaSeriesImdbId(item.getTitle());
        }
        if (imdbId == null || !imdbId.startsWith("tt")) {
            return 0;
        }
        String json = httpGet(CINEMETA_BASE + "/meta/series/" + imdbId + ".json");
        return parseCinemetaSeriesEpisodeCount(json);
    }

    private String lookupCinemetaSeriesImdbId(String title) {
        if (title == null || title.trim().length() < 2) return null;
        try {
            String encoded = URLEncoder.encode(title.trim(), StandardCharsets.UTF_8.name());
            String json = httpGet(CINEMETA_BASE + "/catalog/series/top/search=" + encoded + ".json");
            if (json == null || json.isEmpty()) return null;
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("metas") || !root.get("metas").isJsonArray()) return null;
            JsonArray metas = root.getAsJsonArray("metas");
            for (JsonElement el : metas) {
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

    private int fetchAnimeEpisodeCountFromAniList(int animeId) {
        if (animeId <= 0 || animeId >= 1_000_000_000) return 0;
        JsonObject vars = new JsonObject();
        vars.addProperty("id", animeId);
        JsonObject payload = new JsonObject();
        payload.addProperty("query", ANILIST_EPISODES_QUERY);
        payload.add("variables", vars);

        Request request = new Request.Builder()
                .url(ANILIST_URL)
                .post(RequestBody.create(JSON_TYPE, payload.toString()))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return 0;
            return parseAniListEpisodeCount(response.body().string());
        } catch (IOException | RuntimeException e) {
            return 0;
        }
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

    /**
     * Cinemeta {@code /meta/series/{imdbId}.json} yanıtından özel (season=0) bölümler hariç
     * gerçek toplam bölüm sayısını ayrıştırır.
     */
    public static int parseCinemetaSeriesEpisodeCount(String json) {
        if (json == null || json.trim().isEmpty()) return 0;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("meta") || !root.get("meta").isJsonObject()) return 0;
            JsonObject meta = root.getAsJsonObject("meta");
            if (!meta.has("videos") || !meta.get("videos").isJsonArray()) return 0;
            JsonArray videos = meta.getAsJsonArray("videos");
            int regularCount = 0;
            for (JsonElement el : videos) {
                if (!el.isJsonObject()) continue;
                JsonObject vid = el.getAsJsonObject();
                int season = vid.has("season") && !vid.get("season").isJsonNull()
                        ? vid.get("season").getAsInt() : 1;
                if (season > 0) {
                    regularCount++;
                }
            }
            return regularCount > 0 ? regularCount : videos.size();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * AniList GraphQL yanıtından toplam bölüm sayısını (veya devam eden animede yayınlanmış
     * en son bölüm numarasını) ayrıştırır.
     */
    public static int parseAniListEpisodeCount(String json) {
        if (json == null || json.trim().isEmpty()) return 0;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonObject()) return 0;
            JsonObject data = root.getAsJsonObject("data");
            if (!data.has("Media") || !data.get("Media").isJsonObject()) return 0;
            JsonObject media = data.getAsJsonObject("Media");
            if (media.has("episodes") && !media.get("episodes").isJsonNull()) {
                int eps = media.get("episodes").getAsInt();
                if (eps > 0) return eps;
            }
            if (media.has("nextAiringEpisode") && media.get("nextAiringEpisode").isJsonObject()) {
                JsonObject next = media.getAsJsonObject("nextAiringEpisode");
                if (next.has("episode") && !next.get("episode").isJsonNull()) {
                    int nextEp = next.get("episode").getAsInt();
                    if (nextEp > 1) return nextEp - 1;
                }
            }
        } catch (RuntimeException ignored) {
            return 0;
        }
        return 0;
    }
}

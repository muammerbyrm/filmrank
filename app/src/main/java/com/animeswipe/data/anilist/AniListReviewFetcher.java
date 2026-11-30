package com.animeswipe.data.anilist;

import com.animeswipe.model.Review;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * AniList GraphQL API üzerinden gerçek topluluk yorumlarını ({@code summary} + {@code score})
 * çeken ve bellekte LRU önbellekleyen servis.
 */
public class AniListReviewFetcher {
    private static final String GRAPHQL_URL = "https://graphql.anilist.co/";
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_CACHE_ENTRIES = 80;
    private static final String REVIEWS_QUERY =
            "query ($id: Int) {"
                    + " Media(id: $id, type: ANIME) {"
                    + "   reviews(perPage: 5, sort: RATING_DESC) {"
                    + "     nodes {"
                    + "       id"
                    + "       summary"
                    + "       score"
                    + "       user { name }"
                    + "     }"
                    + "   }"
                    + " }"
                    + "}";

    private final OkHttpClient client;
    private final Map<Integer, List<Review>> cache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, List<Review>>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, List<Review>> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    public AniListReviewFetcher() {
        this(new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build());
    }

    public AniListReviewFetcher(OkHttpClient client) {
        this.client = client;
    }

    /**
     * Verilen AniList anime ID'si için canlı topluluk yorumlarını çeker (önbellekli).
     * Hata durumunda boş liste döner.
     */
    public List<Review> fetchReviews(int animeId) {
        if (animeId <= 0) {
            return Collections.emptyList();
        }
        List<Review> cached = cache.get(animeId);
        if (cached != null) {
            return cached;
        }

        JsonObject variables = new JsonObject();
        variables.addProperty("id", animeId);
        JsonObject payload = new JsonObject();
        payload.addProperty("query", REVIEWS_QUERY);
        payload.add("variables", variables);

        Request request = new Request.Builder()
                .url(GRAPHQL_URL)
                .post(RequestBody.create(JSON_TYPE, payload.toString()))
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return Collections.emptyList();
            }
            List<Review> parsed = parseReviewsFromGraphQl(animeId, response.body().string());
            cache.put(animeId, parsed);
            return parsed;
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    /**
     * AniList {@code Media.reviews.nodes} GraphQL JSON yanıtını domain {@link Review} listesine çevirir.
     */
    public static List<Review> parseReviewsFromGraphQl(int animeId, String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Review> result = new ArrayList<>();
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonObject()) return result;
            JsonObject data = root.getAsJsonObject("data");
            if (!data.has("Media") || !data.get("Media").isJsonObject()) return result;
            JsonObject media = data.getAsJsonObject("Media");
            if (!media.has("reviews") || !media.get("reviews").isJsonObject()) return result;
            JsonObject reviews = media.getAsJsonObject("reviews");
            if (!reviews.has("nodes") || !reviews.get("nodes").isJsonArray()) return result;

            JsonArray nodes = reviews.getAsJsonArray("nodes");
            int idx = 0;
            for (JsonElement el : nodes) {
                if (!el.isJsonObject()) continue;
                JsonObject node = el.getAsJsonObject();
                String summary = getString(node, "summary");
                if (summary.isEmpty()) continue;

                String idStr = node.has("id") && !node.get("id").isJsonNull()
                        ? "anilist-" + node.get("id").getAsString()
                        : "anilist-" + animeId + "-" + (++idx);
                int rawScore = node.has("score") && !node.get("score").isJsonNull()
                        ? node.get("score").getAsInt()
                        : 75;
                int rating10 = Math.max(1, Math.min(10, Math.round(rawScore / 10.0f)));

                String author = "AniList Üyesi";
                if (node.has("user") && node.get("user").isJsonObject()) {
                    String name = getString(node.getAsJsonObject("user"), "name");
                    if (!name.isEmpty()) {
                        author = name + " (AniList)";
                    }
                }
                result.add(new Review(idStr, animeId, author, summary, rating10, false));
            }
        } catch (RuntimeException ignored) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(result);
    }

    private static String getString(JsonObject obj, String key) {
        return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsString().trim()
                : "";
    }
}

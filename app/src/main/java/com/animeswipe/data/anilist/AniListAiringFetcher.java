package com.animeswipe.data.anilist;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * AniList {@code nextAiringEpisode} verisini çekerek "İzliyorum" listesindeki güncel animeler için
 * yeni bölüm çıktığında yerel bildirim tetiklenmesini sağlar.
 */
public class AniListAiringFetcher {
    private static final String GRAPHQL_URL = "https://graphql.anilist.co/";
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");
    private static final String AIRING_QUERY =
            "query ($id: Int) {"
                    + " Media(id: $id, type: ANIME) {"
                    + "   title { romaji english }"
                    + "   episodes"
                    + "   nextAiringEpisode { episode airingAt timeUntilAiring }"
                    + " }"
                    + "}";

    public static final class AiringInfo {
        private final int animeId;
        private final String title;
        private final int totalEpisodes;
        private final int nextEpisode;
        private final long airingAtEpochSec;

        public AiringInfo(int animeId, String title, int totalEpisodes, int nextEpisode, long airingAtEpochSec) {
            this.animeId = animeId;
            this.title = title == null ? "" : title.trim();
            this.totalEpisodes = Math.max(0, totalEpisodes);
            this.nextEpisode = Math.max(0, nextEpisode);
            this.airingAtEpochSec = Math.max(0L, airingAtEpochSec);
        }

        public int getAnimeId() { return animeId; }
        public String getTitle() { return title; }
        public int getTotalEpisodes() { return totalEpisodes; }
        public int getNextEpisode() { return nextEpisode; }
        public long getAiringAtEpochSec() { return airingAtEpochSec; }

        /** Şu ana kadar yayınlanmış en son bölüm numarası (bilinmiyorsa 0). */
        public int getLatestAiredEpisode() {
            return nextEpisode > 1 ? nextEpisode - 1 : 0;
        }
    }

    private final OkHttpClient client;

    public AniListAiringFetcher() {
        this(new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build());
    }

    public AniListAiringFetcher(OkHttpClient client) {
        this.client = client;
    }

    public AiringInfo fetchAiringInfo(int animeId) {
        if (animeId <= 0) return null;
        JsonObject vars = new JsonObject();
        vars.addProperty("id", animeId);
        JsonObject payload = new JsonObject();
        payload.addProperty("query", AIRING_QUERY);
        payload.add("variables", vars);

        Request request = new Request.Builder()
                .url(GRAPHQL_URL)
                .post(RequestBody.create(JSON_TYPE, payload.toString()))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            return parseAiringInfo(animeId, response.body().string());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static AiringInfo parseAiringInfo(int animeId, String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonObject()) return null;
            JsonObject data = root.getAsJsonObject("data");
            if (!data.has("Media") || !data.get("Media").isJsonObject()) return null;
            JsonObject media = data.getAsJsonObject("Media");

            String title = "";
            if (media.has("title") && media.get("title").isJsonObject()) {
                JsonObject t = media.getAsJsonObject("title");
                if (t.has("english") && !t.get("english").isJsonNull()) {
                    title = t.get("english").getAsString();
                } else if (t.has("romaji") && !t.get("romaji").isJsonNull()) {
                    title = t.get("romaji").getAsString();
                }
            }
            int total = media.has("episodes") && !media.get("episodes").isJsonNull()
                    ? media.get("episodes").getAsInt() : 0;
            int nextEp = 0;
            long airingAt = 0L;
            if (media.has("nextAiringEpisode") && media.get("nextAiringEpisode").isJsonObject()) {
                JsonObject next = media.getAsJsonObject("nextAiringEpisode");
                if (next.has("episode") && !next.get("episode").isJsonNull()) {
                    nextEp = next.get("episode").getAsInt();
                }
                if (next.has("airingAt") && !next.get("airingAt").isJsonNull()) {
                    airingAt = next.get("airingAt").getAsLong();
                }
            }
            return new AiringInfo(animeId, title, total, nextEp, airingAt);
        } catch (RuntimeException e) {
            return null;
        }
    }
}

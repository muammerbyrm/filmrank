package com.animeswipe.data;

import com.animeswipe.data.anilist.AniListDtos;
import com.animeswipe.data.anilist.AniListMapper;
import com.animeswipe.data.cinemeta.CinemetaDtos;
import com.animeswipe.data.cinemeta.CinemetaMapper;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.TitleNormalizer;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * "Yeniler" sekmesi için canlı veri deposu:
 * <ul>
 *   <li>Yeni başlamış ve şu an yayında olan Anime &amp; Diziler</li>
 *   <li>Yeni devam sezonu yayınlanan veya gelecek olan Anime &amp; Diziler</li>
 *   <li>Yeni çıkmış ve yakında vizyona girecek Filmler</li>
 * </ul>
 * Tüm kaynaklar (AniList GraphQL &amp; Cinemeta) ücretsizdir ve API anahtarı gerektirmez.
 * Ana Keşfet Room önbelleğini kirletmemek için kendi bellek içi dizinini tutar.
 */
public class NewReleasesRepository {
    private static final String ANILIST_URL = "https://graphql.anilist.co/";
    private static final String CINEMETA_NEW_MOVIES = "https://v3-cinemeta.strem.io/catalog/movie/year.json";
    private static final String CINEMETA_NEW_SERIES = "https://v3-cinemeta.strem.io/catalog/series/year.json";
    private static final okhttp3.MediaType JSON_TYPE = okhttp3.MediaType.parse("application/json; charset=utf-8");

    private static final String ANILIST_AIRING_QUERY =
            "query ($minYear: Int) {"
                    + " Page(page: 1, perPage: 20) {"
                    + "   media(type: ANIME, status: RELEASING, seasonYear_greater: $minYear,"
                    + "         sort: POPULARITY_DESC, isAdult: false, format_in: [TV, TV_SHORT, ONA]) {"
                    + "     id title { romaji english } genres averageScore description episodes seasonYear status format"
                    + "     startDate { year month day }"
                    + "     nextAiringEpisode { episode airingAt }"
                    + "     coverImage { large extraLarge }"
                    + "     trailer { id site }"
                    + "     studios(isMain: true) { nodes { name } }"
                    + "     relations { edges { relationType node { id type format } } }"
                    + "   }"
                    + " }"
                    + "}";

    private static final String ANILIST_UPCOMING_QUERY =
            "query {"
                    + " Page(page: 1, perPage: 20) {"
                    + "   media(type: ANIME, status: NOT_YET_RELEASED,"
                    + "         sort: POPULARITY_DESC, isAdult: false, format_in: [TV, TV_SHORT, MOVIE, ONA]) {"
                    + "     id title { romaji english } genres averageScore description episodes seasonYear status format"
                    + "     startDate { year month day }"
                    + "     coverImage { large extraLarge }"
                    + "     trailer { id site }"
                    + "     studios(isMain: true) { nodes { name } }"
                    + "     relations { edges { relationType node { id type format } } }"
                    + "   }"
                    + " }"
                    + "}";

    public enum ReleaseCategory {
        AIRING_NOW("🔥 Yayında"),
        NEW_SEASON("🔄 Devam Sezonu"),
        UPCOMING("📅 Yakında"),
        NEW_RELEASE("🆕 Yeni Çıktı");

        private final String label;
        ReleaseCategory(String label) { this.label = label; }
        public String getLabel() { return label; }
    }

    public static final class ReleaseItem {
        private final Anime anime;
        private final ReleaseCategory category;
        private final String statusBadge;
        private final String releaseDateText;
        private final int sortPriority;

        public ReleaseItem(Anime anime, ReleaseCategory category, String statusBadge,
                           String releaseDateText, int sortPriority) {
            this.anime = anime;
            this.category = category;
            this.statusBadge = statusBadge == null ? "" : statusBadge;
            this.releaseDateText = releaseDateText == null ? "" : releaseDateText;
            this.sortPriority = sortPriority;
        }

        public Anime getAnime() { return anime; }
        public ReleaseCategory getCategory() { return category; }
        public String getStatusBadge() { return statusBadge; }
        public String getReleaseDateText() { return releaseDateText; }
        public int getSortPriority() { return sortPriority; }
    }

    private final OkHttpClient client;
    private final Map<Integer, Anime> itemsById = new ConcurrentHashMap<>();
    private volatile List<ReleaseItem> cachedReleases = Collections.emptyList();

    public NewReleasesRepository() {
        this(new OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build());
    }

    public NewReleasesRepository(OkHttpClient client) {
        this.client = client;
    }

    public Optional<Anime> findById(int id) {
        return Optional.ofNullable(itemsById.get(id));
    }

    public List<ReleaseItem> fetchAll(boolean forceRefresh) {
        if (!forceRefresh && !cachedReleases.isEmpty()) {
            return cachedReleases;
        }
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        List<ReleaseItem> airingAnimes = fetchAniList(ANILIST_AIRING_QUERY, currentYear - 2, false, currentYear);
        List<ReleaseItem> upcomingAnimes = fetchAniList(ANILIST_UPCOMING_QUERY, null, true, currentYear);
        List<ReleaseItem> newMovies = fetchCinemeta(CINEMETA_NEW_MOVIES, MediaType.MOVIE, currentYear);
        List<ReleaseItem> newSeries = fetchCinemeta(CINEMETA_NEW_SERIES, MediaType.SERIES, currentYear);

        // Anime, Dizi ve Film öğelerini dengeli şekilde harmanla ve ID'ye göre tekilleştir
        Map<Integer, ReleaseItem> merged = new LinkedHashMap<>();
        int maxLen = Math.max(
                Math.max(airingAnimes.size(), upcomingAnimes.size()),
                Math.max(newMovies.size(), newSeries.size()));
        for (int i = 0; i < maxLen; i++) {
            addIfAbsent(merged, airingAnimes, i);
            addIfAbsent(merged, newSeries, i);
            addIfAbsent(merged, newMovies, i);
            addIfAbsent(merged, upcomingAnimes, i);
        }

        List<ReleaseItem> result = new ArrayList<>(merged.values());
        for (ReleaseItem item : result) {
            itemsById.put(item.getAnime().getId(), item.getAnime());
        }
        if (!result.isEmpty()) {
            cachedReleases = Collections.unmodifiableList(result);
        }
        return cachedReleases;
    }

    private static void addIfAbsent(Map<Integer, ReleaseItem> merged, List<ReleaseItem> source, int index) {
        if (index < source.size()) {
            ReleaseItem item = source.get(index);
            if (item != null && item.getAnime() != null && !merged.containsKey(item.getAnime().getId())) {
                merged.put(item.getAnime().getId(), item);
            }
        }
    }

    private List<ReleaseItem> fetchAniList(String query, Integer minYear, boolean upcoming, int currentYear) {
        JsonObject payload = new JsonObject();
        payload.addProperty("query", query);
        if (minYear != null) {
            JsonObject vars = new JsonObject();
            vars.addProperty("minYear", minYear);
            payload.add("variables", vars);
        }
        Request request = new Request.Builder()
                .url(ANILIST_URL)
                .post(RequestBody.create(JSON_TYPE, payload.toString()))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return Collections.emptyList();
            }
            return parseAniListReleases(response.body().string(), upcoming, currentYear);
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    private List<ReleaseItem> fetchCinemeta(String url, MediaType type, int currentYear) {
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return Collections.emptyList();
            }
            return parseCinemetaReleases(response.body().string(), type, currentYear);
        } catch (IOException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    public static List<ReleaseItem> parseAniListReleases(String json, boolean upcoming, int currentYear) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        try {
            AniListDtos.Response parsed = new Gson().fromJson(json, AniListDtos.Response.class);
            if (parsed == null || parsed.data == null || parsed.data.Page == null
                    || parsed.data.Page.media == null) {
                return Collections.emptyList();
            }
            long now = System.currentTimeMillis();
            List<ReleaseItem> out = new ArrayList<>();
            for (AniListDtos.Media media : parsed.data.Page.media) {
                Anime anime = AniListMapper.toAnime(media, now);
                if (anime == null) continue;
                boolean isSequel = AniListMapper.hasTvAnimePrequel(media)
                        || TitleNormalizer.isSequelSeason(anime.getTitle());

                String dateStr = "";
                if (media.startDate != null) {
                    dateStr = ReleaseScheduleResolver.formatTurkishDate(
                            media.startDate.year, media.startDate.month, media.startDate.day);
                }

                ReleaseCategory category;
                String badge;
                String dateText;
                int priority;
                if (upcoming) {
                    category = isSequel ? ReleaseCategory.NEW_SEASON : ReleaseCategory.UPCOMING;
                    badge = isSequel ? "🔄 Gelecek Sezon" : "📅 Yakında";
                    dateText = dateStr.isEmpty() ? "Tarih Bekleniyor" : dateStr;
                    priority = isSequel ? 2 : 3;
                } else {
                    category = isSequel ? ReleaseCategory.NEW_SEASON : ReleaseCategory.AIRING_NOW;
                    badge = isSequel ? "🔄 Devam Sezonu • Yayında" : "🔥 Yeni Anime • Yayında";
                    if (media.nextAiringEpisode != null && media.nextAiringEpisode.episode != null
                            && media.nextAiringEpisode.episode > 0) {
                        int ep = media.nextAiringEpisode.episode;
                        String epDate = media.nextAiringEpisode.airingAt != null
                                ? ReleaseScheduleResolver.formatTurkishEpochMs(media.nextAiringEpisode.airingAt * 1000L)
                                : "";
                        dateText = epDate.isEmpty() ? ep + ". Bölüm Yakında" : ep + ". Bölüm • " + epDate;
                    } else {
                        dateText = dateStr.isEmpty() ? String.valueOf(currentYear) : dateStr;
                    }
                    priority = isSequel ? 1 : 2;
                }
                out.add(new ReleaseItem(anime, category, badge, dateText, priority));
            }
            return out;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    public static List<ReleaseItem> parseCinemetaReleases(String json, MediaType type, int currentYear) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        try {
            CinemetaDtos.CatalogResponse parsed = new Gson().fromJson(json, CinemetaDtos.CatalogResponse.class);
            if (parsed == null || parsed.metas == null) return Collections.emptyList();
            long now = System.currentTimeMillis();
            List<ReleaseItem> out = new ArrayList<>();
            for (CinemetaDtos.MetaDto dto : parsed.metas) {
                if (out.size() >= 20) break;
                Anime item = CinemetaMapper.toMediaItem(dto, type, now);
                if (item == null) continue; // Animasyon türleri CinemetaMapper tarafından elenir
                int year = item.getYear() > 0 ? item.getYear() : currentYear;
                String relInfo = dto.releaseInfo == null ? String.valueOf(year) : dto.releaseInfo.trim();

                ReleaseCategory category;
                String badge;
                int priority;
                if (year > currentYear) {
                    category = ReleaseCategory.UPCOMING;
                    badge = type == MediaType.MOVIE ? "📅 Yakında Film" : "📅 Yakında Dizi";
                    priority = 3;
                } else if (type == MediaType.SERIES && (relInfo.endsWith("–") || relInfo.endsWith("-"))) {
                    category = ReleaseCategory.AIRING_NOW;
                    badge = "🔥 Yayında • " + year + " Dizi";
                    priority = 2;
                } else {
                    category = ReleaseCategory.NEW_RELEASE;
                    badge = type == MediaType.MOVIE ? "🆕 " + year + " Yeni Film" : "🆕 " + year + " Yeni Dizi";
                    priority = 2;
                }
                out.add(new ReleaseItem(item, category, badge, relInfo, priority));
            }
            return out;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }
}

package com.animeswipe.data;

import com.animeswipe.data.anilist.AniListApiService;
import com.animeswipe.data.anilist.AniListDtos;
import com.animeswipe.data.anilist.AniListMapper;
import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.Anime;
import com.animeswipe.model.TitleNormalizer;
import retrofit2.Response;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * AniList GraphQL API üzerinden anime çeken yedek/alternatif Repository implementasyonu.
 */
public class AniListAnimeRepository implements AnimeRepository {
    private static final int DEFAULT_PER_PAGE = 40;
    private static final String CURSOR_MAIN = "anilist_page_main";
    private static final String TOP_ANIME_QUERY =
            "query ($page: Int, $perPage: Int) {"
                    + " Page(page: $page, perPage: $perPage) {"
                    + "   pageInfo { currentPage hasNextPage }"
                    + "   media(type: ANIME, sort: POPULARITY_DESC, isAdult: false, format_in: [TV, TV_SHORT, MOVIE, ONA]) {"
                    + "     id"
                    + "     title { romaji english }"
                    + "     genres"
                    + "     averageScore"
                    + "     description"
                    + "     episodes"
                    + "     seasonYear"
                    + "     coverImage { large extraLarge }"
                    + "     trailer { id site }"
                    + "     studios(isMain: true) { nodes { name } }"
                    + "     relations { edges { relationType node { id type format } } }"
                    + "   }"
                    + " }"
                    + "}";

    private static final String TOP_ANIME_BY_GENRES_QUERY =
            "query ($page: Int, $perPage: Int, $genres: [String]) {"
                    + " Page(page: $page, perPage: $perPage) {"
                    + "   pageInfo { currentPage hasNextPage }"
                    + "   media(type: ANIME, sort: POPULARITY_DESC, isAdult: false, format_in: [TV, TV_SHORT, MOVIE, ONA], genre_in: $genres) {"
                    + "     id"
                    + "     title { romaji english }"
                    + "     genres"
                    + "     averageScore"
                    + "     description"
                    + "     episodes"
                    + "     seasonYear"
                    + "     coverImage { large extraLarge }"
                    + "     trailer { id site }"
                    + "     studios(isMain: true) { nodes { name } }"
                    + "     relations { edges { relationType node { id type format } } }"
                    + "   }"
                    + " }"
                    + "}";

    private static final String SEARCH_ANIME_QUERY =
            "query ($search: String, $perPage: Int) {"
                    + " Page(page: 1, perPage: $perPage) {"
                    + "   pageInfo { currentPage hasNextPage }"
                    + "   media(type: ANIME, search: $search, sort: SEARCH_MATCH, isAdult: false) {"
                    + "     id"
                    + "     title { romaji english }"
                    + "     genres"
                    + "     averageScore"
                    + "     description"
                    + "     episodes"
                    + "     seasonYear"
                    + "     coverImage { large extraLarge }"
                    + "     trailer { id site }"
                    + "     studios(isMain: true) { nodes { name } }"
                    + "   }"
                    + " }"
                    + "}";

    private final AniListApiService api;
    private final AnimeRepository cacheRepository;
    private final PaginationCursorStore cursorStore;
    private final int perPage;
    private boolean hasNextPage = true;
    private String lastError;

    public AniListAnimeRepository(AniListApiService api, AnimeRepository cacheRepository) {
        this(api, cacheRepository, DEFAULT_PER_PAGE, new PaginationCursorStore.InMemory());
    }

    public AniListAnimeRepository(AniListApiService api, AnimeRepository cacheRepository, int perPage) {
        this(api, cacheRepository, perPage, new PaginationCursorStore.InMemory());
    }

    public AniListAnimeRepository(AniListApiService api, AnimeRepository cacheRepository,
                                  int perPage, PaginationCursorStore cursorStore) {
        this.api = Objects.requireNonNull(api, "AniListApiService null olamaz.");
        this.cacheRepository = cacheRepository;
        this.perPage = Math.max(1, Math.min(50, perPage));
        this.cursorStore = cursorStore == null ? new PaginationCursorStore.InMemory() : cursorStore;
    }

    public String getLastError() {
        return lastError;
    }

    public boolean hasNextPage() {
        return hasNextPage;
    }

    @Override
    public List<Anime> findAll() {
        if (cacheRepository != null) {
            List<Anime> cached = cacheRepository.findAll();
            if (!cached.isEmpty()) {
                return cached;
            }
        }
        return syncTopAnimes(cursorStore.getCursor(CURSOR_MAIN, 1), perPage);
    }

    @Override
    public boolean loadMore() {
        if (!hasNextPage) {
            return false;
        }
        int pageToFetch = cursorStore.getCursor(CURSOR_MAIN, 1);
        int before = cacheRepository == null ? 0 : cacheRepository.findAll().size();
        List<Anime> afterList = syncTopAnimes(pageToFetch, perPage);
        if (lastError != null) {
            return false;
        }
        cursorStore.setCursor(CURSOR_MAIN, pageToFetch + 1);
        return afterList.size() > before || !afterList.isEmpty();
    }

    @Override
    public boolean loadMoreForGenres(java.util.Set<String> turkishGenres) {
        if (turkishGenres == null || turkishGenres.isEmpty()) {
            return loadMore();
        }
        List<String> englishGenres = turkishGenres.stream()
                .map(GenreTranslator::toEnglish)
                .sorted()
                .distinct()
                .collect(Collectors.toList());
        String key = "anilist_genre_" + String.join(",", englishGenres);
        int pageToFetch = cursorStore.getCursor(key, 1);
        int before = cacheRepository == null ? 0 : cacheRepository.findAll().size();

        List<Anime> fetched = syncByEnglishGenres(englishGenres, pageToFetch, perPage);
        if (lastError != null) {
            return false;
        }
        cursorStore.setCursor(key, pageToFetch + 1);
        int after = cacheRepository == null ? fetched.size() : cacheRepository.findAll().size();
        return after > before || !fetched.isEmpty();
    }

    public List<Anime> syncByEnglishGenres(List<String> englishGenres, int page, int perPage) {
        this.lastError = null;
        Map<String, Object> vars = new HashMap<>();
        vars.put("page", Math.max(1, page));
        vars.put("perPage", Math.max(1, Math.min(50, perPage)));
        vars.put("genres", englishGenres);

        try {
            Response<AniListDtos.Response> response =
                    api.query(new AniListDtos.GraphQlRequest(TOP_ANIME_BY_GENRES_QUERY, vars)).execute();
            if (!response.isSuccessful()
                    || response.body() == null
                    || response.body().data == null
                    || response.body().data.Page == null
                    || response.body().data.Page.media == null) {
                this.lastError = "HTTP " + response.code() + " (" + response.message() + ")";
                return java.util.Collections.emptyList();
            }
            long now = System.currentTimeMillis();
            List<Anime> fetched = response.body().data.Page.media.stream()
                    .filter(media -> !AniListMapper.hasTvAnimePrequel(media))
                    .map(media -> AniListMapper.toAnime(media, now))
                    .filter(Objects::nonNull)
                    .filter(anime -> !TitleNormalizer.isSequelSeason(anime.getTitle()))
                    .collect(Collectors.toList());

            if (!fetched.isEmpty() && cacheRepository != null) {
                cacheRepository.saveAll(fetched);
            }
            return fetched;
        } catch (IOException e) {
            this.lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return java.util.Collections.emptyList();
        }
    }

    @Override
    public List<Anime> searchRemote(String query) {
        if (query == null || query.trim().length() < 2) {
            return java.util.Collections.emptyList();
        }
        this.lastError = null;
        Map<String, Object> vars = new HashMap<>();
        vars.put("search", query.trim());
        vars.put("perPage", 12);
        try {
            Response<AniListDtos.Response> response =
                    api.query(new AniListDtos.GraphQlRequest(SEARCH_ANIME_QUERY, vars)).execute();
            if (!response.isSuccessful()
                    || response.body() == null
                    || response.body().data == null
                    || response.body().data.Page == null
                    || response.body().data.Page.media == null) {
                return java.util.Collections.emptyList();
            }
            long now = System.currentTimeMillis();
            List<Anime> fetched = response.body().data.Page.media.stream()
                    .map(media -> AniListMapper.toAnime(media, now))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
            if (!fetched.isEmpty() && cacheRepository != null) {
                cacheRepository.saveAll(fetched);
            }
            return fetched;
        } catch (IOException e) {
            this.lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return java.util.Collections.emptyList();
        }
    }

    @Override
    public Optional<Anime> findById(int id) {
        return findAll().stream()
                .filter(anime -> anime.getId() == id)
                .findFirst();
    }

    @Override
    public void saveAll(List<Anime> animes) {
        if (cacheRepository != null) {
            cacheRepository.saveAll(animes);
        }
    }

    public List<Anime> syncTopAnimes(int page, int perPage) {
        this.lastError = null;
        Map<String, Object> vars = new HashMap<>();
        vars.put("page", Math.max(1, page));
        vars.put("perPage", Math.max(1, Math.min(50, perPage)));

        try {
            Response<AniListDtos.Response> response =
                    api.query(new AniListDtos.GraphQlRequest(TOP_ANIME_QUERY, vars)).execute();
            if (!response.isSuccessful()
                    || response.body() == null
                    || response.body().data == null
                    || response.body().data.Page == null
                    || response.body().data.Page.media == null) {
                this.lastError = "HTTP " + response.code() + " (" + response.message() + ")";
                return cacheRepository != null ? cacheRepository.findAll() : java.util.Collections.emptyList();
            }
            if (response.body().data.Page.pageInfo != null) {
                this.hasNextPage = response.body().data.Page.pageInfo.hasNextPage;
                int nextFromApi = response.body().data.Page.pageInfo.currentPage + 1;
                if (nextFromApi > cursorStore.getCursor(CURSOR_MAIN, 1)) {
                    cursorStore.setCursor(CURSOR_MAIN, nextFromApi);
                }
            }
            long now = System.currentTimeMillis();
            List<Anime> fetched = response.body().data.Page.media.stream()
                    .filter(media -> !AniListMapper.hasTvAnimePrequel(media))
                    .map(media -> AniListMapper.toAnime(media, now))
                    .filter(Objects::nonNull)
                    .filter(anime -> !TitleNormalizer.isSequelSeason(anime.getTitle()))
                    .collect(Collectors.toList());

            if (!fetched.isEmpty() && cacheRepository != null) {
                cacheRepository.saveAll(fetched);
                return cacheRepository.findAll();
            }
            return fetched;
        } catch (IOException e) {
            this.lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (cacheRepository != null) {
                return cacheRepository.findAll();
            }
            throw new DataAccessException("AniList API bağlantı hatası: " + e.getMessage(), e);
        }
    }
}

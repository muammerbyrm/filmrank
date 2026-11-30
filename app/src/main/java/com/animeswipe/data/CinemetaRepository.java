package com.animeswipe.data;

import com.animeswipe.data.cinemeta.CinemetaApiService;
import com.animeswipe.data.cinemeta.CinemetaDtos;
import com.animeswipe.data.cinemeta.CinemetaMapper;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import retrofit2.Call;
import retrofit2.Response;

/**
 * Film ve Dizi verilerini Cinemeta API üzerinden çeken, Room'a önbellekleyen,
 * sürekli sayfalama ({@code skip=0, 50, 100...}) ve kategori filtresi destekli {@link AnimeRepository}.
 */
public class CinemetaRepository implements AnimeRepository {
    private static final int PAGE_STEP = 50;

    private final MediaType mediaType;
    private final String catalogType; // "movie" veya "series"
    private final CinemetaApiService api;
    private final AnimeRepository cacheRepository;
    private final PaginationCursorStore cursorStore;
    private final String mainCursorKey;
    private String lastError;

    public CinemetaRepository(MediaType mediaType, CinemetaApiService api, AnimeRepository cacheRepository) {
        this(mediaType, api, cacheRepository, new PaginationCursorStore.InMemory());
    }

    public CinemetaRepository(MediaType mediaType, CinemetaApiService api,
                              AnimeRepository cacheRepository, PaginationCursorStore cursorStore) {
        if (mediaType != MediaType.MOVIE && mediaType != MediaType.SERIES) {
            throw new IllegalArgumentException("CinemetaRepository yalnızca MOVIE veya SERIES destekler.");
        }
        this.mediaType = mediaType;
        this.catalogType = mediaType == MediaType.MOVIE ? "movie" : "series";
        this.api = Objects.requireNonNull(api);
        this.cacheRepository = cacheRepository;
        this.cursorStore = cursorStore == null ? new PaginationCursorStore.InMemory() : cursorStore;
        this.mainCursorKey = "cinemeta_skip_" + this.catalogType;
    }

    public String getLastError() {
        return lastError;
    }

    @Override
    public List<Anime> findAll() {
        if (cacheRepository != null) {
            List<Anime> cached = cacheRepository.findAll();
            if (!cached.isEmpty()) {
                return cached;
            }
        }
        return syncPage(cursorStore.getCursor(mainCursorKey, 0));
    }

    @Override
    public Optional<Anime> findById(int id) {
        return findAll().stream()
                .filter(item -> item.getId() == id)
                .findFirst();
    }

    @Override
    public void saveAll(List<Anime> animes) {
        if (cacheRepository != null) {
            cacheRepository.saveAll(animes);
        }
    }

    public List<Anime> syncPage(int skip) {
        this.lastError = null;
        Call<CinemetaDtos.CatalogResponse> call = skip <= 0
                ? api.getTop(catalogType)
                : api.getTopSkip(catalogType, skip);
        List<Anime> fetched = executeCall(call);
        if (!fetched.isEmpty()) {
            int nextSkip = skip + PAGE_STEP;
            if (nextSkip > cursorStore.getCursor(mainCursorKey, 0)) {
                cursorStore.setCursor(mainCursorKey, nextSkip);
            }
            if (cacheRepository != null) {
                cacheRepository.saveAll(fetched);
                return cacheRepository.findAll();
            }
        }
        return cacheRepository != null ? cacheRepository.findAll() : fetched;
    }

    @Override
    public boolean loadMore() {
        int skipToFetch = cursorStore.getCursor(mainCursorKey, 0);
        int before = cacheRepository == null ? 0 : cacheRepository.findAll().size();
        List<Anime> afterList = syncPage(skipToFetch);
        if (lastError != null) {
            return false;
        }
        cursorStore.setCursor(mainCursorKey, skipToFetch + PAGE_STEP);
        return afterList.size() > before || !afterList.isEmpty();
    }

    @Override
    public boolean loadMoreForGenres(Set<String> turkishGenres) {
        if (turkishGenres == null || turkishGenres.isEmpty()) {
            return loadMore();
        }
        int before = cacheRepository == null ? 0 : cacheRepository.findAll().size();
        boolean anyFetched = false;
        for (String trGenre : turkishGenres) {
            String enGenre = GenreTranslator.toCinemetaEnglish(trGenre);
            String key = "cinemeta_genre_" + catalogType + "_" + enGenre;
            int skip = cursorStore.getCursor(key, 0);
            Call<CinemetaDtos.CatalogResponse> call = skip <= 0
                    ? api.getByGenre(catalogType, enGenre)
                    : api.getByGenreSkip(catalogType, enGenre, skip);
            List<Anime> fetched = executeCall(call);
            if (!fetched.isEmpty()) {
                anyFetched = true;
                if (cacheRepository != null) {
                    cacheRepository.saveAll(fetched);
                }
                cursorStore.setCursor(key, skip + PAGE_STEP);
            }
        }
        int after = cacheRepository == null ? 0 : cacheRepository.findAll().size();
        return after > before || anyFetched;
    }

    @Override
    public List<Anime> searchRemote(String query) {
        if (query == null || query.trim().length() < 2) {
            return Collections.emptyList();
        }
        this.lastError = null;
        List<Anime> fetched = executeCall(api.search(catalogType, query.trim()));
        if (!fetched.isEmpty() && cacheRepository != null) {
            cacheRepository.saveAll(fetched);
        }
        return fetched;
    }

    private List<Anime> executeCall(Call<CinemetaDtos.CatalogResponse> call) {
        try {
            Response<CinemetaDtos.CatalogResponse> response = call.execute();
            if (!response.isSuccessful() || response.body() == null || response.body().metas == null) {
                this.lastError = "HTTP " + response.code() + " (" + response.message() + ")";
                return Collections.emptyList();
            }
            long now = System.currentTimeMillis();
            return response.body().metas.stream()
                    .map(meta -> CinemetaMapper.toMediaItem(meta, mediaType, now))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            this.lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return Collections.emptyList();
        }
    }
}

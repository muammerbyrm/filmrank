package com.animeswipe.data;

import com.animeswipe.data.jikan.JikanApiService;
import com.animeswipe.data.jikan.JikanDtos;
import com.animeswipe.data.jikan.JikanMapper;
import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.Anime;
import com.animeswipe.model.Review;
import retrofit2.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Jikan v4 REST API üzerinden anime ve yorum çeken offline-first Repository implementasyonu.
 *
 * <p>Önbellek (cacheRepository) verilirse:
 * <ul>
 *   <li>{@link #findAll()} önce yerel önbelleğe bakar; önbellek boşsa API'den çekip önbelleğe yazar.</li>
 *   <li>{@link #syncTopAnimes(int, int)} API'den güncel kayıtları çekip yerel önbelleğe upsert eder.</li>
 *   <li>API erişilemez veya hız sınırına (429) takılırsa uygulama çökmez, yerel önbellekten devam eder.</li>
 * </ul>
 */
public class ApiAnimeRepository implements AnimeRepository {
    private static final long RATE_LIMIT_DELAY_MS = 400L;
    private static final int DEFAULT_PAGE_LIMIT = 25;

    private final JikanApiService api;
    private final AnimeRepository cacheRepository;
    private String lastError;

    public ApiAnimeRepository(JikanApiService api, AnimeRepository cacheRepository) {
        this.api = Objects.requireNonNull(api, "JikanApiService null olamaz.");
        this.cacheRepository = cacheRepository;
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
        return syncTopAnimes(1, DEFAULT_PAGE_LIMIT);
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

    /**
     * Jikan v4 /top/anime uç noktasından belirtilen sayfa sayısı kadar anime çeker
     * ve varsa yerel önbelleğe yazar (upsert).
     */
    public List<Anime> syncTopAnimes(int pages, int limitPerPage) {
        int safePages = Math.max(1, pages);
        int safeLimit = Math.max(1, Math.min(25, limitPerPage));
        List<Anime> fetched = new ArrayList<>();
        long now = System.currentTimeMillis();
        this.lastError = null;

        for (int page = 1; page <= safePages; page++) {
            try {
                Response<JikanDtos.AnimeListResponse> response = api.getTopAnime(page, safeLimit).execute();
                if (!response.isSuccessful() || response.body() == null || response.body().data == null) {
                    this.lastError = "HTTP " + response.code() + " (" + response.message() + ")";
                    if (fetched.isEmpty() && cacheRepository != null) {
                        return cacheRepository.findAll();
                    }
                    break;
                }
                List<Anime> pageAnimes = response.body().data.stream()
                        .map(dto -> JikanMapper.toAnime(dto, now))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());
                fetched.addAll(pageAnimes);

                if (page < safePages) {
                    sleepForRateLimit();
                }
            } catch (IOException e) {
                this.lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (!fetched.isEmpty()) {
                    break;
                }
                if (cacheRepository != null) {
                    return cacheRepository.findAll();
                }
                throw new DataAccessException("Jikan API bağlantı hatası: " + e.getMessage(), e);
            }
        }

        if (!fetched.isEmpty() && cacheRepository != null) {
            cacheRepository.saveAll(fetched);
            return cacheRepository.findAll();
        }
        return fetched;
    }

    /**
     * Belirtilen anime için Jikan v4 yorumlarını çeker.
     */
    public List<Review> fetchReviews(int animeId) {
        try {
            Response<JikanDtos.ReviewListResponse> response = api.getAnimeReviews(animeId, 1).execute();
            if (!response.isSuccessful() || response.body() == null || response.body().data == null) {
                return Collections.emptyList();
            }
            return response.body().data.stream()
                    .map(dto -> JikanMapper.toReview(animeId, dto))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    private static void sleepForRateLimit() {
        try {
            Thread.sleep(RATE_LIMIT_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

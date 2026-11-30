package com.animeswipe.sync;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.animeswipe.data.AniListAnimeRepository;
import com.animeswipe.data.CinemetaRepository;
import com.animeswipe.data.JsonUserRepository;
import com.animeswipe.data.PaginationCursorStore;
import com.animeswipe.data.anilist.AniListApiService;
import com.animeswipe.data.cinemeta.CinemetaApiService;
import com.animeswipe.data.local.AnimeDao;
import com.animeswipe.data.local.AppDatabase;
import com.animeswipe.data.local.RoomAnimeRepository;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.User;
import com.animeswipe.service.CachePruningService;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * WorkManager ile günde bir kez arka planda çalışan senkronizasyon görevi.
 * Kalıcı sayfalama imleçlerini ({@code animeswipe_prefs}) kullanarak AniList (Anime) ve
 * Cinemeta (Film & Dizi) kaynaklarından yeni sayfalar çeker, ardından tüm profillerin
 * kütüphanelerini koruyarak eski görülmüş kartları Room'dan budar.
 */
public class DailySyncWorker extends Worker {
    public static final String UNIQUE_WORK_NAME = "animeswipe_daily_sync";
    private static final String PREFS_NAME = "animeswipe_prefs";
    private static final String KEY_ACTIVE_USER_ID = "active_user_id";

    public DailySyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        PaginationCursorStore cursorStore = new PaginationCursorStore() {
            @Override
            public int getCursor(String key, int defaultValue) {
                return prefs.getInt("cursor_" + key, defaultValue);
            }

            @Override
            public void setCursor(String key, int value) {
                prefs.edit().putInt("cursor_" + key, value).apply();
            }
        };

        AnimeDao dao = AppDatabase.getInstance(ctx).animeDao();
        RoomAnimeRepository allMediaRepo = new RoomAnimeRepository(dao);

        boolean animeSynced = new AniListAnimeRepository(
                AniListApiService.create(),
                new RoomAnimeRepository(dao, MediaType.ANIME),
                25,
                cursorStore
        ).loadMore();

        CinemetaApiService cinemetaApi = CinemetaApiService.create();
        boolean movieSynced = new CinemetaRepository(
                MediaType.MOVIE,
                cinemetaApi,
                new RoomAnimeRepository(dao, MediaType.MOVIE),
                cursorStore
        ).loadMore();

        boolean seriesSynced = new CinemetaRepository(
                MediaType.SERIES,
                cinemetaApi,
                new RoomAnimeRepository(dao, MediaType.SERIES),
                cursorStore
        ).loadMore();

        // Animasyon film/dizi temizliği + tüm profillerin kütüphanelerini koruyan önbellek budaması
        allMediaRepo.purgeAnimatedCinemaEntries();
        try {
            JsonUserRepository userRepo = new JsonUserRepository(new File(ctx.getFilesDir(), "user.json"));
            List<User> allProfiles = userRepo.findAll();
            if (!allProfiles.isEmpty()) {
                String activeId = prefs.getString(KEY_ACTIVE_USER_ID, allProfiles.get(0).getId());
                User activeUser = userRepo.findById(activeId).orElse(allProfiles.get(0));
                new CachePruningService(allMediaRepo).pruneAll(
                        activeUser, allProfiles, Collections.emptySet());
            }
        } catch (RuntimeException ignored) {
            // Budama hatası senkronizasyon sonucunu bozmamalı
        }

        boolean anySynced = animeSynced || movieSynced || seriesSynced;
        return anySynced ? Result.success() : Result.retry();
    }
}

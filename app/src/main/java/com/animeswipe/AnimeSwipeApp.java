package com.animeswipe;

import android.app.Application;
import android.content.SharedPreferences;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.animeswipe.data.AniListAnimeRepository;
import com.animeswipe.data.AnimeRepository;
import com.animeswipe.data.CinemetaRepository;
import com.animeswipe.data.EpisodeCountResolver;
import com.animeswipe.data.NewReleasesRepository;
import com.animeswipe.data.ReleaseScheduleResolver;
import com.animeswipe.data.InMemoryReviewRepository;
import com.animeswipe.data.JsonAnimeRepository;
import com.animeswipe.data.JsonReviewRepository;
import com.animeswipe.data.JsonUserRepository;
import com.animeswipe.data.PaginationCursorStore;
import com.animeswipe.data.ProfileShareCodec;
import com.animeswipe.data.ReviewRepository;
import com.animeswipe.data.UserRepository;
import com.animeswipe.data.anilist.AniListApiService;
import com.animeswipe.data.anilist.AniListReviewFetcher;
import com.animeswipe.data.cinemeta.CinemetaApiService;
import com.animeswipe.data.local.AppDatabase;
import com.animeswipe.data.local.RoomAnimeRepository;
import com.animeswipe.data.tmdb.TmdbClient;
import com.animeswipe.llm.FallbackLlmClient;
import com.animeswipe.llm.GeminiLlmClient;
import com.animeswipe.llm.LlmClient;
import com.animeswipe.llm.LlmService;
import com.animeswipe.llm.MockLlmClient;
import com.animeswipe.media.ClipCatalog;
import com.animeswipe.media.HookSceneResolver;
import com.animeswipe.media.TrailerBlacklistStore;
import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.media.TurkishTrailerResolver;
import com.animeswipe.party.SwipePartyEngine;
import com.animeswipe.streaming.StreamingAvailability;
import com.animeswipe.streaming.TurkeyPlatform;
import com.animeswipe.streaming.TurkeyStreamingResolver;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.User;
import com.animeswipe.recommender.GenreWeightRecommender;
import com.animeswipe.recommender.GroupMatchRecommender;
import com.animeswipe.recommender.GroupMatchResult;
import com.animeswipe.recommender.MoodContext;
import com.animeswipe.recommender.PopularityRecommender;
import com.animeswipe.service.CachePruningService;
import com.animeswipe.service.FeedService;
import com.animeswipe.service.LibraryService;
import com.animeswipe.service.ReactionService;
import com.animeswipe.service.UserPersistenceListener;
import com.animeswipe.sync.DailySyncWorker;
import com.animeswipe.sync.EpisodeReleaseWorker;
import com.animeswipe.translate.FallbackTranslator;
import com.animeswipe.translate.GoogleFreeTranslator;
import com.animeswipe.translate.MyMemoryTranslator;
import com.animeswipe.translate.TranslationService;
import com.bumptech.glide.Glide;

import dagger.hilt.android.HiltAndroidApp;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Uygulama yaşam döngüsü boyunca paylaşılan bağımlılıkları (Room, AniList, Cinemeta Film/Dizi,
 * Recommender, LLM, Çeviri ve WorkManager) tek merkezden kuran Application sınıfı.
 */
@HiltAndroidApp
public class AnimeSwipeApp extends Application {
    private static final String DEFAULT_USER_ID = "local-user";
    private static final String PREFS_NAME = "animeswipe_prefs";
    private static final String KEY_ACTIVE_USER_ID = "active_user_id";
    private static final String KEY_AUTO_TRANSLATE = "auto_translate";
    private static final String KEY_TRAILER_LANGUAGE = "trailer_language_pref";
    private static final String KEY_WIFI_ONLY_VIDEO = "wifi_only_video";
    private static final String KEY_SUBSCRIBED_PLATFORMS = "subscribed_tr_platforms";
    private static final String KEY_PLATFORM_FILTER_ACTIVE = "platform_filter_active";
    private static final String KEY_ONBOARDING_PREFIX = "cold_start_done_";
    private static final long MAX_DISK_CACHE_BYTES = 35L * 1024L * 1024L; // 35 MB görsel önbellek sınırı

    private ExecutorService ioExecutor;
    private SharedPreferences prefs;
    private PaginationCursorStore cursorStore;
    private CachePruningService cachePruningService;
    private GroupMatchRecommender groupMatchRecommender;
    private final List<User> groupMatchParticipants = new java.util.ArrayList<>();
    private final Map<Integer, GroupMatchResult> groupMatchResultsById = new java.util.concurrent.ConcurrentHashMap<>();
    private RoomAnimeRepository allMediaRoomRepo;
    private AniListAnimeRepository aniListRepository;
    private CinemetaRepository movieRepository;
    private CinemetaRepository seriesRepository;
    private final Map<MediaType, AnimeRepository> repositoriesByType = new EnumMap<>(MediaType.class);
    private final Map<MediaType, FeedService> feedServicesByType = new EnumMap<>(MediaType.class);
    private MediaType activeMediaType = MediaType.ANIME;
    private TrailerLanguagePreference trailerLanguagePreference = TrailerLanguagePreference.TR_DUB;
    private volatile boolean memoryPressure = false;

    private UserRepository userRepository;
    private JsonReviewRepository reviewRepository;
    private AniListReviewFetcher aniListReviewFetcher;
    private LlmService llmService;
    private TranslationService translationService;
    private ClipCatalog clipCatalog;
    private HookSceneResolver hookSceneResolver;
    private TurkishTrailerResolver turkishTrailerResolver;
    private TrailerBlacklistStore trailerBlacklistStore;
    private TmdbClient tmdbClient;
    private EpisodeCountResolver episodeCountResolver;
    private ReleaseScheduleResolver releaseScheduleResolver;
    private NewReleasesRepository newReleasesRepository;
    private SwipePartyEngine swipePartyEngine;
    private TurkeyStreamingResolver turkeyStreamingResolver;
    private LibraryService libraryService;
    private ReactionService reactionService;
    private User currentUser;

    @Override
    public void onCreate() {
        super.onCreate();
        this.ioExecutor = Executors.newFixedThreadPool(8);
        this.prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        this.cursorStore = new PaginationCursorStore() {
            @Override
            public int getCursor(String key, int defaultValue) {
                return prefs.getInt("cursor_" + key, defaultValue);
            }

            @Override
            public void setCursor(String key, int value) {
                prefs.edit().putInt("cursor_" + key, value).apply();
            }
        };

        AppDatabase db = AppDatabase.getInstance(this);
        this.allMediaRoomRepo = new RoomAnimeRepository(db.animeDao());
        this.cachePruningService = new CachePruningService(allMediaRoomRepo);
        this.groupMatchRecommender = new GroupMatchRecommender();

        RoomAnimeRepository animeCache = new RoomAnimeRepository(db.animeDao(), MediaType.ANIME);
        RoomAnimeRepository movieCache = new RoomAnimeRepository(db.animeDao(), MediaType.MOVIE);
        RoomAnimeRepository seriesCache = new RoomAnimeRepository(db.animeDao(), MediaType.SERIES);

        CinemetaApiService cinemetaApi = CinemetaApiService.create();
        this.aniListRepository = new AniListAnimeRepository(AniListApiService.create(), animeCache, 25, cursorStore);
        this.movieRepository = new CinemetaRepository(MediaType.MOVIE, cinemetaApi, movieCache, cursorStore);
        this.seriesRepository = new CinemetaRepository(MediaType.SERIES, cinemetaApi, seriesCache, cursorStore);

        repositoriesByType.put(MediaType.ANIME, aniListRepository);
        repositoriesByType.put(MediaType.MOVIE, movieRepository);
        repositoriesByType.put(MediaType.SERIES, seriesRepository);

        this.userRepository = new JsonUserRepository(new File(getFilesDir(), "user.json"));
        this.reviewRepository = loadBundledReviews();
        this.aniListReviewFetcher = new AniListReviewFetcher();
        LlmClient mockLlm = new MockLlmClient();
        boolean hasGemini = (BuildConfig.GEMINI_PROXY_BASE_URL != null && !BuildConfig.GEMINI_PROXY_BASE_URL.isEmpty())
                || (BuildConfig.GEMINI_API_KEY != null && !BuildConfig.GEMINI_API_KEY.isEmpty());
        LlmClient activeLlm = hasGemini
                ? new FallbackLlmClient(new GeminiLlmClient(BuildConfig.GEMINI_API_KEY, BuildConfig.GEMINI_PROXY_BASE_URL), mockLlm)
                : mockLlm;
        this.llmService = new LlmService(activeLlm);
        TrailerLanguagePreference legacyDefault = prefs.getBoolean(KEY_AUTO_TRANSLATE, true)
                ? TrailerLanguagePreference.TR_DUB
                : TrailerLanguagePreference.ENGLISH;
        this.trailerLanguagePreference = TrailerLanguagePreference.fromNameSafe(
                prefs.getString(KEY_TRAILER_LANGUAGE, null), legacyDefault);
        this.translationService = new TranslationService(
                new FallbackTranslator(new GoogleFreeTranslator(), new MyMemoryTranslator()),
                this.trailerLanguagePreference.usesTurkishMetadata()
        );
        this.clipCatalog = loadClipCatalog();
        this.hookSceneResolver = new HookSceneResolver();
        this.turkeyStreamingResolver = new TurkeyStreamingResolver();
        this.trailerBlacklistStore = new TrailerBlacklistStore(prefs);
        this.tmdbClient = new TmdbClient(BuildConfig.TMDB_API_KEY, BuildConfig.TMDB_PROXY_BASE_URL);
        this.episodeCountResolver = new EpisodeCountResolver();
        this.releaseScheduleResolver = new ReleaseScheduleResolver();
        this.newReleasesRepository = new NewReleasesRepository();
        this.swipePartyEngine = new SwipePartyEngine();
        this.turkishTrailerResolver = new TurkishTrailerResolver(
                null,
                new TurkishTrailerResolver.TitleTranslator() {
                    @Override
                    public String translateTitleToTurkish(String englishTitle) {
                        String officialTr = turkeyStreamingResolver.getCachedOfficialTurkishTitle(englishTitle);
                        if (officialTr != null && !officialTr.isEmpty()) {
                            return officialTr;
                        }
                        return translationService.formatSynopsis(englishTitle);
                    }

                    @Override
                    public String translateTitleToTurkish(Anime item) {
                        if (item == null) return null;
                        String officialAlt = turkeyStreamingResolver.resolveBestAlternateTitleBlocking(item);
                        if (officialAlt != null && !officialAlt.isEmpty()) {
                            return officialAlt;
                        }
                        return translationService.formatSynopsis(item.getTitle());
                    }
                },
                this.tmdbClient,
                this.trailerBlacklistStore
        );

        // Kütüphane tüm içerik türlerini (Anime + Film + Dizi) tek veritabanından okur
        this.libraryService = new LibraryService(allMediaRoomRepo);

        for (MediaType type : MediaType.values()) {
            feedServicesByType.put(type, new FeedService(
                    repositoriesByType.get(type),
                    new GenreWeightRecommender(),
                    new PopularityRecommender(),
                    llmService
            ));
        }

        this.reactionService = new ReactionService();
        this.reactionService.addListener(libraryService);
        this.reactionService.addListener(new UserPersistenceListener(userRepository));

        String savedUserId = prefs.getString(KEY_ACTIVE_USER_ID, DEFAULT_USER_ID);
        this.currentUser = userRepository.findById(savedUserId)
                .orElseGet(() -> {
                    List<User> all = userRepository.findAll();
                    if (!all.isEmpty()) {
                        return all.get(0);
                    }
                    User first = new User(DEFAULT_USER_ID, "Ben");
                    userRepository.save(first);
                    return first;
                });
        prefs.edit().putString(KEY_ACTIVE_USER_ID, currentUser.getId()).apply();

        ioExecutor.execute(() -> {
            if (currentUser.getTasteProfile().applyTimeDecayIfNeeded(System.currentTimeMillis())) {
                userRepository.save(currentUser);
            }
        });

        scheduleDailySync();
        scheduleEpisodeAlerts();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            memoryPressure = true;
        } else if (level <= TRIM_MEMORY_UI_HIDDEN) {
            memoryPressure = false;
        }
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) {
            Glide.get(this).clearMemory();
        }
    }

    public boolean isUnderMemoryPressure() {
        return memoryPressure;
    }

    /**
     * Seçilen içerik türü (Anime / Film / Dizi) için veritabanı boşsa ilk 50 kaydı çeker.
     * Arka plan iş parçacığında çağrılmalıdır.
     */
    public void ensureInitialDataLoaded(MediaType mediaType) {
        // Önceki sürümden kalan animasyon film/dizilerini yerel veritabanından temizle
        allMediaRoomRepo.purgeAnimatedCinemaEntries();
        if (allMediaRoomRepo.countByType(mediaType) == 0) {
            if (mediaType == MediaType.ANIME) {
                List<Anime> synced = aniListRepository.syncTopAnimes(
                        cursorStore.getCursor("anilist_page_main", 1), 25);
                if (synced.isEmpty()) {
                    try {
                        List<Anime> bundled = JsonAnimeRepository.readFromStream(getAssets().open("animes.json"));
                        allMediaRoomRepo.saveAll(bundled);
                    } catch (IOException ignored) {
                        // Asset okunamazsa boş liste kalır
                    }
                }
            } else if (mediaType == MediaType.MOVIE) {
                movieRepository.syncPage(cursorStore.getCursor("cinemeta_skip_movie", 0));
            } else if (mediaType == MediaType.SERIES) {
                seriesRepository.syncPage(cursorStore.getCursor("cinemeta_skip_series", 0));
            }
        }
        backfillSeenSeriesKeys();
        cachePruningService.pruneAll(currentUser, userRepository.findAll(), Collections.emptySet());
        trimImageCacheIfNeeded();
    }

    /**
     * Görülmüş ve kütüphaneye kaydedilmemiş eski kartları Room'dan otomatik siler;
     * tüm profillerin kütüphaneleri (İzlenecek / İzliyorum / İzledim) ve aktif kartlar asla silinmez.
     */
    public void pruneCacheAsync(Collection<Integer> activeWindowIds) {
        ioExecutor.execute(() -> {
            cachePruningService.pruneAll(currentUser, userRepository.findAll(), activeWindowIds);
            trimImageCacheIfNeeded();
        });
    }

    // ------------------------------------------------------------------ Çoklu Profil Yönetimi

    public List<User> getAllProfiles() {
        List<User> all = userRepository.findAll();
        if (all.isEmpty() && currentUser != null) {
            userRepository.save(currentUser);
            return Collections.singletonList(currentUser);
        }
        return all;
    }

    public User createProfile(String name) {
        String cleanName = (name == null || name.trim().isEmpty()) ? "Yeni Profil" : name.trim();
        String id = "u-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        User created = new User(id, cleanName);
        userRepository.save(created);
        return created;
    }

    public User importProfileFromCode(String code) {
        User imported = ProfileShareCodec.decodeAsImportedProfile(code);
        userRepository.save(imported);
        return imported;
    }

    public void switchProfile(String userId) {
        User target = userRepository.findById(userId).orElse(null);
        if (target == null) return;
        userRepository.save(currentUser);
        this.currentUser = target;
        prefs.edit().putString(KEY_ACTIVE_USER_ID, target.getId()).apply();
        exitGroupMatch();
        for (FeedService fs : feedServicesByType.values()) {
            fs.invalidate();
        }
    }

    public boolean deleteProfile(String userId) {
        List<User> all = getAllProfiles();
        if (all.size() <= 1) {
            return false; // Son kalan profil silinemez
        }
        boolean deleted = userRepository.deleteById(userId);
        if (deleted && currentUser.getId().equals(userId)) {
            List<User> remaining = userRepository.findAll();
            if (!remaining.isEmpty()) {
                this.currentUser = remaining.get(0);
                prefs.edit().putString(KEY_ACTIVE_USER_ID, currentUser.getId()).apply();
            }
        }
        exitGroupMatch();
        return deleted;
    }

    // ------------------------------------------------------------------ "Birlikte Ne İzlesek?" Modu

    public void startGroupMatch(List<User> participants) {
        groupMatchParticipants.clear();
        groupMatchResultsById.clear();
        if (participants != null && participants.size() >= 2) {
            // Güncel disk kopyalarını yükle
            for (User p : participants) {
                User fresh = p.getId().equals(currentUser.getId())
                        ? currentUser
                        : userRepository.findById(p.getId()).orElse(p);
                groupMatchParticipants.add(fresh);
            }
        }
    }

    public void exitGroupMatch() {
        groupMatchParticipants.clear();
        groupMatchResultsById.clear();
    }

    public boolean isGroupMatchActive() {
        return groupMatchParticipants.size() >= 2;
    }

    public List<User> getGroupMatchParticipants() {
        return Collections.unmodifiableList(groupMatchParticipants);
    }

    public GroupMatchResult getGroupMatchResult(int animeId) {
        return groupMatchResultsById.get(animeId);
    }

    /**
     * Aktif içerik türünde (Anime / Film / Dizi) katılımcılar için en yüksek ortak uyum
     * skoruna sahip yapımları hesaplar (aktif kategori filtresine de uyar).
     */
    public List<Anime> computeGroupMatchFeed(MediaType mediaType, int limit) {
        if (!isGroupMatchActive()) {
            return Collections.emptyList();
        }
        ensureInitialDataLoaded(mediaType);
        java.util.Set<String> genreFilter = feedServicesByType.get(mediaType).getGenreFilter();
        List<Anime> pool = filterPoolByGenres(repositoriesByType.get(mediaType).findAll(), genreFilter);
        List<GroupMatchResult> matched = groupMatchRecommender.match(groupMatchParticipants, pool, limit);
        if (matched.size() < 6) {
            boolean loaded = genreFilter.isEmpty()
                    ? repositoriesByType.get(mediaType).loadMore()
                    : repositoriesByType.get(mediaType).loadMoreForGenres(genreFilter);
            if (loaded) {
                pool = filterPoolByGenres(repositoriesByType.get(mediaType).findAll(), genreFilter);
                matched = groupMatchRecommender.match(groupMatchParticipants, pool, limit);
            }
        }
        groupMatchResultsById.clear();
        List<Anime> items = new java.util.ArrayList<>();
        for (GroupMatchResult r : matched) {
            groupMatchResultsById.put(r.getItem().getId(), r);
            items.add(r.getItem());
        }
        return items;
    }

    private static List<Anime> filterPoolByGenres(List<Anime> pool, java.util.Set<String> genreFilter) {
        if (genreFilter == null || genreFilter.isEmpty()) {
            return pool;
        }
        List<Anime> filtered = new java.util.ArrayList<>();
        for (Anime anime : pool) {
            for (String g : anime.getGenres()) {
                if (genreFilter.contains(g)) {
                    filtered.add(anime);
                    break;
                }
            }
        }
        return filtered;
    }

    public int getGroupCompatibilityPercent() {
        if (groupMatchParticipants.size() < 2) return 0;
        int sum = 0;
        int pairs = 0;
        for (int i = 0; i < groupMatchParticipants.size(); i++) {
            for (int j = i + 1; j < groupMatchParticipants.size(); j++) {
                sum += GroupMatchRecommender.computeCosineCompatibility(
                        groupMatchParticipants.get(i).getTasteProfile(),
                        groupMatchParticipants.get(j).getTasteProfile()
                );
                pairs++;
            }
        }
        return pairs == 0 ? 50 : sum / pairs;
    }

    private void trimImageCacheIfNeeded() {
        long size = directorySize(getCacheDir());
        if (size > MAX_DISK_CACHE_BYTES) {
            Glide.get(this).clearDiskCache();
        }
    }

    public long getCacheSizeBytes() {
        return directorySize(getCacheDir());
    }

    private static long directorySize(File dir) {
        if (dir == null || !dir.exists()) return 0L;
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long total = 0L;
        for (File f : files) {
            total += f.isDirectory() ? directorySize(f) : f.length();
        }
        return total;
    }

    public void ensureInitialDataLoaded() {
        ensureInitialDataLoaded(activeMediaType);
    }

    private void backfillSeenSeriesKeys() {
        if (currentUser == null || currentUser.getTasteProfile().getSeenAnimeIds().isEmpty()) {
            return;
        }
        int before = currentUser.getTasteProfile().getSeenSeriesKeys().size();
        for (Anime anime : allMediaRoomRepo.findAll()) {
            if (currentUser.getTasteProfile().hasSeen(anime.getId())) {
                currentUser.getTasteProfile().markSeen(anime);
            }
        }
        if (currentUser.getTasteProfile().getSeenSeriesKeys().size() > before) {
            userRepository.save(currentUser);
        }
    }

    private JsonReviewRepository loadBundledReviews() {
        File userReviewsFile = new File(getFilesDir(), "user_reviews.json");
        try {
            return new JsonReviewRepository(userReviewsFile, getAssets().open("reviews.json"));
        } catch (IOException e) {
            return new JsonReviewRepository(userReviewsFile, null);
        }
    }

    private ClipCatalog loadClipCatalog() {
        try {
            return ClipCatalog.fromStream(getAssets().open("clips.json"));
        } catch (IOException e) {
            return new ClipCatalog();
        }
    }

    private void scheduleDailySync() {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                DailySyncWorker.class, 24, TimeUnit.HOURS
        ).setConstraints(constraints).build();

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                DailySyncWorker.UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
        );
    }

    private void scheduleEpisodeAlerts() {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                EpisodeReleaseWorker.class, 12, TimeUnit.HOURS
        ).setConstraints(constraints).build();

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                EpisodeReleaseWorker.UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
        );
    }

    public void setGlobalMoodContext(MoodContext mood) {
        for (FeedService fs : feedServicesByType.values()) {
            fs.setMoodContext(mood);
        }
    }

    public TmdbClient getTmdbClient() {
        return tmdbClient;
    }

    public EpisodeCountResolver getEpisodeCountResolver() {
        return episodeCountResolver;
    }

    public TrailerBlacklistStore getTrailerBlacklistStore() {
        return trailerBlacklistStore;
    }

    public SwipePartyEngine getSwipePartyEngine() {
        return swipePartyEngine;
    }

    public MediaType getActiveMediaType() {
        return activeMediaType;
    }

    public void setActiveMediaType(MediaType activeMediaType) {
        this.activeMediaType = activeMediaType == null ? MediaType.ANIME : activeMediaType;
    }

    public AnimeRepository getActiveRepository() {
        return repositoriesByType.get(activeMediaType);
    }

    public FeedService getFeedService() {
        return feedServicesByType.get(activeMediaType);
    }

    public FeedService getFeedService(MediaType type) {
        return feedServicesByType.get(type);
    }

    public ExecutorService getIoExecutor() {
        return ioExecutor;
    }

    public AniListAnimeRepository getAniListRepository() {
        return aniListRepository;
    }

    public CinemetaRepository getMovieRepository() {
        return movieRepository;
    }

    public CinemetaRepository getSeriesRepository() {
        return seriesRepository;
    }

    public RoomAnimeRepository getRoomAnimeRepository() {
        return allMediaRoomRepo;
    }

    public UserRepository getUserRepository() {
        return userRepository;
    }

    public ReviewRepository getReviewRepository() {
        return reviewRepository;
    }

    public JsonReviewRepository getJsonReviewRepository() {
        return reviewRepository;
    }

    public AniListReviewFetcher getAniListReviewFetcher() {
        return aniListReviewFetcher;
    }

    public LlmService getLlmService() {
        return llmService;
    }

    public TranslationService getTranslationService() {
        return translationService;
    }

    public ClipCatalog getClipCatalog() {
        return clipCatalog;
    }

    public HookSceneResolver getHookSceneResolver() {
        return hookSceneResolver;
    }

    public TurkishTrailerResolver getTurkishTrailerResolver() {
        return turkishTrailerResolver;
    }

    public TurkeyStreamingResolver getTurkeyStreamingResolver() {
        return turkeyStreamingResolver;
    }

    // ------------------------------------------------------------------ Soğuk Başlangıç (Cold Start)

    public boolean needsColdStartOnboarding(User user) {
        if (user == null) return false;
        if (prefs.getBoolean(KEY_ONBOARDING_PREFIX + user.getId(), false)) {
            return false;
        }
        return user.getTasteProfile().getGenreWeights().isEmpty()
                && user.getTasteProfile().getSeenAnimeIds().isEmpty();
    }

    public void markColdStartCompleted(User user) {
        if (user == null) return;
        prefs.edit().putBoolean(KEY_ONBOARDING_PREFIX + user.getId(), true).apply();
        ioExecutor.execute(() -> userRepository.save(user));
        for (FeedService fs : feedServicesByType.values()) {
            fs.invalidate();
        }
    }

    // ------------------------------------------------------------------ Türkiye Platform Abonelikleri

    public java.util.Set<TurkeyPlatform> getSubscribedPlatforms() {
        java.util.Set<String> raw = prefs.getStringSet(KEY_SUBSCRIBED_PLATFORMS, Collections.emptySet());
        java.util.EnumSet<TurkeyPlatform> result = java.util.EnumSet.noneOf(TurkeyPlatform.class);
        if (raw != null) {
            for (String s : raw) {
                TurkeyPlatform p = TurkeyPlatform.fromNameSafe(s);
                if (p != null) result.add(p);
            }
        }
        return result;
    }

    public void setSubscribedPlatforms(Collection<TurkeyPlatform> platforms) {
        java.util.Set<String> encoded = new java.util.HashSet<>();
        if (platforms != null) {
            for (TurkeyPlatform p : platforms) {
                if (p != null) encoded.add(p.name());
            }
        }
        prefs.edit().putStringSet(KEY_SUBSCRIBED_PLATFORMS, encoded).apply();
        if (encoded.isEmpty()) {
            setPlatformFilterActive(false);
        }
    }

    public boolean isPlatformFilterActive() {
        return prefs.getBoolean(KEY_PLATFORM_FILTER_ACTIVE, false) && !getSubscribedPlatforms().isEmpty();
    }

    public void setPlatformFilterActive(boolean active) {
        prefs.edit().putBoolean(KEY_PLATFORM_FILTER_ACTIVE, active && !getSubscribedPlatforms().isEmpty()).apply();
        for (FeedService fs : feedServicesByType.values()) {
            fs.invalidate();
        }
    }

    /**
     * Kullanıcının abone olduğu Türkiye platformlarındaki canlı yapımları (JustWatch TR)
     * çekip kullanıcının zevk profiline göre sıralar ve Room'a kaydeder (detay/kütüphane uyumlu).
     */
    public List<Anime> computePlatformFilteredFeed(MediaType mediaType, int limit) {
        return computePlatformFilteredFeed(mediaType, limit, true);
    }

    public List<Anime> computePlatformFilteredFeed(MediaType mediaType, int limit, boolean resetPagination) {
        java.util.Set<TurkeyPlatform> subscribed = getSubscribedPlatforms();
        if (subscribed.isEmpty()) {
            return Collections.emptyList();
        }
        java.util.Set<String> genreFilter = feedServicesByType.get(mediaType).getGenreFilter();
        List<Anime> liveCatalog = turkeyStreamingResolver.fetchCatalogForPlatforms(
                subscribed, mediaType, genreFilter, limit + 10, resetPagination);

        List<Anime> fresh = new java.util.ArrayList<>();
        java.util.Set<String> seenKeys = new java.util.HashSet<>();
        for (Anime item : liveCatalog) {
            if (currentUser.getTasteProfile().hasSeen(item)) continue;
            String seriesKey = com.animeswipe.model.TitleNormalizer.seriesKey(item.getTitle());
            if (!seenKeys.add(seriesKey)) continue;
            fresh.add(item);
        }
        if (!fresh.isEmpty()) {
            allMediaRoomRepo.saveAll(fresh);
        }

        // Kullanıcının zevk profili varsa kişiselleştirilmiş, yoksa puana göre sırala
        com.animeswipe.recommender.Recommender ranker = currentUser.getTasteProfile().getGenreWeights().isEmpty()
                ? new PopularityRecommender()
                : new GenreWeightRecommender();
        List<Anime> ranked = ranker.recommend(currentUser.getTasteProfile(), fresh, limit);
        return ranked.isEmpty() ? fresh : ranked;
    }

    public LibraryService getLibraryService() {
        return libraryService;
    }

    public ReleaseScheduleResolver getReleaseScheduleResolver() {
        return releaseScheduleResolver;
    }

    public NewReleasesRepository getNewReleasesRepository() {
        return newReleasesRepository;
    }

    public ReactionService getReactionService() {
        return reactionService;
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public TrailerLanguagePreference getTrailerLanguagePreference() {
        return trailerLanguagePreference;
    }

    public void setTrailerLanguagePreference(TrailerLanguagePreference preference) {
        TrailerLanguagePreference safe = preference == null ? TrailerLanguagePreference.TR_DUB : preference;
        this.trailerLanguagePreference = safe;
        translationService.setAutoTranslate(safe.usesTurkishMetadata());
        prefs.edit()
                .putString(KEY_TRAILER_LANGUAGE, safe.name())
                .putBoolean(KEY_AUTO_TRANSLATE, safe.usesTurkishMetadata())
                .apply();
    }

    public boolean isAutoTranslateEnabled() {
        return trailerLanguagePreference.usesTurkishMetadata();
    }

    public void setAutoTranslateEnabled(boolean enabled) {
        setTrailerLanguagePreference(enabled ? TrailerLanguagePreference.TR_DUB : TrailerLanguagePreference.ENGLISH);
    }

    public boolean isWifiOnlyAutoPlay() {
        return prefs.getBoolean(KEY_WIFI_ONLY_VIDEO, false);
    }

    public void setWifiOnlyAutoPlay(boolean wifiOnly) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_VIDEO, wifiOnly).apply();
    }
}

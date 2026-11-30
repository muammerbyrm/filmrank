package com.animeswipe.service;

import com.animeswipe.data.AnimeRepository;
import com.animeswipe.exception.EmptyFeedException;
import com.animeswipe.llm.LlmService;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.TitleNormalizer;
import com.animeswipe.model.User;
import com.animeswipe.recommender.GenreWeightRecommender;
import com.animeswipe.recommender.MoodContext;
import com.animeswipe.recommender.Recommender;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Kart akışını yöneten servis. Veri deposunu ve öneri algoritmasını iş parçacığı güvenli
 * şekilde birleştirir.
 *
 * <p>{@link #nextBatch} metodu önden yüklenen kartları henüz kullanıcı gerçekten izlemeden
 * "görüldü" olarak işaretlemez; yalnızca aktif sıradaki tekrarları önler.
 */
public class FeedService {
    public static final int BATCH_SIZE = GenreWeightRecommender.EXPLORATION_INTERVAL;

    private final AnimeRepository animeRepository;
    private final Recommender recommender;
    private final Recommender coldStartRecommender;
    private final LlmService llmService;
    private final Deque<Anime> buffer = new ArrayDeque<>();
    private final Set<String> activeGenreFilter = new TreeSet<>();
    private MoodContext activeMoodContext = MoodContext.BALANCED;

    public FeedService(AnimeRepository animeRepository, Recommender recommender,
                       Recommender coldStartRecommender, LlmService llmService) {
        this.animeRepository = Objects.requireNonNull(animeRepository);
        this.recommender = Objects.requireNonNull(recommender);
        this.coldStartRecommender = coldStartRecommender == null ? recommender : coldStartRecommender;
        this.llmService = llmService;
    }

    /**
     * Sıradaki tek kartı döndürür ve "görüldü" olarak işaretler (konsol / geriye dönük uyumluluk).
     *
     * @throws EmptyFeedException gösterilecek yeni anime kalmadıysa
     */
    public synchronized Anime next(User user) {
        TasteProfile profile = user.getTasteProfile();
        buffer.removeIf(profile::hasSeen);
        if (buffer.isEmpty()) {
            refill(profile, Collections.emptySet(), Collections.emptySet());
        }
        if (buffer.isEmpty()) {
            throw new EmptyFeedException("Tüm animeleri gördün! Yeni içerik için senkronizasyonu bekle.");
        }
        Anime anime = buffer.pollFirst();
        profile.markSeen(anime);
        return anime;
    }

    /**
     * Ön-yükleme için en fazla {@code count} adet benzersiz öneri döndürür ve
     * <b>henüz kullanıcı görmeden {@code markSeen} yapmaz</b>.
     */
    public synchronized List<Anime> nextBatch(User user, int count,
                                              Set<Integer> queuedIds,
                                              Set<String> queuedSeriesKeys) {
        if (user == null || count <= 0) {
            return Collections.emptyList();
        }
        TasteProfile profile = user.getTasteProfile();
        Set<Integer> excludedIds = queuedIds == null ? new HashSet<>() : new HashSet<>(queuedIds);
        Set<String> excludedKeys = queuedSeriesKeys == null ? new HashSet<>() : new HashSet<>(queuedSeriesKeys);

        List<Anime> batch = new ArrayList<>();
        while (batch.size() < count) {
            buffer.removeIf(anime -> isExcluded(anime, profile, excludedIds, excludedKeys));
            if (buffer.isEmpty()) {
                refill(profile, excludedIds, excludedKeys);
                buffer.removeIf(anime -> isExcluded(anime, profile, excludedIds, excludedKeys));
                if (buffer.isEmpty()) {
                    break;
                }
            }
            Anime item = buffer.pollFirst();
            if (item == null || isExcluded(item, profile, excludedIds, excludedKeys)) {
                continue;
            }
            batch.add(item);
            excludedIds.add(item.getId());
            String key = TitleNormalizer.seriesKey(item.getTitle());
            if (!key.isEmpty()) {
                excludedKeys.add(key);
            }
            if (queuedIds != null) {
                queuedIds.add(item.getId());
            }
            if (queuedSeriesKeys != null && !key.isEmpty()) {
                queuedSeriesKeys.add(key);
            }
        }
        return batch;
    }

    private static boolean isExcluded(Anime anime, TasteProfile profile,
                                      Set<Integer> excludedIds, Set<String> excludedKeys) {
        if (anime == null || profile.hasSeen(anime) || excludedIds.contains(anime.getId())) {
            return true;
        }
        return !excludedKeys.isEmpty() && TitleNormalizer.matchesAny(anime.getTitle(), excludedKeys);
    }

    /** Hangi algoritmanın kullanılacağını belirler (Strategy seçimi). */
    public Recommender currentRecommender(TasteProfile profile) {
        return profile.getGenreWeights().isEmpty() ? coldStartRecommender : recommender;
    }

    /** Tamponu boşaltır; bir sonraki çağrı güncel profile göre yeni parti üretir. */
    public synchronized void invalidate() {
        buffer.clear();
    }

    /**
     * Sadece seçilen kategorilerdeki (türlerdeki) animeleri kaydırmak için filtre ayarlar.
     * Boş veya null verilirse filtre kalkar.
     */
    public synchronized void setGenreFilter(Set<String> genres) {
        activeGenreFilter.clear();
        if (genres != null) {
            for (String g : genres) {
                if (g != null && !g.trim().isEmpty()) {
                    activeGenreFilter.add(g.trim());
                }
            }
        }
        buffer.clear();
    }

    public synchronized Set<String> getGenreFilter() {
        return Collections.unmodifiableSet(new TreeSet<>(activeGenreFilter));
    }

    public synchronized boolean hasGenreFilter() {
        return !activeGenreFilter.isEmpty();
    }

    public synchronized void clearGenreFilter() {
        activeGenreFilter.clear();
        buffer.clear();
    }

    public synchronized MoodContext getMoodContext() {
        return activeMoodContext;
    }

    public synchronized void setMoodContext(MoodContext moodContext) {
        MoodContext safe = moodContext == null ? MoodContext.BALANCED : moodContext;
        if (this.activeMoodContext != safe) {
            this.activeMoodContext = safe;
            buffer.clear();
        }
    }

    /**
     * Hibrit canlı arama:
     * <ol>
     *   <li>Yerel başlık / stüdyo doğrudan eşleşmeleri</li>
     *   <li>Uzak API canlı araması (AniList / Cinemeta)</li>
     *   <li>Yerel özet eşleşmesi + LLM doğal dil tür çıkarımı</li>
     * </ol>
     * Sonuçlar öncelik sırasıyla birleştirilir ve aynı serinin tekrarları ayıklanır.
     */
    public List<Anime> search(String query) {
        if (query == null || query.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String trimmed = query.trim();
        String lower = trimmed.toLowerCase(new java.util.Locale("tr", "TR"));
        List<Anime> all = animeRepository.findAll();

        // 1. Katman: Doğrudan yerel başlık veya stüdyo eşleşmesi (1. sezonlar devam sezonlarından önce)
        List<Anime> directMatches = all.stream()
                .filter(a -> a.getTitle().toLowerCase(java.util.Locale.ROOT).contains(lower)
                        || a.getStudio().toLowerCase(java.util.Locale.ROOT).contains(lower))
                .sorted(Comparator
                        .comparing((Anime a) -> a.getMediaType() != MediaType.MOVIE
                                && TitleNormalizer.isSequelSeason(a.getTitle()))
                        .thenComparing(Comparator.comparingDouble(Anime::getScore).reversed()))
                .collect(Collectors.toList());

        // 2. Katman: Uzak API canlı araması (AniList / Cinemeta)
        List<Anime> remoteMatches = Collections.emptyList();
        if (trimmed.length() >= 2) {
            try {
                remoteMatches = animeRepository.searchRemote(trimmed).stream()
                        .sorted(Comparator
                                .comparing((Anime a) -> a.getMediaType() != MediaType.MOVIE
                                        && TitleNormalizer.isSequelSeason(a.getTitle()))
                                .thenComparing(Comparator.comparingDouble(Anime::getScore).reversed()))
                        .collect(Collectors.toList());
            } catch (RuntimeException ignored) {
                remoteMatches = Collections.emptyList();
            }
        }

        // 3. Katman: Yerel özet eşleşmesi + LLM doğal dil tür analizi
        List<Anime> semanticMatches = new ArrayList<>();
        if (llmService != null) {
            List<String> genres = llmService.parseSearchQuery(trimmed, availableGenres(all));
            if (!genres.isEmpty()) {
                semanticMatches.addAll(all.stream()
                        .filter(anime -> anime.getGenres().containsAll(genres)
                                || anime.getGenres().stream().anyMatch(genres::contains))
                        .sorted(Comparator
                                .comparingLong((Anime anime) -> anime.getGenres().stream().filter(genres::contains).count())
                                .reversed()
                                .thenComparing(Comparator.comparingDouble(Anime::getScore).reversed()))
                        .collect(Collectors.toList()));
            }
        }
        if (lower.length() >= 3) {
            for (Anime anime : all) {
                if (anime.getSynopsis().toLowerCase(java.util.Locale.ROOT).contains(lower)) {
                    semanticMatches.add(anime);
                }
            }
        }

        List<Anime> combined = new ArrayList<>();
        combined.addAll(directMatches);
        combined.addAll(remoteMatches);
        combined.addAll(semanticMatches);

        List<Anime> deduplicated = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();
        List<String> seenKeys = new ArrayList<>();
        for (Anime anime : combined) {
            if (anime == null || !seenIds.add(anime.getId())) continue;
            if (!TitleNormalizer.matchesAny(anime.getTitle(), seenKeys)) {
                deduplicated.add(anime);
                String key = TitleNormalizer.seriesKey(anime.getTitle());
                if (!key.isEmpty()) {
                    seenKeys.add(key);
                }
            }
        }
        return deduplicated;
    }

    /** Veri havuzundaki tüm benzersiz türler (alfabetik). */
    public Set<String> availableGenres() {
        return availableGenres(animeRepository.findAll());
    }

    private static Set<String> availableGenres(List<Anime> animes) {
        return animes.stream()
                .flatMap(anime -> anime.getGenres().stream())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private void refill(TasteProfile profile, Set<Integer> excludedIds, Set<String> excludedKeys) {
        List<Anime> candidatePool = filterCandidatePool(animeRepository.findAll(), profile, excludedIds, excludedKeys);
        List<Anime> batch = recommendWithContext(profile, candidatePool, BATCH_SIZE);

        int loadAttempts = 0;
        while (batch.size() < BATCH_SIZE && loadAttempts < 3) {
            boolean loaded = activeGenreFilter.isEmpty()
                    ? animeRepository.loadMore()
                    : animeRepository.loadMoreForGenres(activeGenreFilter);
            if (!loaded) {
                break;
            }
            loadAttempts++;
            candidatePool = filterCandidatePool(animeRepository.findAll(), profile, excludedIds, excludedKeys);
            batch = recommendWithContext(profile, candidatePool, BATCH_SIZE);
        }
        buffer.addAll(batch);
    }

    private List<Anime> recommendWithContext(TasteProfile profile, List<Anime> pool, int limit) {
        Recommender chosen = currentRecommender(profile);
        if (chosen instanceof GenreWeightRecommender) {
            return ((GenreWeightRecommender) chosen).recommend(profile, pool, limit, activeMoodContext);
        }
        return chosen.recommend(profile, pool, limit);
    }

    private List<Anime> filterCandidatePool(List<Anime> pool, TasteProfile profile,
                                            Set<Integer> excludedIds, Set<String> excludedKeys) {
        List<Anime> filtered = new ArrayList<>();
        for (Anime anime : pool) {
            if (isExcluded(anime, profile, excludedIds, excludedKeys)) {
                continue;
            }
            if (!activeGenreFilter.isEmpty()
                    && anime.getGenres().stream().noneMatch(activeGenreFilter::contains)) {
                continue;
            }
            filtered.add(anime);
        }
        boolean hasNonSequel = false;
        for (Anime anime : filtered) {
            if (anime.getMediaType() == MediaType.MOVIE || !TitleNormalizer.isSequelSeason(anime.getTitle())) {
                hasNonSequel = true;
                break;
            }
        }
        if (hasNonSequel) {
            filtered.removeIf(anime -> anime.getMediaType() != MediaType.MOVIE
                    && TitleNormalizer.isSequelSeason(anime.getTitle()));
        }
        if (!activeGenreFilter.isEmpty()) {
            filtered.sort(Comparator
                    .comparingLong((Anime anime) -> anime.getGenres().stream()
                            .filter(activeGenreFilter::contains).count())
                    .reversed()
                    .thenComparing(Comparator.comparingDouble(Anime::getScore).reversed()));
        }
        return filtered;
    }
}

package com.animeswipe.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Kullanıcının zevk profilini (tür, stüdyo ve dönem ağırlıkları, görülen anime ID'leri ve seri anahtarları)
 * iş parçacığı güvenli (thread-safe) şekilde tutar.
 */
public class TasteProfile {
    private static final long WEEK_MS = 7L * 24L * 3600L * 1000L;
    private static final double WEEKLY_DECAY_FACTOR = 0.95;
    private static final double MIN_DECAY_FACTOR = 0.5;
    private static final long ENGAGED_DWELL_MS = 12_000L;
    private static final long QUICK_SKIP_DWELL_MS = 1_500L;

    private final Map<String, Double> genreWeights;
    private final Set<Integer> seenAnimeIds;
    private Set<String> seenSeriesKeys;
    private Map<String, Double> studioWeights;
    private Map<String, Double> decadeWeights;
    private Map<Integer, Reaction> sentimentHistory;
    private long lastInteractionEpochMs;

    public TasteProfile() {
        this.genreWeights = new HashMap<>();
        this.seenAnimeIds = new HashSet<>();
        this.seenSeriesKeys = new HashSet<>();
        this.studioWeights = new HashMap<>();
        this.decadeWeights = new HashMap<>();
        this.sentimentHistory = new HashMap<>();
        this.lastInteractionEpochMs = 0L;
    }

    private Set<String> ensureSeriesKeys() {
        if (seenSeriesKeys == null) {
            seenSeriesKeys = new HashSet<>();
        }
        return seenSeriesKeys;
    }

    private Map<String, Double> ensureStudioWeights() {
        if (studioWeights == null) {
            studioWeights = new HashMap<>();
        }
        return studioWeights;
    }

    private Map<String, Double> ensureDecadeWeights() {
        if (decadeWeights == null) {
            decadeWeights = new HashMap<>();
        }
        return decadeWeights;
    }

    private Map<Integer, Reaction> ensureSentimentHistory() {
        if (sentimentHistory == null) {
            sentimentHistory = new HashMap<>();
        }
        return sentimentHistory;
    }

    public synchronized Reaction getSentiment(int animeId) {
        return ensureSentimentHistory().get(animeId);
    }

    /** Yılı dönem kümesine çevirir (ör. 2023 -> "2020s", 1985 -> "classic"). */
    public static String decadeBucket(int year) {
        if (year <= 1900) {
            return "";
        }
        if (year < 1990) {
            return "classic";
        }
        return ((year / 10) * 10) + "s";
    }

    private static String normalizeStudioKey(String studio) {
        if (studio == null) {
            return "";
        }
        return studio.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Kullanıcının bir animeye verdiği tepkiye göre tür, stüdyo ve dönem ağırlıklarını günceller
     * ve animeyi (hem ID hem seri bazında) görülenler listesine ekler.
     */
    public synchronized void applyReaction(Anime anime, Reaction reaction) {
        if (anime == null || reaction == null) {
            throw new IllegalArgumentException("Anime ve tepki null olamaz.");
        }
        double delta = reaction.getWeightDelta();
        for (String genre : anime.getGenres()) {
            genreWeights.merge(genre, delta, Double::sum);
        }
        String studioKey = normalizeStudioKey(anime.getStudio());
        if (!studioKey.isEmpty()) {
            ensureStudioWeights().merge(studioKey, delta * 0.5, Double::sum);
        }
        String decade = decadeBucket(anime.getYear());
        if (!decade.isEmpty()) {
            ensureDecadeWeights().merge(decade, delta * 0.3, Double::sum);
        }
        if (reaction == Reaction.LIKE || reaction == Reaction.DISLIKE) {
            ensureSentimentHistory().put(anime.getId(), reaction);
        }
        markSeen(anime);
        lastInteractionEpochMs = System.currentTimeMillis();
    }

    /**
     * Daha önce verilmiş bir tepkinin (Beğen / Beğenme / Kütüphane durumu) tür, stüdyo ve dönem
     * ağırlıklarına olan etkisini geri alır ve duygu geçmişini temizler.
     */
    public synchronized void revertReaction(Anime anime, Reaction reaction) {
        if (anime == null || reaction == null) {
            throw new IllegalArgumentException("Anime ve tepki null olamaz.");
        }
        double delta = -reaction.getWeightDelta();
        for (String genre : anime.getGenres()) {
            double updated = genreWeights.getOrDefault(genre, 0.0) + delta;
            if (Math.abs(updated) < 1e-9) {
                genreWeights.remove(genre);
            } else {
                genreWeights.put(genre, updated);
            }
        }
        String studioKey = normalizeStudioKey(anime.getStudio());
        if (!studioKey.isEmpty()) {
            Map<String, Double> studios = ensureStudioWeights();
            double updated = studios.getOrDefault(studioKey, 0.0) + delta * 0.5;
            if (Math.abs(updated) < 1e-9) {
                studios.remove(studioKey);
            } else {
                studios.put(studioKey, updated);
            }
        }
        String decade = decadeBucket(anime.getYear());
        if (!decade.isEmpty()) {
            Map<String, Double> decades = ensureDecadeWeights();
            double updated = decades.getOrDefault(decade, 0.0) + delta * 0.3;
            if (Math.abs(updated) < 1e-9) {
                decades.remove(decade);
            } else {
                decades.put(decade, updated);
            }
        }
        if (reaction == Reaction.LIKE || reaction == Reaction.DISLIKE) {
            ensureSentimentHistory().remove(anime.getId());
        }
        lastInteractionEpochMs = System.currentTimeMillis();
    }

    /**
     * Kartta geçirilen süreye (dwell time) göre ince zevk sinyali uygular ve kartı görüldü olarak işaretler.
     */
    public synchronized void applyDwellTime(Anime anime, long dwellMs) {
        if (anime == null) {
            return;
        }
        markSeen(anime);
        if (dwellMs > 0L && dwellMs < QUICK_SKIP_DWELL_MS) {
            for (String genre : anime.getGenres()) {
                genreWeights.merge(genre, -0.25, Double::sum);
            }
        } else if (dwellMs >= ENGAGED_DWELL_MS) {
            for (String genre : anime.getGenres()) {
                genreWeights.merge(genre, 0.45, Double::sum);
            }
            String studioKey = normalizeStudioKey(anime.getStudio());
            if (!studioKey.isEmpty()) {
                ensureStudioWeights().merge(studioKey, 0.25, Double::sum);
            }
        }
        lastInteractionEpochMs = System.currentTimeMillis();
    }

    /**
     * Kişisel kütüphane puanındaki (1-10) değişimi diferansiyel olarak zevk vektörüne yansıtır.
     */
    public synchronized void applyPersonalRatingDelta(Anime anime, Integer previousRating, int newRating) {
        if (anime == null) {
            return;
        }
        double prevScore = previousRating == null ? 0.0 : (previousRating - 6.0) * 0.6;
        double newScore = (newRating - 6.0) * 0.6;
        double diff = newScore - prevScore;
        if (Math.abs(diff) < 1e-9) {
            return;
        }
        for (String genre : anime.getGenres()) {
            genreWeights.merge(genre, diff, Double::sum);
        }
        String studioKey = normalizeStudioKey(anime.getStudio());
        if (!studioKey.isEmpty()) {
            ensureStudioWeights().merge(studioKey, diff * 0.5, Double::sum);
        }
        String decade = decadeBucket(anime.getYear());
        if (!decade.isEmpty()) {
            ensureDecadeWeights().merge(decade, diff * 0.25, Double::sum);
        }
        lastInteractionEpochMs = System.currentTimeMillis();
    }

    /**
     * Son etkileşimden itibaren 7 günden uzun süre geçtiyse ağırlıklara kademeli zaman aşımı uygular.
     */
    public synchronized boolean applyTimeDecayIfNeeded(long nowMs) {
        if (lastInteractionEpochMs <= 0L) {
            lastInteractionEpochMs = nowMs;
            return false;
        }
        long elapsedMs = nowMs - lastInteractionEpochMs;
        if (elapsedMs < WEEK_MS) {
            return false;
        }
        double weeks = elapsedMs / (double) WEEK_MS;
        double factor = Math.max(MIN_DECAY_FACTOR, Math.pow(WEEKLY_DECAY_FACTOR, weeks));
        multiplyAll(genreWeights, factor);
        multiplyAll(ensureStudioWeights(), factor);
        multiplyAll(ensureDecadeWeights(), factor);
        lastInteractionEpochMs = nowMs;
        return true;
    }

    private static void multiplyAll(Map<String, Double> map, double factor) {
        for (Map.Entry<String, Double> entry : map.entrySet()) {
            entry.setValue(entry.getValue() * factor);
        }
    }

    public synchronized void setLastInteractionEpochMsForTest(long epochMs) {
        this.lastInteractionEpochMs = epochMs;
    }

    public synchronized double getGenreWeight(String genre) {
        return genreWeights.getOrDefault(genre, 0.0);
    }

    public synchronized double getStudioWeight(String studio) {
        String key = normalizeStudioKey(studio);
        if (key.isEmpty()) {
            return 0.0;
        }
        return ensureStudioWeights().getOrDefault(key, 0.0);
    }

    public synchronized double getDecadeWeight(int year) {
        String bucket = decadeBucket(year);
        if (bucket.isEmpty()) {
            return 0.0;
        }
        return ensureDecadeWeights().getOrDefault(bucket, 0.0);
    }

    public synchronized Map<String, Double> getGenreWeights() {
        return Collections.unmodifiableMap(new HashMap<>(genreWeights));
    }

    public synchronized Map<String, Double> getStudioWeights() {
        return Collections.unmodifiableMap(new HashMap<>(ensureStudioWeights()));
    }

    public synchronized Map<String, Double> getDecadeWeights() {
        return Collections.unmodifiableMap(new HashMap<>(ensureDecadeWeights()));
    }

    public synchronized boolean hasSeen(int animeId) {
        return seenAnimeIds.contains(animeId);
    }

    /**
     * Hem anime ID'si hem de aynı serinin başka bir sezonu/filmi daha önce görüldü mü kontrol eder.
     */
    public synchronized boolean hasSeen(Anime anime) {
        if (anime == null) {
            return false;
        }
        return seenAnimeIds.contains(anime.getId())
                || TitleNormalizer.matchesAny(anime.getTitle(), ensureSeriesKeys());
    }

    public synchronized void markSeen(int animeId) {
        seenAnimeIds.add(animeId);
    }

    public synchronized void markSeen(Anime anime) {
        if (anime == null) {
            return;
        }
        seenAnimeIds.add(anime.getId());
        String key = TitleNormalizer.seriesKey(anime.getTitle());
        if (!key.isEmpty()) {
            ensureSeriesKeys().add(key);
        }
    }

    public synchronized void markSeenSeriesKey(String seriesKey) {
        if (seriesKey != null && !seriesKey.trim().isEmpty()) {
            ensureSeriesKeys().add(seriesKey.trim());
        }
    }

    public synchronized void addRawGenreWeight(String genre, double weight) {
        if (genre != null && !genre.trim().isEmpty()) {
            genreWeights.merge(genre.trim(), weight, Double::sum);
        }
    }

    public synchronized void addRawStudioWeight(String studio, double weight) {
        String key = normalizeStudioKey(studio);
        if (!key.isEmpty()) {
            ensureStudioWeights().merge(key, weight, Double::sum);
        }
    }

    public synchronized void addRawDecadeWeight(String decade, double weight) {
        if (decade != null && !decade.trim().isEmpty()) {
            ensureDecadeWeights().merge(decade.trim(), weight, Double::sum);
        }
    }

    public synchronized Set<Integer> getSeenAnimeIds() {
        return Collections.unmodifiableSet(new HashSet<>(seenAnimeIds));
    }

    public synchronized Set<String> getSeenSeriesKeys() {
        return Collections.unmodifiableSet(new HashSet<>(ensureSeriesKeys()));
    }

    /**
     * Kullanıcının en yüksek ağırlığa sahip ilk N türünü döndürür.
     */
    public synchronized List<String> getTopGenres(int limit) {
        return genreWeights.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(Math.max(0, limit))
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
    }
}

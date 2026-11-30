package com.animeswipe.recommender;

import com.animeswipe.model.Anime;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.TitleNormalizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tür, stüdyo ve dönem ağırlığına dayalı öneri motoru (v3):
 * <ul>
 *   <li>{@code tanh} doygunluk eğrisi ile aşırı tür baskınlığını önler.</li>
 *   <li>{@link MoodContext} bağlamsal ruh hali (Hafif / Sürükleyici / Kısa &lt;100 dk / Karanlık) desteği sunar.</li>
 *   <li><b>MMR (Maximal Marginal Relevance)</b> ile art arda 3 benzer türün gelmesini engeller ve
 *       her {@link #EXPLORATION_INTERVAL} kartta bir keşif kartı ekler.</li>
 * </ul>
 */
public class GenreWeightRecommender implements Recommender {
    public static final int EXPLORATION_INTERVAL = 5;
    static final double SCORE_FACTOR = 0.5;
    static final double TRAILER_BONUS = 0.2;
    static final double RANDOM_JITTER = 0.15;
    static final double GENRE_SATURATION_SCALE = 8.0;
    static final double GENRE_MAX_AMPLITUDE = 5.0;
    static final double STUDIO_SATURATION_SCALE = 4.0;
    static final double STUDIO_BONUS_WEIGHT = 1.1;
    static final double DECADE_SATURATION_SCALE = 6.0;
    static final double DECADE_BONUS_WEIGHT = 0.45;
    static final double MMR_LAMBDA = 0.72;

    private final Random random;

    public GenreWeightRecommender() {
        this(new Random());
    }

    public GenreWeightRecommender(Random random) {
        this.random = random;
    }

    @Override
    public List<Anime> recommend(TasteProfile profile, List<Anime> pool, int limit) {
        return recommend(profile, pool, limit, MoodContext.BALANCED);
    }

    public List<Anime> recommend(TasteProfile profile, List<Anime> pool, int limit, MoodContext mood) {
        if (profile == null || pool == null || pool.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        MoodContext activeMood = mood == null ? MoodContext.BALANCED : mood;
        profile.applyTimeDecayIfNeeded(System.currentTimeMillis());

        List<Anime> unseen = pool.stream()
                .filter(anime -> !profile.hasSeen(anime))
                .distinct()
                .collect(Collectors.toList());
        if (unseen.isEmpty()) {
            return Collections.emptyList();
        }

        List<ScoredAnime> ranked = unseen.stream()
                .map(anime -> new ScoredAnime(anime, calculateScore(profile, anime, activeMood)))
                .sorted(Comparator.comparingDouble(ScoredAnime::score).reversed())
                .collect(Collectors.toList());

        // Aynı serinin farklı sezon/filmlerini tekilleştir (Anime/Dizi için her zaman 1. sezon kök yapımı seç!)
        List<ScoredAnime> remaining = new ArrayList<>();
        List<String> pickedSeriesKeys = new ArrayList<>();
        for (ScoredAnime scored : ranked) {
            Anime candidate = scored.anime();
            String key = TitleNormalizer.seriesKey(candidate.getTitle());
            int existingIdx = -1;
            if (!key.isEmpty()) {
                for (int i = 0; i < pickedSeriesKeys.size(); i++) {
                    if (TitleNormalizer.isSameSeriesKey(key, pickedSeriesKeys.get(i))) {
                        existingIdx = i;
                        break;
                    }
                }
            }
            if (existingIdx < 0) {
                remaining.add(scored);
                pickedSeriesKeys.add(key);
            } else {
                ScoredAnime existing = remaining.get(existingIdx);
                if (TitleNormalizer.isBetterCanonicalRoot(candidate, existing.anime())) {
                    // Kök sezonu seç ama serinin en yüksek kişiselleştirilmiş puanını koru
                    remaining.set(existingIdx, new ScoredAnime(candidate, Math.max(existing.score(), scored.score())));
                    if (!key.isEmpty() && key.length() < pickedSeriesKeys.get(existingIdx).length()) {
                        pickedSeriesKeys.set(existingIdx, key);
                    }
                }
            }
        }

        List<Anime> result = new ArrayList<>();
        while (result.size() < limit && !remaining.isEmpty()) {
            boolean explorationSlot = (result.size() + 1) % EXPLORATION_INTERVAL == 0;
            ScoredAnime chosen;
            if (explorationSlot) {
                chosen = pickExploration(profile, remaining);
            } else if (result.isEmpty()) {
                chosen = remaining.get(0);
            } else {
                chosen = pickWithMmrDiversity(remaining, result);
            }
            result.add(chosen.anime());
            remaining.remove(chosen);
        }
        return result;
    }

    double calculateScore(TasteProfile profile, Anime anime) {
        return calculateScore(profile, anime, MoodContext.BALANCED);
    }

    double calculateScore(TasteProfile profile, Anime anime, MoodContext mood) {
        return genreAffinity(profile, anime)
                + studioAffinity(profile, anime)
                + decadeAffinity(profile, anime)
                + (mood == null ? 0.0 : mood.computeBonus(anime))
                + (anime.getScore() / 10.0) * SCORE_FACTOR
                + (anime.hasTrailer() ? TRAILER_BONUS : 0.0)
                + random.nextDouble() * RANDOM_JITTER;
    }

    /**
     * Maximal Marginal Relevance (MMR) + art arda 3 aynı birincil tür engelleyici.
     */
    private ScoredAnime pickWithMmrDiversity(List<ScoredAnime> remaining, List<Anime> selectedSoFar) {
        String streakGenre = detectTwoInARowPrimaryGenre(selectedSoFar);
        int windowStart = Math.max(0, selectedSoFar.size() - 3);
        List<Anime> recentWindow = selectedSoFar.subList(windowStart, selectedSoFar.size());

        // Yalnızca üst 24 aday üzerinde MMR hesapla (hem yüksek kalite hem O(1) hız)
        int scanLimit = Math.min(24, remaining.size());
        double maxRel = remaining.get(0).score();
        double minRel = remaining.get(scanLimit - 1).score();
        double span = Math.max(0.001, maxRel - minRel);

        ScoredAnime bestOverall = remaining.get(0);
        double bestOverallMmr = Double.NEGATIVE_INFINITY;
        ScoredAnime bestNonStreak = null;
        double bestNonStreakMmr = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < scanLimit; i++) {
            ScoredAnime cand = remaining.get(i);
            double normRel = (cand.score() - minRel) / span;
            double maxSim = 0.0;
            for (Anime recent : recentWindow) {
                double sim = jaccardGenreSimilarity(cand.anime().getGenres(), recent.getGenres());
                if (sim > maxSim) maxSim = sim;
            }
            double mmr = MMR_LAMBDA * normRel - (1.0 - MMR_LAMBDA) * maxSim;

            if (mmr > bestOverallMmr) {
                bestOverallMmr = mmr;
                bestOverall = cand;
            }
            String primary = primaryGenre(cand.anime());
            boolean breaksStreak = streakGenre == null || !streakGenre.equals(primary);
            if (breaksStreak && mmr > bestNonStreakMmr) {
                bestNonStreakMmr = mmr;
                bestNonStreak = cand;
            }
        }
        return bestNonStreak != null ? bestNonStreak : bestOverall;
    }

    private static String detectTwoInARowPrimaryGenre(List<Anime> selected) {
        if (selected.size() < 2) return null;
        String g1 = primaryGenre(selected.get(selected.size() - 1));
        String g2 = primaryGenre(selected.get(selected.size() - 2));
        return (!g1.isEmpty() && g1.equals(g2)) ? g1 : null;
    }

    private static String primaryGenre(Anime anime) {
        List<String> g = anime.getGenres();
        return g.isEmpty() ? "" : g.get(0);
    }

    static double jaccardGenreSimilarity(List<String> a, List<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0.0;
        Set<String> setA = new HashSet<>(a);
        Set<String> setB = new HashSet<>(b);
        int intersection = 0;
        for (String s : setA) {
            if (setB.contains(s)) intersection++;
        }
        int union = setA.size() + setB.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    static double genreAffinity(TasteProfile profile, Anime anime) {
        List<String> genres = anime.getGenres();
        if (genres.isEmpty()) return 0.0;
        double sum = 0.0;
        for (String g : genres) {
            double raw = profile.getGenreWeight(g);
            sum += Math.tanh(raw / GENRE_SATURATION_SCALE) * GENRE_MAX_AMPLITUDE;
        }
        return sum / genres.size();
    }

    static double studioAffinity(TasteProfile profile, Anime anime) {
        double raw = profile.getStudioWeight(anime.getStudio());
        if (Math.abs(raw) < 1e-9) return 0.0;
        return Math.tanh(raw / STUDIO_SATURATION_SCALE) * STUDIO_BONUS_WEIGHT;
    }

    static double decadeAffinity(TasteProfile profile, Anime anime) {
        double raw = profile.getDecadeWeight(anime.getYear());
        if (Math.abs(raw) < 1e-9) return 0.0;
        return Math.tanh(raw / DECADE_SATURATION_SCALE) * DECADE_BONUS_WEIGHT;
    }

    private ScoredAnime pickExploration(TasteProfile profile, List<ScoredAnime> candidates) {
        List<ScoredAnime> unexplored = candidates.stream()
                .filter(s -> s.anime().getGenres().stream()
                        .noneMatch(genre -> profile.getGenreWeight(genre) > 0))
                .collect(Collectors.toList());
        if (unexplored.isEmpty()) {
            return candidates.get(0);
        }
        return unexplored.get(random.nextInt(unexplored.size()));
    }

    @Override
    public String getName() {
        return "Tür Ağırlığı + MMR Çeşitlilik Algoritması (v3)";
    }

    private static final class ScoredAnime {
        private final Anime anime;
        private final double score;

        ScoredAnime(Anime anime, double score) {
            this.anime = anime;
            this.score = score;
        }

        Anime anime() { return anime; }
        double score() { return score; }
    }
}

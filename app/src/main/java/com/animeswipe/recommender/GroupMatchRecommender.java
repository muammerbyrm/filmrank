package com.animeswipe.recommender;

import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.TitleNormalizer;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <b>"Birlikte Ne İzlesek?"</b> — Çoklu kullanıcı zevk vektörü kesişim algoritması.
 *
 * <ul>
 *   <li><b>Ortak İzleme Geçmişi Elemesi:</b> Herhangi bir katılımcının izlediği ({@code COMPLETED})
 *       veya başka sezonunu gördüğü serileri eler.</li>
 *   <li><b>Ortak İzlenecek Listesi Bonusu:</b> Katılımcıların hepsi aynı yapımı {@code PLAN_TO_WATCH}
 *       listesine eklediyse en tepeye çıkarır (%99 eşleşme).</li>
 *   <li><b>Adil Denge (Min-Weighted Social Welfare + Veto):</b> Yalnızca toplam puan değil,
 *       en düşük memnuniyete sahip kullanıcıya da ağırlık verilir ({@code 0.55 * min + 0.45 * avg});
 *       bir kişinin hiç sevmediği (negatif ağırlıklı) türler veto cezası alır.</li>
 *   <li><b>Cosine Similarity:</b> İki kullanıcının genel zevk uyumu kosinüs benzerliğiyle hesaplanır.</li>
 * </ul>
 */
public class GroupMatchRecommender {
    private static final double MIN_FAIRNESS_WEIGHT = 0.55;
    private static final double AVG_WEIGHT = 0.45;
    private static final double VETO_MULTIPLIER = 1.8;
    private static final double MUTUAL_PLAN_BONUS = 6.0;

    /**
     * Katılımcıların ortak zevkine en uygun yapımları skorlayarak döndürür.
     */
    public List<GroupMatchResult> match(List<User> participants, List<Anime> pool, int limit) {
        if (participants == null || participants.size() < 2
                || pool == null || pool.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }

        List<ScoredMatch> scored = new ArrayList<>();
        for (Anime candidate : pool) {
            if (isExcludedForGroup(participants, candidate)) {
                continue;
            }
            scored.add(evaluateCandidate(participants, candidate));
        }

        scored.sort(Comparator.comparingDouble((ScoredMatch m) -> m.rawScore).reversed());

        // Aynı serinin farklı sezonlarını tekilleştir
        List<GroupMatchResult> results = new ArrayList<>();
        List<String> pickedSeriesKeys = new ArrayList<>();
        for (ScoredMatch sm : scored) {
            if (results.size() >= limit) break;
            if (!TitleNormalizer.matchesAny(sm.result.getItem().getTitle(), pickedSeriesKeys)) {
                results.add(sm.result);
                String key = TitleNormalizer.seriesKey(sm.result.getItem().getTitle());
                if (!key.isEmpty()) {
                    pickedSeriesKeys.add(key);
                }
            }
        }
        return results;
    }

    /**
     * İki zevk profilinin tür ağırlık vektörleri arasındaki kosinüs benzerliğini
     * 0–100 arası sezgisel uyum yüzdesi olarak döndürür.
     */
    public static int computeCosineCompatibility(TasteProfile a, TasteProfile b) {
        if (a == null || b == null) return 50;
        Map<String, Double> wa = a.getGenreWeights();
        Map<String, Double> wb = b.getGenreWeights();
        if (wa.isEmpty() || wb.isEmpty()) return 50;

        Set<String> allGenres = new HashSet<>(wa.keySet());
        allGenres.addAll(wb.keySet());

        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (String g : allGenres) {
            double va = wa.getOrDefault(g, 0.0);
            double vb = wb.getOrDefault(g, 0.0);
            dot += va * vb;
            normA += va * va;
            normB += vb * vb;
        }
        if (normA <= 0.0 || normB <= 0.0) return 50;
        double cosine = dot / (Math.sqrt(normA) * Math.sqrt(normB)); // [-1, +1]
        int percent = (int) Math.round(((cosine + 1.0) / 2.0) * 100.0);
        return Math.max(5, Math.min(99, percent));
    }

    private boolean isExcludedForGroup(List<User> participants, Anime candidate) {
        boolean allPlanToWatch = true;
        for (User user : participants) {
            Optional<LibraryEntry> entry = user.getLibraryEntry(candidate.getId());
            if (entry.isPresent()) {
                WatchStatus st = entry.get().getStatus();
                // Bir kişi bile izlediyse veya şu an izliyorsa ortak önerme!
                if (st == WatchStatus.COMPLETED || st == WatchStatus.WATCHING) {
                    return true;
                }
                if (st != WatchStatus.PLAN_TO_WATCH) {
                    allPlanToWatch = false;
                }
            } else {
                allPlanToWatch = false;
            }
        }
        // Herkesin İzlenecek listesinde olan ortak yapımlar elenmez — aksine en üste çıkar!
        if (allPlanToWatch) {
            return false;
        }
        // Aksi halde katılımcılardan herhangi biri bu yapımı veya aynı seriyi daha önce gördüyse ele
        for (User user : participants) {
            if (user.getTasteProfile().hasSeen(candidate)) {
                return true;
            }
        }
        return false;
    }

    private ScoredMatch evaluateCandidate(List<User> participants, Anime candidate) {
        boolean mutualPlan = true;
        double minAffinity = Double.POSITIVE_INFINITY;
        double sumAffinity = 0.0;
        Map<String, Integer> perUserPct = new LinkedHashMap<>();

        for (User user : participants) {
            Optional<LibraryEntry> entry = user.getLibraryEntry(candidate.getId());
            boolean isPlan = entry.isPresent() && entry.get().getStatus() == WatchStatus.PLAN_TO_WATCH;
            if (!isPlan) mutualPlan = false;

            double userAff = normalizedUserAffinity(user.getTasteProfile(), candidate);
            if (isPlan) {
                userAff = Math.max(userAff, 2.5);
            }
            minAffinity = Math.min(minAffinity, userAff);
            sumAffinity += userAff;
            perUserPct.put(user.getName(), affinityToPercent(userAff, candidate.getScore()));
        }

        double avgAffinity = sumAffinity / participants.size();
        // Bir kişinin bile sevmediği (negatif) türlere veto cezası uygula
        double effectiveMin = minAffinity < 0 ? minAffinity * VETO_MULTIPLIER : minAffinity;
        double rawScore = MIN_FAIRNESS_WEIGHT * effectiveMin
                + AVG_WEIGHT * avgAffinity
                + (candidate.getScore() / 10.0) * 0.45
                + (candidate.hasTrailer() ? 0.15 : 0.0)
                + (mutualPlan ? MUTUAL_PLAN_BONUS : 0.0);

        List<String> sharedGenres = candidate.getGenres().stream()
                .filter(g -> participants.stream().allMatch(u -> u.getTasteProfile().getGenreWeight(g) > 0))
                .collect(Collectors.toList());

        int jointPercent = mutualPlan
                ? 99
                : computeJointPercent(perUserPct, minAffinity);

        String explanation = buildExplanation(participants, sharedGenres, perUserPct, mutualPlan);
        GroupMatchResult result = new GroupMatchResult(
                candidate, jointPercent, perUserPct, sharedGenres, mutualPlan, explanation
        );
        return new ScoredMatch(result, rawScore);
    }

    private static double normalizedUserAffinity(TasteProfile profile, Anime candidate) {
        List<String> genres = candidate.getGenres();
        if (genres.isEmpty() || profile.getGenreWeights().isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (String g : genres) {
            sum += Math.tanh(profile.getGenreWeight(g) / 8.0);
        }
        double genrePart = (sum / genres.size()) * 3.0;
        double studioPart = Math.tanh(profile.getStudioWeight(candidate.getStudio()) / 4.0) * 3.0;
        return Math.max(-3.0, Math.min(3.0, genrePart + (0.15 * studioPart)));
    }

    private static int affinityToPercent(double affinity, double rating) {
        // affinity [-3..+3] + rating [0..10] -> [35..98]%
        double base = 62.0 + (affinity * 11.0) + ((rating - 7.0) * 2.5);
        return (int) Math.max(35, Math.min(98, Math.round(base)));
    }

    private static int computeJointPercent(Map<String, Integer> perUserPct, double minAffinity) {
        int minP = 100;
        int sum = 0;
        for (int p : perUserPct.values()) {
            minP = Math.min(minP, p);
            sum += p;
        }
        double avg = sum / (double) perUserPct.size();
        double blended = 0.60 * minP + 0.40 * avg;
        if (minAffinity < 0) {
            blended -= 12.0;
        }
        return (int) Math.max(30, Math.min(98, Math.round(blended)));
    }

    private static String buildExplanation(List<User> participants, List<String> sharedGenres,
                                           Map<String, Integer> perUserPct, boolean mutualPlan) {
        StringBuilder sb = new StringBuilder();
        if (mutualPlan) {
            sb.append("Harika eşleşme! Katılımcıların hepsi bu yapımı İzlenecek listesine eklemiş.\n\n");
        } else if (!sharedGenres.isEmpty()) {
            sb.append("Ortak sevilen türler: ").append(String.join(", ", sharedGenres)).append(".\n\n");
        } else {
            sb.append("Kimsenin olumsuz tepki vermediği, yüksek puanlı ortak öneri.\n\n");
        }
        sb.append("Kişi bazlı tahmini beğeni:\n");
        for (Map.Entry<String, Integer> e : perUserPct.entrySet()) {
            sb.append("• ").append(e.getKey()).append(": %").append(e.getValue()).append("\n");
        }
        return sb.toString().trim();
    }

    private static final class ScoredMatch {
        final GroupMatchResult result;
        final double rawScore;

        ScoredMatch(GroupMatchResult result, double rawScore) {
            this.result = result;
            this.rawScore = rawScore;
        }
    }
}

package com.animeswipe.recommender;

import com.animeswipe.model.Anime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Birlikte Ne İzlesek?" ortak eşleştirme sonucu: yapım + genel uyum yüzdesi +
 * katılımcı bazında uyum skorları + ortak sevilen türler.
 */
public final class GroupMatchResult {
    private final Anime item;
    private final int matchPercent;
    private final Map<String, Integer> perUserPercent;
    private final List<String> sharedGenres;
    private final boolean mutualPlanToWatch;
    private final String explanation;

    public GroupMatchResult(
            Anime item,
            int matchPercent,
            Map<String, Integer> perUserPercent,
            List<String> sharedGenres,
            boolean mutualPlanToWatch,
            String explanation
    ) {
        this.item = item;
        this.matchPercent = matchPercent;
        this.perUserPercent = Collections.unmodifiableMap(new LinkedHashMap<>(perUserPercent));
        this.sharedGenres = Collections.unmodifiableList(sharedGenres);
        this.mutualPlanToWatch = mutualPlanToWatch;
        this.explanation = explanation;
    }

    public Anime getItem() {
        return item;
    }

    public int getMatchPercent() {
        return matchPercent;
    }

    public Map<String, Integer> getPerUserPercent() {
        return perUserPercent;
    }

    public List<String> getSharedGenres() {
        return sharedGenres;
    }

    public boolean isMutualPlanToWatch() {
        return mutualPlanToWatch;
    }

    public String getExplanation() {
        return explanation;
    }

    /** Kart başlığının üzerindeki AI rozetinde gösterilen kısa özet. */
    public String formatBadgeText() {
        if (mutualPlanToWatch) {
            return "★ %99 Ortak Liste Eşleşmesi!";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("✦ %").append(matchPercent).append(" Ortak Uyum");
        if (perUserPercent.size() == 2) {
            sb.append(" • ");
            boolean first = true;
            for (Map.Entry<String, Integer> e : perUserPercent.entrySet()) {
                if (!first) sb.append(" · ");
                sb.append(e.getKey()).append(" %").append(e.getValue());
                first = false;
            }
        }
        return sb.toString();
    }
}

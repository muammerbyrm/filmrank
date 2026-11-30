package com.animeswipe.onboarding;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Soğuk başlangıç (Cold Start) oyunlaştırmasında tek bir "Bu atmosfer mi, şu atmosfer mi?"
 * ikili karşılaştırma turunu temsil eder.
 */
public final class TasteDuel {

    public static final class DuelOption {
        private final String emoji;
        private final String title;
        private final String subtitle;
        private final String moodTags;
        private final int startColor;
        private final int endColor;
        private final Map<String, Double> genreBoosts;

        public DuelOption(String emoji, String title, String subtitle, String moodTags,
                          int startColor, int endColor, Map<String, Double> genreBoosts) {
            this.emoji = emoji;
            this.title = title;
            this.subtitle = subtitle;
            this.moodTags = moodTags;
            this.startColor = startColor;
            this.endColor = endColor;
            this.genreBoosts = Collections.unmodifiableMap(new LinkedHashMap<>(genreBoosts));
        }

        public String getEmoji() {
            return emoji;
        }

        public String getTitle() {
            return title;
        }

        public String getSubtitle() {
            return subtitle;
        }

        public String getMoodTags() {
            return moodTags;
        }

        public int getStartColor() {
            return startColor;
        }

        public int getEndColor() {
            return endColor;
        }

        public Map<String, Double> getGenreBoosts() {
            return genreBoosts;
        }
    }

    private final int roundIndex;
    private final String prompt;
    private final DuelOption left;
    private final DuelOption right;

    public TasteDuel(int roundIndex, String prompt, DuelOption left, DuelOption right) {
        this.roundIndex = roundIndex;
        this.prompt = prompt;
        this.left = left;
        this.right = right;
    }

    public int getRoundIndex() {
        return roundIndex;
    }

    public String getPrompt() {
        return prompt;
    }

    public DuelOption getLeft() {
        return left;
    }

    public DuelOption getRight() {
        return right;
    }
}

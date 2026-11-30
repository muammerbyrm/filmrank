package com.animeswipe.recommender;

import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Kullanıcının anlık izleme ruh haline göre öneri motoruna bağlamsal ağırlık ekleyen modlar.
 */
public enum MoodContext {
    BALANCED("✨ Dengeli", "Mod", Collections.emptySet(), Collections.emptySet()),
    LIGHT("☀️ Hafif & Keyifli", "☀️ Hafif",
            new HashSet<>(Arrays.asList("Komedi", "Yaşamdan Kesitler", "Romantik", "Aile", "Müzik")),
            new HashSet<>(Arrays.asList("Korku", "Gerilim", "Psikolojik", "Suç"))),
    INTENSE("🔥 Sürükleyici", "🔥 Sürükleyici",
            new HashSet<>(Arrays.asList("Aksiyon", "Gerilim", "Macera", "Suç", "Bilim Kurgu")),
            new HashSet<>(Arrays.asList("Yaşamdan Kesitler", "Aile"))),
    SHORT("⏱ Kısa (<100 dk)", "⏱ Kısa",
            new HashSet<>(Arrays.asList("Komedi", "Gerilim", "Animasyon")),
            Collections.emptySet()),
    DARK("🧠 Karanlık & Gizem", "🧠 Karanlık",
            new HashSet<>(Arrays.asList("Psikolojik", "Gizem", "Korku", "Gerilim", "Suç", "Doğaüstü")),
            new HashSet<>(Arrays.asList("Komedi", "Aile", "Yaşamdan Kesitler")));

    private final String displayName;
    private final String shortLabel;
    private final Set<String> boostedGenres;
    private final Set<String> penalizedGenres;

    MoodContext(String displayName, String shortLabel, Set<String> boostedGenres, Set<String> penalizedGenres) {
        this.displayName = displayName;
        this.shortLabel = shortLabel;
        this.boostedGenres = boostedGenres;
        this.penalizedGenres = penalizedGenres;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getShortLabel() {
        return shortLabel;
    }

    /** Verilen yapım için bu ruh halinin ek skor katkısını hesaplar. */
    public double computeBonus(Anime anime) {
        if (this == BALANCED || anime == null) {
            return 0.0;
        }
        double bonus = 0.0;
        for (String g : anime.getGenres()) {
            if (boostedGenres.contains(g)) {
                bonus += 1.4;
            } else if (penalizedGenres.contains(g)) {
                bonus -= 1.0;
            }
        }
        if (this == SHORT) {
            int mins = anime.getDurationMinutes();
            int eps = anime.getEpisodeCount();
            if (anime.getMediaType() == MediaType.MOVIE) {
                if (mins > 0 && mins <= 100) {
                    bonus += 3.2;
                } else if (mins >= 135) {
                    bonus -= 2.2;
                }
            } else if (eps > 0) {
                if (eps <= 13) {
                    bonus += 2.6;
                } else if (eps >= 40) {
                    bonus -= 1.8;
                }
            }
        }
        return bonus;
    }
}

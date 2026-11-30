package com.animeswipe.media;

/**
 * Film ve Dizi fragmanları ile Türkçe çeviri/altyazı davranışı için 3 seçenekli dil tercihi.
 * Animelerde her zaman orijinal resmi AniList fragmanı oynatılır (Türkçe modlarda TR CC açık).
 */
public enum TrailerLanguagePreference {
    TR_DUB(
            "Türkçe Dublaj",
            "🎙 Dublaj ▾",
            "🎙 Türkçe Dublaj (Önce Dublaj, yoksa Altyazı)"
    ),
    TR_SUB(
            "Türkçe Altyazılı",
            "💬 Altyazı ▾",
            "💬 Türkçe Altyazılı (Altyazılı Fragman / TR CC)"
    ),
    ENGLISH(
            "İngilizce / Orijinal",
            "🇬🇧 EN ▾",
            "🇬🇧 İngilizce / Orijinal Fragman"
    );

    private final String displayName;
    private final String compactPillLabel;
    private final String dialogOptionLabel;

    TrailerLanguagePreference(String displayName, String compactPillLabel, String dialogOptionLabel) {
        this.displayName = displayName;
        this.compactPillLabel = compactPillLabel;
        this.dialogOptionLabel = dialogOptionLabel;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getCompactPillLabel() {
        return compactPillLabel;
    }

    public String getDialogOptionLabel() {
        return dialogOptionLabel;
    }

    /** Özet/yorum çevirisi ve YouTube TR altyazı (CC) açık mı? */
    public boolean usesTurkishMetadata() {
        return this != ENGLISH;
    }

    /** Film & Dizilerde YouTube üzerinden Türkçe dublaj/altyazılı fragman aranacak mı? */
    public boolean searchesTurkishTrailer() {
        return this != ENGLISH;
    }

    public static TrailerLanguagePreference fromNameSafe(String name, TrailerLanguagePreference fallback) {
        if (name == null || name.trim().isEmpty()) {
            return fallback;
        }
        try {
            return TrailerLanguagePreference.valueOf(name.trim());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}

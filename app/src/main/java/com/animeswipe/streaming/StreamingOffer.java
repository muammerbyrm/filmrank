package com.animeswipe.streaming;

/**
 * Bir içeriğin belirli bir Türkiye yayın platformundaki erişim ve Türkçe dil/altyazı bilgisi.
 */
public final class StreamingOffer {
    private final TurkeyPlatform platform;
    private final String monetizationType; // FLATRATE, FREE, ADS, RENT, BUY
    private final String deepLinkUrl;
    private final boolean hasTurkishAudio;
    private final boolean hasTurkishSubtitle;

    public StreamingOffer(TurkeyPlatform platform, String monetizationType, String deepLinkUrl,
                          boolean hasTurkishAudio, boolean hasTurkishSubtitle) {
        this.platform = platform;
        this.monetizationType = monetizationType == null ? "FLATRATE" : monetizationType.toUpperCase();
        this.deepLinkUrl = deepLinkUrl == null ? "" : deepLinkUrl.trim();
        this.hasTurkishAudio = hasTurkishAudio;
        this.hasTurkishSubtitle = hasTurkishSubtitle;
    }

    public TurkeyPlatform getPlatform() {
        return platform;
    }

    public String getMonetizationType() {
        return monetizationType;
    }

    public String getDeepLinkUrl() {
        return deepLinkUrl;
    }

    public boolean hasTurkishAudio() {
        return hasTurkishAudio;
    }

    public boolean hasTurkishSubtitle() {
        return hasTurkishSubtitle;
    }

    /** Abonelik veya ücretsiz/reklamlı erişim mi (ek kira/satın alma olmadan izlenebilir mi)? */
    public boolean isSubscriptionOrFree() {
        return "FLATRATE".equals(monetizationType)
                || "FREE".equals(monetizationType)
                || "ADS".equals(monetizationType);
    }

    public String formatMonetizationLabel() {
        if ("FREE".equals(monetizationType)) return "Ücretsiz";
        if ("ADS".equals(monetizationType)) return "Ücretsiz (Reklamlı)";
        if ("RENT".equals(monetizationType)) return "Kirala";
        if ("BUY".equals(monetizationType)) return "Satın Al";
        return "Abonelik";
    }

    public String formatTurkishLanguageTag() {
        if (hasTurkishAudio && hasTurkishSubtitle) return "TR Dublaj & Altyazı";
        if (hasTurkishAudio) return "TR Dublaj";
        if (hasTurkishSubtitle) return "TR Altyazı";
        return "";
    }

    public String formatCompactChip(boolean userSubscribed) {
        String prefix = userSubscribed ? "✓ " : "▶ ";
        if ("RENT".equals(monetizationType) || "BUY".equals(monetizationType)) {
            return prefix + platform.getDisplayName() + " (Kirala)";
        }
        return prefix + platform.getDisplayName();
    }
}

package com.animeswipe.streaming;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Türkiye'de aktif yerli ve yabancı dijital yayın platformları.
 * Her platformun JustWatch TR paket kodu, Android uygulama paketi ve yedek arama linki tanımlıdır.
 */
public enum TurkeyPlatform {
    NETFLIX_TR("nfx", "Netflix TR", "com.netflix.mediaclient", 0xFFE50914, "https://www.netflix.com/search?q="),
    MAX_BLUTV("mxx", "Max / BluTV", "com.wbd.stream", 0xFF2962FF, "https://www.max.com/tr/tr/search?q="),
    DISNEY_TR("dnp", "Disney+ TR", "com.disney.disneyplus", 0xFF1A56DB, "https://www.disneyplus.com/tr-tr/search?q="),
    PRIME_TR("prv", "Prime Video TR", "com.amazon.avod.thirdpartyclient", 0xFF00A8E1, "https://www.primevideo.com/search?phrase="),
    CRUNCHYROLL_TR("cru", "Crunchyroll TR", "com.crunchyroll.crunchyroid", 0xFFF47521, "https://www.crunchyroll.com/search?q="),
    TABII("tab", "tabii", "com.trt.tabii", 0xFF00C875, "https://www.tabii.com/tr/search?q="),
    EXXEN("exn", "Exxen", "com.exxen.android", 0xFFE6B800, "https://www.exxen.com/tr/search?q="),
    GAIN("gai", "GAIN", "tr.tv.gain", 0xFFE91E63, "https://www.gain.tv/arama?q="),
    TV_PLUS("ttp", "TV+", "com.turkcell.ott", 0xFFFF9800, "https://tvplus.com.tr/arama?q="),
    TOD_TV("tdt", "TOD TV", "com.digiturk.iq.mobil", 0xFF7C3AED, "https://www.todtv.com.tr/arama?q="),
    MUBI_TR("mbi", "MUBI TR", "com.mubi", 0xFF1E3A8A, "https://mubi.com/tr/search?query="),
    PUHUTV("pht", "puhutv", "com.dogusdigital.puhutv", 0xFFFF5722, "https://puhutv.com/arama?q="),
    APPLE_TV("itu", "Apple TV", "com.apple.atve.androidtv.appletv", 0xFF4B5563, "https://tv.apple.com/tr/search?term=");

    private final String shortCode;
    private final String displayName;
    private final String androidPackage;
    private final int brandColor;
    private final String searchBaseUrl;

    TurkeyPlatform(String shortCode, String displayName, String androidPackage,
                   int brandColor, String searchBaseUrl) {
        this.shortCode = shortCode;
        this.displayName = displayName;
        this.androidPackage = androidPackage;
        this.brandColor = brandColor;
        this.searchBaseUrl = searchBaseUrl;
    }

    public String getShortCode() {
        return shortCode;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getAndroidPackage() {
        return androidPackage;
    }

    public int getBrandColor() {
        return brandColor;
    }

    public String buildFallbackSearchUrl(String title) {
        try {
            String enc = URLEncoder.encode(title == null ? "" : title.trim(), StandardCharsets.UTF_8.name());
            return searchBaseUrl + enc;
        } catch (Exception e) {
            return searchBaseUrl;
        }
    }

    public static TurkeyPlatform fromJustWatchCode(String shortCode, String clearName) {
        if (shortCode != null) {
            String code = shortCode.trim().toLowerCase(Locale.ROOT);
            for (TurkeyPlatform p : values()) {
                if (p.shortCode.equals(code)) {
                    return p;
                }
            }
            if ("blu".equals(code) || "max".equals(code) || "hbo".equals(code)) {
                return MAX_BLUTV;
            }
            if ("amp".equals(code) || "amz".equals(code)) {
                return PRIME_TR;
            }
        }
        if (clearName != null) {
            String norm = clearName.trim().toLowerCase(Locale.ROOT);
            if (norm.contains("netflix")) return NETFLIX_TR;
            if (norm.contains("blutv") || norm.contains("hbo") || norm.equals("max")) return MAX_BLUTV;
            if (norm.contains("disney")) return DISNEY_TR;
            if (norm.contains("prime")) return PRIME_TR;
            if (norm.contains("crunchyroll")) return CRUNCHYROLL_TR;
            if (norm.contains("tabii")) return TABII;
            if (norm.contains("exxen")) return EXXEN;
            if (norm.contains("gain")) return GAIN;
            if (norm.contains("tv+") || norm.contains("tv plus")) return TV_PLUS;
            if (norm.contains("tod")) return TOD_TV;
            if (norm.contains("mubi")) return MUBI_TR;
            if (norm.contains("puhutv")) return PUHUTV;
            if (norm.contains("apple tv")) return APPLE_TV;
        }
        return null;
    }

    public static TurkeyPlatform fromNameSafe(String name) {
        if (name == null) return null;
        try {
            return TurkeyPlatform.valueOf(name.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

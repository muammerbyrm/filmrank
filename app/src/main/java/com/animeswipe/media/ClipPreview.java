package com.animeswipe.media;

/**
 * Doğrudan MP4 / HLS URL'si veya yerel {@code raw://<dosya_adi>} klibi oynatan
 * tam ekran dikey Reels önizlemesi (Media3 ExoPlayer ile oynatılır).
 */
public class ClipPreview implements MediaPreview {
    public static final String RAW_SCHEME = "raw://";

    private final String clipSource;
    private final String fallbackPosterUrl;

    public ClipPreview(String clipSource, String fallbackPosterUrl) {
        if (clipSource == null || clipSource.trim().isEmpty()) {
            throw new IllegalArgumentException("Klip kaynağı boş olamaz.");
        }
        this.clipSource = clipSource.trim();
        this.fallbackPosterUrl = fallbackPosterUrl == null ? "" : fallbackPosterUrl;
    }

    public boolean isLocalRawResource() {
        return clipSource.startsWith(RAW_SCHEME);
    }

    /** {@code raw://frieren} için {@code frieren} adını döndürür. */
    public String getRawResourceName() {
        return isLocalRawResource() ? clipSource.substring(RAW_SCHEME.length()).trim() : "";
    }

    public String getFallbackPosterUrl() {
        return fallbackPosterUrl;
    }

    @Override
    public String getSourceUrl() {
        return clipSource;
    }

    @Override
    public boolean isPlayable() {
        return true;
    }

    @Override
    public String describe() {
        return "[Klip - ExoPlayer, sessiz, döngülü]: " + clipSource;
    }
}

package com.animeswipe.media;

/**
 * YouTube fragmanı olan animeler için sessiz ve döngülü video önizlemesi.
 */
public class TrailerPreview implements MediaPreview {
    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=";

    private final String youtubeId;
    private final String fallbackPosterUrl;

    public TrailerPreview(String youtubeId, String fallbackPosterUrl) {
        if (youtubeId == null || youtubeId.trim().isEmpty()) {
            throw new IllegalArgumentException("YouTube ID boş olamaz.");
        }
        this.youtubeId = youtubeId;
        this.fallbackPosterUrl = fallbackPosterUrl;
    }

    public String getYoutubeId() {
        return youtubeId;
    }

    /** Video yüklenemezse gösterilecek afiş. */
    public String getFallbackPosterUrl() {
        return fallbackPosterUrl;
    }

    @Override
    public String getSourceUrl() {
        return YOUTUBE_URL + youtubeId;
    }

    @Override
    public boolean isPlayable() {
        return true;
    }

    @Override
    public String describe() {
        return "[Fragman - sessiz, döngülü]: " + getSourceUrl();
    }
}

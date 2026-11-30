package com.animeswipe.media;

/**
 * Fragmanı olmayan animeler için statik afiş önizlemesi.
 */
public class PosterPreview implements MediaPreview {
    private final String posterUrl;

    public PosterPreview(String posterUrl) {
        this.posterUrl = posterUrl == null ? "" : posterUrl;
    }

    @Override
    public String getSourceUrl() {
        return posterUrl;
    }

    @Override
    public boolean isPlayable() {
        return false;
    }

    @Override
    public String describe() {
        return posterUrl.isEmpty() ? "[Afiş yok - varsayılan görsel]" : "[Afiş]: " + posterUrl;
    }
}

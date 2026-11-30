package com.animeswipe.media;

import com.animeswipe.model.Anime;

/**
 * Kartta gösterilecek medya önizlemesi (3'lü polimorfizm / Strategy örneği).
 *
 * <p>Öncelik sırası:
 * <ol>
 *   <li>{@link ClipPreview}: Özel MP4 / {@code raw://} klibi (Media3 ExoPlayer — tam ekran Reels)</li>
 *   <li>{@link TrailerPreview}: Resmi YouTube fragmanı (android-youtube-player)</li>
 *   <li>{@link PosterPreview}: Afiş geri dönüşü (Glide)</li>
 * </ol>
 */
public interface MediaPreview {

    String getSourceUrl();

    boolean isPlayable();

    String describe();

    static MediaPreview of(Anime anime) {
        return of(anime, null);
    }

    static MediaPreview of(Anime anime, String clipSource) {
        if (clipSource != null && !clipSource.trim().isEmpty()) {
            return new ClipPreview(clipSource, anime.getPosterUrl());
        }
        if (anime.hasTrailer()) {
            return new TrailerPreview(anime.getTrailerYoutubeId(), anime.getPosterUrl());
        }
        return new PosterPreview(anime.getPosterUrl());
    }
}

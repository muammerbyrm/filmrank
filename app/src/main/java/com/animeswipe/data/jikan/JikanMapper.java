package com.animeswipe.data.jikan;

import com.animeswipe.model.Anime;
import com.animeswipe.model.Review;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Jikan v4 DTO nesnelerini uygulamanın saf domain modellerine (Anime, Review) dönüştürür.
 */
public final class JikanMapper {
    private static final Pattern EMBED_ID_PATTERN = Pattern.compile("/embed/([a-zA-Z0-9_-]{6,})");

    private JikanMapper() {
    }

    public static Anime toAnime(JikanDtos.AnimeDto dto, long timestamp) {
        if (dto == null || dto.title == null || dto.title.trim().isEmpty()) {
            return null;
        }
        List<String> genres = dto.genres == null
                ? Collections.emptyList()
                : dto.genres.stream()
                        .filter(g -> g != null && g.name != null && !g.name.trim().isEmpty())
                        .map(g -> g.name.trim())
                        .collect(Collectors.toList());

        String studio = (dto.studios != null && !dto.studios.isEmpty() && dto.studios.get(0) != null)
                ? dto.studios.get(0).name
                : "";

        int year = extractYear(dto);
        String posterUrl = extractPosterUrl(dto.images);
        String trailerId = extractTrailerId(dto.trailer);

        return new Anime(
                dto.malId,
                dto.title.trim(),
                genres,
                dto.score == null ? 0.0 : dto.score,
                dto.synopsis == null ? "" : dto.synopsis.trim(),
                studio,
                dto.episodes == null ? 0 : dto.episodes,
                year,
                posterUrl,
                trailerId,
                timestamp
        );
    }

    public static Review toReview(int animeId, JikanDtos.ReviewDto dto) {
        if (dto == null) {
            return null;
        }
        String author = (dto.user != null && dto.user.username != null) ? dto.user.username : "Anonim";
        int rating = dto.score == null ? 0 : dto.score;
        return new Review(
                String.valueOf(dto.malId),
                animeId,
                author,
                dto.review == null ? "" : dto.review.trim(),
                rating,
                dto.isSpoiler
        );
    }

    private static int extractYear(JikanDtos.AnimeDto dto) {
        if (dto.year != null && dto.year > 0) {
            return dto.year;
        }
        if (dto.aired != null && dto.aired.prop != null
                && dto.aired.prop.from != null && dto.aired.prop.from.year != null) {
            return dto.aired.prop.from.year;
        }
        return 0;
    }

    private static String extractPosterUrl(JikanDtos.Images images) {
        if (images == null || images.jpg == null) {
            return "";
        }
        if (images.jpg.largeImageUrl != null && !images.jpg.largeImageUrl.trim().isEmpty()) {
            return images.jpg.largeImageUrl.trim();
        }
        return images.jpg.imageUrl == null ? "" : images.jpg.imageUrl.trim();
    }

    private static String extractTrailerId(JikanDtos.Trailer trailer) {
        if (trailer == null) {
            return null;
        }
        if (trailer.youtubeId != null && !trailer.youtubeId.trim().isEmpty()) {
            return trailer.youtubeId.trim();
        }
        if (trailer.embedUrl != null) {
            Matcher matcher = EMBED_ID_PATTERN.matcher(trailer.embedUrl);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }
}

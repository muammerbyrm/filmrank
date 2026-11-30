package com.animeswipe.data.anilist;

import com.animeswipe.data.GenreTranslator;
import com.animeswipe.model.Anime;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AniList GraphQL yanıtlarını saf {@link Anime} domain modeline dönüştürür.
 */
public final class AniListMapper {
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private AniListMapper() {
    }

    public static Anime toAnime(AniListDtos.Media media, long timestamp) {
        if (media == null) {
            return null;
        }
        String title = extractTitle(media.title);
        if (title == null || title.trim().isEmpty()) {
            return null;
        }

        List<String> genres = media.genres == null
                ? Collections.emptyList()
                : media.genres.stream()
                        .map(GenreTranslator::toTurkish)
                        .distinct()
                        .collect(Collectors.toList());
        double score = media.averageScore == null ? 0.0 : media.averageScore / 10.0;
        String synopsis = cleanDescription(media.description);
        String studio = extractStudio(media.studios);
        int episodes = media.episodes == null ? 0 : media.episodes;
        int year = media.seasonYear == null ? 0 : media.seasonYear;
        String posterUrl = extractPoster(media.coverImage);
        String trailerId = extractYoutubeTrailer(media.trailer);

        return new Anime(
                media.id,
                title.trim(),
                genres,
                score,
                synopsis,
                studio,
                episodes,
                year,
                posterUrl,
                trailerId,
                timestamp
        );
    }

    /**
     * Bir AniList yapımının doğrudan TV / TV_SHORT / ONA formatında bir ANIME ön-sezonu (PREQUEL)
     * olup olmadığını kontrol eder. OVA/MOVIE yan hikâye ön-bölümleri (ör. Attack on Titan No Regrets OVA)
     * 1. sezonu elememek için hariç tutulur.
     */
    public static boolean hasTvAnimePrequel(AniListDtos.Media media) {
        if (media == null || media.relations == null || media.relations.edges == null) {
            return false;
        }
        for (AniListDtos.RelationEdge edge : media.relations.edges) {
            if (edge == null || edge.node == null) continue;
            if (!"PREQUEL".equalsIgnoreCase(edge.relationType)) continue;
            if (!"ANIME".equalsIgnoreCase(edge.node.type)) continue;
            String fmt = edge.node.format;
            if ("TV".equalsIgnoreCase(fmt)
                    || "TV_SHORT".equalsIgnoreCase(fmt)
                    || "ONA".equalsIgnoreCase(fmt)) {
                return true;
            }
        }
        return false;
    }

    private static String extractTitle(AniListDtos.Title title) {
        if (title == null) {
            return null;
        }
        if (title.romaji != null && !title.romaji.trim().isEmpty()) {
            return title.romaji;
        }
        return title.english;
    }

    private static String extractStudio(AniListDtos.StudioConnection studios) {
        if (studios == null || studios.nodes == null || studios.nodes.isEmpty() || studios.nodes.get(0) == null) {
            return "";
        }
        return studios.nodes.get(0).name == null ? "" : studios.nodes.get(0).name;
    }

    private static String extractPoster(AniListDtos.CoverImage cover) {
        if (cover == null) {
            return "";
        }
        if (cover.extraLarge != null && !cover.extraLarge.trim().isEmpty()) {
            return cover.extraLarge.trim();
        }
        return cover.large == null ? "" : cover.large.trim();
    }

    private static String extractYoutubeTrailer(AniListDtos.Trailer trailer) {
        if (trailer == null || trailer.id == null || trailer.id.trim().isEmpty()) {
            return null;
        }
        if ("youtube".equalsIgnoreCase(trailer.site)) {
            return trailer.id.trim();
        }
        return null;
    }

    private static String cleanDescription(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        return HTML_TAG_PATTERN.matcher(raw).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }
}

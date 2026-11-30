package com.animeswipe.data.cinemeta;

import com.animeswipe.data.GenreTranslator;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Cinemeta Film & Dizi DTO'larını uygulamanın ortak {@link Anime} içerik modeline çevirir.
 * ID çakışmasını önlemek için filmler 1.000.000.000+, diziler 1.500.000.000+ aralığına haritalanır.
 */
public final class CinemetaMapper {
    private static final int MOVIE_ID_OFFSET = 1_000_000_000;
    private static final int SERIES_ID_OFFSET = 1_500_000_000;
    private static final Pattern YEAR_PATTERN = Pattern.compile("(19|20)\\d{2}");

    private CinemetaMapper() {
    }

    public static Anime toMediaItem(CinemetaDtos.MetaDto dto, MediaType mediaType, long timestamp) {
        if (dto == null || dto.name == null || dto.name.trim().isEmpty()) {
            return null;
        }
        // Dizi ve Filmler içinde animasyon/çizgi film türleri kesinlikle gösterilmez (Anime sekmesi ayrıdır)
        if (isAnimation(dto.genres)) {
            return null;
        }
        int id = stableId(dto.id, dto.name, mediaType);
        List<String> genres = dto.genres == null
                ? Collections.emptyList()
                : dto.genres.stream()
                        .filter(g -> g != null && !g.trim().isEmpty())
                        .map(GenreTranslator::toTurkish)
                        .distinct()
                        .collect(Collectors.toList());

        double score = parseScore(dto.imdbRating);
        String synopsis = dto.description == null ? "" : dto.description.trim();
        String director = (dto.director != null && !dto.director.isEmpty() && dto.director.get(0) != null)
                ? dto.director.get(0).trim()
                : "";
        int year = parseYear(dto.releaseInfo);
        int runtimeMinutes = parseRuntimeMinutes(dto.runtime);
        String poster = upgradePosterUrl(dto.poster);
        String trailerId = extractYoutubeTrailer(dto.trailers);
        String imdbId = (dto.id != null && dto.id.trim().startsWith("tt")) ? dto.id.trim() : "";

        return new Anime(
                id,
                dto.name.trim(),
                genres,
                score,
                synopsis,
                director,
                0,
                year,
                poster,
                trailerId,
                timestamp,
                mediaType,
                imdbId,
                runtimeMinutes
        );
    }

    static int parseRuntimeMinutes(String runtime) {
        if (runtime == null || runtime.trim().isEmpty()) {
            return 0;
        }
        Matcher m = Pattern.compile("(\\d{1,3})").matcher(runtime);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static boolean isAnimation(List<String> genres) {
        if (genres == null) return false;
        for (String g : genres) {
            if (g != null && (g.trim().equalsIgnoreCase("Animation") || g.trim().equalsIgnoreCase("Animasyon"))) {
                return true;
            }
        }
        return false;
    }

    static int stableId(String imdbId, String fallbackName, MediaType mediaType) {
        int offset = mediaType == MediaType.SERIES ? SERIES_ID_OFFSET : MOVIE_ID_OFFSET;
        if (imdbId != null) {
            String digits = imdbId.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                try {
                    long parsed = Long.parseLong(digits);
                    return offset + (int) (parsed % 400_000_000L);
                } catch (NumberFormatException ignored) {
                    // Hash fallback'e düş
                }
            }
        }
        int hash = Math.abs((imdbId != null ? imdbId : fallbackName).hashCode() % 400_000_000);
        return offset + hash;
    }

    private static double parseScore(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return 7.0;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return 7.0;
        }
    }

    private static int parseYear(String releaseInfo) {
        if (releaseInfo == null) return 0;
        Matcher m = YEAR_PATTERN.matcher(releaseInfo);
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    private static String upgradePosterUrl(String poster) {
        if (poster == null || poster.trim().isEmpty()) {
            return "";
        }
        return poster.trim().replace("/poster/small/", "/poster/medium/");
    }

    private static String extractYoutubeTrailer(List<CinemetaDtos.TrailerDto> trailers) {
        if (trailers == null || trailers.isEmpty()) {
            return null;
        }
        for (CinemetaDtos.TrailerDto t : trailers) {
            if (t != null && t.source != null && !t.source.trim().isEmpty()) {
                return t.source.trim();
            }
        }
        return null;
    }
}

package com.animeswipe.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Tek bir anime kaydını temsil eden temel model sınıfı.
 */
public class Anime {
    private final int id;
    private final String title;
    private final List<String> genres;
    private final double score;
    private final String synopsis;
    private final String studio;
    private final int episodeCount;
    private final int year;
    private final String posterUrl;
    private final String trailerYoutubeId;
    private final long lastUpdated;
    private final MediaType mediaType;
    private final String imdbId;
    private final int durationMinutes;

    public Anime(
            int id,
            String title,
            List<String> genres,
            double score,
            String synopsis,
            String studio,
            int episodeCount,
            int year,
            String posterUrl,
            String trailerYoutubeId,
            long lastUpdated
    ) {
        this(id, title, genres, score, synopsis, studio, episodeCount, year,
                posterUrl, trailerYoutubeId, lastUpdated, MediaType.ANIME, "", 0);
    }

    public Anime(
            int id,
            String title,
            List<String> genres,
            double score,
            String synopsis,
            String studio,
            int episodeCount,
            int year,
            String posterUrl,
            String trailerYoutubeId,
            long lastUpdated,
            MediaType mediaType
    ) {
        this(id, title, genres, score, synopsis, studio, episodeCount, year,
                posterUrl, trailerYoutubeId, lastUpdated, mediaType, "", 0);
    }

    public Anime(
            int id,
            String title,
            List<String> genres,
            double score,
            String synopsis,
            String studio,
            int episodeCount,
            int year,
            String posterUrl,
            String trailerYoutubeId,
            long lastUpdated,
            MediaType mediaType,
            String imdbId,
            int durationMinutes
    ) {
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("Başlık boş olamaz.");
        }
        this.id = id;
        this.title = title;
        this.genres = genres == null ? new ArrayList<>() : new ArrayList<>(genres);
        this.score = score;
        this.synopsis = synopsis == null ? "" : synopsis;
        this.studio = studio == null ? "" : studio;
        this.episodeCount = Math.max(0, episodeCount);
        this.year = year;
        this.posterUrl = posterUrl == null ? "" : posterUrl;
        this.trailerYoutubeId = trailerYoutubeId;
        this.lastUpdated = lastUpdated;
        this.mediaType = mediaType == null ? MediaType.ANIME : mediaType;
        this.imdbId = imdbId == null ? "" : imdbId.trim();
        this.durationMinutes = Math.max(0, durationMinutes);
    }

    public int getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public List<String> getGenres() {
        return genres == null ? Collections.emptyList() : Collections.unmodifiableList(genres);
    }

    public double getScore() {
        return score;
    }

    public String getSynopsis() {
        return synopsis;
    }

    public String getStudio() {
        return studio;
    }

    public int getEpisodeCount() {
        return episodeCount;
    }

    public int getYear() {
        return year;
    }

    public String getPosterUrl() {
        return posterUrl;
    }

    public String getTrailerYoutubeId() {
        return trailerYoutubeId;
    }

    public long getLastUpdated() {
        return lastUpdated;
    }

    public MediaType getMediaType() {
        return mediaType == null ? MediaType.ANIME : mediaType;
    }

    /** Cinemeta / IMDb kimliği (örn. "tt1375666"; yoksa boş dize). */
    public String getImdbId() {
        return imdbId == null ? "" : imdbId;
    }

    /** Film veya bölüm süresi (dakika; bilinmiyorsa 0). */
    public int getDurationMinutes() {
        return durationMinutes;
    }

    public boolean hasTrailer() {
        return trailerYoutubeId != null && !trailerYoutubeId.trim().isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Anime)) return false;
        Anime anime = (Anime) o;
        return id == anime.id;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return title + " (" + year + ") ★ " + score + " " + genres;
    }
}

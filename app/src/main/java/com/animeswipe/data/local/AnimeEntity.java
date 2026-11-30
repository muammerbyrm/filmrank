package com.animeswipe.data.local;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;

/**
 * Room (SQLite) veritabanı tablosu: offline-first Anime / Film / Dizi önbelleği.
 */
@Entity(tableName = "animes")
public class AnimeEntity {
    private static final Gson GSON = new Gson();
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    @PrimaryKey
    public int id;
    public String title;
    public String genresJson;
    public double score;
    public String synopsis;
    public String studio;
    public int episodeCount;
    public int year;
    public String posterUrl;
    public String trailerYoutubeId;
    public long lastUpdated;
    public String mediaType;
    @NonNull
    @ColumnInfo(defaultValue = "")
    public String imdbId = "";
    @ColumnInfo(defaultValue = "0")
    public int durationMinutes = 0;

    public AnimeEntity() {
    }

    public static AnimeEntity fromModel(Anime anime) {
        AnimeEntity entity = new AnimeEntity();
        entity.id = anime.getId();
        entity.title = anime.getTitle();
        entity.genresJson = GSON.toJson(anime.getGenres());
        entity.score = anime.getScore();
        entity.synopsis = anime.getSynopsis();
        entity.studio = anime.getStudio();
        entity.episodeCount = anime.getEpisodeCount();
        entity.year = anime.getYear();
        entity.posterUrl = anime.getPosterUrl();
        entity.trailerYoutubeId = anime.getTrailerYoutubeId();
        entity.lastUpdated = anime.getLastUpdated();
        entity.mediaType = anime.getMediaType().name();
        entity.imdbId = anime.getImdbId();
        entity.durationMinutes = anime.getDurationMinutes();
        return entity;
    }

    public Anime toModel() {
        List<String> genres = GSON.fromJson(genresJson, STRING_LIST_TYPE);
        return new Anime(
                id,
                title,
                genres == null ? Collections.emptyList() : genres,
                score,
                synopsis,
                studio,
                episodeCount,
                year,
                posterUrl,
                trailerYoutubeId,
                lastUpdated,
                MediaType.fromNameOrDefault(mediaType),
                imdbId,
                durationMinutes
        );
    }
}

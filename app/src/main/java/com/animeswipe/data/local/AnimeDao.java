package com.animeswipe.data.local;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * Room DAO: yerel Anime / Film / Dizi kayıtlarına erişim ve upsert işlemleri.
 */
@Dao
public interface AnimeDao {
    @Query("SELECT * FROM animes ORDER BY score DESC")
    List<AnimeEntity> getAll();

    @Query("SELECT * FROM animes WHERE mediaType = :mediaType ORDER BY score DESC")
    List<AnimeEntity> getByType(String mediaType);

    @Query("SELECT * FROM animes WHERE id = :id LIMIT 1")
    AnimeEntity findById(int id);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(List<AnimeEntity> entities);

    @Query("SELECT COUNT(*) FROM animes")
    int count();

    @Query("SELECT COUNT(*) FROM animes WHERE mediaType = :mediaType")
    int countByType(String mediaType);

    @Query("DELETE FROM animes WHERE mediaType != 'ANIME' AND (genresJson LIKE '%Animasyon%' OR genresJson LIKE '%Animation%')")
    void deleteAnimatedCinemaEntries();

    @Query("DELETE FROM animes WHERE id IN (:ids)")
    void deleteByIds(List<Integer> ids);

    @Query("UPDATE animes SET episodeCount = :episodeCount WHERE id = :id")
    void updateEpisodeCount(int id, int episodeCount);
}

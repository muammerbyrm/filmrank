package com.animeswipe.data;

import com.animeswipe.model.Review;

import java.util.List;

/**
 * Anime yorumlarına erişim için Repository arayüzü.
 */
public interface ReviewRepository {
    List<Review> findByAnimeId(int animeId);

    void saveAll(List<Review> reviews);
}

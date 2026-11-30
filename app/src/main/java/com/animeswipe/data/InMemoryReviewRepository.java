package com.animeswipe.data;

import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.Review;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Yorumları bellekte tutan Repository implementasyonu (assets veya API destekli).
 */
public class InMemoryReviewRepository implements ReviewRepository {
    private static final Type REVIEW_LIST_TYPE = new TypeToken<List<Review>>() {}.getType();

    private final Map<Integer, List<Review>> reviewsByAnimeId = new HashMap<>();

    public static InMemoryReviewRepository fromStream(InputStream stream) {
        InMemoryReviewRepository repository = new InMemoryReviewRepository();
        if (stream == null) {
            return repository;
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            List<Review> reviews = new Gson().fromJson(reader, REVIEW_LIST_TYPE);
            repository.saveAll(reviews);
        } catch (IOException e) {
            throw new DataAccessException("Yorum JSON akışı okunamadı", e);
        }
        return repository;
    }

    @Override
    public List<Review> findByAnimeId(int animeId) {
        List<Review> list = reviewsByAnimeId.get(animeId);
        return list == null ? Collections.emptyList() : Collections.unmodifiableList(list);
    }

    @Override
    public void saveAll(List<Review> reviews) {
        if (reviews == null) return;
        for (Review review : reviews) {
            reviewsByAnimeId
                    .computeIfAbsent(review.getAnimeId(), k -> new ArrayList<>())
                    .add(review);
        }
    }
}

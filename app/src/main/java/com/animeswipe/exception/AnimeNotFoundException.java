package com.animeswipe.exception;

/**
 * İstenen ID'ye sahip anime veri kaynağında bulunamadığında fırlatılır.
 */
public class AnimeNotFoundException extends RuntimeException {
    public AnimeNotFoundException(int animeId) {
        super("Anime bulunamadı. ID: " + animeId);
    }
}

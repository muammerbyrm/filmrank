package com.animeswipe.model;

/**
 * Harici API'den (Jikan / AniList) gelen anime yorumunu temsil eder.
 */
public class Review {
    private final String id;
    private final int animeId;
    private final String author;
    private final String content;
    private final int rating;
    private final boolean spoiler;

    public Review(String id, int animeId, String author, String content, int rating, boolean spoiler) {
        this.id = id;
        this.animeId = animeId;
        this.author = author == null ? "Anonim" : author;
        this.content = content == null ? "" : content;
        this.rating = rating;
        this.spoiler = spoiler;
    }

    public String getId() {
        return id;
    }

    public int getAnimeId() {
        return animeId;
    }

    public String getAuthor() {
        return author;
    }

    public String getContent() {
        return content;
    }

    public int getRating() {
        return rating;
    }

    public boolean isSpoiler() {
        return spoiler;
    }
}

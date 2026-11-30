package com.animeswipe.data.jikan;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * Jikan v4 REST API (https://api.jikan.moe/v4) JSON yanıtlarını karşılayan DTO sınıfları.
 */
public final class JikanDtos {
    private JikanDtos() {
    }

    public static class AnimeListResponse {
        public List<AnimeDto> data;
    }

    public static class AnimeDto {
        @SerializedName("mal_id")
        public int malId;
        public String title;
        public Double score;
        public String synopsis;
        public Integer episodes;
        public Integer year;
        public Aired aired;
        public Images images;
        public Trailer trailer;
        public List<NamedItem> genres;
        public List<NamedItem> studios;
    }

    public static class NamedItem {
        public String name;
    }

    public static class Images {
        public JpgImage jpg;
    }

    public static class JpgImage {
        @SerializedName("image_url")
        public String imageUrl;
        @SerializedName("large_image_url")
        public String largeImageUrl;
    }

    public static class Trailer {
        @SerializedName("youtube_id")
        public String youtubeId;
        @SerializedName("embed_url")
        public String embedUrl;
    }

    public static class Aired {
        public AiredProp prop;
    }

    public static class AiredProp {
        public DateParts from;
    }

    public static class DateParts {
        public Integer year;
    }

    public static class ReviewListResponse {
        public List<ReviewDto> data;
    }

    public static class ReviewDto {
        @SerializedName("mal_id")
        public long malId;
        public String review;
        public Integer score;
        @SerializedName("is_spoiler")
        public boolean isSpoiler;
        public ReviewUser user;
    }

    public static class ReviewUser {
        public String username;
    }
}

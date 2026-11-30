package com.animeswipe.data.cinemeta;

import java.util.List;

/**
 * Cinemeta (IMDb tabanlı açık katalog API) Film & Dizi DTO sınıfları.
 */
public final class CinemetaDtos {
    private CinemetaDtos() {
    }

    public static class CatalogResponse {
        public List<MetaDto> metas;
    }

    public static class MetaDto {
        public String id;
        public String name;
        public String imdbRating;
        public String releaseInfo;
        public String runtime;
        public String description;
        public String poster;
        public List<String> genres;
        public List<String> director;
        public List<String> cast;
        public List<TrailerDto> trailers;
    }

    public static class TrailerDto {
        public String source;
        public String type;
    }
}

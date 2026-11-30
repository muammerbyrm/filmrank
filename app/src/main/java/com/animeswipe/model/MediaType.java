package com.animeswipe.model;

/**
 * Uygulamada keşfedilebilen içerik türleri: Anime, Film ve Dizi.
 */
public enum MediaType {
    ANIME("Anime"),
    MOVIE("Film"),
    SERIES("Dizi");

    private final String displayName;

    MediaType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static MediaType fromNameOrDefault(String name) {
        if (name == null || name.trim().isEmpty()) {
            return ANIME;
        }
        try {
            return MediaType.valueOf(name.trim());
        } catch (IllegalArgumentException e) {
            return ANIME;
        }
    }
}

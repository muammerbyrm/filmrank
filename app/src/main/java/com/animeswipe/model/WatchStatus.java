package com.animeswipe.model;

/**
 * Kütüphanedeki bir animenin izleme durumu.
 */
public enum WatchStatus {
    PLAN_TO_WATCH("İzlenecek"),
    WATCHING("İzliyorum"),
    COMPLETED("İzledim");

    private final String displayName;

    WatchStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}

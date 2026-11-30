package com.animeswipe.model;

/**
 * Kullanıcının kişisel kütüphanesindeki tek bir anime kaydı.
 * İzleme durumu, kullanıcı puanı ve kişisel notu yerel olarak saklanır.
 */
public class LibraryEntry {
    private final int animeId;
    private WatchStatus status;
    private Integer userRating; // 1-10 arası, puan verilmediyse null
    private String userNote;
    private final long addedAt;
    private int watchedEpisodes;
    private int totalEpisodes;
    private int lastNotifiedEpisode;

    public LibraryEntry(int animeId, WatchStatus status) {
        this(animeId, status, null, "", System.currentTimeMillis());
    }

    public LibraryEntry(int animeId, WatchStatus status, Integer userRating, String userNote, long addedAt) {
        this.animeId = animeId;
        this.status = status == null ? WatchStatus.PLAN_TO_WATCH : status;
        setUserRating(userRating);
        this.userNote = userNote == null ? "" : userNote;
        this.addedAt = addedAt;
        this.watchedEpisodes = 0;
        this.totalEpisodes = 0;
        this.lastNotifiedEpisode = 0;
    }

    public int getAnimeId() {
        return animeId;
    }

    public WatchStatus getStatus() {
        return status;
    }

    public void setStatus(WatchStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("İzleme durumu boş olamaz.");
        }
        this.status = status;
    }

    public Integer getUserRating() {
        return userRating;
    }

    public void setUserRating(Integer userRating) {
        if (userRating != null && (userRating < 1 || userRating > 10)) {
            throw new IllegalArgumentException("Kullanıcı puanı 1 ile 10 arasında olmalıdır.");
        }
        this.userRating = userRating;
    }

    public String getUserNote() {
        return userNote;
    }

    public void setUserNote(String userNote) {
        this.userNote = userNote == null ? "" : userNote;
    }

    public long getAddedAt() {
        return addedAt;
    }

    public int getWatchedEpisodes() {
        return Math.max(0, watchedEpisodes);
    }

    public void setWatchedEpisodes(int watchedEpisodes) {
        int clamped = Math.max(0, watchedEpisodes);
        if (totalEpisodes > 0 && clamped > totalEpisodes) {
            clamped = totalEpisodes;
        }
        this.watchedEpisodes = clamped;
    }

    public int getTotalEpisodes() {
        return Math.max(0, totalEpisodes);
    }

    public void setTotalEpisodes(int totalEpisodes) {
        this.totalEpisodes = Math.max(0, totalEpisodes);
        if (this.totalEpisodes > 0 && this.watchedEpisodes > this.totalEpisodes) {
            this.watchedEpisodes = this.totalEpisodes;
        }
    }

    public int incrementEpisode() {
        setWatchedEpisodes(getWatchedEpisodes() + 1);
        return watchedEpisodes;
    }

    public int decrementEpisode() {
        setWatchedEpisodes(getWatchedEpisodes() - 1);
        return watchedEpisodes;
    }

    public int getProgressPercent() {
        if (status == WatchStatus.COMPLETED) return 100;
        if (totalEpisodes <= 0) return 0;
        return Math.min(100, (int) Math.round((getWatchedEpisodes() * 100.0) / totalEpisodes));
    }

    public int getLastNotifiedEpisode() {
        return Math.max(0, lastNotifiedEpisode);
    }

    public void setLastNotifiedEpisode(int lastNotifiedEpisode) {
        this.lastNotifiedEpisode = Math.max(0, lastNotifiedEpisode);
    }
}

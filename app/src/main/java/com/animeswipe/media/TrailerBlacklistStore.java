package com.animeswipe.media;

import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Kullanıcının "Yanlış Fragman / Orijinale Geç" diyerek bildirdiği YouTube video ID'lerini
 * kalıcı olarak kara listeye alır; aynı hatalı video bir daha önerilmez.
 */
public class TrailerBlacklistStore {
    private static final String KEY_BAD_TRAILERS = "blacklisted_trailer_ids";

    private final SharedPreferences prefs;
    private final Set<String> blacklisted = Collections.synchronizedSet(new HashSet<>());

    /** Birim testleri için bellek içi yapıcı. */
    public TrailerBlacklistStore() {
        this.prefs = null;
    }

    public TrailerBlacklistStore(SharedPreferences prefs) {
        this.prefs = prefs;
        if (prefs != null) {
            Set<String> saved = prefs.getStringSet(KEY_BAD_TRAILERS, Collections.emptySet());
            if (saved != null) {
                blacklisted.addAll(saved);
            }
        }
    }

    public boolean isBlacklisted(String youtubeId) {
        return youtubeId != null && blacklisted.contains(youtubeId.trim());
    }

    public void blacklist(String youtubeId) {
        if (youtubeId == null || youtubeId.trim().isEmpty()) return;
        blacklisted.add(youtubeId.trim());
        if (prefs != null) {
            synchronized (blacklisted) {
                prefs.edit().putStringSet(KEY_BAD_TRAILERS, new HashSet<>(blacklisted)).apply();
            }
        }
    }

    public Set<String> getAll() {
        synchronized (blacklisted) {
            return Collections.unmodifiableSet(new HashSet<>(blacklisted));
        }
    }
}

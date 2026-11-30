package com.animeswipe.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Uygulama kullanıcısını, zevk profilini ve kişisel kütüphanesini iş parçacığı güvenli şekilde temsil eder.
 */
public class User {
    private final String id;
    private final String name;
    private final TasteProfile tasteProfile;
    private Map<Integer, LibraryEntry> library;

    public User(String id, String name) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Kullanıcı id boş olamaz.");
        }
        this.id = id;
        this.name = (name == null || name.trim().isEmpty()) ? "Kullanıcı" : name;
        this.tasteProfile = new TasteProfile();
        this.library = new LinkedHashMap<>();
    }

    private Map<Integer, LibraryEntry> ensureLibrary() {
        if (library == null) {
            library = new LinkedHashMap<>();
        }
        return library;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public TasteProfile getTasteProfile() {
        return tasteProfile;
    }

    public synchronized void addToLibrary(LibraryEntry entry) {
        if (entry == null) {
            throw new IllegalArgumentException("Kütüphane kaydı null olamaz.");
        }
        ensureLibrary().put(entry.getAnimeId(), entry);
    }

    public synchronized boolean removeFromLibrary(int animeId) {
        return ensureLibrary().remove(animeId) != null;
    }

    public synchronized Optional<LibraryEntry> getLibraryEntry(int animeId) {
        return Optional.ofNullable(ensureLibrary().get(animeId));
    }

    public synchronized Collection<LibraryEntry> getLibraryEntries() {
        return Collections.unmodifiableList(new ArrayList<>(ensureLibrary().values()));
    }
}

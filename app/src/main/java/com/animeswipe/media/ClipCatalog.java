package com.animeswipe.media;

import com.animeswipe.model.Anime;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Seçili animeler için kısa MP4/raw klip eşleşmelerini {@code assets/clips.json} dosyasından yükler.
 * Hem anime ID'si hem de başlık (küçük harf, kapsama/eşitlik) üzerinden eşleşme destekler.
 */
public class ClipCatalog {
    private static final Type ENTRY_LIST_TYPE = new TypeToken<List<ClipEntry>>() {}.getType();

    private final Map<Integer, String> byAnimeId = new HashMap<>();
    private final Map<String, String> byTitle = new HashMap<>();

    public static class ClipEntry {
        public Integer animeId;
        public String title;
        public String clipUrl;
    }

    public static ClipCatalog fromStream(InputStream stream) {
        ClipCatalog catalog = new ClipCatalog();
        if (stream == null) {
            return catalog;
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            List<ClipEntry> entries = new Gson().fromJson(reader, ENTRY_LIST_TYPE);
            if (entries != null) {
                for (ClipEntry entry : entries) {
                    if (entry == null || entry.clipUrl == null || entry.clipUrl.trim().isEmpty()) {
                        continue;
                    }
                    String url = entry.clipUrl.trim();
                    if (entry.animeId != null && entry.animeId > 0) {
                        catalog.byAnimeId.put(entry.animeId, url);
                    }
                    if (entry.title != null && !entry.title.trim().isEmpty()) {
                        catalog.byTitle.put(normalize(entry.title), url);
                    }
                }
            }
        } catch (IOException ignored) {
            // Dosya yoksa boş katalogla devam edilir (YouTube/Poster çalışır)
        }
        return catalog;
    }

    public void register(int animeId, String title, String clipUrl) {
        if (clipUrl == null || clipUrl.trim().isEmpty()) return;
        if (animeId > 0) {
            byAnimeId.put(animeId, clipUrl.trim());
        }
        if (title != null && !title.trim().isEmpty()) {
            byTitle.put(normalize(title), clipUrl.trim());
        }
    }

    /** Anime için tanımlı özel klip URL'si veya {@code raw://...} kaynağı varsa döndürür; yoksa null. */
    public String findClipFor(Anime anime) {
        if (anime == null) {
            return null;
        }
        String direct = byAnimeId.get(anime.getId());
        if (direct != null) {
            return direct;
        }
        String normalizedTitle = normalize(anime.getTitle());
        String exact = byTitle.get(normalizedTitle);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, String> entry : byTitle.entrySet()) {
            if (normalizedTitle.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }
}

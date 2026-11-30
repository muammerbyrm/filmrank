package com.animeswipe.data;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sayfalama (pagination) imleçlerini saklar.
 * Görülen kartlar veritabanından otomatik silindiğinde bile API'nin kaldığı sayfadan
 * devam etmesini sağlar.
 */
public interface PaginationCursorStore {
    int getCursor(String key, int defaultValue);

    void setCursor(String key, int value);

    /** Testler ve geçici oturumlar için bellek içi depo. */
    class InMemory implements PaginationCursorStore {
        private final Map<String, Integer> map = new ConcurrentHashMap<>();

        @Override
        public int getCursor(String key, int defaultValue) {
            return map.getOrDefault(key, defaultValue);
        }

        @Override
        public void setCursor(String key, int value) {
            map.put(key, value);
        }
    }
}

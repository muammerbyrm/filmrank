package com.animeswipe.translate;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * İsteğe bağlı (açılıp kapatılabilir), iş parçacığı güvenli ve LRU sınırlı (en fazla 150 kayıt)
 * Türkçe çeviri servisi. Başarısız çevirileri önbelleğe yazmaz.
 */
public class TranslationService {
    private static final int MAX_CACHE_ENTRIES = 150;

    private final Translator translator;
    private final Map<String, String> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });
    private volatile boolean autoTranslate;

    public TranslationService(Translator translator, boolean autoTranslate) {
        this.translator = Objects.requireNonNull(translator);
        this.autoTranslate = autoTranslate;
    }

    public boolean isAutoTranslate() {
        return autoTranslate;
    }

    public void setAutoTranslate(boolean autoTranslate) {
        this.autoTranslate = autoTranslate;
    }

    public boolean toggle() {
        this.autoTranslate = !this.autoTranslate;
        return this.autoTranslate;
    }

    /**
     * Otomatik çeviri açıksa metni İngilizceden Türkçeye çevirir ve önbelleğe alır;
     * kapalıysa veya çeviri başarısızsa orijinal metni döndürür.
     */
    public String formatSynopsis(String text) {
        if (text == null || text.trim().isEmpty() || !autoTranslate) {
            return text == null ? "" : text;
        }
        String key = text.trim();
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        String translated = translator.translate(key, "en", "tr");
        if (translated != null && !translated.trim().isEmpty()
                && !translated.trim().equalsIgnoreCase(key)) {
            String clean = translated.trim();
            cache.put(key, clean);
            return clean;
        }
        return key;
    }
}

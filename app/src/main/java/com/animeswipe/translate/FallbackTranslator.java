package com.animeswipe.translate;

import java.util.Arrays;
import java.util.List;

/**
 * Birden fazla çeviri sağlayıcısını sırayla deneyen Composite/Chain çevirici.
 * İlk sağlayıcı başarısız olursa otomatik olarak yedek sağlayıcıya geçer.
 */
public class FallbackTranslator implements Translator {
    private final List<Translator> translators;

    public FallbackTranslator(Translator... translators) {
        this.translators = Arrays.asList(translators);
    }

    @Override
    public String translate(String text, String fromLang, String toLang) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        for (Translator translator : translators) {
            if (translator == null) continue;
            try {
                String translated = translator.translate(text, fromLang, toLang);
                if (translated != null && !translated.trim().isEmpty()
                        && !translated.trim().equalsIgnoreCase(text.trim())) {
                    return translated.trim();
                }
            } catch (RuntimeException ignored) {
                // Sıradaki yedek çeviriciyi dene
            }
        }
        return null;
    }
}

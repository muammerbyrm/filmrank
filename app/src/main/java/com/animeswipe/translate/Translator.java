package com.animeswipe.translate;

/**
 * Metin çeviri stratejisi (Strategy deseni).
 */
public interface Translator {
    String translate(String text, String fromLang, String toLang);
}

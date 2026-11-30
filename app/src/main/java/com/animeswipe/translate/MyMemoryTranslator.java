package com.animeswipe.translate;

import retrofit2.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * MyMemory API üzerinden çeviri yapan istemci.
 * Uzun özetleri 450 karakterlik cümle parçalarına bölerek çevirir;
 * ağ hatasında çökmeden orijinal metni döndürür.
 */
public class MyMemoryTranslator implements Translator {
    static final int MAX_CHUNK_LENGTH = 450;

    private final MyMemoryApiService api;

    public MyMemoryTranslator() {
        this(MyMemoryApiService.create());
    }

    public MyMemoryTranslator(MyMemoryApiService api) {
        this.api = Objects.requireNonNull(api);
    }

    @Override
    public String translate(String text, String fromLang, String toLang) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        String langPair = fromLang + "|" + toLang;
        List<String> chunks = splitIntoChunks(text.trim(), MAX_CHUNK_LENGTH);
        StringBuilder result = new StringBuilder();

        for (String chunk : chunks) {
            String translated = translateChunk(chunk, langPair);
            if (translated == null) {
                return null;
            }
            if (result.length() > 0) {
                result.append(' ');
            }
            result.append(translated);
        }
        return result.toString();
    }

    private String translateChunk(String chunk, String langPair) {
        try {
            Response<MyMemoryApiService.TranslationResponse> response = api.translate(chunk, langPair).execute();
            if (response.isSuccessful()
                    && response.body() != null
                    && response.body().responseStatus == 200
                    && response.body().responseData != null
                    && response.body().responseData.translatedText != null) {
                String text = response.body().responseData.translatedText.trim();
                if (!text.isEmpty() && !text.toUpperCase(java.util.Locale.ROOT).contains("MYMEMORY WARNING")) {
                    return text;
                }
            }
        } catch (IOException ignored) {
            // Ağ hatasında null dön ki yedek/tekrar deneme çalışabilsin
        }
        return null;
    }

    static List<String> splitIntoChunks(String text, int maxLength) {
        List<String> chunks = new ArrayList<>();
        if (text.length() <= maxLength) {
            chunks.add(text);
            return chunks;
        }
        String[] sentences = text.split("(?<=[.!?])\\s+");
        StringBuilder current = new StringBuilder();
        for (String sentence : sentences) {
            if (sentence.length() > maxLength) {
                if (current.length() > 0) {
                    chunks.add(current.toString().trim());
                    current.setLength(0);
                }
                for (int i = 0; i < sentence.length(); i += maxLength) {
                    chunks.add(sentence.substring(i, Math.min(i + maxLength, sentence.length())).trim());
                }
                continue;
            }
            if (current.length() + sentence.length() + 1 > maxLength) {
                chunks.add(current.toString().trim());
                current.setLength(0);
            }
            if (current.length() > 0) {
                current.append(' ');
            }
            current.append(sentence);
        }
        if (current.length() > 0) {
            chunks.add(current.toString().trim());
        }
        return chunks;
    }
}

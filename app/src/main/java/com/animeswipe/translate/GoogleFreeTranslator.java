package com.animeswipe.translate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Google Translate public gtx uç noktası üzerinden hızlı ve yüksek kaliteli çeviri yapar.
 * Ağ hatasında {@code null} döndürerek yedek çeviriciye düşülmesini sağlar.
 */
public class GoogleFreeTranslator implements Translator {
    private static final int MAX_CHUNK_LENGTH = 1200;

    private final OkHttpClient client;

    public GoogleFreeTranslator() {
        this(new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build());
    }

    public GoogleFreeTranslator(OkHttpClient client) {
        this.client = client;
    }

    @Override
    public String translate(String text, String fromLang, String toLang) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        String cleaned = cleanInput(text);
        List<String> chunks = MyMemoryTranslator.splitIntoChunks(cleaned, MAX_CHUNK_LENGTH);
        StringBuilder full = new StringBuilder();

        for (String chunk : chunks) {
            String part = translateChunk(chunk, fromLang, toLang);
            if (part == null || part.trim().isEmpty()) {
                return null;
            }
            if (full.length() > 0) {
                full.append(' ');
            }
            full.append(part.trim());
        }
        return full.toString();
    }

    private String translateChunk(String chunk, String fromLang, String toLang) {
        try {
            String encoded = URLEncoder.encode(chunk, StandardCharsets.UTF_8.name());
            String url = "https://translate.googleapis.com/translate_a/single?client=gtx"
                    + "&sl=" + fromLang + "&tl=" + toLang + "&dt=t&q=" + encoded;
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0")
                    .build();
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    return null;
                }
                String body = response.body().string();
                return parseResponse(body);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static String parseResponse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonArray()) return null;
        JsonArray outer = root.getAsJsonArray();
        if (outer.isEmpty() || !outer.get(0).isJsonArray()) return null;
        JsonArray sentences = outer.get(0).getAsJsonArray();
        StringBuilder sb = new StringBuilder();
        for (JsonElement element : sentences) {
            if (element.isJsonArray() && !element.getAsJsonArray().isEmpty()) {
                JsonElement translatedPart = element.getAsJsonArray().get(0);
                if (!translatedPart.isJsonNull()) {
                    sb.append(translatedPart.getAsString());
                }
            }
        }
        String result = sb.toString().trim();
        return result.isEmpty() ? null : result;
    }

    static String cleanInput(String raw) {
        return raw.replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
                .replaceAll("\\(Source:[^)]*\\)", "")
                .replaceAll("\\s+", " ")
                .trim();
    }
}

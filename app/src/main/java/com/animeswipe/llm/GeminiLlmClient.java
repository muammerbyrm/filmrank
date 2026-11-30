package com.animeswipe.llm;

import com.animeswipe.exception.LlmServiceException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Google Gemini ({@code gemini-2.0-flash}) REST API istemcisi ({@link LlmClient} Strategy).
 * {@code local.properties} veya ortam değişkeninde {@code GEMINI_API_KEY} tanımlıysa canlı AI
 * yanıtları üretir; ağ/kota hatasında {@link LlmServiceException} fırlatarak {@link FallbackLlmClient}
 * üzerinden {@link MockLlmClient}'a düşer.
 */
public class GeminiLlmClient implements LlmClient {
    private static final String ENDPOINT_TEMPLATE =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=%s";
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    private final String apiKey;
    private final String proxyEndpointUrl;
    private final OkHttpClient client;

    public GeminiLlmClient(String apiKey) {
        this(apiKey, "", new OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build());
    }

    public GeminiLlmClient(String apiKey, String proxyEndpointUrl) {
        this(apiKey, proxyEndpointUrl, new OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build());
    }

    public GeminiLlmClient(String apiKey, OkHttpClient client) {
        this(apiKey, "", client);
    }

    public GeminiLlmClient(String apiKey, String proxyEndpointUrl, OkHttpClient client) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.proxyEndpointUrl = proxyEndpointUrl == null ? "" : proxyEndpointUrl.trim();
        this.client = client;
    }

    @Override
    public String generate(String prompt) throws LlmServiceException {
        if (proxyEndpointUrl.isEmpty() && apiKey.isEmpty()) {
            throw new LlmServiceException("Gemini API anahtarı veya proxy yapılandırılmamış.");
        }
        if (prompt == null || prompt.trim().isEmpty()) {
            throw new LlmServiceException("Boş prompt gönderilemez.");
        }

        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);
        JsonArray parts = new JsonArray();
        parts.add(part);

        JsonObject content = new JsonObject();
        content.add("parts", parts);
        JsonArray contents = new JsonArray();
        contents.add(content);

        JsonObject genConfig = new JsonObject();
        genConfig.addProperty("temperature", 0.35);
        genConfig.addProperty("maxOutputTokens", 220);

        JsonObject body = new JsonObject();
        body.add("contents", contents);
        body.add("generationConfig", genConfig);

        String targetUrl = !proxyEndpointUrl.isEmpty()
                ? proxyEndpointUrl
                : String.format(ENDPOINT_TEMPLATE, apiKey);
        Request request = new Request.Builder()
                .url(targetUrl)
                .post(RequestBody.create(JSON_TYPE, body.toString()))
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new LlmServiceException("Gemini HTTP " + response.code());
            }
            String text = parseGeminiResponse(response.body().string());
            if (text.isEmpty()) {
                throw new LlmServiceException("Gemini boş yanıt döndürdü.");
            }
            return text;
        } catch (IOException e) {
            throw new LlmServiceException("Gemini ağ hatası: " + e.getMessage(), e);
        }
    }

    /**
     * Gemini {@code generateContent} JSON yanıtından ilk adayın metin içeriğini ayrıştırır.
     */
    public static String parseGeminiResponse(String json) {
        if (json == null || json.trim().isEmpty()) {
            return "";
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("candidates") || !root.get("candidates").isJsonArray()) {
                return "";
            }
            JsonArray candidates = root.getAsJsonArray("candidates");
            if (candidates.size() == 0 || !candidates.get(0).isJsonObject()) {
                return "";
            }
            JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
            if (content == null || !content.has("parts") || !content.get("parts").isJsonArray()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (JsonElement el : content.getAsJsonArray("parts")) {
                if (el.isJsonObject() && el.getAsJsonObject().has("text")
                        && !el.getAsJsonObject().get("text").isJsonNull()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(el.getAsJsonObject().get("text").getAsString().trim());
                }
            }
            return sb.toString().trim();
        } catch (RuntimeException e) {
            return "";
        }
    }
}

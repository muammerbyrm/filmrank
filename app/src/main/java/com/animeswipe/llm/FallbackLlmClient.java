package com.animeswipe.llm;

import com.animeswipe.exception.LlmServiceException;

import java.util.Objects;

/**
 * Birincil LLM istemcisini (örn. {@link GeminiLlmClient}) dener; ağ/kota/anahtar hatası
 * durumunda kesintisiz olarak yedek istemciye (örn. {@link MockLlmClient}) geçer.
 */
public class FallbackLlmClient implements LlmClient {
    private final LlmClient primary;
    private final LlmClient fallback;

    public FallbackLlmClient(LlmClient primary, LlmClient fallback) {
        this.primary = Objects.requireNonNull(primary, "Birincil LlmClient null olamaz.");
        this.fallback = Objects.requireNonNull(fallback, "Yedek LlmClient null olamaz.");
    }

    @Override
    public String generate(String prompt) throws LlmServiceException {
        try {
            String result = primary.generate(prompt);
            if (result != null && !result.trim().isEmpty()) {
                return result;
            }
        } catch (RuntimeException ignored) {
            // Birincil başarısız olursa (LlmServiceException dahil) yedek istemciye düş
        }
        return fallback.generate(prompt);
    }
}

package com.animeswipe.llm;

import com.animeswipe.exception.LlmServiceException;
import com.animeswipe.model.Anime;
import com.animeswipe.model.Review;
import com.animeswipe.model.TasteProfile;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * LLM özelliklerini uygulamaya sunan servis katmanı.
 *
 * <ul>
 *   <li>Önbellek: aynı istek için LLM tekrar çağrılmaz (hız + kota tasarrufu).</li>
 *   <li>Fallback: LLM hata verirse uygulama çökmez, kural tabanlı yedek metin döner.</li>
 * </ul>
 */
public class LlmService {
    private static final Locale TR = new Locale("tr", "TR");
    private static final int MAX_CACHE_ENTRIES = 200;

    private final LlmClient client;
    private final Map<String, String> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    public LlmService(LlmClient client) {
        this.client = Objects.requireNonNull(client, "LlmClient null olamaz.");
    }

    /** "Neden önerildi?" açıklaması üretir. */
    public String explainRecommendation(Anime anime, TasteProfile profile) {
        String cacheKey = "why:" + anime.getId() + ":" + profile.getTopGenres(3);
        return cachedOrGenerate(cacheKey, PromptBuilder.whyRecommended(anime, profile),
                () -> fallbackExplanation(anime, profile));
    }

    /** Doğal dil aramasını mevcut türler içinden bir tür listesine çevirir. */
    public List<String> parseSearchQuery(String query, Collection<String> availableGenres) {
        if (query == null || query.trim().isEmpty() || availableGenres == null || availableGenres.isEmpty()) {
            return Collections.emptyList();
        }
        String cacheKey = "search:" + query.trim().toLowerCase(TR);
        String raw = cachedOrGenerate(cacheKey, PromptBuilder.naturalSearch(query, availableGenres),
                () -> fallbackSearch(query, availableGenres));
        // LLM'in uydurduğu türleri ele: sadece gerçekten var olan türler kabul edilir
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(genre -> !genre.isEmpty())
                .filter(availableGenres::contains)
                .distinct()
                .collect(Collectors.toList());
    }

    /** Yorumları spoilersız kısa özete çevirir. */
    public String summarizeReviews(Anime anime, List<Review> reviews) {
        List<Review> safeReviews = reviews == null ? Collections.emptyList()
                : reviews.stream().filter(review -> !review.isSpoiler()).collect(Collectors.toList());
        if (safeReviews.isEmpty()) {
            return "Bu anime için henüz özetlenecek yorum bulunmuyor.";
        }
        String cacheKey = "summary:" + anime.getId() + ":" + safeReviews.size();
        return cachedOrGenerate(cacheKey, PromptBuilder.reviewSummary(anime, safeReviews),
                () -> fallbackSummary(safeReviews));
    }

    private String cachedOrGenerate(String cacheKey, String prompt, FallbackSupplier fallback) {
        String cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        try {
            String response = client.generate(prompt);
            if (response == null || response.trim().isEmpty()) {
                throw new LlmServiceException("LLM boş yanıt döndürdü.");
            }
            String trimmed = response.trim();
            cache.put(cacheKey, trimmed);
            return trimmed;
        } catch (LlmServiceException e) {
            // Hata durumunda önbelleğe yazmıyoruz; bağlantı gelince tekrar denenebilsin
            return fallback.get();
        }
    }

    // ---------- Kural tabanlı yedek (fallback) üreticiler ----------

    private static String fallbackExplanation(Anime anime, TasteProfile profile) {
        List<String> common = anime.getGenres().stream()
                .filter(genre -> profile.getGenreWeight(genre) > 0)
                .collect(Collectors.toList());
        if (common.isEmpty()) {
            return "Yeni türler keşfetmen için önerildi.";
        }
        return "Sevdiğin " + String.join(", ", common) + " türlerine benzediği için önerildi.";
    }

    private static String fallbackSearch(String query, Collection<String> availableGenres) {
        String lower = query.toLowerCase(TR);
        return availableGenres.stream()
                .filter(genre -> lower.contains(genre.toLowerCase(TR)))
                .collect(Collectors.joining(", "));
    }

    private static String fallbackSummary(List<Review> reviews) {
        double average = reviews.stream().mapToInt(Review::getRating).average().orElse(0);
        return String.format(TR, "%d izleyici yorumu var; ortalama puan %.1f/10.", reviews.size(), average);
    }

    @FunctionalInterface
    private interface FallbackSupplier {
        String get();
    }
}

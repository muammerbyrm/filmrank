package com.animeswipe.llm;

import com.animeswipe.model.Anime;
import com.animeswipe.model.Review;
import com.animeswipe.model.TasteProfile;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * LLM'e gönderilecek promptları tek bir yerde, şablon halinde üretir.
 * Her prompt bir görev etiketiyle başlar; bu sayede MockLlmClient de görev tipini ayırt edebilir.
 */
public final class PromptBuilder {
    public static final String TAG_WHY = "[TASK:WHY_RECOMMENDED]";
    public static final String TAG_SEARCH = "[TASK:NATURAL_SEARCH]";
    public static final String TAG_SUMMARY = "[TASK:REVIEW_SUMMARY]";

    static final int MAX_REVIEWS_IN_PROMPT = 15;
    static final int MAX_REVIEW_CHARS = 400;

    private PromptBuilder() {
    }

    /** "Neden önerildi?" açıklaması için prompt. */
    public static String whyRecommended(Anime anime, TasteProfile profile) {
        List<String> topGenres = profile.getTopGenres(3);
        String liked = topGenres.isEmpty() ? "henüz belirgin bir tercih yok" : String.join(", ", topGenres);
        return TAG_WHY + "\n"
                + "Sen bir anime öneri asistanısın. Türkçe, en fazla 2 cümle ile ve spoiler vermeden "
                + "bu animenin kullanıcıya neden önerildiğini açıkla.\n"
                + "Kullanıcının sevdiği türler: " + liked + "\n"
                + "Anime: " + anime.getTitle() + "\n"
                + "Türleri: " + String.join(", ", anime.getGenres()) + "\n"
                + "Puanı: " + anime.getScore() + "\n"
                + "Özet: " + anime.getSynopsis();
    }

    /** Doğal dil aramasını tür listesine çevirmek için prompt. */
    public static String naturalSearch(String query, Collection<String> availableGenres) {
        return TAG_SEARCH + "\n"
                + "Kullanıcının anime arama isteğini aşağıdaki türlerden uygun olanlara dönüştür. "
                + "Sadece türleri virgülle ayırarak yaz, başka hiçbir şey yazma.\n"
                + "Mevcut türler: " + String.join(", ", availableGenres) + "\n"
                + "İstek: " + query;
    }

    /** Yorumları spoilersız 3 cümlelik özete çevirmek için prompt. */
    public static String reviewSummary(Anime anime, List<Review> reviews) {
        String reviewText = reviews.stream()
                .limit(MAX_REVIEWS_IN_PROMPT)
                .map(review -> "- (" + review.getRating() + "/10) " + truncate(review.getContent()))
                .collect(Collectors.joining("\n"));
        return TAG_SUMMARY + "\n"
                + "Aşağıdaki izleyici yorumlarını Türkçe, en fazla 3 cümle ile ve kesinlikle spoiler vermeden özetle. "
                + "Olumlu ve olumsuz görüşleri dengeli yansıt.\n"
                + "Anime: " + anime.getTitle() + "\n"
                + "Yorumlar:\n" + reviewText;
    }

    private static String truncate(String text) {
        return text.length() <= MAX_REVIEW_CHARS ? text : text.substring(0, MAX_REVIEW_CHARS) + "...";
    }
}

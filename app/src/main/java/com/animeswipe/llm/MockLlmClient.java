package com.animeswipe.llm;

import com.animeswipe.exception.LlmServiceException;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * İnternet bağlantısı veya API anahtarı gerektirmeyen sahte LLM istemcisi.
 * Sunum (demo) ve JUnit testlerinde kullanılır. {@code failing=true} ile
 * hata senaryosu (fallback testi) simüle edilebilir.
 */
public class MockLlmClient implements LlmClient {
    private static final Map<String, String[]> KEYWORD_TO_GENRES = new LinkedHashMap<>();

    static {
        KEYWORD_TO_GENRES.put("karanlık", new String[]{"Psikolojik", "Gerilim"});
        KEYWORD_TO_GENRES.put("psikolojik", new String[]{"Psikolojik"});
        KEYWORD_TO_GENRES.put("gerilim", new String[]{"Gerilim"});
        KEYWORD_TO_GENRES.put("komik", new String[]{"Komedi"});
        KEYWORD_TO_GENRES.put("eğlenceli", new String[]{"Komedi"});
        KEYWORD_TO_GENRES.put("aşk", new String[]{"Romantizm"});
        KEYWORD_TO_GENRES.put("romantik", new String[]{"Romantizm"});
        KEYWORD_TO_GENRES.put("aksiyon", new String[]{"Aksiyon"});
        KEYWORD_TO_GENRES.put("dövüş", new String[]{"Aksiyon"});
        KEYWORD_TO_GENRES.put("büyü", new String[]{"Fantezi"});
        KEYWORD_TO_GENRES.put("fantastik", new String[]{"Fantezi"});
        KEYWORD_TO_GENRES.put("uzay", new String[]{"Bilim Kurgu"});
        KEYWORD_TO_GENRES.put("gelecek", new String[]{"Bilim Kurgu"});
        KEYWORD_TO_GENRES.put("dedektif", new String[]{"Gizem"});
        KEYWORD_TO_GENRES.put("gizem", new String[]{"Gizem"});
        KEYWORD_TO_GENRES.put("duygusal", new String[]{"Drama"});
        KEYWORD_TO_GENRES.put("spor", new String[]{"Spor"});
        KEYWORD_TO_GENRES.put("müzik", new String[]{"Müzik"});
        KEYWORD_TO_GENRES.put("sakin", new String[]{"Günlük Yaşam"});
    }

    private final boolean failing;
    private int callCount;

    public MockLlmClient() {
        this(false);
    }

    public MockLlmClient(boolean failing) {
        this.failing = failing;
    }

    @Override
    public String generate(String prompt) {
        callCount++;
        if (failing) {
            throw new LlmServiceException("Mock LLM: simüle edilmiş bağlantı hatası.");
        }
        if (prompt == null || prompt.trim().isEmpty()) {
            throw new LlmServiceException("Boş prompt gönderilemez.");
        }
        if (prompt.startsWith(PromptBuilder.TAG_WHY)) {
            return "Sevdiğin türlerle güçlü bir benzerlik taşıdığı ve izleyicilerden yüksek puan aldığı için bu animeyi öneriyoruz.";
        }
        if (prompt.startsWith(PromptBuilder.TAG_SEARCH)) {
            return mapQueryToGenres(extractLine(prompt, "İstek:"));
        }
        if (prompt.startsWith(PromptBuilder.TAG_SUMMARY)) {
            return "İzleyiciler hikâyenin temposunu ve karakter gelişimini övüyor. "
                    + "Animasyon kalitesi ve müzikler genel olarak beğenilmiş. "
                    + "Bazı izleyiciler ise ilk bölümlerin yavaş ilerlediğini belirtiyor.";
        }
        return "Mock LLM yanıtı.";
    }

    /** Testlerde önbelleğin çalıştığını doğrulamak için çağrı sayısı. */
    public int getCallCount() {
        return callCount;
    }

    private static String mapQueryToGenres(String query) {
        String lower = query.toLowerCase(new Locale("tr", "TR"));
        Set<String> genres = new LinkedHashSet<>();
        KEYWORD_TO_GENRES.forEach((keyword, mapped) -> {
            if (lower.contains(keyword)) {
                for (String genre : mapped) {
                    genres.add(genre);
                }
            }
        });
        return String.join(", ", genres);
    }

    private static String extractLine(String prompt, String prefix) {
        for (String line : prompt.split("\n")) {
            if (line.startsWith(prefix)) {
                return line.substring(prefix.length()).trim();
            }
        }
        return "";
    }
}

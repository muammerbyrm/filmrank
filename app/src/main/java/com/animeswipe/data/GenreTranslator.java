package com.animeswipe.data;

import com.animeswipe.model.MediaType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Harici API'lerden (AniList / Jikan / Cinemeta) İngilizce gelen tür adlarını
 * Türkçeye ve kategori filtresi için tekrar İngilizceye çevirir.
 */
public final class GenreTranslator {
    private static final Map<String, String> EN_TO_TR = new LinkedHashMap<>();
    private static final Map<String, String> TR_TO_EN = new LinkedHashMap<>();

    private static final List<String> ANIME_GENRES = Arrays.asList(
            "Aksiyon", "Bilim Kurgu", "Büyülü Kız", "Doğaüstü", "Drama", "Fantezi",
            "Gerilim", "Gizem", "Günlük Yaşam", "Komedi", "Korku", "Macera",
            "Meka", "Müzik", "Psikolojik", "Romantizm", "Spor"
    );

    private static final List<String> CINEMA_GENRES = Arrays.asList(
            "Aile", "Aksiyon", "Belgesel", "Bilim Kurgu", "Biyografi",
            "Drama", "Fantezi", "Gerilim", "Gizem", "Komedi", "Korku",
            "Macera", "Müzik", "Romantizm", "Savaş", "Spor", "Suç", "Tarih", "Western"
    );

    static {
        register("Action", "Aksiyon");
        register("Adventure", "Macera");
        register("Animation", "Animasyon");
        register("Biography", "Biyografi");
        register("Comedy", "Komedi");
        register("Crime", "Suç");
        register("Documentary", "Belgesel");
        register("Drama", "Drama");
        register("Family", "Aile");
        register("Fantasy", "Fantezi");
        register("History", "Tarih");
        register("Horror", "Korku");
        register("Mahou Shoujo", "Büyülü Kız");
        register("Mecha", "Meka");
        register("Music", "Müzik");
        register("Mystery", "Gizem");
        register("Psychological", "Psikolojik");
        register("Romance", "Romantizm");
        register("Sci-Fi", "Bilim Kurgu");
        register("Slice of Life", "Günlük Yaşam");
        register("Sport", "Spor");
        register("Sports", "Spor");
        register("Supernatural", "Doğaüstü");
        register("Thriller", "Gerilim");
        register("War", "Savaş");
        register("Western", "Western");
        EN_TO_TR.put("Suspense", "Gerilim");
        EN_TO_TR.put("Ecchi", "Ecchi");
        EN_TO_TR.put("Musical", "Müzik");
    }

    private static void register(String en, String tr) {
        EN_TO_TR.put(en, tr);
        TR_TO_EN.put(tr, en);
    }

    private GenreTranslator() {
    }

    public static String toTurkish(String genre) {
        if (genre == null) {
            return "";
        }
        String trimmed = genre.trim();
        return EN_TO_TR.getOrDefault(trimmed, trimmed);
    }

    public static String toEnglish(String turkishGenre) {
        if (turkishGenre == null) {
            return "";
        }
        String trimmed = turkishGenre.trim();
        return TR_TO_EN.getOrDefault(trimmed, trimmed);
    }

    /** Cinemeta API'si için İngilizce tür karşılığı (Spor -> Sport). */
    public static String toCinemetaEnglish(String turkishGenre) {
        if ("Spor".equals(turkishGenre)) {
            return "Sport";
        }
        return toEnglish(turkishGenre);
    }

    public static List<String> allTurkishGenres() {
        List<String> list = new ArrayList<>(TR_TO_EN.keySet());
        Collections.sort(list);
        return list;
    }

    public static List<String> turkishGenresFor(MediaType mediaType) {
        return mediaType == MediaType.ANIME ? ANIME_GENRES : CINEMA_GENRES;
    }
}

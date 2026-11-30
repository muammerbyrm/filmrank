package com.animeswipe.model;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Aynı anime serisinin farklı sezonlarını, filmlerini ve devam bölümlerini
 * (ör. "Gintama°", "Gintama: THE FINAL", "Shingeki no Kyojin Season 3 Part 2",
 * "Re:Zero 4th Season") tek bir temel seri anahtarına indirger.
 */
public final class TitleNormalizer {
    private static final int MIN_PREFIX_FOR_COLON_SPLIT = 5;
    private static final int MIN_PREFIX_FOR_WORD_MATCH = 6;

    private static final Pattern PARENS = Pattern.compile("\\([^)]*\\)");
    private static final Pattern BRACKETS = Pattern.compile("\\[[^]]*]");
    private static final Pattern SUBTITLE_DASH = Pattern.compile("\\s+[-–—/]\\s+.*$");
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{N}\\s]+");
    private static final Pattern MULTISPACE = Pattern.compile("\\s+");

    private static final Pattern TRAILING_SEASON_ORDINAL = Pattern.compile(
            "\\s+\\d+(st|nd|rd|th)(\\s+(season|part|cour|stage|series|arc))?$");
    private static final Pattern TRAILING_WORD_SEASON = Pattern.compile(
            "\\s+(first|second|third|fourth|fifth|sixth|seventh|eighth|final|the\\s+final|last|new|next)"
                    + "(\\s+(season|part|cour|stage|series|movie|chapter|arc))?$");
    private static final Pattern TRAILING_KEYWORD_NUM = Pattern.compile(
            "\\s+(season|part|cour|stage|series|episode|ep|movie|ova|oad|special|recap|s|r)\\s*\\d*$");
    private static final Pattern TRAILING_ROMAN = Pattern.compile(
            "\\s+(ii|iii|iv|v|vi|vii|viii|ix|x)$");
    private static final Pattern TRAILING_SINGLE_DIGIT = Pattern.compile("\\s+[0-9]$");
    private static final Pattern TRAILING_JP_SEQUEL = Pattern.compile(
            "\\s+(zoku|kanketsu|kanketsu\\s+hen|hen|the\\s+movie|to\\s+the\\s+top|after\\s+story)$");

    private static final Pattern SEQUEL_ORDINAL = Pattern.compile(
            "\\b([2-9]|[1-9]\\d)(nd|rd|th)\\s+(season|part|cour|stage|series|arc)\\b");
    private static final Pattern SEQUEL_KEYWORD_NUM = Pattern.compile(
            "\\b(season|sezon|part|cour|stage|s|r)\\s*([2-9]|[1-9]\\d)\\b");
    private static final Pattern SEQUEL_TR_ORDINAL = Pattern.compile(
            "\\b([2-9]|[1-9]\\d)\\.\\s*(sezon|kısım)\\b");
    private static final Pattern SEQUEL_WORD = Pattern.compile(
            "\\b(second|third|fourth|fifth|sixth|final|the\\s+final)\\s+(season|part|cour|stage|chapter)\\b|\\bthe\\s+final\\b");
    private static final Pattern SEQUEL_TRAILING_ROMAN = Pattern.compile(
            "(?:\\s|:)(ii|iii|iv|v|vi|vii|viii|ix|x)$");
    private static final Pattern SEQUEL_TRAILING_DIGIT = Pattern.compile("\\s+[2-9]$");
    private static final Pattern SEQUEL_ANIME_MARKERS = Pattern.compile(
            "\\b(enchousen|kanketsu[\\s-]hen|after\\s+story|zoku|to\\s+the\\s+top|shippuuden|shippuden|thousand[\\s-]year\\s+blood\\s+war)\\b");

    private TitleNormalizer() {
    }

    /**
     * Anime başlığından seri/franchise anahtarını üretir.
     */
    public static String seriesKey(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) {
            return "";
        }
        String s = rawTitle.toLowerCase(Locale.ROOT).trim();
        s = PARENS.matcher(s).replaceAll(" ");
        s = BRACKETS.matcher(s).replaceAll(" ");

        // "Gintama: THE FINAL" -> "gintama", ama "Re:Zero ..." gibi kısa ön ekleri bölme
        int colonIdx = s.indexOf(':');
        if (colonIdx >= MIN_PREFIX_FOR_COLON_SPLIT) {
            s = s.substring(0, colonIdx);
        }

        // "Kaguya-sama - Ultra Romantic" gibi alt başlıkları ayır
        int dashIdx = s.indexOf(" - ");
        if (dashIdx >= MIN_PREFIX_FOR_COLON_SPLIT) {
            s = SUBTITLE_DASH.matcher(s).replaceFirst("");
        }

        s = PUNCTUATION.matcher(s).replaceAll(" ");
        s = MULTISPACE.matcher(s).replaceAll(" ").trim();

        // Sezon / kısım / devam eki kalmayana kadar sondan temizle
        String prev;
        do {
            prev = s;
            s = TRAILING_SEASON_ORDINAL.matcher(s).replaceFirst("").trim();
            s = TRAILING_WORD_SEASON.matcher(s).replaceFirst("").trim();
            s = TRAILING_KEYWORD_NUM.matcher(s).replaceFirst("").trim();
            s = TRAILING_ROMAN.matcher(s).replaceFirst("").trim();
            s = TRAILING_SINGLE_DIGIT.matcher(s).replaceFirst("").trim();
            s = TRAILING_JP_SEQUEL.matcher(s).replaceFirst("").trim();
        } while (!s.equals(prev) && !s.isEmpty());

        return s;
    }

    /**
     * İki seri anahtarının aynı anime serisine ait olup olmadığını kontrol eder.
     * Birebir eşitlik yanında kelime sınırında ön ek eşleşmesini de yakalar
     * (ör. "haikyuu" ile "haikyuu karasuno koukou vs shiratorizawa").
     */
    public static boolean isSameSeriesKey(String keyA, String keyB) {
        if (keyA == null || keyB == null || keyA.isEmpty() || keyB.isEmpty()) {
            return false;
        }
        if (keyA.equals(keyB)) {
            return true;
        }
        String shorter = keyA.length() <= keyB.length() ? keyA : keyB;
        String longer = keyA.length() <= keyB.length() ? keyB : keyA;
        return shorter.length() >= MIN_PREFIX_FOR_WORD_MATCH
                && longer.startsWith(shorter + " ");
    }

    public static boolean isSameSeries(String titleA, String titleB) {
        return isSameSeriesKey(seriesKey(titleA), seriesKey(titleB));
    }

    public static boolean matchesAny(String title, Collection<String> seenSeriesKeys) {
        if (seenSeriesKeys == null || seenSeriesKeys.isEmpty()) {
            return false;
        }
        String key = seriesKey(title);
        if (key.isEmpty()) {
            return false;
        }
        if (seenSeriesKeys.contains(key)) {
            return true;
        }
        for (String seenKey : seenSeriesKeys) {
            if (isSameSeriesKey(key, seenKey)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Başlığın 2. sezon, 3. sezon, Part 2, Final Season gibi bir devam sezonuna ait olup olmadığını tespit eder.
     * "Mob Psycho 100", "86", "Blade Runner 2099" gibi 1. sezon başlıklarını yanlışlıkla elemez.
     */
    public static boolean isSequelSeason(String rawTitle) {
        if (rawTitle == null || rawTitle.trim().isEmpty()) {
            return false;
        }
        String lower = rawTitle.toLowerCase(Locale.ROOT).trim();
        if (SEQUEL_ORDINAL.matcher(lower).find()
                || SEQUEL_KEYWORD_NUM.matcher(lower).find()
                || SEQUEL_TR_ORDINAL.matcher(lower).find()
                || SEQUEL_WORD.matcher(lower).find()
                || SEQUEL_ANIME_MARKERS.matcher(lower).find()) {
            return true;
        }
        String cleaned = PARENS.matcher(lower).replaceAll(" ");
        cleaned = BRACKETS.matcher(cleaned).replaceAll(" ");
        cleaned = MULTISPACE.matcher(cleaned).replaceAll(" ").trim();
        return SEQUEL_TRAILING_ROMAN.matcher(cleaned).find()
                || SEQUEL_TRAILING_DIGIT.matcher(cleaned).find();
    }

    /**
     * Aynı seriye ait iki Anime/Dizi adayı arasında hangisinin 1. sezon (kök yapım) olarak
     * tercih edilmesi gerektiğini belirler.
     */
    public static boolean isBetterCanonicalRoot(Anime candidate, Anime existing) {
        if (candidate == null) return false;
        if (existing == null) return true;
        if (candidate.getMediaType() == MediaType.MOVIE && existing.getMediaType() == MediaType.MOVIE) {
            return candidate.getScore() > existing.getScore();
        }
        boolean candSequel = isSequelSeason(candidate.getTitle());
        boolean existSequel = isSequelSeason(existing.getTitle());
        if (candSequel != existSequel) {
            return !candSequel;
        }
        int candYear = candidate.getYear();
        int existYear = existing.getYear();
        if (candYear > 0 && existYear > 0 && candYear != existYear) {
            return candYear < existYear;
        }
        if (candidate.getTitle().length() != existing.getTitle().length()) {
            return candidate.getTitle().length() < existing.getTitle().length();
        }
        return candidate.getScore() > existing.getScore();
    }
}

package com.animeswipe.media;

import com.animeswipe.data.tmdb.TmdbClient;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * İçerik türüne ve {@link TrailerLanguagePreference} tercihine göre <b>sıfır yanlış video</b> odaklı
 * fragman çözümleyici (v3):
 *
 * <ul>
 *   <li><b>Animeler:</b> Dış YouTube/TMDB araması <u>kesinlikle yapılmaz</u>; doğrudan AniList resmi fragmanı oynatılır.</li>
 *   <li><b>Öncelik 1 (Film &amp; Dizi):</b> Yapılandırılmışsa resmi {@link TmdbClient} API üzerinden
 *       IMDb ID ({@code tt...}) ile birebir doğrulanmış {@code tr-TR} YouTube fragmanı çekilir.</li>
 *   <li><b>Öncelik 2 (Sertleştirilmiş Resmi Stüdyo Yedeği):</b> Yalnızca doğrulanmış resmi Türkiye stüdyo/platform
 *       kanalları kabul edilir (resmi olmayan topluluk/fan-dub kanalları tamamen kapalıdır), çift yönlü başlık
 *       kesinliği + alt başlık/devam filmi koruması + yükleme yılı koruması + yerel kara liste uygulanır.</li>
 * </ul>
 */
public class TurkishTrailerResolver {
    private static final int MAX_CACHE_ENTRIES = 180;
    private static final int MAX_CANDIDATES_TO_SCAN = 18;
    private static final int MAX_RETURNED_CANDIDATES = 4;
    private static final int MIN_TRAILER_SECONDS = 28;
    private static final int MAX_TRAILER_SECONDS = 250;

    private static final String VIDEO_MARKER = "\"videoRenderer\":{\"videoId\":\"";
    private static final Pattern TITLE_PATTERN = Pattern.compile("\"title\":\\{\"runs\":\\[\\{\"text\":\"([^\"]{3,180})\"");
    private static final Pattern LENGTH_PATTERN = Pattern.compile("\"lengthText\":\\{.{0,360}?\"simpleText\":\"(\\d{1,2}:\\d{2}(?::\\d{2})?)\"");
    private static final Pattern OWNER_PATTERN = Pattern.compile("\"ownerText\":\\{\"runs\":\\[\\{\"text\":\"([^\"]{2,90})\"");
    private static final Pattern BYLINE_PATTERN = Pattern.compile("\"longBylineText\":\\{\"runs\":\\[\\{\"text\":\"([^\"]{2,90})\"");
    private static final Pattern PUBLISHED_PATTERN = Pattern.compile("\"publishedTimeText\":\\{\"simpleText\":\"([^\"]{2,48})\"");
    private static final Pattern YEARS_AGO_PATTERN = Pattern.compile("(\\d{1,2})\\s*(yil|year)");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern TRAILER_NUM_PATTERN = Pattern.compile(
            "(?i)(\\b\\d+\\.?\\s*(resmi\\s*)?(yeni\\s*)?(altyazili\\s*|dublajli\\s*)?(fragman[i]?|trailer|teaser)"
                    + "|(fragman[i]?|trailer|teaser)\\s*#?\\s*\\d+\\b)");

    private static final List<String> NEGATIVE_WORDS = Arrays.asList(
            "inceleme", "elestiri", "analiz", "ozet", "aciklama", "acikliyor", "tepki", "reaction",
            "kamera arkasi", "roportaj", "klip", "sahnesi", "ilk sahne", "sahneler", "amv", "edit",
            "1. bolum", "1.bolum", "tum bolumler", "tam film", "full movie",
            "filmleri izle", "full izle", "tek parca", "tamami", "parodi", "montaj", "komik",
            "oyun", "gameplay", "ps5", "ps4", "pc fragman", "playstation", "xbox", "nintendo",
            "sinematik", "cikis fragmani", "wild hunt",
            "unofficial", "concept", "fan made", "fanmade", "fandub",
            "saniyede", "evrimi", "cekim hatasi", "hatalari", "neden ",
            "soundtrack", "ost", "opening", "ending", "breakdown", "#shorts"
    );

    private static final Set<String> EXACT_OFFICIAL_CHANNELS = new HashSet<>(Arrays.asList(
            "blutv", "exxen", "gain", "tabii", "hbomax", "pinema", "birfilm",
            "tmefilms", "bgfilm", "biletinial", "paribucineverse", "a90pictures",
            "chantierfilms", "baskasinema", "cgvmars", "marsdagitim",
            "filmartifilm", "filmarti", "fabulafilms", "fidafilm", "medyavizyon",
            "ozenfilm", "beyazperde", "sinemalar", "kurmacafilm", "marsentertainment",
            "unitedinternationalpictures"
    ));

    private static final List<String> OFFICIAL_TR_STUDIO_KEYS = Arrays.asList(
            "warnerbrosturk", "warnerbrosturkiye", "netflixturk", "uipturk",
            "unitedinternationalpictures", "universalpicturesturk", "boxofficeturk",
            "sonypicturesturk", "sonyfilmleriturk", "20thcenturystudiosturk",
            "20thcenturyfoxturk", "foxfilmturk", "paramountpicturesturk",
            "paramountturk", "paramountplus", "primevideoturk", "amazonprimevideoturk",
            "disneyturk", "disneyplusturk", "disneystudiosturk", "waltdisneystudiosturk",
            "disneystudyolariturk", "marvelturk", "marvelstudiosturk", "pixarturk",
            "dcturk", "maxturk", "hbomax", "hbomaxturk", "skyshowtimeturk",
            "lionsgateturk", "cjenm", "cjenmturk", "cjentertainmentturk",
            "mubiturk", "appletvturk", "todturk", "turkcelltvplus",
            "beinconnect", "beinturkey", "biletinial", "paribucineverse",
            "beyazperde", "sinemalar", "filmartifilm", "fabulafilms",
            "fidafilm", "medyavizyon", "tmefilms", "marsdagitim", "cgvmars",
            "a90pictures", "chantierfilms", "baskasinema", "birfilm",
            "pinema", "kurmacafilm", "ozenfilm"
    );

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "the", "and", "for", "with", "from", "that", "this", "into", "part", "season",
            "movie", "film", "series", "bir", "ile", "ve", "icin"
    ));

    private static final Set<String> TRAILER_DESCRIPTOR_WORDS = new HashSet<>(Arrays.asList(
            "turkce", "dublaj", "dublajli", "altyazi", "altyazili", "alt", "yazili",
            "resmi", "ana", "yeni", "son", "ilk", "fragman", "fragmani", "tanitim",
            "teaser", "trailer", "official", "netflix", "prime", "video", "disney",
            "hbo", "max", "sinemalarda", "sadece", "simdi", "filminin", "filmi", "hd",
            "sezon", "kisim", "biletinial", "turkiye"
    ));

    private static final List<String> SEQUEL_PHRASES = Arrays.asList(
            "bolum iki", "bolum uc", "bolum dort", "bolum 2", "bolum 3", "bolum 4",
            "part two", "part three", "part 2", "part 3", "chapter 2", "chapter 3",
            "rises", "yukseliyor", "reloaded", "revolutions", "resurrection", "resurrections"
    );

    private static final Locale TR_LOCALE = new Locale("tr", "TR");

    public interface TitleTranslator {
        String translateTitleToTurkish(String englishTitle);

        default String translateTitleToTurkish(Anime item) {
            return item == null ? null : translateTitleToTurkish(item.getTitle());
        }
    }

    public enum AudioType {
        TR_DUBLAJ("🎙 Resmi TR Dublaj"),
        TR_ALTYAZI("💬 Resmi TR Altyazı"),
        TR_GENERIC("🇹🇷 Resmi TR Fragman"),
        ORIGINAL("🌐 Orijinal");

        private final String badgeLabel;

        AudioType(String badgeLabel) {
            this.badgeLabel = badgeLabel;
        }

        public String getBadgeLabel() {
            return badgeLabel;
        }

        public boolean isTurkish() {
            return this != ORIGINAL;
        }

        public boolean prefersSubtitleFraming() {
            return this == TR_ALTYAZI || this == TR_GENERIC || this == ORIGINAL;
        }
    }

    public static final class Candidate {
        private final String youtubeId;
        private final AudioType audioType;
        private final int score;
        private final String channelName;

        public Candidate(String youtubeId, AudioType audioType, int score) {
            this(youtubeId, audioType, score, "");
        }

        public Candidate(String youtubeId, AudioType audioType, int score, String channelName) {
            this.youtubeId = youtubeId;
            this.audioType = audioType;
            this.score = score;
            this.channelName = channelName == null ? "" : channelName;
        }

        public String getYoutubeId() { return youtubeId; }
        public AudioType getAudioType() { return audioType; }
        public int getScore() { return score; }
        public String getChannelName() { return channelName; }
    }

    public static final class Result {
        private final List<Candidate> candidates;

        public Result(List<Candidate> candidates) {
            this.candidates = candidates == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(candidates));
        }

        public Result(String youtubeId, boolean turkish) {
            if (youtubeId == null || youtubeId.trim().isEmpty()) {
                this.candidates = Collections.emptyList();
            } else {
                this.candidates = Collections.singletonList(new Candidate(
                        youtubeId.trim(),
                        turkish ? AudioType.TR_GENERIC : AudioType.ORIGINAL,
                        turkish ? 60 : 1
                ));
            }
        }

        public List<Candidate> getCandidates() { return candidates; }
        public Candidate getPrimary() { return candidates.isEmpty() ? null : candidates.get(0); }
        public String getYoutubeId() { return candidates.isEmpty() ? null : candidates.get(0).getYoutubeId(); }
        public AudioType getAudioType() { return candidates.isEmpty() ? AudioType.ORIGINAL : candidates.get(0).getAudioType(); }
        public boolean isTurkish() { return !candidates.isEmpty() && candidates.get(0).getAudioType().isTurkish(); }
    }

    public interface Callback {
        void onResolved(int itemId, Result result);
    }

    private final OkHttpClient client;
    private final TitleTranslator titleTranslator;
    private final TmdbClient tmdbClient;
    private final TrailerBlacklistStore blacklistStore;
    private final Map<String, Result> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, Result>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Result> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });
    private final Map<String, List<Callback>> inFlightCallbacks = new ConcurrentHashMap<>();

    public TurkishTrailerResolver() {
        this(defaultClient(), null, null, null);
    }

    public TurkishTrailerResolver(TitleTranslator titleTranslator) {
        this(defaultClient(), titleTranslator, null, null);
    }

    public TurkishTrailerResolver(OkHttpClient client) {
        this(client, null, null, null);
    }

    public TurkishTrailerResolver(OkHttpClient client, TitleTranslator titleTranslator) {
        this(client, titleTranslator, null, null);
    }

    public TurkishTrailerResolver(OkHttpClient client, TitleTranslator titleTranslator,
                                  TmdbClient tmdbClient, TrailerBlacklistStore blacklistStore) {
        this.client = client == null ? defaultClient() : client;
        this.titleTranslator = titleTranslator;
        this.tmdbClient = tmdbClient;
        this.blacklistStore = blacklistStore == null ? new TrailerBlacklistStore() : blacklistStore;
    }

    private static OkHttpClient defaultClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build();
    }

    private static String cacheKey(int itemId, TrailerLanguagePreference pref) {
        TrailerLanguagePreference safe = pref == null ? TrailerLanguagePreference.TR_DUB : pref;
        return itemId + ":" + safe.name();
    }

    public void invalidateCacheFor(int itemId) {
        for (TrailerLanguagePreference p : TrailerLanguagePreference.values()) {
            cache.remove(cacheKey(itemId, p));
        }
    }

    public Result getCached(int itemId) {
        return getCached(itemId, TrailerLanguagePreference.TR_DUB);
    }

    public Result getCached(int itemId, TrailerLanguagePreference preference) {
        return cache.get(cacheKey(itemId, preference));
    }

    public Result resolveBlocking(Anime item) {
        return resolveBlocking(item, TrailerLanguagePreference.TR_DUB);
    }

    public Result resolveBlocking(Anime item, TrailerLanguagePreference preference) {
        if (item == null) {
            return new Result(Collections.emptyList());
        }
        TrailerLanguagePreference pref = preference == null ? TrailerLanguagePreference.TR_DUB : preference;
        if (item.getMediaType() == MediaType.ANIME || !pref.searchesTurkishTrailer()) {
            return buildOriginalOnlyResult(item);
        }
        String key = cacheKey(item.getId(), pref);
        Result existing = cache.get(key);
        if (existing != null) {
            return existing;
        }
        Result computed = resolveInternal(item, pref);
        cache.put(key, computed);
        return computed;
    }

    public void resolveAsync(Anime item, ExecutorService executor, Callback callback) {
        resolveAsync(item, TrailerLanguagePreference.TR_DUB, executor, callback);
    }

    public void resolveAsync(Anime item, TrailerLanguagePreference preference,
                             ExecutorService executor, Callback callback) {
        if (item == null) return;
        int itemId = item.getId();
        TrailerLanguagePreference pref = preference == null ? TrailerLanguagePreference.TR_DUB : preference;

        if (item.getMediaType() == MediaType.ANIME || !pref.searchesTurkishTrailer()) {
            Result originalOnly = buildOriginalOnlyResult(item);
            if (callback != null) callback.onResolved(itemId, originalOnly);
            return;
        }

        String key = cacheKey(itemId, pref);
        Result existing = cache.get(key);
        if (existing != null) {
            if (callback != null) callback.onResolved(itemId, existing);
            return;
        }

        boolean shouldLaunch = false;
        synchronized (inFlightCallbacks) {
            Result doubleCheck = cache.get(key);
            if (doubleCheck != null) {
                if (callback != null) callback.onResolved(itemId, doubleCheck);
                return;
            }
            List<Callback> waiters = inFlightCallbacks.get(key);
            if (waiters == null) {
                waiters = new ArrayList<>();
                inFlightCallbacks.put(key, waiters);
                shouldLaunch = true;
            }
            if (callback != null) {
                waiters.add(callback);
            }
        }
        if (!shouldLaunch) return;

        executor.execute(() -> {
            Result result;
            try {
                result = resolveInternal(item, pref);
                cache.put(key, result);
            } catch (RuntimeException e) {
                result = buildOriginalOnlyResult(item);
            }
            List<Callback> waiters;
            synchronized (inFlightCallbacks) {
                waiters = inFlightCallbacks.remove(key);
            }
            if (waiters != null) {
                for (Callback cb : waiters) {
                    cb.onResolved(itemId, result);
                }
            }
        });
    }

    private Result resolveInternal(Anime item, TrailerLanguagePreference pref) {
        if (item.getMediaType() == MediaType.ANIME || !pref.searchesTurkishTrailer()) {
            return buildOriginalOnlyResult(item);
        }

        Map<String, Candidate> merged = new LinkedHashMap<>();

        // ÖNCELİK 1: Resmi TMDB API (IMDb ID -> tr-TR doğrulanmış resmi YouTube fragmanı — sıfır tahmin!)
        if (tmdbClient != null && tmdbClient.isConfigured()) {
            String tmdbTrId = tmdbClient.fetchTurkishTrailerYoutubeId(item, pref);
            if (tmdbTrId != null && !blacklistStore.isBlacklisted(tmdbTrId)) {
                AudioType tmdbAudio = pref == TrailerLanguagePreference.TR_SUB
                        ? AudioType.TR_ALTYAZI : AudioType.TR_GENERIC;
                merged.put(tmdbTrId, new Candidate(tmdbTrId, tmdbAudio, 140, "TMDB Resmi"));
            }
        }

        // ÖNCELİK 2: Sertleştirilmiş Resmi Türkiye Stüdyo YouTube araması (Tier-2 topluluk kanalı YOK!)
        if (merged.isEmpty()) {
            String cleanTitle = cleanSearchTitle(item.getTitle());
            String turkishTitle = resolveTurkishTitle(item, cleanTitle);

            if (pref == TrailerLanguagePreference.TR_DUB) {
                collectFromSearch(cleanTitle + " türkçe dublaj fragman", item.getTitle(), turkishTitle,
                        item.getYear(), item.getMediaType(), pref, merged);
                if (!hasAudioType(merged, AudioType.TR_DUBLAJ) && turkishTitle != null) {
                    collectFromSearch(turkishTitle + " türkçe dublaj fragman", item.getTitle(), turkishTitle,
                            item.getYear(), item.getMediaType(), pref, merged);
                }
                if (merged.isEmpty()) {
                    collectFromSearch(cleanTitle + " resmi fragman", item.getTitle(), turkishTitle,
                            item.getYear(), item.getMediaType(), pref, merged);
                    if (merged.isEmpty() && turkishTitle != null) {
                        collectFromSearch(turkishTitle + " fragman", item.getTitle(), turkishTitle,
                                item.getYear(), item.getMediaType(), pref, merged);
                    }
                }
            } else {
                collectFromSearch(cleanTitle + " türkçe altyazılı fragman", item.getTitle(), turkishTitle,
                        item.getYear(), item.getMediaType(), pref, merged);
                if (merged.isEmpty() && turkishTitle != null) {
                    collectFromSearch(turkishTitle + " altyazılı fragman", item.getTitle(), turkishTitle,
                            item.getYear(), item.getMediaType(), pref, merged);
                }
                if (merged.isEmpty()) {
                    collectFromSearch(cleanTitle + " resmi fragman", item.getTitle(), turkishTitle,
                            item.getYear(), item.getMediaType(), pref, merged);
                }
            }
        }

        List<Candidate> ranked = new ArrayList<>();
        for (Candidate c : merged.values()) {
            if (!blacklistStore.isBlacklisted(c.getYoutubeId())) {
                ranked.add(c);
            }
        }
        ranked.sort(Comparator.comparingInt(Candidate::getScore).reversed());
        if (ranked.size() > MAX_RETURNED_CANDIDATES) {
            ranked = new ArrayList<>(ranked.subList(0, MAX_RETURNED_CANDIDATES));
        }

        String origId = item.getTrailerYoutubeId();
        if (origId != null && !origId.trim().isEmpty() && !merged.containsKey(origId.trim())) {
            ranked.add(new Candidate(origId.trim(), AudioType.ORIGINAL, 1, ""));
        }
        return new Result(ranked);
    }

    private static boolean hasAudioType(Map<String, Candidate> map, AudioType type) {
        for (Candidate c : map.values()) {
            if (c.getAudioType() == type) return true;
        }
        return false;
    }

    private String resolveTurkishTitle(Anime item, String cleanTitle) {
        if (titleTranslator == null || cleanTitle == null || cleanTitle.isEmpty()) {
            return null;
        }
        try {
            String translated = titleTranslator.translateTitleToTurkish(item);
            if (translated != null && !translated.trim().isEmpty()
                    && !foldTurkish(translated).equals(foldTurkish(cleanTitle))) {
                return translated.trim();
            }
        } catch (RuntimeException ignored) {
            // Çeviri başarısızsa yalnızca orijinal başlıkla devam et
        }
        return null;
    }

    private Result buildOriginalOnlyResult(Anime item) {
        String origId = item.getTrailerYoutubeId();
        if (origId == null || origId.trim().isEmpty()) {
            return new Result(Collections.emptyList());
        }
        return new Result(Collections.singletonList(new Candidate(origId.trim(), AudioType.ORIGINAL, 1, "")));
    }

    private void collectFromSearch(String query, String itemTitle, String turkishTitle,
                                   int itemYear, MediaType mediaType,
                                   TrailerLanguagePreference pref,
                                   Map<String, Candidate> sink) {
        String html = fetchSearchHtml(query);
        if (html == null || html.isEmpty()) return;
        List<Candidate> found = extractCandidatesFromHtml(
                html, itemTitle, turkishTitle, itemYear, mediaType, pref, false);
        for (Candidate c : found) {
            if (blacklistStore.isBlacklisted(c.getYoutubeId())) continue;
            Candidate prev = sink.get(c.getYoutubeId());
            if (prev == null || c.getScore() > prev.getScore()) {
                sink.put(c.getYoutubeId(), c);
            }
        }
    }

    private String fetchSearchHtml(String query) {
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
            Request request = new Request.Builder()
                    .url("https://www.youtube.com/results?search_query=" + encoded)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36")
                    .header("Accept-Language", "tr-TR,tr;q=0.9")
                    .build();
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    return null;
                }
                return response.body().string();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static String cleanSearchTitle(String title) {
        if (title == null) return "";
        String cleaned = title
                .replaceAll("(?i)\\b(season|sezon|part|cour)\\s*\\d+\\b", " ")
                .replaceAll("(?i)\\b\\d+(st|nd|rd|th)\\s+season\\b", " ")
                .replaceAll("\\(\\d{4}\\)", " ")
                .replaceAll("[:|\\-–—]\\s*$", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned.length() >= 3 ? cleaned : title.trim();
    }

    public static String pickBestTurkishTrailerFromHtml(String html, String itemTitle, MediaType mediaType) {
        List<Candidate> candidates = extractCandidatesFromHtml(html, itemTitle, null, 0, mediaType);
        return candidates.isEmpty() ? null : candidates.get(0).getYoutubeId();
    }

    public static List<Candidate> extractCandidatesFromHtml(String html, String itemTitle, MediaType mediaType) {
        return extractCandidatesFromHtml(html, itemTitle, null, 0, mediaType);
    }

    public static List<Candidate> extractCandidatesFromHtml(String html, String itemTitle,
                                                            String turkishTitle, int itemYear,
                                                            MediaType mediaType) {
        return extractCandidatesFromHtml(html, itemTitle, turkishTitle, itemYear, mediaType,
                TrailerLanguagePreference.TR_DUB, false);
    }

    /**
     * Yalnızca doğrulanmış resmi Türkiye stüdyo/dağıtıcı/platform kanallarından, çift yönlü başlık
     * kesinliği (alt başlık / devam filmi korumalı) ve yükleme yılı doğrulamasıyla fragman çıkarır.
     */
    public static List<Candidate> extractCandidatesFromHtml(String html, String itemTitle,
                                                            String turkishTitle, int itemYear,
                                                            MediaType mediaType,
                                                            TrailerLanguagePreference preference,
                                                            boolean ignoredLegacyCommunityFlag) {
        TrailerLanguagePreference pref = preference == null ? TrailerLanguagePreference.TR_DUB : preference;
        if (html == null || html.isEmpty() || mediaType == MediaType.ANIME || !pref.searchesTurkishTrailer()) {
            return Collections.emptyList();
        }
        String cleanOriginal = cleanSearchTitle(itemTitle);
        String cleanTurkish = turkishTitle == null ? "" : cleanSearchTitle(turkishTitle);
        List<String> origTokens = extractSignificantTokens(cleanOriginal);
        List<String> trTokens = cleanTurkish.isEmpty() ? Collections.emptyList()
                : extractSignificantTokens(cleanTurkish);
        if (origTokens.isEmpty() && trTokens.isEmpty()) {
            return Collections.emptyList();
        }

        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        Map<String, Candidate> bestById = new LinkedHashMap<>();
        int pos = 0;
        int scanned = 0;
        while (scanned < MAX_CANDIDATES_TO_SCAN) {
            int idx = html.indexOf(VIDEO_MARKER, pos);
            if (idx < 0) break;
            int idStart = idx + VIDEO_MARKER.length();
            if (idStart + 11 > html.length()) break;
            String videoId = html.substring(idStart, idStart + 11);
            pos = idStart + 11;
            scanned++;

            if (!videoId.matches("[a-zA-Z0-9_-]{11}")) continue;

            int nextIdx = html.indexOf(VIDEO_MARKER, pos);
            int maxWindowEnd = Math.min(html.length(), idStart + 5200);
            int chunkEnd = (nextIdx > idStart && nextIdx < maxWindowEnd) ? nextIdx : maxWindowEnd;
            String chunk = html.substring(idStart, chunkEnd);

            // 1. KAPI: YALNIZCA doğrulanmış resmi Türkiye stüdyo/platform kanalı (sıfır topluluk/fan-dub!)
            String channelName = extractChannelName(chunk);
            if (!isOfficialTurkishStudioChannel(channelName)) {
                continue;
            }

            Matcher titleMatcher = TITLE_PATTERN.matcher(chunk);
            if (!titleMatcher.find()) continue;
            String rawVideoTitle = unescapeUnicode(titleMatcher.group(1));
            String foldedTitle = foldTurkish(rawVideoTitle);

            // 2. KAPI: İnceleme, oyun, sahne kesiti, fan-dub, tam film elemesi
            if (containsAny(foldedTitle, NEGATIVE_WORDS)) {
                continue;
            }

            // 3. KAPI: Süre kontrolü (28 sn – 250 sn)
            Matcher lenMatcher = LENGTH_PATTERN.matcher(chunk);
            if (lenMatcher.find()) {
                int durationSec = parseDurationSeconds(lenMatcher.group(1));
                if (durationSec > 0 && (durationSec < MIN_TRAILER_SECONDS || durationSec > MAX_TRAILER_SECONDS)) {
                    continue;
                }
            }

            // 4. KAPI: Yükleme yılı (publishedTimeText) ile çıkış yılı uyuşmazlık koruması (Film için)
            if (mediaType == MediaType.MOVIE && itemYear > 1950
                    && hasConflictingUploadAge(chunk, itemYear, currentYear)) {
                continue;
            }

            Candidate candidate = evaluateOfficialStudioCandidate(
                    videoId, rawVideoTitle, foldedTitle, channelName,
                    cleanOriginal, cleanTurkish, origTokens, trTokens,
                    itemYear, mediaType, pref, scanned);

            if (candidate != null) {
                Candidate prev = bestById.get(videoId);
                if (prev == null || candidate.getScore() > prev.getScore()) {
                    bestById.put(videoId, candidate);
                }
            }
        }

        List<Candidate> result = new ArrayList<>(bestById.values());
        result.sort(Comparator.comparingInt(Candidate::getScore).reversed());
        return result;
    }

    private static Candidate evaluateOfficialStudioCandidate(String videoId, String rawVideoTitle,
                                                             String foldedVideoTitle, String channelName,
                                                             String cleanItemTitle, String cleanTurkishTitle,
                                                             List<String> origTokens, List<String> trTokens,
                                                             int itemYear, MediaType mediaType,
                                                             TrailerLanguagePreference pref, int rank) {
        boolean isTurkishTrailer = foldedVideoTitle.contains("fragman")
                || foldedVideoTitle.contains("tanitim")
                || foldedVideoTitle.contains("teaser")
                || foldedVideoTitle.contains("trailer");
        if (!isTurkishTrailer) {
            return null;
        }

        // Recall kontrolü: hedef başlık kelimeleri videoda var mı?
        Set<String> videoWords = tokenizeWords(foldedVideoTitle);
        boolean matchesOrig = matchesTokensStrictly(videoWords, origTokens);
        boolean matchesTr = !trTokens.isEmpty() && matchesTokensStrictly(videoWords, trTokens);
        if (!matchesOrig && !matchesTr) {
            return null;
        }

        // Precision & Alt Başlık Koruması: videoda fazladan seri alt başlığı (devam/öncül film) var mı?
        if (!passesTitlePrecisionGuard(rawVideoTitle, cleanItemTitle, cleanTurkishTitle, origTokens, trTokens, mediaType)) {
            return null;
        }

        if (!passesMediaAndYearGuards(foldedVideoTitle, videoWords, cleanItemTitle, itemYear, mediaType)) {
            return null;
        }

        boolean hasDub = foldedVideoTitle.contains("dublaj");
        boolean hasSub = foldedVideoTitle.contains("altyaz") || foldedVideoTitle.contains("alt yaz");

        AudioType type;
        if (hasDub) {
            type = AudioType.TR_DUBLAJ;
        } else if (hasSub) {
            type = AudioType.TR_ALTYAZI;
        } else {
            type = AudioType.TR_GENERIC;
        }

        if (pref == TrailerLanguagePreference.TR_SUB && type == AudioType.TR_DUBLAJ) {
            return null;
        }

        int score;
        if (pref == TrailerLanguagePreference.TR_SUB) {
            score = (type == AudioType.TR_ALTYAZI) ? 110 : 82;
        } else {
            if (type == AudioType.TR_DUBLAJ) score = 110;
            else if (type == AudioType.TR_GENERIC) score = 80;
            else score = 74;
        }

        if (foldedVideoTitle.contains("resmi fragman") || foldedVideoTitle.contains("ana fragman")) {
            score += 12;
        }
        if (matchesOrig) {
            score += 8;
        }
        if (rank <= 3) {
            score += 6;
        }
        return new Candidate(videoId, type, score, channelName);
    }

    /**
     * Çift yönlü başlık kesinliği: video başlığındaki asıl yapım adını çıkarıp hedef yapımda
     * bulunmayan ekstra alt başlık veya fazladan yapım kelimesi (devam/öncül film) taşıyan
     * videoları reddeder (ör. "Açlık Oyunları" ≠ "Açlık Oyunları: Kuşların ve Yılanların Şarkısı").
     */
    static boolean passesTitlePrecisionGuard(String rawVideoTitle, String cleanItemTitle,
                                             String cleanTurkishTitle, List<String> origTokens,
                                             List<String> trTokens, MediaType mediaType) {
        if (mediaType != MediaType.MOVIE) {
            return true;
        }
        String core = extractCoreVideoTitle(rawVideoTitle);
        if (core.isEmpty()) {
            return true;
        }
        String foldedCore = foldTurkish(core);

        boolean hasKnownTrTitle = cleanTurkishTitle != null && !cleanTurkishTitle.isEmpty();
        boolean itemHasColon = (cleanItemTitle != null && cleanItemTitle.contains(":"))
                || (hasKnownTrTitle && cleanTurkishTitle.contains(":"));
        int colonIdx = foldedCore.indexOf(':');
        if (!itemHasColon && colonIdx > 0 && colonIdx + 1 < foldedCore.length()) {
            String afterColon = foldedCore.substring(colonIdx + 1);
            int extraAfterColon = countUnmatchedContentTokens(afterColon, origTokens, trTokens);
            int colonLimit = hasKnownTrTitle ? 2 : 3;
            if (extraAfterColon >= colonLimit) {
                return false;
            }
        }

        // Genel ekstra yapım kelimesi kontrolü (özellikle 1 kelimelik başlıklarda!)
        int totalExtra = countUnmatchedContentTokens(foldedCore, origTokens, trTokens);
        int targetSize = Math.max(origTokens.size(), trTokens.size());
        if (hasKnownTrTitle && targetSize == 1 && totalExtra >= 2) {
            return false;
        }
        return totalExtra < 3;
    }

    private static String extractCoreVideoTitle(String rawVideoTitle) {
        if (rawVideoTitle == null) return "";
        String trimmed = rawVideoTitle.trim();
        // İlk '|', ' - ', ' — ', '(' ayrıcısından önceki asıl yapım adını al
        int cut = trimmed.length();
        String[] delimiters = {"|", " - ", " — ", " – ", "("};
        for (String d : delimiters) {
            int i = trimmed.indexOf(d);
            if (i >= 3 && i < cut) {
                cut = i;
            }
        }
        String segment = trimmed.substring(0, cut).trim();
        // "Odyssey Türkçe Dublajlı Fragman" gibi ayraçsız başlıklarda fragman etiketinden öncesini al
        String folded = foldTurkish(segment);
        String[] markers = {" turkce", " dublaj", " altyaz", " resmi ", " fragman", " teaser", " trailer"};
        int mCut = segment.length();
        for (String m : markers) {
            int i = folded.indexOf(m);
            if (i >= 3 && i < mCut) {
                mCut = i;
            }
        }
        return segment.substring(0, mCut).trim();
    }

    private static int countUnmatchedContentTokens(String foldedSegment,
                                                   List<String> origTokens,
                                                   List<String> trTokens) {
        Set<String> allowed = new HashSet<>(origTokens);
        allowed.addAll(trTokens);
        int extra = 0;
        for (String w : tokenizeWords(foldedSegment)) {
            if (w.length() < 3 || STOP_WORDS.contains(w) || TRAILER_DESCRIPTOR_WORDS.contains(w)) {
                continue;
            }
            if (w.matches("\\d{1,4}")) continue;
            if (!matchesAnyAllowed(w, allowed)) {
                extra++;
            }
        }
        return extra;
    }

    private static boolean matchesAnyAllowed(String word, Set<String> allowed) {
        if (allowed.contains(word)) return true;
        if (word.length() < 5) return false;
        String stem = word.substring(0, Math.max(5, word.length() - 2));
        for (String a : allowed) {
            if (a.length() >= 5 && (a.startsWith(stem) || word.startsWith(a))) {
                return true;
            }
        }
        return false;
    }

    /**
     * YouTube {@code publishedTimeText} ("3 yıl önce", "11 years ago") alanından tahmini yükleme yılını
     * hesaplar; film çıkış yılından > 2 yıl uzaksa (ör. 2012 filmi için 2023 videosu) uyuşmazlık döner.
     */
    static boolean hasConflictingUploadAge(String chunk, int itemYear, int currentYear) {
        Matcher pubMatcher = PUBLISHED_PATTERN.matcher(chunk);
        if (!pubMatcher.find()) {
            return false;
        }
        String foldedPub = foldTurkish(unescapeUnicode(pubMatcher.group(1)));
        Matcher yearsMatcher = YEARS_AGO_PATTERN.matcher(foldedPub);
        int estimatedUploadYear;
        if (yearsMatcher.find()) {
            int yearsAgo = Integer.parseInt(yearsMatcher.group(1));
            estimatedUploadYear = currentYear - yearsAgo;
        } else if (foldedPub.contains("ay") || foldedPub.contains("month")
                || foldedPub.contains("hafta") || foldedPub.contains("week")
                || foldedPub.contains("gun") || foldedPub.contains("day")
                || foldedPub.contains("saat") || foldedPub.contains("hour")) {
            estimatedUploadYear = currentYear;
        } else {
            return false;
        }
        return Math.abs(estimatedUploadYear - itemYear) > 2;
    }

    private static boolean passesMediaAndYearGuards(String foldedVideoTitle, Set<String> videoWords,
                                                    String cleanItemTitle, int itemYear, MediaType mediaType) {
        String foldedItem = foldTurkish(cleanItemTitle);
        if (mediaType == MediaType.SERIES) {
            boolean itemMentionsFilm = foldedItem.contains("film") || foldedItem.contains("movie");
            if (!itemMentionsFilm && (videoWords.contains("filmi") || videoWords.contains("movie"))) {
                return false;
            }
        } else if (mediaType == MediaType.MOVIE) {
            if (!foldedItem.contains("sezon") && (videoWords.contains("sezon") || videoWords.contains("dizisi"))) {
                return false;
            }
            if (hasUnrequestedSequel(foldedVideoTitle, foldedItem)) {
                return false;
            }
            if (itemYear > 1950 && hasConflictingYear(foldedVideoTitle, itemYear)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isOfficialTurkishStudioChannel(String channelName) {
        if (channelName == null || channelName.trim().isEmpty()) {
            return false;
        }
        String norm = foldTurkish(channelName).replaceAll("[^a-z0-9]", "");
        if (norm.isEmpty()) return false;
        if (EXACT_OFFICIAL_CHANNELS.contains(norm)) {
            return true;
        }
        for (String key : OFFICIAL_TR_STUDIO_KEYS) {
            if (norm.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesTokensStrictly(Set<String> videoWords, List<String> requiredTokens) {
        if (requiredTokens.isEmpty()) return false;
        int matched = 0;
        for (String token : requiredTokens) {
            if (matchesWordOrTurkishStem(videoWords, token)) {
                matched++;
            }
        }
        int total = requiredTokens.size();
        if (total <= 2) {
            return matched == total;
        }
        return matched >= 2 && ((double) matched / total) >= 0.60;
    }

    private static boolean matchesWordOrTurkishStem(Set<String> videoWords, String token) {
        if (videoWords.contains(token)) return true;
        if (token.length() < 5) return false;
        String stem = token.substring(0, Math.max(5, token.length() - 2));
        for (String word : videoWords) {
            if (word.length() >= 5 && (word.startsWith(stem) || token.startsWith(word))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUnrequestedSequel(String foldedVideoTitle, String foldedItemTitle) {
        String stripped = TRAILER_NUM_PATTERN.matcher(foldedVideoTitle).replaceAll(" ");
        for (String marker : SEQUEL_PHRASES) {
            if (stripped.contains(marker) && !foldedItemTitle.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasConflictingYear(String foldedVideoTitle, int itemYear) {
        Matcher m = YEAR_PATTERN.matcher(foldedVideoTitle);
        boolean foundAny = false;
        boolean anyMatches = false;
        while (m.find()) {
            foundAny = true;
            int y = Integer.parseInt(m.group(1));
            if (Math.abs(y - itemYear) <= 2) {
                anyMatches = true;
            }
        }
        return foundAny && !anyMatches;
    }

    private static String extractChannelName(String chunk) {
        Matcher owner = OWNER_PATTERN.matcher(chunk);
        if (owner.find()) {
            return unescapeUnicode(owner.group(1)).trim();
        }
        Matcher byline = BYLINE_PATTERN.matcher(chunk);
        if (byline.find()) {
            return unescapeUnicode(byline.group(1)).trim();
        }
        return "";
    }

    private static List<String> extractSignificantTokens(String title) {
        if (title == null) return Collections.emptyList();
        String folded = foldTurkish(title).replaceAll("[^a-z0-9\\s]+", " ");
        List<String> tokens = new ArrayList<>();
        for (String part : folded.split("\\s+")) {
            if (part.length() >= 3 && !STOP_WORDS.contains(part)) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static Set<String> tokenizeWords(String foldedText) {
        Set<String> words = new HashSet<>();
        if (foldedText == null) return words;
        for (String part : foldedText.replaceAll("[^a-z0-9\\s]+", " ").split("\\s+")) {
            if (!part.isEmpty()) {
                words.add(part);
            }
        }
        return words;
    }

    static String foldTurkish(String input) {
        if (input == null) return "";
        String lower = input.toLowerCase(TR_LOCALE);
        return lower
                .replace('ı', 'i')
                .replace('İ', 'i')
                .replace("\u0307", "")
                .replace('ş', 's')
                .replace('ğ', 'g')
                .replace('ü', 'u')
                .replace('ö', 'o')
                .replace('ç', 'c');
    }

    private static boolean containsAny(String text, List<String> words) {
        if (text == null || text.isEmpty()) return false;
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    static int parseDurationSeconds(String text) {
        String[] parts = text.split(":");
        try {
            if (parts.length == 2) {
                return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
            }
            if (parts.length == 3) {
                return Integer.parseInt(parts[0]) * 3600
                        + Integer.parseInt(parts[1]) * 60
                        + Integer.parseInt(parts[2]);
            }
        } catch (NumberFormatException ignored) {
            // Geçersiz süre formatı
        }
        return -1;
    }

    private static String unescapeUnicode(String input) {
        return input.replace("\\u0026", "&")
                .replace("\\u003d", "=")
                .replace("\\\"", "\"");
    }
}

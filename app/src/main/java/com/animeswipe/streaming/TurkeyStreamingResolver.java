package com.animeswipe.streaming;

import com.animeswipe.data.GenreTranslator;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Türkiye (country=TR) odaklı gerçek zamanlı dijital yayın platformu ve Türkçe ses/altyazı çözümleyicisi.
 * JustWatch GraphQL API üzerinden API anahtarı gerektirmeden:
 * <ol>
 *   <li>Herhangi bir Anime, Film veya Dizinin Türkiye'de hangi platformlarda (Netflix TR, Max/BluTV,
 *       Disney+ TR, Prime Video TR, Crunchyroll TR, tabii, Exxen, TV+, TOD TV, MUBI, puhutv)
 *       yayınlandığını, TR ses/altyazı bilgisini ve Android derin bağlantısını (deep link) çeker.</li>
 *   <li>Kullanıcının abone olduğu platformlara göre doğrudan Türkiye kataloğundan canlı yapım çeker.</li>
 * </ol>
 */
public class TurkeyStreamingResolver {
    private static final String GRAPHQL_URL = "https://apis.justwatch.com/graphql";
    private static final okhttp3.MediaType JSON_TYPE = okhttp3.MediaType.parse("application/json; charset=utf-8");
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
    private static final int MAX_CACHE_ENTRIES = 220;

    private static final String SEARCH_OFFERS_QUERY =
            "query SearchTrOffers($filter: TitleFilter!, $first: Int!) {"
                    + " popularTitles(country: TR, filter: $filter, first: $first) {"
                    + "  edges { node {"
                    + "   objectType"
                    + "   content(country: TR, language: tr) { title originalTitle originalReleaseYear }"
                    + "   offers(country: TR, platform: ANDROID) {"
                    + "    monetizationType standardWebURL deeplinkAndroid: deeplinkURL(platform: ANDROID)"
                    + "    audioLanguages subtitleLanguages"
                    + "    package { clearName shortName }"
                    + "   }"
                    + "  } }"
                    + " }"
                    + "}";

    private static final String CATALOG_BY_PACKAGES_QUERY =
            "query TrPlatformCatalog($filter: TitleFilter!, $first: Int!, $after: String) {"
                    + " popularTitles(country: TR, filter: $filter, first: $first, after: $after) {"
                    + "  pageInfo { endCursor hasNextPage }"
                    + "  edges { node {"
                    + "   id objectType"
                    + "   content(country: TR, language: tr) {"
                    + "    title originalTitle originalReleaseYear shortDescription posterUrl"
                    + "    genres { translation(language: tr) shortName }"
                    + "    scoring { imdbScore }"
                    + "    clips { externalId provider }"
                    + "   }"
                    + "   offers(country: TR, platform: ANDROID) {"
                    + "    monetizationType standardWebURL deeplinkAndroid: deeplinkURL(platform: ANDROID)"
                    + "    audioLanguages subtitleLanguages"
                    + "    package { clearName shortName }"
                    + "   }"
                    + "  } }"
                    + " }"
                    + "}";

    public interface Callback {
        void onResolved(int itemId, StreamingAvailability availability);
    }

    public static final class CatalogBatch {
        private final List<Anime> items;
        private final Map<Integer, StreamingAvailability> availabilities;
        private final String endCursor;
        private final boolean hasNextPage;

        public CatalogBatch(List<Anime> items, Map<Integer, StreamingAvailability> availabilities) {
            this(items, availabilities, null, false);
        }

        public CatalogBatch(List<Anime> items, Map<Integer, StreamingAvailability> availabilities,
                            String endCursor, boolean hasNextPage) {
            this.items = items;
            this.availabilities = availabilities;
            this.endCursor = (endCursor == null || endCursor.trim().isEmpty()) ? null : endCursor.trim();
            this.hasNextPage = hasNextPage;
        }

        public List<Anime> getItems() {
            return items;
        }

        public Map<Integer, StreamingAvailability> getAvailabilities() {
            return availabilities;
        }

        public String getEndCursor() {
            return endCursor;
        }

        public boolean hasNextPage() {
            return hasNextPage;
        }
    }

    private final OkHttpClient client;
    private final Map<Integer, StreamingAvailability> cache = Collections.synchronizedMap(
            new LinkedHashMap<Integer, StreamingAvailability>(48, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, StreamingAvailability> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });
    private final Map<String, String> officialTrTitleCache = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 300;
                }
            });
    private final Map<String, String> catalogCursors = new ConcurrentHashMap<>();
    private final Map<String, Boolean> catalogHasMore = new ConcurrentHashMap<>();
    private final Map<Integer, List<Callback>> inFlightCallbacks = new ConcurrentHashMap<>();

    public TurkeyStreamingResolver() {
        this(new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build());
    }

    public TurkeyStreamingResolver(OkHttpClient client) {
        this.client = client;
    }

    public StreamingAvailability getCached(int itemId) {
        return cache.get(itemId);
    }

    public void putCached(int itemId, StreamingAvailability availability) {
        if (availability != null) {
            cache.put(itemId, availability);
        }
    }

    /**
     * Daha önce JustWatch TR'den çözülmüş bir yapımın resmi Türkiye dağıtım adını döndürür.
     * Örn. "The Shawshank Redemption" → "Esaretin Bedeli".
     */
    public String getCachedOfficialTurkishTitle(String originalTitle) {
        if (originalTitle == null || originalTitle.trim().isEmpty()) return null;
        String exact = officialTrTitleCache.get(originalTitle.trim().toLowerCase(Locale.ROOT));
        if (exact != null) return exact;
        String cleaned = cleanQueryTitle(originalTitle).toLowerCase(Locale.ROOT);
        return cleaned.isEmpty() ? null : officialTrTitleCache.get(cleaned);
    }

    private void cacheOfficialTrTitle(String originalTitle, String officialTrTitle) {
        if (officialTrTitle == null || officialTrTitle.trim().isEmpty()) return;
        String cleanTr = officialTrTitle.trim();
        if (originalTitle != null && !originalTitle.trim().isEmpty()) {
            officialTrTitleCache.put(originalTitle.trim().toLowerCase(Locale.ROOT), cleanTr);
            String cleaned = cleanQueryTitle(originalTitle).toLowerCase(Locale.ROOT);
            if (!cleaned.isEmpty()) {
                officialTrTitleCache.put(cleaned, cleanTr);
            }
        }
    }

    public boolean hasMorePlatformCatalog(Set<TurkeyPlatform> platforms, MediaType mediaType) {
        String key = buildCursorKey(platforms, mediaType);
        if (key == null) return false;
        Boolean hasMore = catalogHasMore.get(key);
        return hasMore == null || hasMore;
    }

    private static String buildCursorKey(Set<TurkeyPlatform> platforms, MediaType mediaType) {
        if (platforms == null || platforms.isEmpty() || mediaType == null) return null;
        List<String> codes = new ArrayList<>();
        for (TurkeyPlatform p : platforms) {
            if (p != null && p != TurkeyPlatform.GAIN) {
                codes.add(p.getShortCode());
            }
        }
        if (codes.isEmpty()) return null;
        Collections.sort(codes);
        return mediaType.name() + ":" + String.join(",", codes);
    }

    /**
     * Yapım için JustWatch TR'den resmi Türkçe dağıtım adını (veya TR adı İngilizceyle aynıysa
     * orijinal yerel adını — örn. "Money Heist" -> "La casa de papel") önbellekten veya tek seferlik
     * engelleyici sorguyla döndürür.
     */
    public String resolveBestAlternateTitleBlocking(Anime item) {
        if (item == null || item.getTitle() == null || item.getTitle().trim().isEmpty()) {
            return null;
        }
        String baseLower = item.getTitle().trim().toLowerCase(Locale.ROOT);
        String cachedTr = getCachedOfficialTurkishTitle(item.getTitle());
        if (cachedTr != null && !cachedTr.toLowerCase(Locale.ROOT).equals(baseLower)) {
            return cachedTr;
        }
        StreamingAvailability avail = resolveBlocking(item);
        if (avail == null) {
            return null;
        }
        String tr = avail.getOfficialTurkishTitle();
        if (tr != null && !tr.toLowerCase(Locale.ROOT).equals(baseLower)) {
            return tr;
        }
        String orig = avail.getOriginalTitle();
        if (orig != null && !orig.toLowerCase(Locale.ROOT).equals(baseLower)) {
            return orig;
        }
        return null;
    }

    public StreamingAvailability resolveBlocking(Anime item) {
        if (item == null) return StreamingAvailability.EMPTY;
        StreamingAvailability cached = cache.get(item.getId());
        if (cached != null) return cached;
        StreamingAvailability resolved = fetchOffersForItem(item);
        cache.put(item.getId(), resolved);
        return resolved;
    }

    public void resolveAsync(Anime item, ExecutorService executor, Callback callback) {
        if (item == null) return;
        int itemId = item.getId();
        StreamingAvailability cached = cache.get(itemId);
        if (cached != null) {
            if (callback != null) callback.onResolved(itemId, cached);
            return;
        }

        boolean shouldLaunch = false;
        synchronized (inFlightCallbacks) {
            StreamingAvailability doubleCheck = cache.get(itemId);
            if (doubleCheck != null) {
                if (callback != null) callback.onResolved(itemId, doubleCheck);
                return;
            }
            List<Callback> waiters = inFlightCallbacks.get(itemId);
            if (waiters == null) {
                waiters = new ArrayList<>();
                inFlightCallbacks.put(itemId, waiters);
                shouldLaunch = true;
            }
            if (callback != null) {
                waiters.add(callback);
            }
        }
        if (!shouldLaunch) return;

        executor.execute(() -> {
            StreamingAvailability result;
            try {
                result = fetchOffersForItem(item);
                cache.put(itemId, result);
            } catch (RuntimeException e) {
                result = StreamingAvailability.EMPTY;
            }
            List<Callback> waiters;
            synchronized (inFlightCallbacks) {
                waiters = inFlightCallbacks.remove(itemId);
            }
            if (waiters != null) {
                for (Callback cb : waiters) {
                    cb.onResolved(itemId, result);
                }
            }
        });
    }

    /**
     * Kullanıcının abone olduğu Türkiye platformlarından canlı popüler yapım kataloğu çeker ve
     * her birinin platform + deep link bilgisini anında önbelleğe yazar.
     */
    public List<Anime> fetchCatalogForPlatforms(Set<TurkeyPlatform> platforms, MediaType mediaType,
                                              Set<String> turkishGenreFilter, int limit) {
        return fetchCatalogForPlatforms(platforms, mediaType, turkishGenreFilter, limit, true);
    }

    /**
     * JustWatch TR GraphQL imleç (cursor) tabanlı sayfalama ile abonelik kataloğunu çeker.
     *
     * @param resetPagination true ise ilk sayfadan başlar; false ise kayıtlı {@code endCursor}'dan devam eder.
     */
    public List<Anime> fetchCatalogForPlatforms(Set<TurkeyPlatform> platforms, MediaType mediaType,
                                              Set<String> turkishGenreFilter, int limit,
                                              boolean resetPagination) {
        if (platforms == null || platforms.isEmpty()) {
            return Collections.emptyList();
        }
        String cursorKey = buildCursorKey(platforms, mediaType);
        if (cursorKey == null) {
            return Collections.emptyList();
        }
        if (resetPagination) {
            catalogCursors.remove(cursorKey);
            catalogHasMore.put(cursorKey, true);
        } else if (Boolean.FALSE.equals(catalogHasMore.get(cursorKey))) {
            return Collections.emptyList();
        }

        JsonArray pkgArray = new JsonArray();
        for (TurkeyPlatform p : platforms) {
            // GAIN henüz JustWatch TR paket listesinde olmadığından sorguda geçerli kodları gönder
            if (p != TurkeyPlatform.GAIN) {
                pkgArray.add(p.getShortCode());
            }
        }
        if (pkgArray.size() == 0) {
            return Collections.emptyList();
        }

        JsonArray objTypes = new JsonArray();
        if (mediaType == MediaType.MOVIE) {
            objTypes.add("MOVIE");
        } else {
            objTypes.add("SHOW");
        }

        JsonObject filter = new JsonObject();
        filter.add("packages", pkgArray);
        filter.add("objectTypes", objTypes);
        if (mediaType == MediaType.ANIME) {
            JsonArray genres = new JsonArray();
            genres.add("ani");
            filter.add("genres", genres);
        }

        JsonObject variables = new JsonObject();
        variables.add("filter", filter);
        variables.addProperty("first", Math.max(12, Math.min(40, limit * 2)));
        String afterCursor = resetPagination ? null : catalogCursors.get(cursorKey);
        if (afterCursor != null && !afterCursor.isEmpty()) {
            variables.addProperty("after", afterCursor);
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("operationName", "TrPlatformCatalog");
        payload.addProperty("query", CATALOG_BY_PACKAGES_QUERY);
        payload.add("variables", variables);

        String responseJson = executeGraphQl(payload.toString());
        if (responseJson == null) {
            return Collections.emptyList();
        }

        CatalogBatch batch = parseCatalogFromGraphQl(responseJson, mediaType, platforms, turkishGenreFilter, limit);
        if (batch.getEndCursor() != null) {
            catalogCursors.put(cursorKey, batch.getEndCursor());
        }
        catalogHasMore.put(cursorKey, batch.hasNextPage());

        for (Map.Entry<Integer, StreamingAvailability> e : batch.getAvailabilities().entrySet()) {
            cache.put(e.getKey(), e.getValue());
        }
        for (Anime item : batch.getItems()) {
            cacheOfficialTrTitle(item.getTitle(), item.getTitle());
        }
        return batch.getItems();
    }

    private StreamingAvailability fetchOffersForItem(Anime item) {
        JsonArray objTypes = new JsonArray();
        if (item.getMediaType() == MediaType.MOVIE) {
            objTypes.add("MOVIE");
        } else {
            objTypes.add("SHOW");
        }

        JsonObject filter = new JsonObject();
        filter.addProperty("searchQuery", cleanQueryTitle(item.getTitle()));
        filter.add("objectTypes", objTypes);

        JsonObject variables = new JsonObject();
        variables.add("filter", filter);
        variables.addProperty("first", 4);

        JsonObject payload = new JsonObject();
        payload.addProperty("operationName", "SearchTrOffers");
        payload.addProperty("query", SEARCH_OFFERS_QUERY);
        payload.add("variables", variables);

        String responseJson = executeGraphQl(payload.toString());
        if (responseJson == null) {
            return StreamingAvailability.EMPTY;
        }
        StreamingAvailability result = parseOffersFromGraphQl(
                responseJson, item.getTitle(), item.getYear(), item.getMediaType());
        if (result.getOfficialTurkishTitle() != null) {
            cacheOfficialTrTitle(item.getTitle(), result.getOfficialTurkishTitle());
        }
        return result;
    }

    private String executeGraphQl(String jsonBody) {
        Request request = new Request.Builder()
                .url(GRAPHQL_URL)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "tr-TR,tr;q=0.9")
                .post(RequestBody.create(JSON_TYPE, jsonBody))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            return response.body().string();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * JustWatch TR GraphQL arama yanıtından hedef içeriğe en uygun düğümün Türkiye platformlarını
     * ve TR ses/altyazı bilgisini çıkarır.
     */
    public static StreamingAvailability parseOffersFromGraphQl(String json, String itemTitle,
                                                               int itemYear, MediaType mediaType) {
        if (json == null || json.isEmpty()) {
            return StreamingAvailability.EMPTY;
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray edges = extractEdges(root);
            if (edges == null || edges.size() == 0) {
                return StreamingAvailability.EMPTY;
            }

            JsonObject bestNode = null;
            int bestScore = Integer.MIN_VALUE;
            String expectedType = mediaType == MediaType.MOVIE ? "MOVIE" : "SHOW";
            Set<String> targetTokens = tokenize(cleanQueryTitle(itemTitle));

            for (JsonElement el : edges) {
                if (!el.isJsonObject()) continue;
                JsonObject node = el.getAsJsonObject().getAsJsonObject("node");
                if (node == null) continue;
                JsonObject content = node.getAsJsonObject("content");
                if (content == null) continue;

                String objType = getString(node, "objectType");
                String title = getString(content, "title");
                String origTitle = getString(content, "originalTitle");
                int releaseYear = getInt(content, "originalReleaseYear");

                int score = 0;
                if (expectedType.equalsIgnoreCase(objType)) {
                    score += 20;
                }
                int titleOverlap = Math.max(
                        countOverlap(targetTokens, tokenize(title)),
                        countOverlap(targetTokens, tokenize(origTitle)));
                score += titleOverlap * 25;

                if (itemYear > 1950 && releaseYear > 1950) {
                    int diff = Math.abs(releaseYear - itemYear);
                    if (diff <= 1) score += 20;
                    else if (diff <= 3) score += 5;
                    else score -= 15;
                }

                // Başlık hiç eşleşmiyor ve yıl da tutmuyorsa alakasız kaydı atla
                if (titleOverlap == 0 && (itemYear <= 1950 || Math.abs(releaseYear - itemYear) > 1)) {
                    continue;
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestNode = node;
                }
            }

            if (bestNode == null) {
                return StreamingAvailability.EMPTY;
            }
            JsonObject bestContent = bestNode.getAsJsonObject("content");
            String officialTrTitle = getString(bestContent, "title");
            String originalTitle = getString(bestContent, "originalTitle");
            return new StreamingAvailability(
                    parseOffersArray(bestNode.getAsJsonArray("offers")), true, officialTrTitle, originalTitle);
        } catch (RuntimeException e) {
            return StreamingAvailability.EMPTY;
        }
    }

    /**
     * JustWatch TR platform kataloğu GraphQL yanıtını domain {@link Anime} kartlarına ve
     * hazır {@link StreamingAvailability} haritasına dönüştürür.
     */
    public static CatalogBatch parseCatalogFromGraphQl(String json, MediaType mediaType,
                                                       Set<TurkeyPlatform> subscribedPlatforms,
                                                       Set<String> turkishGenreFilter, int limit) {
        List<Anime> items = new ArrayList<>();
        Map<Integer, StreamingAvailability> availabilities = new LinkedHashMap<>();
        String endCursor = null;
        boolean hasNextPage = false;
        if (json == null || json.isEmpty()) {
            return new CatalogBatch(items, availabilities, null, false);
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonObject pop = extractPopularTitles(root);
            if (pop != null && pop.has("pageInfo") && pop.get("pageInfo").isJsonObject()) {
                JsonObject pageInfo = pop.getAsJsonObject("pageInfo");
                endCursor = getString(pageInfo, "endCursor");
                if (pageInfo.has("hasNextPage") && !pageInfo.get("hasNextPage").isJsonNull()) {
                    hasNextPage = pageInfo.get("hasNextPage").getAsBoolean();
                }
            }
            JsonArray edges = extractEdges(root);
            if (edges == null) {
                return new CatalogBatch(items, availabilities, endCursor, hasNextPage);
            }

            long now = System.currentTimeMillis();
            for (JsonElement el : edges) {
                if (items.size() >= limit) break;
                if (!el.isJsonObject()) continue;
                JsonObject node = el.getAsJsonObject().getAsJsonObject("node");
                if (node == null) continue;
                JsonObject content = node.getAsJsonObject("content");
                if (content == null) continue;

                String jwId = getString(node, "id");
                String title = getString(content, "title");
                String origTitle = getString(content, "originalTitle");
                if (title.isEmpty()) continue;

                // Türleri çıkar ve Film/Dizi için Animasyon yasağını kesin uygula!
                boolean isAnimation = false;
                List<String> genres = new ArrayList<>();
                JsonArray genresArr = content.getAsJsonArray("genres");
                if (genresArr != null) {
                    for (JsonElement gEl : genresArr) {
                        if (!gEl.isJsonObject()) continue;
                        JsonObject gObj = gEl.getAsJsonObject();
                        String shortName = getString(gObj, "shortName");
                        String trName = getString(gObj, "translation");
                        if ("ani".equalsIgnoreCase(shortName)
                                || trName.toLowerCase(Locale.ROOT).contains("animas")) {
                            isAnimation = true;
                        } else if (!trName.isEmpty()) {
                            String normalized = normalizeJustWatchGenre(trName);
                            if (!genres.contains(normalized)) {
                                genres.add(normalized);
                            }
                        }
                    }
                }
                if (mediaType != MediaType.ANIME && isAnimation) {
                    continue;
                }
                if (mediaType == MediaType.ANIME && !isAnimation) {
                    continue;
                }
                if (genres.isEmpty()) {
                    genres.add("Dram");
                }

                // Aktif kategori filtresi varsa kontrol et
                if (turkishGenreFilter != null && !turkishGenreFilter.isEmpty()) {
                    boolean matchesGenre = false;
                    for (String g : genres) {
                        if (turkishGenreFilter.contains(g)) {
                            matchesGenre = true;
                            break;
                        }
                    }
                    if (!matchesGenre) continue;
                }

                List<StreamingOffer> offers = parseOffersArray(node.getAsJsonArray("offers"));
                StreamingAvailability availability = new StreamingAvailability(offers, true, title, origTitle);
                if (subscribedPlatforms != null && !subscribedPlatforms.isEmpty()
                        && !availability.matchesAnySubscribed(subscribedPlatforms)) {
                    continue;
                }

                String posterRaw = getString(content, "posterUrl");
                String posterUrl = posterRaw.isEmpty() ? ""
                        : "https://images.justwatch.com"
                                + posterRaw.replace("{profile}", "s592").replace("{format}", "jpg");

                String synopsis = getString(content, "shortDescription");
                int year = getInt(content, "originalReleaseYear");
                double score = 7.4;
                JsonObject scoring = content.getAsJsonObject("scoring");
                if (scoring != null && scoring.has("imdbScore") && !scoring.get("imdbScore").isJsonNull()) {
                    double imdb = scoring.get("imdbScore").getAsDouble();
                    if (imdb > 0) score = imdb;
                }

                String youtubeId = extractYoutubeClip(content.getAsJsonArray("clips"));
                int itemId = 1_800_000_000 + Math.abs((jwId + ":" + mediaType.name()).hashCode() % 100_000_000);
                String platformStudio = offers.isEmpty() ? "Türkiye Yayını"
                        : offers.get(0).getPlatform().getDisplayName();

                Anime item = new Anime(
                        itemId,
                        title,
                        genres,
                        score,
                        synopsis,
                        platformStudio,
                        mediaType == MediaType.MOVIE ? 1 : 0,
                        year,
                        posterUrl,
                        youtubeId,
                        now,
                        mediaType
                );
                items.add(item);
                availabilities.put(itemId, availability);
            }
        } catch (RuntimeException ignored) {
            // Hatalı JSON durumunda elde edilen geçerli öğeleri dön
        }
        return new CatalogBatch(items, availabilities, endCursor, hasNextPage);
    }

    private static List<StreamingOffer> parseOffersArray(JsonArray offersArr) {
        if (offersArr == null || offersArr.size() == 0) {
            return Collections.emptyList();
        }
        Map<TurkeyPlatform, StreamingOffer> byPlatform = new EnumMap<>(TurkeyPlatform.class);
        for (JsonElement el : offersArr) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            JsonObject pkg = obj.getAsJsonObject("package");
            if (pkg == null) continue;

            TurkeyPlatform platform = TurkeyPlatform.fromJustWatchCode(
                    getString(pkg, "shortName"), getString(pkg, "clearName"));
            if (platform == null) continue;

            String monetization = getString(obj, "monetizationType");
            String deepLink = getString(obj, "deeplinkAndroid");
            if (deepLink.isEmpty()) {
                deepLink = getString(obj, "standardWebURL");
            }
            boolean hasTrAudio = containsLanguage(obj.getAsJsonArray("audioLanguages"), "tr");
            boolean hasTrSub = containsLanguage(obj.getAsJsonArray("subtitleLanguages"), "tr");

            StreamingOffer existing = byPlatform.get(platform);
            if (existing == null) {
                byPlatform.put(platform, new StreamingOffer(platform, monetization, deepLink, hasTrAudio, hasTrSub));
            } else {
                // Abonelik (FLATRATE/FREE/ADS) kiralamaya (RENT/BUY) göre öncelikli, dil bayrakları birleşir
                boolean mergedAudio = existing.hasTurkishAudio() || hasTrAudio;
                boolean mergedSub = existing.hasTurkishSubtitle() || hasTrSub;
                boolean incomingBetter = !existing.isSubscriptionOrFree()
                        && ("FLATRATE".equalsIgnoreCase(monetization)
                        || "FREE".equalsIgnoreCase(monetization)
                        || "ADS".equalsIgnoreCase(monetization));
                String chosenMon = incomingBetter ? monetization : existing.getMonetizationType();
                String chosenUrl = (incomingBetter || existing.getDeepLinkUrl().isEmpty())
                        ? deepLink : existing.getDeepLinkUrl();
                byPlatform.put(platform, new StreamingOffer(platform, chosenMon, chosenUrl, mergedAudio, mergedSub));
            }
        }

        List<StreamingOffer> result = new ArrayList<>(byPlatform.values());
        // Abonelik/ücretsiz platformlar kiralama platformlarının önünde sıralanır
        result.sort((a, b) -> Boolean.compare(b.isSubscriptionOrFree(), a.isSubscriptionOrFree()));
        return result;
    }

    private static boolean containsLanguage(JsonArray arr, String langCode) {
        if (arr == null) return false;
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                String val = el.getAsString().trim().toLowerCase(Locale.ROOT);
                if (val.equals(langCode) || val.startsWith(langCode + "-") || val.startsWith(langCode + "_")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String extractYoutubeClip(JsonArray clips) {
        if (clips == null) return null;
        for (JsonElement el : clips) {
            if (!el.isJsonObject()) continue;
            JsonObject clip = el.getAsJsonObject();
            String provider = getString(clip, "provider");
            String extId = getString(clip, "externalId");
            if ("YOUTUBE".equalsIgnoreCase(provider) && extId.matches("[a-zA-Z0-9_-]{11}")) {
                return extId;
            }
        }
        return null;
    }

    private static String normalizeJustWatchGenre(String trGenre) {
        String lower = trGenre.toLowerCase(new Locale("tr", "TR"));
        if (lower.contains("aksiyon")) return "Aksiyon";
        if (lower.contains("macera")) return "Macera";
        if (lower.contains("bilim")) return "Bilim Kurgu";
        if (lower.contains("fantaz") || lower.contains("fantast")) return "Fantastik";
        if (lower.contains("gerilim")) return "Gerilim";
        if (lower.contains("gizem")) return "Gizem";
        if (lower.contains("komedi")) return "Komedi";
        if (lower.contains("korku")) return "Korku";
        if (lower.contains("romant") || lower.contains("aşk")) return "Romantik";
        if (lower.contains("suç")) return "Suç";
        if (lower.contains("dram")) return "Dram";
        if (lower.contains("tarih")) return "Tarih";
        if (lower.contains("savaş")) return "Savaş";
        if (lower.contains("belgesel")) return "Belgesel";
        if (lower.contains("aile")) return "Aile";
        return GenreTranslator.toTurkish(trGenre);
    }

    private static JsonObject extractPopularTitles(JsonObject root) {
        if (root == null || !root.has("data") || !root.get("data").isJsonObject()) return null;
        JsonObject data = root.getAsJsonObject("data");
        if (!data.has("popularTitles") || !data.get("popularTitles").isJsonObject()) return null;
        return data.getAsJsonObject("popularTitles");
    }

    private static JsonArray extractEdges(JsonObject root) {
        JsonObject pop = extractPopularTitles(root);
        if (pop == null) return null;
        return pop.has("edges") && pop.get("edges").isJsonArray() ? pop.getAsJsonArray("edges") : null;
    }

    private static String cleanQueryTitle(String title) {
        if (title == null) return "";
        return title.replaceAll("(?i)\\b(season|sezon|part|cour)\\s*\\d+\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static Set<String> tokenize(String text) {
        Set<String> set = new HashSet<>();
        if (text == null || text.isEmpty()) return set;
        String norm = text.toLowerCase(new Locale("tr", "TR"))
                .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g')
                .replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
                .replaceAll("[^a-z0-9\\s]+", " ");
        for (String w : norm.split("\\s+")) {
            if (w.length() >= 3) set.add(w);
        }
        return set;
    }

    private static int countOverlap(Set<String> a, Set<String> b) {
        int count = 0;
        for (String w : a) {
            if (b.contains(w)) count++;
        }
        return count;
    }

    private static String getString(JsonObject obj, String key) {
        return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsString().trim()
                : "";
    }

    private static int getInt(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull()
                    ? obj.get(key).getAsInt()
                    : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }
}

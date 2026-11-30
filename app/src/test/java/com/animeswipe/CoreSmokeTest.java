package com.animeswipe;

import com.animeswipe.data.AnimeRepository;
import com.animeswipe.data.ProfileShareCodec;
import com.animeswipe.data.cinemeta.CinemetaDtos;
import com.animeswipe.data.cinemeta.CinemetaMapper;
import com.animeswipe.llm.LlmService;
import com.animeswipe.llm.MockLlmClient;
import com.animeswipe.media.ClipCatalog;
import com.animeswipe.media.ClipPreview;
import com.animeswipe.media.HookScene;
import com.animeswipe.media.HookSceneResolver;
import com.animeswipe.media.MediaPreview;
import com.animeswipe.media.PosterPreview;
import com.animeswipe.media.TrailerPreview;
import com.animeswipe.media.TurkishTrailerResolver;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.TitleNormalizer;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.recommender.GenreWeightRecommender;
import com.animeswipe.recommender.GroupMatchRecommender;
import com.animeswipe.recommender.GroupMatchResult;
import com.animeswipe.recommender.PopularityRecommender;
import com.animeswipe.service.CachePruningService;
import com.animeswipe.service.FeedService;
import com.animeswipe.service.LibraryService;
import com.animeswipe.service.ReactionService;
import com.animeswipe.translate.FallbackTranslator;
import com.animeswipe.translate.TranslationService;
import com.animeswipe.translate.Translator;
import com.animeswipe.ui.SwipeVelocityTracker;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.Assert.*;

public class CoreSmokeTest {

    private static AnimeRepository inMemoryRepo(List<Anime> list) {
        return new AnimeRepository() {
            @Override
            public List<Anime> findAll() {
                return list;
            }

            @Override
            public Optional<Anime> findById(int id) {
                return list.stream().filter(a -> a.getId() == id).findFirst();
            }

            @Override
            public void saveAll(List<Anime> animes) {
                list.addAll(animes);
            }

            @Override
            public void deleteByIds(java.util.Collection<Integer> ids) {
                list.removeIf(a -> ids.contains(a.getId()));
            }
        };
    }

    @Test
    public void watchedAddsThreePointsAndMovesDirectlyToCompletedLibrary() {
        List<Anime> pool = new ArrayList<>();
        Anime frieren = new Anime(1, "Frieren", Arrays.asList("Fantezi", "Drama"),
                9.3, "Özet", "Madhouse", 28, 2023, "", "abc123", 0L);
        Anime monster = new Anime(2, "Monster", Arrays.asList("Gizem", "Psikolojik"),
                8.9, "Özet", "Madhouse", 74, 2004, "", null, 0L);
        pool.add(frieren);
        pool.add(monster);

        AnimeRepository repo = inMemoryRepo(pool);
        LibraryService libraryService = new LibraryService(repo);
        ReactionService reactionService = new ReactionService();
        reactionService.addListener(libraryService);

        User user = new User("u1", "Test");
        reactionService.react(user, frieren, Reaction.WATCHED);

        assertEquals(3.0, user.getTasteProfile().getGenreWeight("Fantezi"), 0.001);
        assertTrue(user.getTasteProfile().hasSeen(1));
        assertEquals(WatchStatus.COMPLETED, user.getLibraryEntry(1).orElseThrow().getStatus());

        FeedService feed = new FeedService(repo, new GenreWeightRecommender(new Random(1)),
                new PopularityRecommender(), new LlmService(new MockLlmClient()));
        assertEquals(2, feed.next(user).getId());
    }

    @Test
    public void mediaPreviewSelectsClipThenTrailerThenPosterFallback() {
        Anime withTrailer = new Anime(154587, "Sousou no Frieren", Arrays.asList("Fantezi"), 9.0, "", "", 28, 2023, "", "xyz999", 0L);
        Anime withoutTrailer = new Anime(2, "Monster", Arrays.asList("Drama"), 8.8, "", "", 74, 2004, "https://p.jpg", null, 0L);

        ClipCatalog catalog = new ClipCatalog();
        catalog.register(154587, "Sousou no Frieren", "raw://frieren");

        MediaPreview clip = MediaPreview.of(withTrailer, catalog.findClipFor(withTrailer));
        assertTrue(clip instanceof ClipPreview);
        assertTrue(((ClipPreview) clip).isLocalRawResource());
        assertEquals("frieren", ((ClipPreview) clip).getRawResourceName());

        assertTrue(MediaPreview.of(withTrailer) instanceof TrailerPreview);
        assertTrue(MediaPreview.of(withoutTrailer) instanceof PosterPreview);
    }

    @Test
    public void sameSeriesSequelsAndSeasonsAreNeverRecommendedAgain() {
        assertTrue(TitleNormalizer.isSameSeries("Gintama°", "Gintama: THE FINAL"));
        assertTrue(TitleNormalizer.isSameSeries("Gintama'", "Gintama': Enchousen"));
        assertTrue(TitleNormalizer.isSameSeries("Shingeki no Kyojin", "Shingeki no Kyojin Season 3 Part 2"));
        assertTrue(TitleNormalizer.isSameSeries("Shingeki no Kyojin", "Shingeki no Kyojin: The Final Season"));
        assertTrue(TitleNormalizer.isSameSeries("Re:Zero kara Hajimeru Isekai Seikatsu", "Re:Zero kara Hajimeru Isekai Seikatsu 4th Season"));
        assertTrue(TitleNormalizer.isSameSeries("Sousou no Frieren", "Sousou no Frieren 2nd Season"));
        assertTrue(TitleNormalizer.isSameSeries("Mob Psycho 100", "Mob Psycho 100 III"));
        assertTrue(TitleNormalizer.isSameSeries("Steins;Gate", "Steins;Gate 0"));
        assertTrue(TitleNormalizer.isSameSeries("Haikyuu!!", "Haikyuu!! TO THE TOP"));
        assertFalse(TitleNormalizer.isSameSeries("Sousou no Frieren", "Steins;Gate"));
        assertFalse(TitleNormalizer.isSameSeries("Death Note", "Death Parade"));

        List<Anime> pool = new ArrayList<>();
        pool.add(new Anime(1, "Gintama: THE FINAL", Arrays.asList("Aksiyon", "Komedi"), 9.1, "", "", 1, 2021, "", "a", 0L));
        pool.add(new Anime(2, "Gintama°", Arrays.asList("Aksiyon", "Komedi"), 9.0, "", "", 51, 2015, "", "b", 0L));
        pool.add(new Anime(3, "Gintama': Enchousen", Arrays.asList("Aksiyon", "Komedi"), 8.9, "", "", 13, 2012, "", "c", 0L));
        pool.add(new Anime(4, "Shingeki no Kyojin", Arrays.asList("Aksiyon", "Drama"), 8.8, "", "", 25, 2013, "", "d", 0L));
        pool.add(new Anime(5, "Shingeki no Kyojin: The Final Season", Arrays.asList("Aksiyon", "Drama"), 8.7, "", "", 16, 2020, "", "e", 0L));
        pool.add(new Anime(6, "Sousou no Frieren", Arrays.asList("Fantezi", "Drama"), 9.3, "", "", 28, 2023, "", "f", 0L));

        AnimeRepository repo = inMemoryRepo(pool);
        FeedService feed = new FeedService(repo, new GenreWeightRecommender(new Random(1)),
                new PopularityRecommender(), null);
        User user = new User("u1", "Test");

        // 6 kayıttan yalnızca 3 benzersiz seri dönmeli (Frieren, 1x Gintama, 1x Shingeki)
        List<Anime> shown = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Anime a = feed.next(user);
            shown.add(a);
            user.getTasteProfile().applyReaction(a, Reaction.LIKE);
        }
        assertEquals(3, shown.size());
        long distinctSeries = shown.stream()
                .map(a -> TitleNormalizer.seriesKey(a.getTitle()))
                .distinct()
                .count();
        assertEquals(3, distinctSeries);

        // 4. çağrıda artık kalan tüm kartlar aynı serilerin devam sezonu olduğu için EmptyFeedException atmalı
        try {
            feed.next(user);
            fail("Aynı serinin diğer sezonları tekrar önerilmemeliydi!");
        } catch (com.animeswipe.exception.EmptyFeedException expected) {
            // Beklenen sonuç
        }
    }

    @Test
    public void watchingReactionAddsToWatchingLibraryAndCategoryFilterRestrictsFeed() {
        List<Anime> pool = new ArrayList<>();
        Anime romance = new Anime(10, "Kaguya-sama", Arrays.asList("Romantizm", "Komedi"), 8.7, "", "", 12, 2019, "", "r1", 0L);
        Anime horror = new Anime(11, "Another", Arrays.asList("Korku", "Gizem"), 7.5, "", "", 12, 2012, "", "h1", 0L);
        Anime action = new Anime(12, "Vinland Saga", Arrays.asList("Aksiyon", "Drama"), 8.8, "", "", 24, 2019, "", "a1", 0L);
        pool.add(romance);
        pool.add(horror);
        pool.add(action);

        AnimeRepository repo = inMemoryRepo(pool);
        LibraryService libraryService = new LibraryService(repo);
        ReactionService reactionService = new ReactionService();
        reactionService.addListener(libraryService);
        User user = new User("u2", "Test");

        // İzliyorum tepkisi (+2) doğrudan WATCHING kütüphanesine aktarmalı
        reactionService.react(user, action, Reaction.WATCHING);
        assertEquals(WatchStatus.WATCHING, user.getLibraryEntry(12).orElseThrow().getStatus());
        assertEquals(2.0, user.getTasteProfile().getGenreWeight("Aksiyon"), 0.001);

        // Kategori filtresi sadece seçilen türleri (Korku) döndürmeli
        FeedService feed = new FeedService(repo, new GenreWeightRecommender(new Random(1)),
                new PopularityRecommender(), null);
        feed.setGenreFilter(java.util.Collections.singleton("Korku"));

        Anime filtered = feed.next(user);
        assertEquals(11, filtered.getId());
        try {
            feed.next(user);
            fail("Seçilen kategori dışında anime önerilmemeli!");
        } catch (com.animeswipe.exception.EmptyFeedException expected) {
            // Beklenen sonuç
        }
    }

    @Test
    public void fallbackTranslatorSwitchesToBackupAndDoesNotCacheFailures() {
        final int[] calls = {0};
        Translator failing = (text, from, to) -> null;
        Translator backup = (text, from, to) -> {
            calls[0]++;
            return calls[0] == 1 ? null : "Türkçe çeviri";
        };
        TranslationService service = new TranslationService(new FallbackTranslator(failing, backup), true);

        // İlk deneme başarısız -> orijinal metni dönmeli ama önbelleğe yazmamalı
        assertEquals("Hello", service.formatSynopsis("Hello"));
        // İkinci deneme başarılı -> Türkçe çeviri dönmeli ve önbelleğe almalı
        assertEquals("Türkçe çeviri", service.formatSynopsis("Hello"));
        assertEquals("Türkçe çeviri", service.formatSynopsis("Hello"));
        assertEquals(2, calls[0]);
    }

    @Test
    public void cinemetaMapperConvertsMovieAndSeriesWithNonCollidingIdsAndTrailers() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        String movieJson = "{"
                + "\"id\":\"tt33764258\",\"name\":\"The Odyssey\",\"imdbRating\":\"8.4\",\"releaseInfo\":\"2026\","
                + "\"description\":\"Epic journey.\",\"genres\":[\"Action\",\"Adventure\",\"Crime\"],"
                + "\"director\":[\"Christopher Nolan\"],"
                + "\"poster\":\"https://images.metahub.space/poster/small/tt33764258/img\","
                + "\"trailers\":[{\"source\":\"AyIZ9tiiN8I\",\"type\":\"Trailer\"}]"
                + "}";
        String seriesJson = "{"
                + "\"id\":\"tt31510819\",\"name\":\"MobLand\",\"imdbRating\":\"8.3\",\"releaseInfo\":\"2025–\","
                + "\"description\":\"Crime drama.\",\"genres\":[\"Crime\",\"Drama\"],"
                + "\"poster\":\"https://images.metahub.space/poster/small/tt31510819/img\","
                + "\"trailers\":[{\"source\":\"qKGgw7Ob5f4\",\"type\":\"Trailer\"}]"
                + "}";

        Anime movie = CinemetaMapper.toMediaItem(gson.fromJson(movieJson, CinemetaDtos.MetaDto.class), MediaType.MOVIE, 0L);
        Anime series = CinemetaMapper.toMediaItem(gson.fromJson(seriesJson, CinemetaDtos.MetaDto.class), MediaType.SERIES, 0L);

        assertNotNull(movie);
        assertNotNull(series);
        assertEquals(MediaType.MOVIE, movie.getMediaType());
        assertEquals(MediaType.SERIES, series.getMediaType());
        assertTrue(movie.getId() >= 1_000_000_000 && movie.getId() < 1_500_000_000);
        assertTrue(series.getId() >= 1_500_000_000);
        assertEquals(8.4, movie.getScore(), 0.001);
        assertEquals(2026, movie.getYear());
        assertEquals(2025, series.getYear());
        assertEquals("Christopher Nolan", movie.getStudio());
        assertEquals("AyIZ9tiiN8I", movie.getTrailerYoutubeId());
        assertTrue(movie.getPosterUrl().contains("/poster/medium/"));
        assertEquals(Arrays.asList("Aksiyon", "Macera", "Suç"), movie.getGenres());

        // Film ve Dizilerde Animation / Animasyon türündeki kayıtlar kesinlikle elenmeli
        String animatedMovieJson = "{\"id\":\"tt9999999\",\"name\":\"Steps\",\"imdbRating\":\"7.8\","
                + "\"genres\":[\"Animation\",\"Family\",\"Fantasy\"]}";
        String animatedSeriesJson = "{\"id\":\"tt8888888\",\"name\":\"Arcane\",\"imdbRating\":\"9.0\","
                + "\"genres\":[\"Animation\",\"Action\"]}";
        assertNull(CinemetaMapper.toMediaItem(gson.fromJson(animatedMovieJson, CinemetaDtos.MetaDto.class), MediaType.MOVIE, 0L));
        assertNull(CinemetaMapper.toMediaItem(gson.fromJson(animatedSeriesJson, CinemetaDtos.MetaDto.class), MediaType.SERIES, 0L));
    }

    @Test
    public void hookSceneResolverExtractsMostReplayedPeakAndVelocityTrackerScalesThreeToSeven() {
        String fakeHeatmapHtml = ""
                + "{\"startMillis\":\"0\",\"durationMillis\":\"1000\",\"intensityScoreNormalized\":0.95},"
                + "{\"startMillis\":\"66600\",\"durationMillis\":\"1110\",\"intensityScoreNormalized\":1.0},"
                + "{\"startMillis\":\"110000\",\"durationMillis\":\"1000\",\"intensityScoreNormalized\":0.2}";

        HookScene hook = HookSceneResolver.parseHeatmapHtml(fakeHeatmapHtml);
        assertNotNull(hook);
        assertEquals(HookScene.Source.HEATMAP, hook.getSource());
        assertEquals(62.6f, hook.getStartSec(), 0.2f);
        assertTrue(hook.getEndSec() > hook.getStartSec() + 20f);
        assertEquals("1:03", hook.formatStartTime());

        HookScene smart = HookSceneResolver.fallbackForDuration(100f);
        assertEquals(40f, smart.getStartSec(), 0.5f);
        assertEquals(66f, smart.getEndSec(), 0.5f);

        // Kaydırma hızına göre 3 -> 4 -> 5 -> 6 -> 7 ölçeklenmesi
        SwipeVelocityTracker slow = new SwipeVelocityTracker();
        slow.recordSwipe(0L);
        slow.recordSwipe(7000L);
        slow.recordSwipe(14000L);
        assertEquals(3, slow.recommendedPreloadAhead());

        SwipeVelocityTracker brisk = new SwipeVelocityTracker();
        brisk.recordSwipe(0L);
        brisk.recordSwipe(4000L);
        brisk.recordSwipe(8000L);
        assertEquals(4, brisk.recommendedPreloadAhead());

        SwipeVelocityTracker fast = new SwipeVelocityTracker();
        fast.recordSwipe(0L);
        fast.recordSwipe(2500L);
        fast.recordSwipe(5000L);
        assertEquals(5, fast.recommendedPreloadAhead());

        SwipeVelocityTracker veryFast = new SwipeVelocityTracker();
        veryFast.recordSwipe(0L);
        veryFast.recordSwipe(1600L);
        veryFast.recordSwipe(3200L);
        assertEquals(6, veryFast.recommendedPreloadAhead());

        SwipeVelocityTracker rapid = new SwipeVelocityTracker();
        rapid.recordSwipe(0L);
        rapid.recordSwipe(800L);
        rapid.recordSwipe(1600L);
        assertEquals(7, rapid.recommendedPreloadAhead());
        assertTrue(rapid.isFastSwiping());
    }

    @Test
    public void cachePruningEvictsSeenAndOverflowCardsWhileProtectingSavedLibrary() {
        List<Anime> store = new ArrayList<>();
        // 3 kaydedilecek (İzlenecek, İzliyorum, İzledim), 2 görülmüş-kaydedilmemiş, 1 aktif, 15 görülmemiş (limit=10)
        for (int i = 1; i <= 21; i++) {
            store.add(new Anime(i, "Anime " + i, Arrays.asList("Aksiyon"), 8.0 + (i * 0.01),
                    "Özet", "Studio", 12, 2023, "", "yt" + i, 1000L + i, MediaType.ANIME));
        }

        AnimeRepository repo = inMemoryRepo(store);
        LibraryService libraryService = new LibraryService(repo);
        ReactionService reactionService = new ReactionService();
        reactionService.addListener(libraryService);
        User user = new User("u3", "Test");

        // 1 -> İzlenecek, 2 -> İzliyorum, 3 -> İzledim (hepsi aynı zamanda görüldü olarak işaretlenir)
        reactionService.react(user, store.get(0), Reaction.ADD_TO_LIBRARY);
        reactionService.react(user, store.get(1), Reaction.WATCHING);
        reactionService.react(user, store.get(2), Reaction.WATCHED);
        // 4 -> Beğenme (görüldü ama kaydedilmedi -> SİLİNMELİ)
        // 5 -> Beğeni (görüldü ama kütüphaneye kaydedilmedi -> SİLİNMELİ)
        reactionService.react(user, store.get(3), Reaction.DISLIKE);
        reactionService.react(user, store.get(4), Reaction.LIKE);
        // 6 -> Şu an ekranda açık (aktif pencere -> KORUNMALI)
        user.getTasteProfile().markSeen(store.get(5));

        CachePruningService pruner = new CachePruningService(repo, 10);
        int deleted = pruner.pruneAll(user, java.util.Collections.singleton(6));

        // 2 görülmüş-kaydedilmemiş (4, 5) + 5 görülmemiş fazlalık (15 - 10) = 7 kart silinmeli
        assertEquals(7, deleted);
        // Kaydedilenler (1, 2, 3) ve aktif kart (6) KESİNLİKLE korunmalı!
        assertTrue(repo.findById(1).isPresent());
        assertTrue(repo.findById(2).isPresent());
        assertTrue(repo.findById(3).isPresent());
        assertTrue(repo.findById(6).isPresent());
        // Görülmüş ve kaydedilmemiş olanlar (4, 5) SİLİNMİŞ olmalı!
        assertFalse(repo.findById(4).isPresent());
        assertFalse(repo.findById(5).isPresent());
        // Toplam boyut = 3 kayıtlı + 1 aktif + 10 görülmemiş = 14
        assertEquals(14, repo.findAll().size());
    }

    @Test
    public void turkishTrailerResolverPicksOfficialDubOrSubAndRejectsReviews() throws Exception {
        // 1) Film: Resmi stüdyo kanalları (UIP Türkiye, Box Office Türkiye) kabul edilmeli;
        //    resmi olmayan fan dublaj kanalı ("Ruby Akademi"), inceleme ve tam film spam reddedilmeli!
        String movieHtml = ""
                + "\"videoRenderer\":{\"videoId\":\"fanDub12345\",\"title\":{\"runs\":[{\"text\":\"The Odyssey | Fragman | TÜRKÇE DUBLAJ\"}]},\"lengthText\":{\"simpleText\":\"2:20\"},\"ownerText\":{\"runs\":[{\"text\":\"Ruby Akademi\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"unrelated12\",\"title\":{\"runs\":[{\"text\":\"Tamamen Alakasız Başka Film | Resmi Fragman\"}]},\"lengthText\":{\"simpleText\":\"2:10\"},\"ownerText\":{\"runs\":[{\"text\":\"WarnerBrosTurkey\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"review12345\",\"title\":{\"runs\":[{\"text\":\"The Odyssey 2026 Fragman İnceleme ve Analiz\"}]},\"lengthText\":{\"simpleText\":\"14:20\"},\"ownerText\":{\"runs\":[{\"text\":\"Box Office Türkiye\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"sub12345678\",\"title\":{\"runs\":[{\"text\":\"The Odyssey | Türkçe Altyazılı Fragman 2\"}]},\"lengthText\":{\"simpleText\":\"2:15\"},\"ownerText\":{\"runs\":[{\"text\":\"Box Office Türkiye\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"4l2QPRNPD6E\",\"title\":{\"runs\":[{\"text\":\"The Odyssey | Türkçe Dublajlı Resmi Fragman\"}]},\"lengthText\":{\"simpleText\":\"2:26\"},\"ownerText\":{\"runs\":[{\"text\":\"UIP Türkiye\"}]}}";

        List<TurkishTrailerResolver.Candidate> movieCandidates =
                TurkishTrailerResolver.extractCandidatesFromHtml(movieHtml, "The Odyssey", null, 2026, MediaType.MOVIE);
        assertEquals(2, movieCandidates.size());
        assertEquals("4l2QPRNPD6E", movieCandidates.get(0).getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_DUBLAJ, movieCandidates.get(0).getAudioType());
        assertEquals("sub12345678", movieCandidates.get(1).getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_ALTYAZI, movieCandidates.get(1).getAudioType());

        // 2) Sequel koruması: Dune (2021) için "Dune Bölüm Üç" reddedilmeli, ana fragman seçilmeli
        String duneHtml = ""
                + "\"videoRenderer\":{\"videoId\":\"dune3Bad123\",\"title\":{\"runs\":[{\"text\":\"Dune: Çöl Gezegeni Bölüm Üç | Türkçe Alt Yazılı Resmi Fragman\"}]},\"lengthText\":{\"simpleText\":\"2:30\"},\"ownerText\":{\"runs\":[{\"text\":\"WarnerBrosTurkey\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"dHc2AQaEaJw\",\"title\":{\"runs\":[{\"text\":\"Dune:Çöl Gezegeni | Türkçe Altyazılı Ana Fragman\"}]},\"lengthText\":{\"simpleText\":\"3:04\"},\"ownerText\":{\"runs\":[{\"text\":\"WarnerBrosTurkey\"}]}}";
        assertEquals("dHc2AQaEaJw", TurkishTrailerResolver.pickBestTurkishTrailerFromHtml(
                duneHtml, "Dune", MediaType.MOVIE));

        // 3) Dizi vs Film koruması: Breaking Bad dizisi için "El Camino: Bir Breaking Bad Filmi" reddedilmeli
        String seriesHtml = ""
                + "\"videoRenderer\":{\"videoId\":\"Dw1hJDUczAU\",\"title\":{\"runs\":[{\"text\":\"El Camino: Bir Breaking Bad Filmi | Resmi Fragman | Netflix\"}]},\"lengthText\":{\"simpleText\":\"2:11\"},\"ownerText\":{\"runs\":[{\"text\":\"Netflix Türkiye\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"bJoEU0PuqZY\",\"title\":{\"runs\":[{\"text\":\"Breaking Bad (Sezon 1-5) Türkçe Altyazılı Fragman\"}]},\"lengthText\":{\"simpleText\":\"2:05\"},\"ownerText\":{\"runs\":[{\"text\":\"Eski Fragman Evreni\"}]}}";
        assertNull(TurkishTrailerResolver.pickBestTurkishTrailerFromHtml(
                seriesHtml, "Breaking Bad", MediaType.SERIES));

        // 4) ANİME: Asla dış YouTube araması veya Türkçe dublaj araması yapmamalı — doğrudan orijinal fragman!
        assertTrue(TurkishTrailerResolver.extractCandidatesFromHtml(movieHtml, "The Odyssey", MediaType.ANIME).isEmpty());
        Anime animeItem = new Anime(555, "Sousou no Frieren", Arrays.asList("Fantastik"), 9.1,
                "Özet", "Madhouse", 28, 2023, "", "Iwr1aLEDpe4", 0L, MediaType.ANIME);
        TurkishTrailerResolver noNetResolver = new TurkishTrailerResolver(new okhttp3.OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    throw new AssertionError("Anime için dış YouTube araması yapılmamalı!");
                })
                .build());
        TurkishTrailerResolver.Result animeRes = noNetResolver.resolveBlocking(animeItem);
        assertEquals("Iwr1aLEDpe4", animeRes.getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.ORIGINAL, animeRes.getAudioType());

        // 5) Resmi Türkiye stüdyo ve dağıtıcı kanalları beyaz listesi + Türkçe yerelleştirilmiş başlık doğrulaması
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("WarnerBrosTurkey"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("United International Pictures"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Sony Filmleri Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Filmartı Film"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Fabula Films"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Fida Film"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Amazon Prime Video Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Disney+ Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Netflix Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Box Office Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("UIP Türkiye"));
        assertFalse(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Ruby Akademi"));
        assertFalse(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Pixel Life"));
        assertFalse(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Oyun Gain TV"));

        // Türkçe yerelleştirilmiş resmi stüdyo fragmanı (ör. The End of Oak Street -> Oak Caddesi'nin Sonu)
        String localizedHtml = "\"videoRenderer\":{\"videoId\":\"N9awLrRWGY0\",\"title\":{\"runs\":[{\"text\":\"Oak Caddesi'nin Sonu | Türkçe Alt Yazılı Resmi Fragman\"}]},\"lengthText\":{\"simpleText\":\"2:18\"},\"ownerText\":{\"runs\":[{\"text\":\"WarnerBrosTurkey\"}]}}";
        List<TurkishTrailerResolver.Candidate> localizedHits = TurkishTrailerResolver.extractCandidatesFromHtml(
                localizedHtml, "The End of Oak Street", "Oak Caddesinin Sonu", 2026, MediaType.MOVIE);
        assertEquals(1, localizedHits.size());
        assertEquals("N9awLrRWGY0", localizedHits.get(0).getYoutubeId());

        // 6) Eşzamanlı 2 callback birden kaydedildiğinde İKİSİ DE resmi stüdyo sonucunu almalı
        okhttp3.OkHttpClient stubClient = new okhttp3.OkHttpClient.Builder()
                .addInterceptor(chain -> new okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("text/html"), movieHtml))
                        .build())
                .build();
        TurkishTrailerResolver resolver = new TurkishTrailerResolver(stubClient);
        Anime movie = new Anime(777, "The Odyssey", Arrays.asList("Macera"), 8.5,
                "Özet", "Nolan", 1, 2026, "", "origYt12345", 0L, MediaType.MOVIE);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch bothCalled = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.atomic.AtomicInteger dubHits = new java.util.concurrent.atomic.AtomicInteger();
        try {
            resolver.resolveAsync(movie, pool, (id, res) -> {
                if ("4l2QPRNPD6E".equals(res.getYoutubeId())) dubHits.incrementAndGet();
                bothCalled.countDown();
            });
            resolver.resolveAsync(movie, pool, (id, res) -> {
                if ("4l2QPRNPD6E".equals(res.getYoutubeId())) dubHits.incrementAndGet();
                bothCalled.countDown();
            });
            assertTrue(bothCalled.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, dubHits.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void groupMatchIntersectsTasteVectorsAppliesVetoExcludesWatchedAndDecodesProfileCode() {
        User ahmet = new User("u-a", "Ahmet");
        User ayse = new User("u-b", "Ayşe");

        // Ahmet: Korku (+6), Bilim Kurgu (+4)
        ahmet.getTasteProfile().addRawGenreWeight("Korku", 6.0);
        ahmet.getTasteProfile().addRawGenreWeight("Bilim Kurgu", 4.0);
        // Ayşe: Korku (-5, nefret ediyor!), Bilim Kurgu (+5)
        ayse.getTasteProfile().addRawGenreWeight("Korku", -5.0);
        ayse.getTasteProfile().addRawGenreWeight("Bilim Kurgu", 5.0);

        Anime watchedByAhmet = new Anime(101, "Interstellar", Arrays.asList("Bilim Kurgu"), 8.7, "", "", 0, 2014, "", "t1", 0L, MediaType.MOVIE);
        Anime mutualPlan = new Anime(102, "Dune", Arrays.asList("Bilim Kurgu", "Macera"), 8.2, "", "", 0, 2021, "", "t2", 0L, MediaType.MOVIE);
        Anime sharedSciFi = new Anime(103, "Arrival", Arrays.asList("Bilim Kurgu", "Drama"), 8.0, "", "", 0, 2016, "", "t3", 0L, MediaType.MOVIE);
        Anime vetoedHorror = new Anime(104, "Conjuring", Arrays.asList("Korku"), 8.5, "", "", 0, 2013, "", "t4", 0L, MediaType.MOVIE);

        // Ahmet Interstellar'ı zaten izlemiş -> ortak öneride ASLA çıkmamalı
        ahmet.addToLibrary(new com.animeswipe.model.LibraryEntry(101, WatchStatus.COMPLETED));
        ahmet.getTasteProfile().markSeen(watchedByAhmet);

        // İkisi de Dune'u İzlenecek listesine eklemiş -> %99 1. sıra olmalı!
        ahmet.addToLibrary(new com.animeswipe.model.LibraryEntry(102, WatchStatus.PLAN_TO_WATCH));
        ayse.addToLibrary(new com.animeswipe.model.LibraryEntry(102, WatchStatus.PLAN_TO_WATCH));

        GroupMatchRecommender matcher = new GroupMatchRecommender();
        List<GroupMatchResult> results = matcher.match(
                Arrays.asList(ahmet, ayse),
                Arrays.asList(watchedByAhmet, vetoedHorror, sharedSciFi, mutualPlan),
                10
        );

        // Interstellar (101) elendi -> 3 sonuç kalmalı
        assertEquals(3, results.size());
        assertEquals(102, results.get(0).getItem().getId());
        assertTrue(results.get(0).isMutualPlanToWatch());
        assertEquals(99, results.get(0).getMatchPercent());
        // Ortak sevilen Bilim Kurgu (Arrival), Ayşe'nin veto ettiği Korku'nun (Conjuring) önünde olmalı!
        assertEquals(103, results.get(1).getItem().getId());
        assertEquals(104, results.get(2).getItem().getId());
        assertTrue(results.get(1).getMatchPercent() > results.get(2).getMatchPercent());

        // Profil kodu kodlama/çözme doğrulaması (API 24 uyumlu)
        String code = ProfileShareCodec.encode(ayse);
        assertTrue(code.startsWith("AS1:"));
        User decoded = ProfileShareCodec.decodeAsImportedProfile(code);
        assertEquals("Ayşe", decoded.getName());
        assertEquals(5.0, decoded.getTasteProfile().getGenreWeight("Bilim Kurgu"), 0.001);
        assertEquals(-5.0, decoded.getTasteProfile().getGenreWeight("Korku"), 0.001);
        assertTrue(decoded.getLibraryEntry(102).isPresent());
    }

    @Test
    public void coldStartGameBuildsTasteProfileAndRanksFeedImmediately() {
        com.animeswipe.onboarding.ColdStartGameEngine game = new com.animeswipe.onboarding.ColdStartGameEngine();
        assertEquals(6, game.getTotalRounds());
        assertFalse(game.isFinished());

        // Karanlık & Gizemli (L), Zihin Oyunları (R), Bilim Kurgu (L), Geç, Suç/Gizem (L), Sürpriz Sonlu (R)
        game.chooseLeft();
        game.chooseRight();
        game.chooseLeft();
        game.skip();
        game.chooseLeft();
        game.chooseRight();

        assertTrue(game.isFinished());
        assertEquals(5, game.getChoicesMade());
        assertTrue(game.getArchetypeTitle().contains("Stratejist"));
        assertTrue(game.getTopGenres(3).contains("Psikolojik") || game.getTopGenres(3).contains("Gizem"));

        User freshUser = new User("u-cold", "Yeni");
        game.applyToProfile(freshUser);
        assertTrue(freshUser.getTasteProfile().getGenreWeight("Psikolojik") > 8.0);
        assertTrue(freshUser.getTasteProfile().getGenreWeight("Gizem") > 8.0);
        assertTrue(freshUser.getTasteProfile().getGenreWeight("Komedi") < 0.0);

        Anime darkThriller = new Anime(1, "Monster", Arrays.asList("Psikolojik", "Gizem", "Gerilim"), 8.9, "", "", 74, 2004, "", "t1", 0L, MediaType.ANIME);
        Anime lightComedy = new Anime(2, "Slice Comedy", Arrays.asList("Komedi", "Yaşamdan Kesitler"), 9.0, "", "", 12, 2022, "", "t2", 0L, MediaType.ANIME);
        List<Anime> ranked = new GenreWeightRecommender().recommend(freshUser.getTasteProfile(), Arrays.asList(lightComedy, darkThriller), 2);
        assertEquals(1, ranked.get(0).getId());
    }

    @Test
    public void turkeyStreamingResolverParsesOffersTrAudioSubDeepLinksAndExcludesAnimation() {
        String searchJson = "{\"data\":{\"popularTitles\":{\"edges\":["
                + "{\"node\":{\"objectType\":\"SHOW\",\"content\":{\"title\":\"Gassal\",\"originalTitle\":\"Gassal\",\"originalReleaseYear\":2024},"
                + "\"offers\":["
                + "{\"monetizationType\":\"FLATRATE\",\"standardWebURL\":\"https://tvplus.com.tr/gassal\",\"deeplinkAndroid\":\"https://tvplus.com.tr/app/gassal\",\"audioLanguages\":[\"tr\"],\"subtitleLanguages\":[\"tr\"],\"package\":{\"clearName\":\"TV+\",\"shortName\":\"ttp\"}},"
                + "{\"monetizationType\":\"ADS\",\"standardWebURL\":\"https://www.tabii.com/detail/438813/gassal\",\"deeplinkAndroid\":\"https://www.tabii.com/detail/438813/gassal\",\"audioLanguages\":[\"tr\"],\"subtitleLanguages\":[],\"package\":{\"clearName\":\"tabii\",\"shortName\":\"tab\"}}"
                + "]}}"
                + "]}}}";

        com.animeswipe.streaming.StreamingAvailability avail =
                com.animeswipe.streaming.TurkeyStreamingResolver.parseOffersFromGraphQl(searchJson, "Gassal", 2024, MediaType.SERIES);
        assertFalse(avail.isEmpty());
        assertEquals(2, avail.getOffers().size());
        assertTrue(avail.hasTurkishAudio());
        assertTrue(avail.hasTurkishSubtitle());
        assertTrue(avail.matchesAnySubscribed(java.util.EnumSet.of(com.animeswipe.streaming.TurkeyPlatform.TABII)));
        assertFalse(avail.matchesAnySubscribed(java.util.EnumSet.of(com.animeswipe.streaming.TurkeyPlatform.NETFLIX_TR)));

        // Katalog parse testi: Film/Dizi modunda Animasyon ("ani") kesinlikle elenmeli!
        String catalogJson = "{\"data\":{\"popularTitles\":{\"edges\":["
                + "{\"node\":{\"id\":\"ts1\",\"objectType\":\"SHOW\",\"content\":{\"title\":\"Gibi\",\"originalReleaseYear\":2021,\"shortDescription\":\"Komedi dizisi\",\"posterUrl\":\"/poster/1/{profile}/gibi.{format}\",\"genres\":[{\"translation\":\"Komedi\",\"shortName\":\"cmy\"}],\"scoring\":{\"imdbScore\":8.9},\"clips\":[]},"
                + "\"offers\":[{\"monetizationType\":\"FLATRATE\",\"deeplinkAndroid\":\"https://www.exxen.com/tr/izle/gibi\",\"standardWebURL\":\"https://www.exxen.com/tr/izle/gibi\",\"audioLanguages\":[\"tr\"],\"subtitleLanguages\":[\"tr\"],\"package\":{\"clearName\":\"Exxen\",\"shortName\":\"exn\"}}]}},"
                + "{\"node\":{\"id\":\"ts2\",\"objectType\":\"SHOW\",\"content\":{\"title\":\"Anime Series\",\"originalReleaseYear\":2023,\"shortDescription\":\"Animasyon\",\"posterUrl\":\"/poster/2/{profile}/ani.{format}\",\"genres\":[{\"translation\":\"Animasyon\",\"shortName\":\"ani\"}],\"scoring\":{\"imdbScore\":8.6},\"clips\":[]},"
                + "\"offers\":[{\"monetizationType\":\"FLATRATE\",\"deeplinkAndroid\":\"https://www.crunchyroll.com/watch/1\",\"standardWebURL\":\"https://www.crunchyroll.com/watch/1\",\"audioLanguages\":[\"ja\"],\"subtitleLanguages\":[\"tr\"],\"package\":{\"clearName\":\"Crunchyroll\",\"shortName\":\"cru\"}}]}}"
                + "]}}}";

        com.animeswipe.streaming.TurkeyStreamingResolver.CatalogBatch seriesBatch =
                com.animeswipe.streaming.TurkeyStreamingResolver.parseCatalogFromGraphQl(
                        catalogJson, MediaType.SERIES,
                        java.util.EnumSet.of(com.animeswipe.streaming.TurkeyPlatform.EXXEN, com.animeswipe.streaming.TurkeyPlatform.CRUNCHYROLL_TR),
                        java.util.Collections.emptySet(), 10);
        // Dizi modunda yalnızca Gibi kalmalı (Animasyon elenir!)
        assertEquals(1, seriesBatch.getItems().size());
        assertEquals("Gibi", seriesBatch.getItems().get(0).getTitle());
        assertTrue(seriesBatch.getItems().get(0).getPosterUrl().contains("images.justwatch.com"));
        assertTrue(seriesBatch.getAvailabilities().get(seriesBatch.getItems().get(0).getId()).hasTurkishSubtitle());

        // Anime modunda yalnızca Crunchyroll TR animasyonu gelmeli!
        com.animeswipe.streaming.TurkeyStreamingResolver.CatalogBatch animeBatch =
                com.animeswipe.streaming.TurkeyStreamingResolver.parseCatalogFromGraphQl(
                        catalogJson, MediaType.ANIME,
                        java.util.EnumSet.of(com.animeswipe.streaming.TurkeyPlatform.CRUNCHYROLL_TR),
                        java.util.Collections.emptySet(), 10);
        assertEquals(1, animeBatch.getItems().size());
        assertEquals("Anime Series", animeBatch.getItems().get(0).getTitle());
    }

    @Test
    public void feedServiceNextBatchDoesNotPrematurelyMarkPreloadedCardsAsSeen() {
        String[] distinctTitles = {
                "Attack on Titan", "Death Note", "Vinland Saga", "Steins Gate", "Monster",
                "Frieren", "Fullmetal Alchemist", "Hunter x Hunter", "Cowboy Bebop", "Mob Psycho"
        };
        List<Anime> pool = new ArrayList<>();
        for (int i = 1; i <= distinctTitles.length; i++) {
            pool.add(new Anime(i, distinctTitles[i - 1], Arrays.asList("Aksiyon", "Drama"),
                    8.0 + (i * 0.05), "Özet", "Studio " + i, 12, 2022, "", "yt" + i, 0L, MediaType.ANIME));
        }

        FeedService feed = new FeedService(inMemoryRepo(pool), new GenreWeightRecommender(new Random(42)),
                new PopularityRecommender(), new LlmService(new MockLlmClient()));
        User user = new User("u-batch", "Test");
        java.util.Set<Integer> queuedIds = new java.util.HashSet<>();
        java.util.Set<String> queuedKeys = new java.util.HashSet<>();

        List<Anime> firstFive = feed.nextBatch(user, 5, queuedIds, queuedKeys);
        assertEquals(5, firstFive.size());
        // Önden yüklenen kartlar kullanıcı gerçekten görmeden "seen" olarak işaretlenmemeli!
        assertTrue(user.getTasteProfile().getSeenAnimeIds().isEmpty());
        assertEquals(5, queuedIds.size());

        List<Anime> nextFive = feed.nextBatch(user, 5, queuedIds, queuedKeys);
        assertEquals(5, nextFive.size());
        assertTrue(user.getTasteProfile().getSeenAnimeIds().isEmpty());
        assertEquals(10, queuedIds.size());
    }

    @Test
    public void jsonUserRepositoryWritesAtomicallyAndRecoversFromBackup() throws Exception {
        java.io.File tempDir = java.nio.file.Files.createTempDirectory("animeswipe_repo_test").toFile();
        try {
            java.io.File primary = new java.io.File(tempDir, "users.json");
            com.animeswipe.data.JsonUserRepository repo = new com.animeswipe.data.JsonUserRepository(primary);

            User v1 = new User("u1", "İlk Ad");
            v1.getTasteProfile().addRawGenreWeight("Aksiyon", 4.0);
            repo.save(v1);

            User v2 = new User("u1", "Güncel Ad");
            v2.getTasteProfile().addRawGenreWeight("Bilim Kurgu", 6.0);
            repo.save(v2);

            java.io.File tmp = new java.io.File(tempDir, "users.json.tmp");
            java.io.File bak = new java.io.File(tempDir, "users.json.bak");
            assertFalse(tmp.exists());
            assertTrue(bak.exists());

            // Ana dosyayı boz -> .bak yedeğinden kurtarma yapmalı
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(primary)) {
                fos.write("{corrupted_json_crash".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Optional<User> recovered = repo.findById("u1");
            assertTrue(recovered.isPresent());
            assertEquals("İlk Ad", recovered.get().getName());
            assertEquals(4.0, recovered.get().getTasteProfile().getGenreWeight("Aksiyon"), 0.001);
        } finally {
            for (java.io.File f : tempDir.listFiles()) {
                f.delete();
            }
            tempDir.delete();
        }
    }

    @Test
    public void memoryAwarePreloadPolicyCapsPreloadOnLowRamAndMemoryPressure() {
        assertEquals(3, com.animeswipe.ui.MemoryAwarePreloadPolicy.computeMaxPreload(true, 512, false));
        assertEquals(3, com.animeswipe.ui.MemoryAwarePreloadPolicy.computeMaxPreload(false, 192, false));
        assertEquals(3, com.animeswipe.ui.MemoryAwarePreloadPolicy.computeMaxPreload(false, 512, true));
        assertEquals(5, com.animeswipe.ui.MemoryAwarePreloadPolicy.computeMaxPreload(false, 256, false));
        assertEquals(7, com.animeswipe.ui.MemoryAwarePreloadPolicy.computeMaxPreload(false, 512, false));
    }

    @Test
    public void recommenderV2AppliesTanhSaturationDwellTimeStudioPersonalRatingAndDecay() throws Exception {
        com.animeswipe.model.TasteProfile profile = new com.animeswipe.model.TasteProfile();
        // Baskın tür (+100) tanh ile doygunlaşmalı; ikincil tür (+10) tercihini ezmemeli
        profile.addRawGenreWeight("Aksiyon", 100.0);
        profile.addRawGenreWeight("Bilim Kurgu", 10.0);
        profile.addRawGenreWeight("Romantik", 0.0);

        Anime actionSciFi = new Anime(1, "Sci-Fi Action", Arrays.asList("Aksiyon", "Bilim Kurgu"),
                8.0, "", "Ufotable", 12, 2023, "", "t1", 0L, MediaType.ANIME);
        Anime actionRomance = new Anime(2, "Romance Action", Arrays.asList("Aksiyon", "Romantik"),
                8.0, "", "Other", 12, 2023, "", "t2", 0L, MediaType.ANIME);

        GenreWeightRecommender rec = new GenreWeightRecommender(new Random(1));
        List<Anime> ranked = rec.recommend(profile, Arrays.asList(actionRomance, actionSciFi), 2);
        assertEquals(1, ranked.get(0).getId());

        // Dwell-time sinyalleri (15 sn izleme -> pozitif + stüdyo; 800 ms hızlı geçme -> yumuşak negatif)
        User user = new User("u-v2", "V2");
        Anime engaged = new Anime(10, "Watched Trailer", Arrays.asList("Gizem"), 8.5, "", "Madhouse", 12, 2022, "", "t10", 0L);
        Anime skipped = new Anime(11, "Skipped Fast", Arrays.asList("Korku"), 8.0, "", "StudioX", 12, 2020, "", "t11", 0L);
        user.getTasteProfile().applyDwellTime(engaged, 15_000L);
        user.getTasteProfile().applyDwellTime(skipped, 800L);
        assertTrue(user.getTasteProfile().getGenreWeight("Gizem") > 0.4);
        assertTrue(user.getTasteProfile().getStudioWeight("Madhouse") > 0.2);
        assertTrue(user.getTasteProfile().getGenreWeight("Korku") < 0.0);

        // Kişisel puanlama diferansiyel güncellemesi (çift sayım olmadan)
        List<Anime> repoList = Arrays.asList(engaged, skipped);
        LibraryService lib = new LibraryService(inMemoryRepo(repoList));
        lib.add(user, 10, WatchStatus.COMPLETED);
        lib.rate(user, 10, 10); // +2.4 tür, +1.2 stüdyo
        double afterTen = user.getTasteProfile().getGenreWeight("Gizem");
        assertEquals(0.45 + 2.4, afterTen, 0.001);
        assertEquals(0.25 + 1.2, user.getTasteProfile().getStudioWeight("Madhouse"), 0.001);

        lib.rate(user, 10, 4); // delta (-1.2 - 2.4) = -3.6
        assertEquals(afterTen - 3.6, user.getTasteProfile().getGenreWeight("Gizem"), 0.001);

        // 28 günlük zaman aşımı (decay) sıfırlamadan yumuşak düşüş yapmalı
        double beforeDecay = user.getTasteProfile().getStudioWeight("Madhouse");
        long fourWeeksAgo = System.currentTimeMillis() - (28L * 24L * 3600L * 1000L);
        user.getTasteProfile().setLastInteractionEpochMsForTest(fourWeeksAgo);
        assertTrue(user.getTasteProfile().applyTimeDecayIfNeeded(System.currentTimeMillis()));
        double afterDecay = user.getTasteProfile().getStudioWeight("Madhouse");
        assertTrue(Math.abs(afterDecay) < Math.abs(beforeDecay));
        assertTrue(Math.abs(afterDecay) > 0.0);

        // Çoklu iş parçacığı eşzamanlılık stres kontrolü (TasteProfile + LlmService)
        LlmService llm = new LlmService(new MockLlmClient());
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 4; t++) {
            final int tid = t;
            futures.add(pool.submit(() -> {
                for (int k = 0; k < 25; k++) {
                    user.getTasteProfile().addRawGenreWeight("Tür" + (k % 5), 1.0);
                    user.getTasteProfile().getTopGenres(3);
                    llm.explainRecommendation(engaged, user.getTasteProfile());
                    llm.parseSearchQuery("gizem " + tid, Arrays.asList("Gizem", "Drama"));
                }
            }));
        }
        try {
            for (java.util.concurrent.Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void geminiLlmClientParsesResponseAndFallbackLlmAndHybridSearchWork() {
        String geminiJson = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Psikolojik, Gizem\"}]}}]}";
        assertEquals("Psikolojik, Gizem",
                com.animeswipe.llm.GeminiLlmClient.parseGeminiResponse(geminiJson));
        assertEquals("", com.animeswipe.llm.GeminiLlmClient.parseGeminiResponse("{}"));

        // Primary hata fırlattığında FallbackLlmClient kesintisiz yedeğe düşmeli
        com.animeswipe.llm.LlmClient failingPrimary = prompt -> {
            throw new com.animeswipe.exception.LlmServiceException("Simulated timeout");
        };
        com.animeswipe.llm.FallbackLlmClient fallbackClient =
                new com.animeswipe.llm.FallbackLlmClient(failingPrimary, new MockLlmClient());
        LlmService llmService = new LlmService(fallbackClient);

        Anime localItem = new Anime(1, "Steins;Gate", Arrays.asList("Bilim Kurgu", "Gerilim"),
                9.0, "Zaman makinesi icadı", "White Fox", 24, 2011, "", "yt1", 0L, MediaType.ANIME);
        Anime remoteItem = new Anime(2, "Steins;Gate Zero", Arrays.asList("Bilim Kurgu", "Dram"),
                8.5, "Alternatif dünya çizgisi", "White Fox", 23, 2018, "", "yt2", 0L, MediaType.ANIME);
        Anime remoteDistinct = new Anime(3, "Dark Matter", Arrays.asList("Bilim Kurgu"),
                8.3, "Paralel evrenler", "Apple", 9, 2024, "", "yt3", 0L, MediaType.SERIES);

        AnimeRepository hybridRepo = new AnimeRepository() {
            @Override public List<Anime> findAll() { return Arrays.asList(localItem); }
            @Override public Optional<Anime> findById(int id) { return Optional.empty(); }
            @Override public void saveAll(List<Anime> animes) {}
            @Override public List<Anime> searchRemote(String query) {
                return Arrays.asList(remoteItem, remoteDistinct);
            }
        };

        FeedService feed = new FeedService(hybridRepo, new GenreWeightRecommender(), new PopularityRecommender(), llmService);
        List<Anime> results = feed.search("Steins");
        assertTrue(results.stream().anyMatch(a -> a.getId() == 1));
        assertTrue(results.stream().anyMatch(a -> a.getId() == 3));
        // İlk sırada yerel doğrudan başlık eşleşmesi yer almalı
        assertEquals(1, results.get(0).getId());
    }

    @Test
    public void turkeyStreamingResolverParsesPaginationCursorAndOfficialTurkishTitle() {
        String offerJson = "{\"data\":{\"popularTitles\":{\"edges\":["
                + "{\"node\":{\"objectType\":\"MOVIE\",\"content\":{\"title\":\"Esaretin Bedeli\",\"originalTitle\":\"The Shawshank Redemption\",\"originalReleaseYear\":1994},"
                + "\"offers\":[{\"monetizationType\":\"FLATRATE\",\"standardWebURL\":\"https://www.netflix.com/tr/title/70005379\",\"deeplinkAndroid\":\"nflx://www.netflix.com/title/70005379\",\"audioLanguages\":[\"tr\",\"en\"],\"subtitleLanguages\":[\"tr\"],\"package\":{\"clearName\":\"Netflix\",\"shortName\":\"nfx\"}}]}}"
                + "]}}}";
        com.animeswipe.streaming.StreamingAvailability avail =
                com.animeswipe.streaming.TurkeyStreamingResolver.parseOffersFromGraphQl(
                        offerJson, "The Shawshank Redemption", 1994, MediaType.MOVIE);
        assertEquals("Esaretin Bedeli", avail.getOfficialTurkishTitle());
        assertTrue(avail.hasTurkishAudio());

        String pagedCatalogJson = "{\"data\":{\"popularTitles\":{"
                + "\"pageInfo\":{\"endCursor\":\"Mg==\",\"hasNextPage\":true},"
                + "\"edges\":["
                + "{\"node\":{\"id\":\"tm1\",\"objectType\":\"MOVIE\",\"content\":{\"title\":\"Esaretin Bedeli\",\"originalReleaseYear\":1994,\"shortDescription\":\"Dram\",\"posterUrl\":\"/p/{profile}/1.{format}\",\"genres\":[{\"translation\":\"Dram\",\"shortName\":\"drm\"}],\"scoring\":{\"imdbScore\":9.3},\"clips\":[]},"
                + "\"offers\":[{\"monetizationType\":\"FLATRATE\",\"deeplinkAndroid\":\"nflx://1\",\"standardWebURL\":\"https://netflix.com\",\"audioLanguages\":[\"tr\"],\"subtitleLanguages\":[\"tr\"],\"package\":{\"clearName\":\"Netflix\",\"shortName\":\"nfx\"}}]}}"
                + "]}}}";
        com.animeswipe.streaming.TurkeyStreamingResolver.CatalogBatch batch =
                com.animeswipe.streaming.TurkeyStreamingResolver.parseCatalogFromGraphQl(
                        pagedCatalogJson, MediaType.MOVIE,
                        java.util.EnumSet.of(com.animeswipe.streaming.TurkeyPlatform.NETFLIX_TR),
                        java.util.Collections.emptySet(), 10);
        assertEquals("Mg==", batch.getEndCursor());
        assertTrue(batch.hasNextPage());
        assertEquals(1, batch.getItems().size());
        assertEquals("Esaretin Bedeli",
                batch.getAvailabilities().get(batch.getItems().get(0).getId()).getOfficialTurkishTitle());
    }

    @Test
    public void reactionUndoRevertsWeightsRemovesLibraryEntryAndClearsSentiment() {
        Anime anime = new Anime(501, "Frieren", Arrays.asList("Fantastik", "Macera"),
                9.1, "Özet", "Madhouse", 28, 2023, "", "yt501", 0L, MediaType.ANIME);
        AnimeRepository repo = inMemoryRepo(Arrays.asList(anime));
        LibraryService library = new LibraryService(repo);
        ReactionService reactionService = new ReactionService();
        reactionService.addListener(library);

        User user = new User("u-undo", "UndoUser");
        reactionService.react(user, anime, Reaction.LIKE);
        assertEquals(Reaction.LIKE, user.getTasteProfile().getSentiment(501));
        assertEquals(1.0, user.getTasteProfile().getGenreWeight("Fantastik"), 0.001);
        assertEquals(0.5, user.getTasteProfile().getStudioWeight("Madhouse"), 0.001);

        // Beğeni geri alındığında ağırlıklar ve duygu geçmişi sıfırlanmalı
        reactionService.undo(user, anime, Reaction.LIKE);
        assertNull(user.getTasteProfile().getSentiment(501));
        assertEquals(0.0, user.getTasteProfile().getGenreWeight("Fantastik"), 0.001);
        assertEquals(0.0, user.getTasteProfile().getStudioWeight("Madhouse"), 0.001);

        // Kütüphane tepkisi geri alındığında kayıt kütüphaneden çıkarılmalı
        reactionService.react(user, anime, Reaction.WATCHED);
        assertTrue(user.getLibraryEntry(501).isPresent());
        assertEquals(3.0, user.getTasteProfile().getGenreWeight("Macera"), 0.001);

        reactionService.undo(user, anime, Reaction.WATCHED);
        assertFalse(user.getLibraryEntry(501).isPresent());
        assertEquals(0.0, user.getTasteProfile().getGenreWeight("Macera"), 0.001);
    }

    @Test
    public void jsonReviewRepositoryPersistsUserReviewsAndAniListReviewFetcherParsesGraphQl() throws Exception {
        java.io.File tempDir = java.nio.file.Files.createTempDirectory("animeswipe-rev-").toFile();
        java.io.File reviewsFile = new java.io.File(tempDir, "user_reviews.json");
        try {
            com.animeswipe.data.JsonReviewRepository repo =
                    new com.animeswipe.data.JsonReviewRepository(reviewsFile, null);
            repo.addUserReview(new com.animeswipe.model.Review(
                    "u-rev-1", 42, "Mehmet", "Muhteşem kurgu ve müzikler!", 9, false));
            repo.addUserReview(new com.animeswipe.model.Review(
                    "u-rev-2", 42, "Zeynep", "Final sürprizi harikaydı.", 10, true));

            // Diskten yeniden yükle ve sırayı (en yeni üstte) doğrula
            com.animeswipe.data.JsonReviewRepository reloaded =
                    new com.animeswipe.data.JsonReviewRepository(reviewsFile, null);
            List<com.animeswipe.model.Review> loaded = reloaded.findByAnimeId(42);
            assertEquals(2, loaded.size());
            assertEquals("Zeynep", loaded.get(0).getAuthor());
            assertTrue(loaded.get(0).isSpoiler());
            assertEquals("Mehmet", loaded.get(1).getAuthor());

            String aniListJson = "{\"data\":{\"Media\":{\"reviews\":{\"nodes\":["
                    + "{\"id\":99,\"summary\":\"A breathtaking psychological thriller.\",\"score\":88,\"user\":{\"name\":\"Kira\"}}"
                    + "]}}}}";
            List<com.animeswipe.model.Review> live =
                    com.animeswipe.data.anilist.AniListReviewFetcher.parseReviewsFromGraphQl(42, aniListJson);
            assertEquals(1, live.size());
            assertEquals("Kira (AniList)", live.get(0).getAuthor());
            assertEquals(9, live.get(0).getRating());
            assertEquals("A breathtaking psychological thriller.", live.get(0).getContent());
        } finally {
            reviewsFile.delete();
            new java.io.File(tempDir, "user_reviews.json.bak").delete();
            tempDir.delete();
        }
    }

    @Test
    public void coldStartGameEngineGoBackRestoresExactPreviousWeights() {
        com.animeswipe.onboarding.ColdStartGameEngine game = new com.animeswipe.onboarding.ColdStartGameEngine();
        assertFalse(game.canGoBack());
        assertEquals(0, game.getCurrentRoundIndex());

        game.chooseLeft(); // 1. tur
        java.util.Map<String, Double> afterRound1 = new java.util.LinkedHashMap<>(game.getComputedWeights());
        assertTrue(game.canGoBack());
        assertEquals(1, game.getCurrentRoundIndex());
        assertEquals(1, game.getChoicesMade());

        game.chooseRight(); // 2. tur
        assertEquals(2, game.getCurrentRoundIndex());
        assertEquals(2, game.getChoicesMade());

        // Geri alınca tam olarak 1. tur sonundaki ağırlıklar ve sayaçlar dönmeli
        assertTrue(game.goBack());
        assertEquals(1, game.getCurrentRoundIndex());
        assertEquals(1, game.getChoicesMade());
        assertEquals(afterRound1, game.getComputedWeights());

        // Bir kez daha geri alınca başlangıç (boş) durumuna dönmeli
        assertTrue(game.goBack());
        assertEquals(0, game.getCurrentRoundIndex());
        assertEquals(0, game.getChoicesMade());
        assertTrue(game.getComputedWeights().isEmpty());
        assertFalse(game.canGoBack());
    }

    @Test
    public void turkishTrailerResolverFindsDisneyStudiosParsesNestedLengthAndUsesStrictDubFallbackOnlyWhenNeeded() {
        // 1) Disney Studios Türkiye & Biletinial Fragman artık resmi TR beyaz listesinde olmalı
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Disney Studios Türkiye"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Biletinial Fragman"));
        assertTrue(TurkishTrailerResolver.isOfficialTurkishStudioChannel("HBO Max Türkiye"));
        assertFalse(TurkishTrailerResolver.isOfficialTurkishStudioChannel("Ruby Akademi"));

        // 2) Gerçek YouTube 2026 nested accessibility lengthText + Disney Studios Türkiye TR Dublaj testi
        String disneyHtml = ""
                + "\"videoRenderer\":{\"videoId\":\"QoBnuUGcLyM\",\"title\":{\"runs\":[{\"text\":\"Deadpool ve Wolverine | Yeni Dublajlı Resmi Fragman | 26 Temmuz'da Sinemalarda!\"}]},"
                + "\"lengthText\":{\"accessibility\":{\"accessibilityData\":{\"label\":\"2 minutes, 38 seconds\"}},\"simpleText\":\"2:38\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Disney Studios Türkiye\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"longBad1234\",\"title\":{\"runs\":[{\"text\":\"Deadpool ve Wolverine Türkçe Dublaj Fragman\"}]},"
                + "\"lengthText\":{\"accessibility\":{\"accessibilityData\":{\"label\":\"1 hour, 57 minutes\"}},\"simpleText\":\"1:57:00\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Random Uploader\"}]}}";
        List<TurkishTrailerResolver.Candidate> disneyCandidates = TurkishTrailerResolver.extractCandidatesFromHtml(
                disneyHtml, "Deadpool & Wolverine", null, 2024, MediaType.MOVIE,
                com.animeswipe.media.TrailerLanguagePreference.TR_DUB, true);
        assertEquals(1, disneyCandidates.size());
        assertEquals("QoBnuUGcLyM", disneyCandidates.get(0).getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_DUBLAJ, disneyCandidates.get(0).getAudioType());

        // 3) v3 Sertleştirme: Tier-2 resmi olmayan kanal ("Ruby Akademi") ve oyun ("PS5") artık reddedilir;
        //    yalnızca doğrulanmış resmi TR stüdyo kanalı ("Box Office Türkiye") kabul edilir!
        String mixedHtml = ""
                + "\"videoRenderer\":{\"videoId\":\"ps5Game1234\",\"title\":{\"runs\":[{\"text\":\"Oppenheimer PS5 Çıkış Fragmanı Türkçe Dublaj\"}]},"
                + "\"lengthText\":{\"accessibility\":{\"accessibilityData\":{\"label\":\"2 minutes\"}},\"simpleText\":\"2:00\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Oyun Kanalı\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"HrgYeY48uz8\",\"title\":{\"runs\":[{\"text\":\"Oppenheimer | Fragman | TÜRKÇE DUBLAJ\"}]},"
                + "\"lengthText\":{\"accessibility\":{\"accessibilityData\":{\"label\":\"2 minutes, 23 seconds\"}},\"simpleText\":\"2:23\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Ruby Akademi\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"LWcr8IcfpQA\",\"title\":{\"runs\":[{\"text\":\"Oppenheimer | Altyazılı Fragman\"}]},"
                + "\"lengthText\":{\"accessibility\":{\"accessibilityData\":{\"label\":\"2 minutes, 20 seconds\"}},\"simpleText\":\"2:20\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Box Office Türkiye\"}]}}";

        List<TurkishTrailerResolver.Candidate> dubMode = TurkishTrailerResolver.extractCandidatesFromHtml(
                mixedHtml, "Oppenheimer", null, 2023, MediaType.MOVIE,
                com.animeswipe.media.TrailerLanguagePreference.TR_DUB, false);
        assertEquals(1, dubMode.size());
        assertEquals("LWcr8IcfpQA", dubMode.get(0).getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_ALTYAZI, dubMode.get(0).getAudioType());

        List<TurkishTrailerResolver.Candidate> subMode = TurkishTrailerResolver.extractCandidatesFromHtml(
                mixedHtml, "Oppenheimer", null, 2023, MediaType.MOVIE,
                com.animeswipe.media.TrailerLanguagePreference.TR_SUB, false);
        assertEquals(1, subMode.size());
        assertEquals("LWcr8IcfpQA", subMode.get(0).getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_ALTYAZI, subMode.get(0).getAudioType());
    }

    @Test
    public void trailerLanguagePreferenceControlsDubSubEnglishAndKeepsAnimeOriginal() {
        String html = ""
                + "\"videoRenderer\":{\"videoId\":\"dubOfficia1\",\"title\":{\"runs\":[{\"text\":\"Spider-Man: No Way Home Türkçe Dublaj Fragman\"}]},"
                + "\"lengthText\":{\"simpleText\":\"2:30\"},\"ownerText\":{\"runs\":[{\"text\":\"Sony Filmleri Türkiye\"}]}}"
                + "\"videoRenderer\":{\"videoId\":\"subOfficia1\",\"title\":{\"runs\":[{\"text\":\"Spider-Man: No Way Home Türkçe Altyazılı Resmi Fragman\"}]},"
                + "\"lengthText\":{\"simpleText\":\"2:32\"},\"ownerText\":{\"runs\":[{\"text\":\"Sony Filmleri Türkiye\"}]}}";

        List<String> requestedUrls = new ArrayList<>();
        okhttp3.OkHttpClient stubClient = new okhttp3.OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    requestedUrls.add(chain.request().url().toString());
                    return new okhttp3.Response.Builder()
                            .request(chain.request())
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("text/html"), html))
                            .build();
                })
                .build();

        TurkishTrailerResolver resolver = new TurkishTrailerResolver(stubClient);
        Anime movie = new Anime(808, "Spider-Man: No Way Home", Arrays.asList("Aksiyon"), 8.3,
                "Özet", "Sony", 1, 2021, "", "origSpidey1", 0L, MediaType.MOVIE);

        // 1) TR_DUB -> dublaj sorgusu atar ve dublaj fragmanını seçer
        TurkishTrailerResolver.Result dubRes = resolver.resolveBlocking(
                movie, com.animeswipe.media.TrailerLanguagePreference.TR_DUB);
        assertEquals("dubOfficia1", dubRes.getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_DUBLAJ, dubRes.getAudioType());
        assertTrue(requestedUrls.get(0).contains("dublaj"));

        // 2) TR_SUB -> altyazı sorgusu atar, dublajı eler ve altyazılıyı seçer
        int beforeSub = requestedUrls.size();
        TurkishTrailerResolver.Result subRes = resolver.resolveBlocking(
                movie, com.animeswipe.media.TrailerLanguagePreference.TR_SUB);
        assertEquals("subOfficia1", subRes.getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.TR_ALTYAZI, subRes.getAudioType());
        assertTrue(requestedUrls.get(beforeSub).contains("altyaz"));

        // 3) ENGLISH -> SIFIR ağ isteği, doğrudan orijinal fragman!
        int beforeEn = requestedUrls.size();
        TurkishTrailerResolver.Result enRes = resolver.resolveBlocking(
                movie, com.animeswipe.media.TrailerLanguagePreference.ENGLISH);
        assertEquals(beforeEn, requestedUrls.size());
        assertEquals("origSpidey1", enRes.getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.ORIGINAL, enRes.getAudioType());

        // 4) ANIME -> Tüm modlarda SIFIR ağ isteği, doğrudan orijinal AniList fragmanı!
        Anime anime = new Anime(809, "Attack on Titan", Arrays.asList("Aksiyon"), 9.0,
                "Özet", "MAPPA", 25, 2013, "", "origAot1234", 0L, MediaType.ANIME);
        for (com.animeswipe.media.TrailerLanguagePreference pref : com.animeswipe.media.TrailerLanguagePreference.values()) {
            TurkishTrailerResolver.Result res = resolver.resolveBlocking(anime, pref);
            assertEquals(beforeEn, requestedUrls.size());
            assertEquals("origAot1234", res.getYoutubeId());
            assertEquals(TurkishTrailerResolver.AudioType.ORIGINAL, res.getAudioType());
        }
    }

    @Test
    public void tmdbClientParsesTurkishVideosReviewsAndCredits() {
        String videosJson = "{\"results\":["
                + "{\"site\":\"YouTube\",\"key\":\"abc12345678\",\"type\":\"Trailer\",\"official\":true,\"name\":\"Türkçe Dublajlı Resmi Fragman\"},"
                + "{\"site\":\"YouTube\",\"key\":\"sub98765432\",\"type\":\"Trailer\",\"official\":true,\"name\":\"Türkçe Altyazılı Fragman\"}"
                + "]}";
        assertEquals("abc12345678", com.animeswipe.data.tmdb.TmdbClient.parseVideosFromJson(
                videosJson, com.animeswipe.media.TrailerLanguagePreference.TR_DUB));
        assertEquals("sub98765432", com.animeswipe.data.tmdb.TmdbClient.parseVideosFromJson(
                videosJson, com.animeswipe.media.TrailerLanguagePreference.TR_SUB));

        String detailsJson = "{\"id\":27205,\"title\":\"Başlangıç\",\"overview\":\"Rüya içinde rüya.\",\"runtime\":148,"
                + "\"credits\":{\"crew\":[{\"job\":\"Director\",\"name\":\"Christopher Nolan\"}],"
                + "\"cast\":[{\"name\":\"Leonardo DiCaprio\"},{\"name\":\"Joseph Gordon-Levitt\"}]},"
                + "\"videos\":" + videosJson + ","
                + "\"reviews\":{\"results\":[{\"id\":\"r1\",\"author\":\"Cinephile\",\"content\":\"Mind-bending masterpiece!\",\"author_details\":{\"rating\":9}}]}}";
        com.animeswipe.data.tmdb.TmdbClient.TmdbRichDetails details =
                com.animeswipe.data.tmdb.TmdbClient.parseRichDetailsFromJson(1001, detailsJson);
        assertEquals("Başlangıç", details.getTurkishTitle());
        assertEquals("Christopher Nolan", details.getDirector());
        assertEquals(2, details.getCast().size());
        assertEquals(148, details.getRuntimeMinutes());
        assertEquals(1, details.getReviews().size());
        assertEquals("Cinephile (TMDB)", details.getReviews().get(0).getAuthor());
        assertEquals("abc12345678", details.getTurkishTrailerYoutubeId());
    }

    @Test
    public void turkishTrailerResolverRejectsFranchiseSubtitlesStaleUploadYearsAndBlacklistedIds() {
        // 1) Alt başlık koruması: The Hunger Games (2012) için 2023 öncül filmi ("Açlık Oyunları: Kuşların ve Yılanların Şarkısı") reddedilmeli!
        String franchiseHtml = "\"videoRenderer\":{\"videoId\":\"9dcGjM18ok0\",\"title\":{\"runs\":[{\"text\":\"Açlık Oyunları: Kuşların ve Yılanların Şarkısı | Dublajlı Fragman\"}]},"
                + "\"lengthText\":{\"simpleText\":\"3:05\"},\"publishedTimeText\":{\"simpleText\":\"3 yıl önce\"},"
                + "\"ownerText\":{\"runs\":[{\"text\":\"Box Office Türkiye\"}]}}";
        List<TurkishTrailerResolver.Candidate> wrongPrequel = TurkishTrailerResolver.extractCandidatesFromHtml(
                franchiseHtml, "The Hunger Games", "Açlık Oyunları", 2012, MediaType.MOVIE,
                com.animeswipe.media.TrailerLanguagePreference.TR_DUB, false);
        assertTrue(wrongPrequel.isEmpty());

        // 2) Kara liste (TrailerBlacklistStore) testi: bildirilen video ID bir daha seçilmemeli
        com.animeswipe.media.TrailerBlacklistStore blacklist = new com.animeswipe.media.TrailerBlacklistStore();
        blacklist.blacklist("4l2QPRNPD6E");
        String okHtml = "\"videoRenderer\":{\"videoId\":\"4l2QPRNPD6E\",\"title\":{\"runs\":[{\"text\":\"Odyssey | Türkçe Dublajlı Resmi Fragman\"}]},"
                + "\"lengthText\":{\"simpleText\":\"2:26\"},\"ownerText\":{\"runs\":[{\"text\":\"United International Pictures\"}]}}";
        okhttp3.OkHttpClient stubClient = new okhttp3.OkHttpClient.Builder()
                .addInterceptor(chain -> new okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("text/html"), okHtml))
                        .build())
                .build();
        TurkishTrailerResolver resolver = new TurkishTrailerResolver(stubClient, null, null, blacklist);
        Anime movie = new Anime(901, "The Odyssey", Arrays.asList("Macera"), 8.4,
                "", "Nolan", 1, 2026, "", "origOdy1234", 0L, MediaType.MOVIE);
        TurkishTrailerResolver.Result res = resolver.resolveBlocking(movie, com.animeswipe.media.TrailerLanguagePreference.TR_DUB);
        assertEquals("origOdy1234", res.getYoutubeId());
        assertEquals(TurkishTrailerResolver.AudioType.ORIGINAL, res.getAudioType());
    }

    @Test
    public void recommenderV3EnforcesMmrDiversityAndMoodContextBoosts() {
        User user = new User("u-mmr", "MMR");
        user.getTasteProfile().addRawGenreWeight("Aksiyon", 8.0);
        user.getTasteProfile().addRawGenreWeight("Komedi", 3.0);

        List<Anime> pool = Arrays.asList(
                new Anime(1, "Action One", Arrays.asList("Aksiyon"), 8.9, "", "S1", 1, 2024, "", "t1", 0L, MediaType.MOVIE, "tt1", 150),
                new Anime(2, "Action Two", Arrays.asList("Aksiyon"), 8.8, "", "S2", 1, 2024, "", "t2", 0L, MediaType.MOVIE, "tt2", 145),
                new Anime(3, "Action Three", Arrays.asList("Aksiyon"), 8.7, "", "S3", 1, 2024, "", "t3", 0L, MediaType.MOVIE, "tt3", 140),
                new Anime(4, "Short Comedy", Arrays.asList("Komedi"), 8.5, "", "S4", 1, 2024, "", "t4", 0L, MediaType.MOVIE, "tt4", 88),
                new Anime(5, "SciFi Thriller", Arrays.asList("Bilim Kurgu", "Gerilim"), 8.6, "", "S5", 1, 2024, "", "t5", 0L, MediaType.MOVIE, "tt5", 92)
        );

        GenreWeightRecommender rec = new GenreWeightRecommender(new Random(7));
        // MMR: İlk 3 kartın tamamı yalnızca "Aksiyon" olamaz (streak guard + Jaccard çeşitlilik)
        List<Anime> balanced = rec.recommend(user.getTasteProfile(), pool, 4, com.animeswipe.recommender.MoodContext.BALANCED);
        assertEquals(4, balanced.size());
        boolean threeActionInARow = balanced.get(0).getGenres().get(0).equals("Aksiyon")
                && balanced.get(1).getGenres().get(0).equals("Aksiyon")
                && balanced.get(2).getGenres().get(0).equals("Aksiyon");
        assertFalse(threeActionInARow);

        // SHORT (<100 dk) modu kısa filmleri uzun aksiyonların önüne çıkarmalı
        List<Anime> shortList = rec.recommend(user.getTasteProfile(), pool, 2, com.animeswipe.recommender.MoodContext.SHORT);
        assertTrue(shortList.get(0).getDurationMinutes() <= 100);
    }

    @Test
    public void libraryEntryV2TracksEpisodeProgressAndAniListAiringFetcherParsesNextEpisode() {
        Anime anime = new Anime(300, "Solo Leveling", Arrays.asList("Aksiyon"), 8.6,
                "", "A-1", 12, 2024, "", "yt300", 0L, MediaType.ANIME);
        LibraryService lib = new LibraryService(inMemoryRepo(Arrays.asList(anime)));
        User user = new User("u-ep", "Tracker");
        lib.add(user, 300, WatchStatus.WATCHING);

        for (int i = 1; i <= 11; i++) {
            assertEquals(i, lib.incrementEpisode(user, 300));
            assertEquals(WatchStatus.WATCHING, user.getLibraryEntry(300).get().getStatus());
        }
        // 12/12 olunca otomatik COMPLETED durumuna geçmeli!
        assertEquals(12, lib.incrementEpisode(user, 300));
        assertEquals(WatchStatus.COMPLETED, user.getLibraryEntry(300).get().getStatus());
        assertEquals(100, user.getLibraryEntry(300).get().getProgressPercent());

        String airingJson = "{\"data\":{\"Media\":{\"title\":{\"english\":\"Solo Leveling\"},\"episodes\":12,\"nextAiringEpisode\":{\"episode\":8,\"airingAt\":1735689600}}}}";
        com.animeswipe.data.anilist.AniListAiringFetcher.AiringInfo info =
                com.animeswipe.data.anilist.AniListAiringFetcher.parseAiringInfo(300, airingJson);
        assertNotNull(info);
        assertEquals("Solo Leveling", info.getTitle());
        assertEquals(8, info.getNextEpisode());
        assertEquals(7, info.getLatestAiredEpisode());
    }

    @Test
    public void swipePartyEngineDetectsInstantMutualMatchAcrossPeers() throws Exception {
        // Bellek içi sahte taşıyıcı ile 2 cihazın canlı eşleşmesini doğrula
        final com.animeswipe.party.SwipePartyTransport.Callback[] hostCb = new com.animeswipe.party.SwipePartyTransport.Callback[1];
        final com.animeswipe.party.SwipePartyTransport.Callback[] guestCb = new com.animeswipe.party.SwipePartyTransport.Callback[1];

        com.animeswipe.party.SwipePartyTransport hostTransport = new com.animeswipe.party.SwipePartyTransport() {
            @Override public String startHost(Callback cb) { hostCb[0] = cb; return "127.0.0.1:50000"; }
            @Override public void connect(String h, int p, Callback cb) {}
            @Override public void send(com.animeswipe.party.SwipePartyMessage msg) {
                if (guestCb[0] != null) guestCb[0].onMessageReceived(msg);
            }
            @Override public void close() {}
        };
        com.animeswipe.party.SwipePartyTransport guestTransport = new com.animeswipe.party.SwipePartyTransport() {
            @Override public String startHost(Callback cb) { return ""; }
            @Override public void connect(String h, int p, Callback cb) { guestCb[0] = cb; }
            @Override public void send(com.animeswipe.party.SwipePartyMessage msg) {
                if (hostCb[0] != null) hostCb[0].onMessageReceived(msg);
            }
            @Override public void close() {}
        };

        com.animeswipe.party.SwipePartyEngine host = new com.animeswipe.party.SwipePartyEngine(hostTransport);
        com.animeswipe.party.SwipePartyEngine guest = new com.animeswipe.party.SwipePartyEngine(guestTransport);

        java.util.concurrent.atomic.AtomicInteger hostMatches = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger guestMatches = new java.util.concurrent.atomic.AtomicInteger();
        host.addListener(new com.animeswipe.party.SwipePartyEngine.Listener() {
            @Override public void onMutualMatch(Anime item, java.util.Set<String> voters) { hostMatches.incrementAndGet(); }
        });
        guest.addListener(new com.animeswipe.party.SwipePartyEngine.Listener() {
            @Override public void onMutualMatch(Anime item, java.util.Set<String> voters) { guestMatches.incrementAndGet(); }
        });

        Anime sharedFilm = new Anime(77, "Inception", Arrays.asList("Bilim Kurgu"), 8.8,
                "", "Nolan", 1, 2010, "", "yt77", 0L, MediaType.MOVIE);
        String code = host.startHostRoom("Ahmet", Arrays.asList(sharedFilm));
        guest.joinRoom("Ayşe", code);
        assertEquals(1, guest.getSharedDeck().size());

        // Host beğenir (henüz 1 oy -> eşleşme yok), ardından Guest beğenir -> her iki cihazda ANINDA eşleşme!
        host.recordLocalReaction(sharedFilm, Reaction.LIKE);
        assertEquals(0, hostMatches.get());
        guest.recordLocalReaction(sharedFilm, Reaction.LIKE);
        assertEquals(1, hostMatches.get());
        assertEquals(1, guestMatches.get());
    }

    @Test
    public void roomMigrationsAreExplicitAndCinemetaMapperExtractsImdbIdAndRuntime() {
        assertEquals(1, com.animeswipe.data.local.AppDatabase.MIGRATION_1_2.startVersion);
        assertEquals(2, com.animeswipe.data.local.AppDatabase.MIGRATION_1_2.endVersion);
        assertEquals(2, com.animeswipe.data.local.AppDatabase.MIGRATION_2_3.startVersion);
        assertEquals(3, com.animeswipe.data.local.AppDatabase.MIGRATION_2_3.endVersion);

        CinemetaDtos.MetaDto dto = new CinemetaDtos.MetaDto();
        dto.id = "tt1375666";
        dto.name = "Inception";
        dto.imdbRating = "8.8";
        dto.releaseInfo = "2010";
        dto.runtime = "148 min";
        dto.genres = Arrays.asList("Action", "Sci-Fi");
        Anime mapped = CinemetaMapper.toMediaItem(dto, MediaType.MOVIE, 100L);
        assertNotNull(mapped);
        assertEquals("tt1375666", mapped.getImdbId());
        assertEquals(148, mapped.getDurationMinutes());
    }

    @Test
    public void episodeCountResolverParsesCinemetaSeriesAndAniListCountsAndClampsProgress() {
        // 1) Cinemeta /meta/series JSON: özel sezon 0 hariç gerçek bölümleri saymalı
        String cinemetaMeta = "{\"meta\":{\"videos\":["
                + "{\"season\":0,\"episode\":1},"
                + "{\"season\":1,\"episode\":1},{\"season\":1,\"episode\":2},"
                + "{\"season\":2,\"episode\":1},{\"season\":2,\"episode\":2}"
                + "]}}";
        assertEquals(4, com.animeswipe.data.EpisodeCountResolver.parseCinemetaSeriesEpisodeCount(cinemetaMeta));

        // 2) AniList: sabit toplam bölüm ve devam eden anime (nextAiringEpisode - 1) ayrıştırması
        assertEquals(12, com.animeswipe.data.EpisodeCountResolver.parseAniListEpisodeCount(
                "{\"data\":{\"Media\":{\"episodes\":12,\"nextAiringEpisode\":null}}}"));
        assertEquals(7, com.animeswipe.data.EpisodeCountResolver.parseAniListEpisodeCount(
                "{\"data\":{\"Media\":{\"episodes\":null,\"nextAiringEpisode\":{\"episode\":8}}}}"));

        // 3) Önceden toplamı 0 iken 100'e fırlamış bir kayıt, API'den 12 gelince 12'ye kırpılmalı!
        Anime series = new Anime(1500123, "Mini Series", Arrays.asList("Dram"), 8.4,
                "", "HBO", 0, 2024, "", "yt1", 0L, MediaType.SERIES, "tt1234567", 50);
        LibraryService lib = new LibraryService(inMemoryRepo(Arrays.asList(series)));
        User user = new User("u-clamp", "ClampUser");
        lib.add(user, 1500123, WatchStatus.WATCHING);
        lib.setWatchedEpisodes(user, 1500123, 105);

        lib.syncTotalEpisodes(user, 1500123, 12);
        assertEquals(12, user.getLibraryEntry(1500123).get().getTotalEpisodes());
        assertEquals(12, user.getLibraryEntry(1500123).get().getWatchedEpisodes());
        assertEquals(100, user.getLibraryEntry(1500123).get().getProgressPercent());
        assertEquals(WatchStatus.COMPLETED, user.getLibraryEntry(1500123).get().getStatus());
    }

    @Test
    public void libraryServiceIncrementAndDecrementStrictlyClampBetweenZeroAndTotalEpisodes() {
        Anime anime = new Anime(310, "Twelve Ep Anime", Arrays.asList("Aksiyon"), 8.5,
                "", "MAPPA", 12, 2025, "", "yt310", 0L, MediaType.ANIME);
        LibraryService lib = new LibraryService(inMemoryRepo(Arrays.asList(anime)));
        User user = new User("u-bound", "BoundUser");
        lib.add(user, 310, WatchStatus.WATCHING);

        // 0'ın altına düşememeli
        assertEquals(0, lib.decrementEpisode(user, 310));

        // 15 kez +1 basılsa bile asla 12'yi aşmamalı!
        for (int i = 0; i < 15; i++) {
            lib.incrementEpisode(user, 310);
        }
        assertEquals(12, user.getLibraryEntry(310).get().getWatchedEpisodes());
        assertEquals(WatchStatus.COMPLETED, user.getLibraryEntry(310).get().getStatus());

        // -1 basılınca 11'e inmeli ve tekrar WATCHING durumuna dönmeli
        assertEquals(11, lib.decrementEpisode(user, 310));
        assertEquals(WatchStatus.WATCHING, user.getLibraryEntry(310).get().getStatus());
    }

    @Test
    public void coldStartCardsContainNoPurpleGradientsAndReelixBrandConstraintsHold() {
        com.animeswipe.onboarding.ColdStartGameEngine engine = new com.animeswipe.onboarding.ColdStartGameEngine();
        java.util.Set<Integer> bannedPurples = new java.util.HashSet<>(Arrays.asList(
                0xFF3E1F5C, 0xFF6B28A8, 0xFF4C35B0, 0xFF7C5CFF, 0xFF7C3AED));
        while (!engine.isFinished()) {
            com.animeswipe.onboarding.TasteDuel duel = engine.getCurrentDuel();
            assertFalse(bannedPurples.contains(duel.getLeft().getStartColor()));
            assertFalse(bannedPurples.contains(duel.getLeft().getEndColor()));
            assertFalse(bannedPurples.contains(duel.getRight().getStartColor()));
            assertFalse(bannedPurples.contains(duel.getRight().getEndColor()));
            engine.skip();
        }
    }

    @Test
    public void watchedEntriesFillProgressBarImmediatelyAndWatchingPromptSavesEpisode() {
        Anime anime12 = new Anime(320, "Chainsaw Man", Arrays.asList("Aksiyon"), 8.5,
                "", "MAPPA", 12, 2022, "", "yt320", 0L, MediaType.ANIME);
        Anime series0 = new Anime(1500321, "Breaking Bad", Arrays.asList("Suç", "Dram"), 9.5,
                "", "AMC", 0, 2008, "", "yt321", 0L, MediaType.SERIES, "tt0903747", 47);
        Anime movie = new Anime(1000322, "Interstellar", Arrays.asList("Bilim Kurgu"), 8.7,
                "", "Nolan", 1, 2014, "", "yt322", 0L, MediaType.MOVIE, "tt0816692", 169);

        LibraryService lib = new LibraryService(inMemoryRepo(Arrays.asList(anime12, series0, movie)));
        ReactionService reactionService = new ReactionService();
        reactionService.addListener(lib);
        User user = new User("u-fullbar", "FullBarUser");

        // 1) 12 bölümlük anime "İzledim" yapıldığında doğrudan 12/12 (%100) dolmalı
        reactionService.react(user, anime12, Reaction.WATCHED);
        com.animeswipe.model.LibraryEntry animeEntry = user.getLibraryEntry(320).orElseThrow();
        assertEquals(WatchStatus.COMPLETED, animeEntry.getStatus());
        assertEquals(12, animeEntry.getTotalEpisodes());
        assertEquals(12, animeEntry.getWatchedEpisodes());
        assertEquals(100, animeEntry.getProgressPercent());

        // 2) COMPLETED -> WATCHING geçişinde sayaç 12/12'de takılı kalmamalı (0'a iner);
        //    tekrar COMPLETED yapılınca anında 12/12 (%100) dolmalı
        lib.updateStatus(user, 320, WatchStatus.WATCHING);
        assertEquals(WatchStatus.WATCHING, animeEntry.getStatus());
        assertEquals(0, animeEntry.getWatchedEpisodes());
        lib.updateStatus(user, 320, WatchStatus.COMPLETED);
        assertEquals(WatchStatus.COMPLETED, animeEntry.getStatus());
        assertEquals(12, animeEntry.getWatchedEpisodes());
        assertEquals(100, animeEntry.getProgressPercent());

        // 3) Toplam bölümü henüz 0 olan dizi "İzledim" yapıldığında bar anında %100 göstermeli;
        //    API'den 62 bölümü gelince otomatik 62/62 (%100) olmalı
        reactionService.react(user, series0, Reaction.WATCHED);
        com.animeswipe.model.LibraryEntry seriesEntry = user.getLibraryEntry(1500321).orElseThrow();
        assertEquals(WatchStatus.COMPLETED, seriesEntry.getStatus());
        assertEquals(100, seriesEntry.getProgressPercent());
        lib.syncTotalEpisodes(user, 1500321, 62);
        assertEquals(62, seriesEntry.getTotalEpisodes());
        assertEquals(62, seriesEntry.getWatchedEpisodes());
        assertEquals(100, seriesEntry.getProgressPercent());

        // 4) "İzliyorum" bölüm sorma penceresi: 4. bölüm -> 4/12 (%33), 20. bölüm -> 12/12 + COMPLETED
        com.animeswipe.model.LibraryEntry watching4 = lib.upsertWatchingWithEpisode(user, anime12, 4, 12);
        assertEquals(WatchStatus.WATCHING, watching4.getStatus());
        assertEquals(4, watching4.getWatchedEpisodes());
        assertEquals(12, watching4.getTotalEpisodes());
        assertEquals(33, watching4.getProgressPercent());

        com.animeswipe.model.LibraryEntry watchingOverflow = lib.upsertWatchingWithEpisode(user, anime12, 20, 12);
        assertEquals(WatchStatus.COMPLETED, watchingOverflow.getStatus());
        assertEquals(12, watchingOverflow.getWatchedEpisodes());
        assertEquals(100, watchingOverflow.getProgressPercent());

        // 5) Filmler için bölüm sayacı asla doldurulmamalı (total=0, watched=0)
        reactionService.react(user, movie, Reaction.WATCHED);
        com.animeswipe.model.LibraryEntry movieEntry = user.getLibraryEntry(1000322).orElseThrow();
        assertEquals(WatchStatus.COMPLETED, movieEntry.getStatus());
        assertEquals(0, movieEntry.getTotalEpisodes());
        assertEquals(0, movieEntry.getWatchedEpisodes());
    }

    @Test
    public void canonicalRootSelectionPrefersSeasonOneOverSequelsAndFiltersSequelTitles() {
        // 1) Devam sezonu başlık tespiti: 2./3./Final sezonlar yakalanmalı, 1. sezonlar korunmalı
        assertTrue(TitleNormalizer.isSequelSeason("Shingeki no Kyojin Season 3 Part 2"));
        assertTrue(TitleNormalizer.isSequelSeason("Shingeki no Kyojin: The Final Season"));
        assertTrue(TitleNormalizer.isSequelSeason("Shingeki no Kyojin 3. Sezon"));
        assertTrue(TitleNormalizer.isSequelSeason("Sousou no Frieren 2nd Season"));
        assertTrue(TitleNormalizer.isSequelSeason("Mob Psycho 100 III"));
        assertTrue(TitleNormalizer.isSequelSeason("Gintama: THE FINAL"));

        assertFalse(TitleNormalizer.isSequelSeason("Shingeki no Kyojin"));
        assertFalse(TitleNormalizer.isSequelSeason("Sousou no Frieren"));
        assertFalse(TitleNormalizer.isSequelSeason("Mob Psycho 100"));
        assertFalse(TitleNormalizer.isSequelSeason("86"));
        assertFalse(TitleNormalizer.isSequelSeason("Blade Runner 2099"));

        // 2) AniList PREQUEL ilişkisi: yalnızca OVA ön-bölümü olan 1. sezon elenmemeli, TV ön-sezonu olan 2. sezon elenmeli
        com.animeswipe.data.anilist.AniListDtos.Media aotS1 = new com.animeswipe.data.anilist.AniListDtos.Media();
        com.animeswipe.data.anilist.AniListDtos.RelationEdge ovaEdge = new com.animeswipe.data.anilist.AniListDtos.RelationEdge();
        ovaEdge.relationType = "PREQUEL";
        ovaEdge.node = new com.animeswipe.data.anilist.AniListDtos.RelationNode();
        ovaEdge.node.type = "ANIME";
        ovaEdge.node.format = "OVA";
        aotS1.relations = new com.animeswipe.data.anilist.AniListDtos.RelationConnection();
        aotS1.relations.edges = java.util.Collections.singletonList(ovaEdge);
        assertFalse(com.animeswipe.data.anilist.AniListMapper.hasTvAnimePrequel(aotS1));

        com.animeswipe.data.anilist.AniListDtos.Media aotS2 = new com.animeswipe.data.anilist.AniListDtos.Media();
        com.animeswipe.data.anilist.AniListDtos.RelationEdge tvEdge = new com.animeswipe.data.anilist.AniListDtos.RelationEdge();
        tvEdge.relationType = "PREQUEL";
        tvEdge.node = new com.animeswipe.data.anilist.AniListDtos.RelationNode();
        tvEdge.node.type = "ANIME";
        tvEdge.node.format = "TV";
        aotS2.relations = new com.animeswipe.data.anilist.AniListDtos.RelationConnection();
        aotS2.relations.edges = java.util.Collections.singletonList(tvEdge);
        assertTrue(com.animeswipe.data.anilist.AniListMapper.hasTvAnimePrequel(aotS2));

        // 3) Öneri motorları yüksek puanlı 3. sezon yerine 1. sezon kök yapımı seçmeli!
        Anime s1 = new Anime(16498, "Shingeki no Kyojin", Arrays.asList("Aksiyon", "Dram"),
                8.4, "", "Wit Studio", 25, 2013, "", "yt1", 0L, MediaType.ANIME);
        Anime s3 = new Anime(104578, "Shingeki no Kyojin Season 3 Part 2", Arrays.asList("Aksiyon", "Dram"),
                9.1, "", "Wit Studio", 10, 2019, "", "yt3", 0L, MediaType.ANIME);

        User u = new User("u-root", "RootUser");
        u.getTasteProfile().addRawGenreWeight("Aksiyon", 5.0);
        List<Anime> gwRec = new GenreWeightRecommender(new Random(1))
                .recommend(u.getTasteProfile(), Arrays.asList(s3, s1), 5);
        assertEquals(1, gwRec.size());
        assertEquals(16498, gwRec.get(0).getId());

        List<Anime> popRec = new PopularityRecommender()
                .recommend(u.getTasteProfile(), Arrays.asList(s3, s1), 5);
        assertEquals(1, popRec.size());
        assertEquals(16498, popRec.get(0).getId());
    }

    @Test
    public void releaseScheduleResolverParsesUpcomingSequelSeasonsAndCinemetaSeriesDates() {
        // 1) AniList: gelecek devam sezonu (NOT_YET_RELEASED)
        String sequelJson = "{\"data\":{\"Media\":{\"status\":\"FINISHED\",\"relations\":{\"edges\":["
                + "{\"relationType\":\"SEQUEL\",\"node\":{\"id\":200,\"type\":\"ANIME\",\"format\":\"TV\","
                + "\"status\":\"NOT_YET_RELEASED\",\"title\":{\"romaji\":\"Sousou no Frieren 2nd Season\"},"
                + "\"startDate\":{\"year\":2026,\"month\":10,\"day\":null}}}"
                + "]}}}}";
        com.animeswipe.data.ReleaseScheduleResolver.SeasonScheduleInfo seqInfo =
                com.animeswipe.data.ReleaseScheduleResolver.parseAniListSchedule(sequelJson, 1700000000L);
        assertEquals(com.animeswipe.data.ReleaseScheduleResolver.State.UPCOMING_SEASON, seqInfo.getState());
        assertTrue(seqInfo.getBadgeText().contains("Ekim 2026"));
        assertTrue(seqInfo.shouldShowOnCard());

        // 2) AniList: şu an yayında olan bölüm (nextAiringEpisode)
        String airingJson = "{\"data\":{\"Media\":{\"status\":\"RELEASING\","
                + "\"nextAiringEpisode\":{\"episode\":10,\"airingAt\":1791000000},\"relations\":{\"edges\":[]}}}}";
        com.animeswipe.data.ReleaseScheduleResolver.SeasonScheduleInfo airingInfo =
                com.animeswipe.data.ReleaseScheduleResolver.parseAniListSchedule(airingJson, 1700000000L);
        assertEquals(com.animeswipe.data.ReleaseScheduleResolver.State.AIRING_NOW, airingInfo.getState());
        assertTrue(airingInfo.getBadgeText().contains("10. Blm"));

        // 3) Cinemeta: gelecek 3. sezon 1. bölüm tarihi
        String seriesFutureJson = "{\"meta\":{\"status\":\"Continuing\",\"releaseInfo\":\"2022–\",\"videos\":["
                + "{\"season\":2,\"episode\":8,\"released\":\"2024-08-04T05:00:00.000Z\"},"
                + "{\"season\":3,\"episode\":1,\"released\":\"2027-07-13T05:00:00.000Z\"}"
                + "]}}";
        long nowMs = 1767225600000L; // 2026-01-01 UTC
        com.animeswipe.data.ReleaseScheduleResolver.SeasonScheduleInfo sFuture =
                com.animeswipe.data.ReleaseScheduleResolver.parseCinemetaSeriesSchedule(seriesFutureJson, nowMs);
        assertEquals(com.animeswipe.data.ReleaseScheduleResolver.State.UPCOMING_SEASON, sFuture.getState());
        assertTrue(sFuture.getBadgeText().contains("3. Sezon"));
        assertTrue(sFuture.getBadgeText().contains("Temmuz 2027"));

        // 4) Cinemeta: gelecek bölümü henüz duyurulmamış devam eden dizi
        String seriesContJson = "{\"meta\":{\"status\":\"Continuing\",\"releaseInfo\":\"2023–\",\"videos\":["
                + "{\"season\":1,\"episode\":1,\"released\":\"2023-01-15T05:00:00.000Z\"}"
                + "]}}";
        com.animeswipe.data.ReleaseScheduleResolver.SeasonScheduleInfo sCont =
                com.animeswipe.data.ReleaseScheduleResolver.parseCinemetaSeriesSchedule(seriesContJson, nowMs);
        assertEquals(com.animeswipe.data.ReleaseScheduleResolver.State.CONTINUING, sCont.getState());
    }

    @Test
    public void newReleasesRepositoryParsesAniListNewSeasonsAndCinemetaNewMoviesSeries() {
        String aniJson = "{\"data\":{\"Page\":{\"media\":["
                + "{\"id\":195604,\"title\":{\"romaji\":\"Black Clover 2nd Season\"},\"genres\":[\"Action\"],"
                + "\"averageScore\":84,\"seasonYear\":2026,\"status\":\"RELEASING\",\"format\":\"TV\","
                + "\"startDate\":{\"year\":2026,\"month\":10,\"day\":3},\"nextAiringEpisode\":{\"episode\":10,\"airingAt\":1791000000},"
                + "\"relations\":{\"edges\":[{\"relationType\":\"PREQUEL\",\"node\":{\"id\":97940,\"type\":\"ANIME\",\"format\":\"TV\"}}]}},"
                + "{\"id\":205909,\"title\":{\"romaji\":\"Hotaru no Yomeiri\"},\"genres\":[\"Romance\"],"
                + "\"averageScore\":81,\"seasonYear\":2026,\"status\":\"RELEASING\",\"format\":\"TV\","
                + "\"startDate\":{\"year\":2026,\"month\":10,\"day\":9},\"relations\":{\"edges\":[]}}"
                + "]}}}";
        List<com.animeswipe.data.NewReleasesRepository.ReleaseItem> aniItems =
                com.animeswipe.data.NewReleasesRepository.parseAniListReleases(aniJson, false, 2026);
        assertEquals(2, aniItems.size());
        assertEquals(com.animeswipe.data.NewReleasesRepository.ReleaseCategory.NEW_SEASON, aniItems.get(0).getCategory());
        assertEquals(com.animeswipe.data.NewReleasesRepository.ReleaseCategory.AIRING_NOW, aniItems.get(1).getCategory());

        String cineSeriesJson = "{\"metas\":["
                + "{\"id\":\"tt18224594\",\"name\":\"Blade Runner 2099\",\"releaseInfo\":\"2026–\",\"genres\":[\"Sci-Fi\"]},"
                + "{\"id\":\"tt99999999\",\"name\":\"Animated Cartoon\",\"releaseInfo\":\"2026–\",\"genres\":[\"Animation\",\"Comedy\"]}"
                + "]}";
        List<com.animeswipe.data.NewReleasesRepository.ReleaseItem> seriesItems =
                com.animeswipe.data.NewReleasesRepository.parseCinemetaReleases(cineSeriesJson, MediaType.SERIES, 2026);
        assertEquals(1, seriesItems.size());
        assertEquals("Blade Runner 2099", seriesItems.get(0).getAnime().getTitle());
        assertEquals(com.animeswipe.data.NewReleasesRepository.ReleaseCategory.AIRING_NOW, seriesItems.get(0).getCategory());
    }
}

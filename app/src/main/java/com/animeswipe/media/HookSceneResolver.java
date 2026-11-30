package com.animeswipe.media;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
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
 * YouTube fragmanlarının en can alıcı kanca sahnesini otomatik tespit eder:
 * <ol>
 *   <li><b>YouTube İzleyici Isı Haritası (Most Replayed):</b> Milyonlarca izleyicinin fragmanda
 *       en çok tekrar izlediği zirve anı bulur ve 4 saniye öncesinden 26 saniyelik kanca penceresi çıkarır.</li>
 *   <li><b>Akıllı Algoritmik Pencere:</b> Yeni/ısı haritasız fragmanlarda açılış stüdyo logolarını
 *       otomatik atlayıp fragmanın doruk bölümünden (%35–%42) başlatır.</li>
 * </ol>
 */
public class HookSceneResolver {
    public static final float HOOK_WINDOW_SECONDS = 26f;
    public static final float LEAD_IN_SECONDS = 4f;
    public static final float INITIAL_ESTIMATE_START_SEC = 20f;

    private static final int MAX_CACHE_ENTRIES = 150;
    private static final Pattern HEATMAP_PATTERN = Pattern.compile(
            "\"startMillis\":\"(\\d+)\",\"durationMillis\":\"(\\d+)\",\"intensityScoreNormalized\":([0-9.]+)");

    private final OkHttpClient client;
    private final Map<String, HookScene> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, HookScene>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, HookScene> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });
    private final Map<String, java.util.List<HookCallback>> inFlightCallbacks = new ConcurrentHashMap<>();

    public HookSceneResolver() {
        this(new OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build());
    }

    public HookSceneResolver(OkHttpClient client) {
        this.client = client;
    }

    /** Önbellekte çözülmüş kanca sahnesi varsa hemen döndürür; yoksa null. */
    public HookScene getCached(String youtubeId) {
        return youtubeId == null ? null : cache.get(youtubeId);
    }

    /** Arka planda bir videonun YouTube ısı haritasını önceden çözer; tüm bekleyen callback'leri bilgilendirir. */
    public void preloadAsync(String youtubeId, ExecutorService executor, HookCallback callback) {
        if (youtubeId == null || youtubeId.trim().isEmpty()) {
            return;
        }
        String id = youtubeId.trim();
        HookScene existing = cache.get(id);
        if (existing != null) {
            if (callback != null) callback.onResolved(id, existing);
            return;
        }
        boolean shouldLaunch = false;
        synchronized (inFlightCallbacks) {
            HookScene doubleCheck = cache.get(id);
            if (doubleCheck != null) {
                if (callback != null) callback.onResolved(id, doubleCheck);
                return;
            }
            java.util.List<HookCallback> waiters = inFlightCallbacks.get(id);
            if (waiters == null) {
                waiters = new java.util.ArrayList<>();
                inFlightCallbacks.put(id, waiters);
                shouldLaunch = true;
            }
            if (callback != null) {
                waiters.add(callback);
            }
        }
        if (!shouldLaunch) {
            return;
        }
        executor.execute(() -> {
            HookScene resolved = null;
            try {
                resolved = fetchFromYoutubeHeatmap(id);
                if (resolved != null) {
                    cache.put(id, resolved);
                }
            } finally {
                java.util.List<HookCallback> waiters;
                synchronized (inFlightCallbacks) {
                    waiters = inFlightCallbacks.remove(id);
                }
                if (resolved != null && waiters != null) {
                    for (HookCallback cb : waiters) {
                        cb.onResolved(id, resolved);
                    }
                }
            }
        });
    }

    /**
     * Isı haritası yoksa video süresine göre açılış logolarını atlayan akıllı kanca penceresi üretir.
     */
    public static HookScene fallbackForDuration(float durationSec) {
        if (durationSec <= 0f) {
            return new HookScene(INITIAL_ESTIMATE_START_SEC,
                    INITIAL_ESTIMATE_START_SEC + HOOK_WINDOW_SECONDS,
                    HookScene.Source.SMART_OFFSET);
        }
        if (durationSec <= 30f) {
            float start = Math.min(3f, durationSec * 0.15f);
            return new HookScene(start, Math.max(start + 8f, durationSec - 1f), HookScene.Source.SMART_OFFSET);
        }
        if (durationSec <= 75f) {
            float start = Math.round(durationSec * 0.30f);
            float end = Math.min(durationSec - 3f, start + HOOK_WINDOW_SECONDS);
            return new HookScene(start, end, HookScene.Source.SMART_OFFSET);
        }
        float start = Math.round(durationSec * 0.40f);
        float end = Math.min(durationSec - 5f, start + HOOK_WINDOW_SECONDS);
        return new HookScene(start, end, HookScene.Source.SMART_OFFSET);
    }

    private HookScene fetchFromYoutubeHeatmap(String youtubeId) {
        Request request = new Request.Builder()
                .url("https://www.youtube.com/watch?v=" + youtubeId)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            return parseHeatmapHtml(response.body().string());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * YouTube sayfa HTML'indeki "Most Replayed" ısı haritası işaretlerinden en yüksek ilgi gören
     * doruk saniyesini (ilk %10 logo ve son %12 jenerik hariç) çıkarır.
     */
    public static HookScene parseHeatmapHtml(String html) {
        if (html == null || html.isEmpty()) {
            return null;
        }
        Matcher matcher = HEATMAP_PATTERN.matcher(html);
        long maxEndMs = 0L;
        int count = 0;

        // Önce toplam süreyi öğrenmek için işaretleri topla
        long[] starts = new long[200];
        double[] scores = new double[200];
        while (matcher.find() && count < starts.length) {
            long startMs = Long.parseLong(matcher.group(1));
            long durMs = Long.parseLong(matcher.group(2));
            double score = Double.parseDouble(matcher.group(3));
            starts[count] = startMs;
            scores[count] = score;
            maxEndMs = Math.max(maxEndMs, startMs + durMs);
            count++;
        }
        if (count == 0 || maxEndMs < 15_000L) {
            return null;
        }

        long minWindowMs = (long) (maxEndMs * 0.12);
        long maxWindowMs = (long) (maxEndMs * 0.85);
        double bestScore = -1.0;
        long bestStartMs = -1L;

        for (int i = 0; i < count; i++) {
            if (starts[i] >= minWindowMs && starts[i] <= maxWindowMs && scores[i] > bestScore) {
                bestScore = scores[i];
                bestStartMs = starts[i];
            }
        }
        if (bestStartMs < 0L) {
            // Fallback: tüm aralıktaki en yüksek tepeyi al
            for (int i = 0; i < count; i++) {
                if (scores[i] > bestScore) {
                    bestScore = scores[i];
                    bestStartMs = starts[i];
                }
            }
        }

        float totalSec = maxEndMs / 1000f;
        float peakSec = bestStartMs / 1000f;
        float hookStart = Math.max(4f, peakSec - LEAD_IN_SECONDS);
        float hookEnd = Math.min(totalSec - 2f, hookStart + HOOK_WINDOW_SECONDS);
        if (hookEnd - hookStart < 10f) {
            hookStart = Math.max(0f, hookEnd - 15f);
        }
        return new HookScene(hookStart, hookEnd, HookScene.Source.HEATMAP);
    }

    public interface HookCallback {
        void onResolved(String youtubeId, HookScene hookScene);
    }
}

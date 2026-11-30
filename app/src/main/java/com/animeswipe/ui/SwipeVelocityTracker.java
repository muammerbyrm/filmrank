package com.animeswipe.ui;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Kullanıcının kart kaydırma hızını ölçerek bellekte önden tamponlanacak video sayısını
 * dinamik olarak 3 ile 7 arasında ayarlar:
 * <ul>
 *   <li>Normal gezinti (&ge; 5.5 sn/kart) → <b>3</b> video</li>
 *   <li>Orta hız (3.5–5.5 sn/kart) → <b>4</b> video</li>
 *   <li>Hızlı (2.2–3.5 sn/kart) → <b>5</b> video</li>
 *   <li>Çok hızlı (1.3–2.2 sn/kart) → <b>6</b> video</li>
 *   <li>Seri kaydırma (&lt; 1.3 sn/kart) → <b>7</b> video</li>
 * </ul>
 */
public class SwipeVelocityTracker {
    public static final int MIN_PRELOAD_AHEAD = 3;
    public static final int MAX_PRELOAD_AHEAD = 7;
    public static final int NORMAL_PRELOAD_AHEAD = MIN_PRELOAD_AHEAD;
    private static final int SAMPLE_WINDOW = 5;

    private final Deque<Long> intervalsMs = new ArrayDeque<>();
    private long lastSwipeTimestampMs = -1L;

    public void recordSwipe(long nowMs) {
        if (lastSwipeTimestampMs >= 0 && nowMs > lastSwipeTimestampMs) {
            long delta = nowMs - lastSwipeTimestampMs;
            if (delta < 30_000L) {
                intervalsMs.addLast(delta);
                while (intervalsMs.size() > SAMPLE_WINDOW) {
                    intervalsMs.removeFirst();
                }
            }
        }
        lastSwipeTimestampMs = nowMs;
    }

    public int recommendedPreloadAhead() {
        if (intervalsMs.size() < 2) {
            return MIN_PRELOAD_AHEAD;
        }
        long sum = 0L;
        for (long interval : intervalsMs) {
            sum += interval;
        }
        long avgMs = sum / intervalsMs.size();
        if (avgMs < 1300L) return 7;
        if (avgMs < 2200L) return 6;
        if (avgMs < 3500L) return 5;
        if (avgMs < 5500L) return 4;
        return 3;
    }

    public boolean isFastSwiping() {
        return recommendedPreloadAhead() >= 5;
    }
}

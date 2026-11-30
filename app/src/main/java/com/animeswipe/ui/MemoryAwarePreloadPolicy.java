package com.animeswipe.ui;

import android.app.ActivityManager;
import android.content.Context;

/**
 * Cihazın RAM sınıfına ve anlık bellek baskısı durumuna göre ViewPager2 + YouTube WebView
 * ön-tampon (pre-buffer) sınırını dinamik olarak kısıtlar.
 */
public final class MemoryAwarePreloadPolicy {
    private static final int LOW_MEMORY_THRESHOLD_MB = 192;
    private static final int MID_MEMORY_THRESHOLD_MB = 384;
    private static final int DEFAULT_FALLBACK_MEMORY_MB = 256;

    private MemoryAwarePreloadPolicy() {
    }

    /**
     * Donanım belleği ve bellek baskısına göre izin verilen maksimum ön-tampon video sayısını hesaplar.
     */
    public static int computeMaxPreload(boolean isLowRamDevice, int memoryClassMb, boolean underMemoryPressure) {
        if (isLowRamDevice || memoryClassMb <= LOW_MEMORY_THRESHOLD_MB || underMemoryPressure) {
            return SwipeVelocityTracker.MIN_PRELOAD_AHEAD;
        }
        if (memoryClassMb <= MID_MEMORY_THRESHOLD_MB) {
            return 5;
        }
        return SwipeVelocityTracker.MAX_PRELOAD_AHEAD;
    }

    /** İstenen ön-tampon sayısını cihazın bellek tavanı ile sınırlandırır. */
    public static int clampForDevice(Context context, int requestedAhead, boolean underMemoryPressure) {
        boolean lowRam = false;
        int memoryClassMb = DEFAULT_FALLBACK_MEMORY_MB;
        if (context != null) {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                lowRam = am.isLowRamDevice();
                int reported = am.getMemoryClass();
                if (reported > 0) {
                    memoryClassMb = reported;
                }
            }
        }
        int maxAllowed = computeMaxPreload(lowRam, memoryClassMb, underMemoryPressure);
        return Math.max(SwipeVelocityTracker.MIN_PRELOAD_AHEAD, Math.min(maxAllowed, requestedAhead));
    }
}

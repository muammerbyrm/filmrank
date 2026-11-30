package com.animeswipe.media;

import java.util.Locale;

/**
 * Bir fragmanın en can alıcı "kanca" sahnesini (başlangıç ve bitiş saniyesi) temsil eder.
 */
public final class HookScene {
    public enum Source {
        HEATMAP,      // YouTube "Most Replayed" izleyici ısı haritası zirvesi
        SMART_OFFSET  // Süre tabanlı algoritmik doruk penceresi (stüdyo logolarını atlar)
    }

    private final float startSec;
    private final float endSec;
    private final Source source;

    public HookScene(float startSec, float endSec, Source source) {
        this.startSec = Math.max(0f, startSec);
        this.endSec = Math.max(this.startSec + 8f, endSec);
        this.source = source == null ? Source.SMART_OFFSET : source;
    }

    public float getStartSec() {
        return startSec;
    }

    public float getEndSec() {
        return endSec;
    }

    public float getWindowDuration() {
        return Math.max(1f, endSec - startSec);
    }

    public Source getSource() {
        return source;
    }

    public String formatStartTime() {
        int total = Math.round(startSec);
        int mins = total / 60;
        int secs = total % 60;
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }
}

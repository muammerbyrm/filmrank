package com.animeswipe.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.databinding.ItemAnimeCardBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.streaming.DeepLinkLauncher;
import com.animeswipe.streaming.StreamingAvailability;
import com.animeswipe.streaming.StreamingOffer;
import com.animeswipe.streaming.TurkeyPlatform;

import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;

/**
 * Kart üzerindeki tür haplarını (pill) ve canlı Türkiye dijital platform / deep link
 * rozetlerini bağlayan yardımcı sınıf.
 */
public final class PlatformChipsBinder {
    private final AnimeSwipeApp app;
    private final Handler mainHandler;

    public PlatformChipsBinder(AnimeSwipeApp app, Handler mainHandler) {
        this.app = app;
        this.mainHandler = mainHandler;
    }

    public void populateGenreChips(LinearLayout container, List<String> genres) {
        container.removeAllViews();
        Context ctx = container.getContext();
        int padH = dpToPx(ctx, 11);
        int padV = dpToPx(ctx, 4);
        int marginEnd = dpToPx(ctx, 6);

        for (String genre : genres) {
            TextView chip = new TextView(ctx);
            chip.setText(genre);
            chip.setTextColor(Color.WHITE);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            chip.setBackgroundResource(R.drawable.bg_genre_chip);
            chip.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(marginEnd);
            chip.setLayoutParams(params);
            container.addView(chip);
        }
    }

    public void bindTurkeyPlatformChips(ItemAnimeCardBinding binding, Anime anime,
                                        IntSupplier boundAnimeIdSupplier) {
        binding.platformChipsContainer.removeAllViews();
        binding.platformChipsScroll.setVisibility(View.GONE);
        StreamingAvailability cached = app.getTurkeyStreamingResolver().getCached(anime.getId());
        if (cached != null) {
            renderPlatformChips(binding, anime, cached);
            return;
        }
        final int targetId = anime.getId();
        app.getTurkeyStreamingResolver().resolveAsync(anime, app.getIoExecutor(), (itemId, availability) ->
                mainHandler.post(() -> {
                    if (boundAnimeIdSupplier.getAsInt() == targetId) {
                        renderPlatformChips(binding, anime, availability);
                    }
                }));
    }

    private void renderPlatformChips(ItemAnimeCardBinding binding, Anime anime,
                                     StreamingAvailability availability) {
        binding.platformChipsContainer.removeAllViews();
        if (availability == null || availability.isEmpty()) {
            binding.platformChipsScroll.setVisibility(View.GONE);
            return;
        }
        Set<TurkeyPlatform> subscribed = app.getSubscribedPlatforms();
        List<StreamingOffer> offers = availability.getOffersPrioritizedFor(subscribed);
        Context ctx = binding.platformChipsContainer.getContext();
        int padH = dpToPx(ctx, 10);
        int padV = dpToPx(ctx, 4);
        int marginEnd = dpToPx(ctx, 6);
        int radius = dpToPx(ctx, 14);

        int shown = 0;
        for (StreamingOffer offer : offers) {
            if (shown >= 4) break;
            boolean isSub = subscribed.contains(offer.getPlatform());
            TextView pill = new TextView(ctx);
            pill.setText(offer.formatCompactChip(isSub));
            pill.setTextColor(Color.WHITE);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            pill.setTypeface(null, Typeface.BOLD);
            pill.setPadding(padH, padV, padH, padV);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(radius);
            int brand = offer.getPlatform().getBrandColor();
            int fillAlpha = isSub ? 0xEE000000 : 0xB8000000;
            bg.setColor((brand & 0x00FFFFFF) | fillAlpha);
            if (isSub) {
                bg.setStroke(dpToPx(ctx, 1), Color.WHITE);
            }
            pill.setBackground(bg);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(marginEnd);
            pill.setLayoutParams(params);
            pill.setClickable(true);
            pill.setFocusable(true);
            pill.setOnClickListener(v -> DeepLinkLauncher.open(v.getContext(), offer, anime.getTitle()));
            binding.platformChipsContainer.addView(pill);
            shown++;
        }

        if (availability.hasTurkishAudio() || availability.hasTurkishSubtitle()) {
            TextView langPill = new TextView(ctx);
            String text = availability.hasTurkishAudio() && availability.hasTurkishSubtitle()
                    ? "🎙 TR Ses · 💬 Altyazı"
                    : (availability.hasTurkishAudio() ? "🎙 TR Dublaj" : "💬 TR Altyazı");
            langPill.setText(text);
            langPill.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber));
            langPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            langPill.setTypeface(null, Typeface.BOLD);
            langPill.setBackgroundResource(R.drawable.bg_glass_pill);
            langPill.setPadding(padH, padV, padH, padV);
            binding.platformChipsContainer.addView(langPill);
        }
        binding.platformChipsScroll.setVisibility(View.VISIBLE);
    }

    private static int dpToPx(Context ctx, int dp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }
}

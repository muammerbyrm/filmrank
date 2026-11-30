package com.animeswipe.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.databinding.ItemAnimeCardBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.WatchStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Sağ dikey aksiyon butonlarının (Beğen / Beğenme / İzlenecek / İzliyorum / İzledim)
 * durum senkronizasyonunu, outline -> filled dönüşümünü ve yaylanma animasyonlarını yönetir.
 */
public class ActionBarController {
    private final AnimeSwipeApp app;
    private final Map<Integer, Reaction> selectedSentimentById = new HashMap<>();
    private final Map<Integer, WatchStatus> selectedStatusById = new HashMap<>();

    public ActionBarController(AnimeSwipeApp app) {
        this.app = app;
    }

    public void clearSessionState() {
        selectedSentimentById.clear();
        selectedStatusById.clear();
    }

    public void bind(ItemAnimeCardBinding binding, Anime anime, RecyclerView.ViewHolder holder,
                     FeedAdapter.CardListener listener) {
        int animeId = anime.getId();
        hydrateFromLibrary(animeId);
        renderState(binding, animeId);

        binding.btnLike.setOnClickListener(v -> handleSentimentTap(
                binding, anime, Reaction.LIKE, binding.ivLikeIcon, holder, listener));
        binding.btnDislike.setOnClickListener(v -> handleSentimentTap(
                binding, anime, Reaction.DISLIKE, binding.ivDislikeIcon, holder, listener));
        binding.btnPlanToWatch.setOnClickListener(v -> handleLibraryStatusTap(
                binding, anime, Reaction.ADD_TO_LIBRARY, WatchStatus.PLAN_TO_WATCH,
                binding.ivPlanIcon, holder, listener));
        binding.btnWatching.setOnClickListener(v -> handleLibraryStatusTap(
                binding, anime, Reaction.WATCHING, WatchStatus.WATCHING,
                binding.ivWatchingIcon, holder, listener));
        binding.btnWatched.setOnClickListener(v -> handleLibraryStatusTap(
                binding, anime, Reaction.WATCHED, WatchStatus.COMPLETED,
                binding.ivWatchedIcon, holder, listener));
    }

    private void hydrateFromLibrary(int animeId) {
        if (!selectedStatusById.containsKey(animeId)) {
            Optional<LibraryEntry> existing = app.getCurrentUser().getLibraryEntry(animeId);
            if (existing.isPresent()) {
                selectedStatusById.put(animeId, existing.get().getStatus());
            }
        }
        if (!selectedSentimentById.containsKey(animeId)) {
            Reaction savedSentiment = app.getCurrentUser().getTasteProfile().getSentiment(animeId);
            if (savedSentiment != null) {
                selectedSentimentById.put(animeId, savedSentiment);
            }
        }
    }

    private void handleSentimentTap(ItemAnimeCardBinding binding, Anime anime, Reaction reaction,
                                    View iconView, RecyclerView.ViewHolder holder,
                                    FeedAdapter.CardListener listener) {
        int id = anime.getId();
        int pos = holder.getBindingAdapterPosition();
        Reaction previous = selectedSentimentById.get(id);
        if (previous == reaction) {
            selectedSentimentById.remove(id);
            renderState(binding, id);
            animateButtonPop(iconView);
            listener.onUndoReaction(anime, reaction, pos);
            return;
        }
        if (previous != null) {
            listener.onUndoReaction(anime, previous, pos);
        }
        selectedSentimentById.put(id, reaction);
        renderState(binding, id);
        animateButtonPop(iconView);
        listener.onReaction(anime, reaction, pos);
    }

    private void handleLibraryStatusTap(ItemAnimeCardBinding binding, Anime anime, Reaction reaction,
                                        WatchStatus status, View iconView,
                                        RecyclerView.ViewHolder holder, FeedAdapter.CardListener listener) {
        int id = anime.getId();
        int pos = holder.getBindingAdapterPosition();
        WatchStatus previous = selectedStatusById.get(id);
        if (previous == status) {
            selectedStatusById.remove(id);
            renderState(binding, id);
            animateButtonPop(iconView);
            listener.onUndoReaction(anime, reaction, pos);
            return;
        }
        if (previous != null) {
            Reaction prevReaction = reactionForWatchStatus(previous);
            if (prevReaction != null) {
                listener.onUndoReaction(anime, prevReaction, pos);
            }
        }
        selectedStatusById.put(id, status);
        renderState(binding, id);
        animateButtonPop(iconView);
        listener.onReaction(anime, reaction, pos);
    }

    private static Reaction reactionForWatchStatus(WatchStatus status) {
        if (status == WatchStatus.PLAN_TO_WATCH) return Reaction.ADD_TO_LIBRARY;
        if (status == WatchStatus.WATCHING) return Reaction.WATCHING;
        if (status == WatchStatus.COMPLETED) return Reaction.WATCHED;
        return null;
    }

    private void renderState(ItemAnimeCardBinding binding, int animeId) {
        Context ctx = binding.getRoot().getContext();
        Reaction sentiment = selectedSentimentById.get(animeId);
        WatchStatus status = selectedStatusById.get(animeId);

        styleActionButton(binding.ivLikeIcon, binding.tvLikeLabel,
                sentiment == Reaction.LIKE, R.drawable.ic_heart, R.drawable.ic_heart_outline,
                ContextCompat.getColor(ctx, R.color.accent_pink));
        styleActionButton(binding.ivDislikeIcon, binding.tvDislikeLabel,
                sentiment == Reaction.DISLIKE, R.drawable.ic_thumb_down, R.drawable.ic_thumb_down_outline,
                ContextCompat.getColor(ctx, R.color.accent_red));
        styleActionButton(binding.ivPlanIcon, binding.tvPlanLabel,
                status == WatchStatus.PLAN_TO_WATCH, R.drawable.ic_bookmark, R.drawable.ic_bookmark_outline,
                ContextCompat.getColor(ctx, R.color.accent_amber));
        styleActionButton(binding.ivWatchingIcon, binding.tvWatchingLabel,
                status == WatchStatus.WATCHING, R.drawable.ic_watching, R.drawable.ic_watching_outline,
                ContextCompat.getColor(ctx, R.color.accent_cyan));
        styleActionButton(binding.ivWatchedIcon, binding.tvWatchedLabel,
                status == WatchStatus.COMPLETED, R.drawable.ic_check_circle, R.drawable.ic_check_circle_outline,
                ContextCompat.getColor(ctx, R.color.accent_green));
    }

    private static void styleActionButton(ImageView icon, TextView label, boolean active,
                                          int filledRes, int outlineRes, int activeColor) {
        if (active) {
            icon.setImageResource(filledRes);
            icon.setColorFilter(activeColor);
            label.setTextColor(activeColor);
        } else {
            icon.setImageResource(outlineRes);
            icon.clearColorFilter();
            label.setTextColor(Color.WHITE);
        }
    }

    private static void animateButtonPop(View target) {
        target.animate().cancel();
        target.setScaleX(0.72f);
        target.setScaleY(0.72f);
        target.animate()
                .scaleX(1.28f)
                .scaleY(1.28f)
                .setDuration(120L)
                .withEndAction(() -> target.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(120L)
                        .start())
                .start();
    }
}

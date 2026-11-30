package com.animeswipe.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.databinding.ItemAnimeCardBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.TitleNormalizer;
import com.animeswipe.recommender.GroupMatchResult;
import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Modüler Reels kart adaptörü: oynatma yaşam döngüsünü {@link TrailerPlayerController},
 * tepki butonlarını {@link ActionBarController}, tür/Türkiye platform rozetlerini ise
 * {@link PlatformChipsBinder} sınıflarına devreder.
 */
public class FeedAdapter extends RecyclerView.Adapter<FeedAdapter.CardViewHolder> {

    public interface CardListener {
        void onReaction(Anime anime, Reaction reaction, int position);
        void onUndoReaction(Anime anime, Reaction reaction, int position);
        void onOpenDetail(Anime anime);
        void onWhyRecommended(Anime anime);
        boolean canAutoPlayVideo();
    }

    private final AnimeSwipeApp app;
    private final Lifecycle lifecycle;
    private final CardListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Anime> items = new ArrayList<>();
    private final Map<Integer, CardViewHolder> attachedHolders = new HashMap<>();
    private final ActionBarController actionBarController;
    private final PlatformChipsBinder platformChipsBinder;

    private int activePosition = 0;
    private int preloadAheadCount = SwipeVelocityTracker.NORMAL_PRELOAD_AHEAD;
    private boolean globalMuted = false; // Varsayılan: ses AÇIK
    private boolean globalSubtitleFraming = false; // Varsayılan: Tam Ekran Reels kadrajı

    private final TrailerPlayerController.HostCallbacks playerHostCallbacks =
            new TrailerPlayerController.HostCallbacks() {
                @Override
                public boolean isGlobalMuted() {
                    return globalMuted;
                }

                @Override
                public void toggleGlobalMuted() {
                    globalMuted = !globalMuted;
                    for (CardViewHolder holder : attachedHolders.values()) {
                        holder.playerController.syncMuteState();
                    }
                }

                @Override
                public boolean isGlobalSubtitleFraming() {
                    return globalSubtitleFraming;
                }

                @Override
                public void toggleGlobalSubtitleFraming() {
                    globalSubtitleFraming = !globalSubtitleFraming;
                    for (CardViewHolder holder : attachedHolders.values()) {
                        holder.playerController.syncFramingState();
                    }
                }

                @Override
                public boolean canAutoPlayVideo() {
                    return listener.canAutoPlayVideo();
                }
            };

    public FeedAdapter(AnimeSwipeApp app, Lifecycle lifecycle, CardListener listener) {
        this.app = app;
        this.lifecycle = lifecycle;
        this.listener = listener;
        this.actionBarController = new ActionBarController(app);
        this.platformChipsBinder = new PlatformChipsBinder(app, mainHandler);
    }

    public void addItems(List<Anime> newAnimes) {
        int start = items.size();
        items.addAll(newAnimes);
        notifyItemRangeInserted(start, newAnimes.size());
    }

    public void replaceItems(List<Anime> newAnimes) {
        pauseAll();
        items.clear();
        items.addAll(newAnimes);
        activePosition = 0;
        notifyDataSetChanged();
    }

    public void resetSessionState() {
        actionBarController.clearSessionState();
    }

    public Anime getItem(int position) {
        return (position >= 0 && position < items.size()) ? items.get(position) : null;
    }

    public List<Anime> getItemsSnapshot() {
        return new ArrayList<>(items);
    }

    /** Ekranda ve aktif ön-tampon penceresindeki kart ID'lerini döndürür (otomatik silmeden korunur). */
    public Set<Integer> getActiveWindowIds() {
        Set<Integer> ids = new HashSet<>();
        int start = Math.max(0, activePosition - 1);
        int end = Math.min(items.size(), activePosition + preloadAheadCount + 2);
        for (int i = start; i < end; i++) {
            ids.add(items.get(i).getId());
        }
        return ids;
    }

    /** Şu an akışta sıraya alınmış tüm yapım ID'lerini döndürür (ön-yükleme tekrarı önleme). */
    public Set<Integer> getAllQueuedIds() {
        Set<Integer> ids = new HashSet<>();
        for (Anime anime : items) {
            ids.add(anime.getId());
        }
        return ids;
    }

    /** Şu an akışta sıraya alınmış tüm seri anahtarlarını döndürür. */
    public Set<String> getAllQueuedSeriesKeys() {
        Set<String> keys = new HashSet<>();
        for (Anime anime : items) {
            String key = TitleNormalizer.seriesKey(anime.getTitle());
            if (!key.isEmpty()) {
                keys.add(key);
            }
        }
        return keys;
    }

    public void setPreloadAheadCount(int preloadAheadCount) {
        this.preloadAheadCount = Math.max(
                SwipeVelocityTracker.MIN_PRELOAD_AHEAD,
                Math.min(SwipeVelocityTracker.MAX_PRELOAD_AHEAD, preloadAheadCount)
        );
        refreshWarmBufferWindow();
    }

    public void setActivePosition(int position) {
        this.activePosition = position;
        for (Map.Entry<Integer, CardViewHolder> entry : attachedHolders.entrySet()) {
            int pos = entry.getKey();
            CardViewHolder holder = entry.getValue();
            if (pos == position) {
                holder.playerController.activate();
            } else if (isInWarmAheadWindow(pos)) {
                holder.playerController.warmPrebufferIfNeeded();
            } else {
                holder.playerController.deactivate();
            }
        }
    }

    private void refreshWarmBufferWindow() {
        for (Map.Entry<Integer, CardViewHolder> entry : attachedHolders.entrySet()) {
            int pos = entry.getKey();
            if (isInWarmAheadWindow(pos)) {
                entry.getValue().playerController.warmPrebufferIfNeeded();
            }
        }
    }

    private boolean isInWarmAheadWindow(int pos) {
        return pos > activePosition && pos <= activePosition + preloadAheadCount;
    }

    public void pauseAll() {
        for (CardViewHolder holder : attachedHolders.values()) {
            holder.playerController.deactivate();
        }
    }

    public void releaseAll() {
        for (CardViewHolder holder : attachedHolders.values()) {
            holder.playerController.releaseAllPlayers();
        }
        attachedHolders.clear();
    }

    @NonNull
    @Override
    public CardViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemAnimeCardBinding binding = ItemAnimeCardBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new CardViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull CardViewHolder holder, int position) {
        attachedHolders.put(position, holder);
        holder.bind(items.get(position), position == activePosition, isInWarmAheadWindow(position));
    }

    @Override
    public void onViewRecycled(@NonNull CardViewHolder holder) {
        super.onViewRecycled(holder);
        holder.playerController.markRecycled();
        attachedHolders.values().remove(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    class CardViewHolder extends RecyclerView.ViewHolder {
        private final ItemAnimeCardBinding binding;
        private final TrailerPlayerController playerController;

        CardViewHolder(ItemAnimeCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            this.playerController = new TrailerPlayerController(
                    binding, app, lifecycle, mainHandler, playerHostCallbacks);
        }

        void bind(Anime anime, boolean isActive, boolean warmAhead) {
            binding.tvTitle.setText(anime.getTitle());
            binding.tvScore.setText(String.format(Locale.US, "★ %.1f", anime.getScore()));
            platformChipsBinder.populateGenreChips(binding.genreChipsContainer, anime.getGenres());
            platformChipsBinder.bindTurkeyPlatformChips(binding, anime, playerController::getBoundAnimeId);
            actionBarController.bind(binding, anime, this, listener);

            boolean groupActive = app.isGroupMatchActive();
            GroupMatchResult matchResult = app.getGroupMatchResult(anime.getId());
            if (groupActive && matchResult != null) {
                binding.btnWhyRecommended.setText(matchResult.formatBadgeText());
            } else {
                binding.btnWhyRecommended.setText("✦ AI: Neden Önerildi?");
            }

            // Devam sezonu / aktif yayın takvimi rozeti (yalnızca aktif veya gelecek sezon varsa görünür)
            binding.tvScheduleBadge.setVisibility(View.GONE);
            com.animeswipe.data.ReleaseScheduleResolver.SeasonScheduleInfo cachedSchedule =
                    app.getReleaseScheduleResolver().getCached(anime.getId());
            if (cachedSchedule != null) {
                if (cachedSchedule.shouldShowOnCard()) {
                    binding.tvScheduleBadge.setText(cachedSchedule.getBadgeText());
                    binding.tvScheduleBadge.setVisibility(View.VISIBLE);
                }
            } else {
                final int scheduleTargetId = anime.getId();
                app.getReleaseScheduleResolver().resolveAsync(anime, app.getIoExecutor(), (id, info) -> {
                    if (info != null && info.shouldShowOnCard()) {
                        mainHandler.post(() -> {
                            if (playerController.getBoundAnimeId() == scheduleTargetId) {
                                binding.tvScheduleBadge.setText(info.getBadgeText());
                                binding.tvScheduleBadge.setVisibility(View.VISIBLE);
                            }
                        });
                    }
                });
            }
            Context ctx = binding.getRoot().getContext();
            int hudTopMargin = dpToPx(ctx, groupActive ? 178 : 138);
            setTopMargin(binding.btnHookBadge, hudTopMargin);
            setTopMargin(binding.btnAspectToggle, hudTopMargin);
            setTopMargin(binding.btnMuteToggle, hudTopMargin);
            setTopMargin(binding.btnOpenYoutube, dpToPx(ctx, groupActive ? 180 : 140));

            Glide.with(binding.ivPosterMask.getContext())
                    .load(anime.getPosterUrl())
                    .centerCrop()
                    .into(binding.ivPosterMask);
            Glide.with(binding.ivPosterBackdrop.getContext())
                    .load(anime.getPosterUrl())
                    .centerCrop()
                    .into(binding.ivPosterBackdrop);

            String rawSynopsis = anime.getSynopsis();
            binding.tvShortSynopsis.setText(rawSynopsis);
            if (app.isAutoTranslateEnabled() && !rawSynopsis.isEmpty()) {
                final int targetId = anime.getId();
                app.getIoExecutor().execute(() -> {
                    String translated = app.getTranslationService().formatSynopsis(rawSynopsis);
                    mainHandler.post(() -> {
                        if (playerController.getBoundAnimeId() == targetId) {
                            binding.tvShortSynopsis.setText(translated);
                        }
                    });
                });
            }

            playerController.bind(anime, isActive, warmAhead);

            binding.btnWhyRecommended.setOnClickListener(v -> listener.onWhyRecommended(anime));
            binding.bottomInfoPanel.setOnClickListener(v -> listener.onOpenDetail(anime));
        }

        private void setTopMargin(View view, int topMarginPx) {
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                if (mlp.topMargin != topMarginPx) {
                    mlp.topMargin = topMarginPx;
                    view.setLayoutParams(mlp);
                }
            }
        }

        private int dpToPx(Context ctx, int dp) {
            return (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
        }
    }
}

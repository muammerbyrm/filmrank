package com.animeswipe.ui;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewpager2.widget.ViewPager2;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.data.GenreTranslator;
import com.animeswipe.databinding.FragmentFeedBinding;
import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.party.SwipePartyEngine;
import com.animeswipe.recommender.GroupMatchResult;
import com.animeswipe.recommender.MoodContext;
import com.animeswipe.streaming.TurkeyPlatform;
import com.animeswipe.ui.viewmodel.FeedViewModel;
import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import dagger.hilt.android.AndroidEntryPoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reels/kaydırma mantığıyla çalışan ana kart akışı ekranı.
 */
@AndroidEntryPoint
public class FeedFragment extends Fragment implements FeedAdapter.CardListener {
    private static final int PRELOAD_BATCH = 12;
    private static final long SEEN_CONFIRM_DELAY_MS = 1500L;

    private FragmentFeedBinding binding;
    private AnimeSwipeApp app;
    private FeedViewModel viewModel;
    private FeedAdapter adapter;
    private final SwipePartyEngine.Listener swipePartyListener = new SwipePartyEngine.Listener() {
        @Override
        public void onDeckSynchronized(List<Anime> syncedDeck) {
            mainHandler.post(() -> {
                if (binding == null || syncedDeck == null || syncedDeck.isEmpty()) return;
                adapter.replaceItems(syncedDeck);
                beginTrackingCardView(adapter.getItem(0));
                updateGroupBannerUi();
            });
        }

        @Override
        public void onMutualMatch(Anime matchedItem, Set<String> voters) {
            mainHandler.post(() -> {
                if (binding == null || !isAdded() || matchedItem == null) return;
                String who = String.join(" & ", voters);
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("🎉 ORTAK EŞLEŞME!")
                        .setMessage(who + " ikiniz de \"" + matchedItem.getTitle() + "\" yapımını beğendiniz!")
                        .setPositiveButton("Detay & İzle", (d, w) -> onOpenDetail(matchedItem))
                        .setNegativeButton("Kaydırmaya Devam", null)
                        .show();
            });
        }
    };
    private final SwipeVelocityTracker velocityTracker = new SwipeVelocityTracker();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService reactionExecutor = Executors.newSingleThreadExecutor();
    private boolean loadingMore = false;
    private boolean searchMode = false;

    private Anime activeDisplayedAnime = null;
    private long activeCardShownAtMs = 0L;
    private Runnable pendingSeenRunnable = null;
    private String lastFeedContextSignature = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentFeedBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        viewModel = new ViewModelProvider(this).get(FeedViewModel.class);
        app.getSwipePartyEngine().addListener(swipePartyListener);

        adapter = new FeedAdapter(app, getViewLifecycleOwner().getLifecycle(), this);
        binding.feedViewPager.setAdapter(adapter);
        int initialPreload = MemoryAwarePreloadPolicy.clampForDevice(
                requireContext(), SwipeVelocityTracker.NORMAL_PRELOAD_AHEAD, app.isUnderMemoryPressure());
        binding.feedViewPager.setOffscreenPageLimit(initialPreload);
        adapter.setPreloadAheadCount(initialPreload);

        // Edge-to-edge: yüzen üst cam çubuğu durum çubuğunun (status bar) hemen altına konumlandır
        ViewCompat.setOnApplyWindowInsetsListener(binding.topFloatingBar, (v, insets) -> {
            Insets statusBars = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            int padH = v.getPaddingLeft();
            int extraTop = (int) (10 * getResources().getDisplayMetrics().density);
            v.setPadding(padH, statusBars.top + extraTop, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });

        binding.feedViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                flushActiveDwellTime();
                velocityTracker.recordSwipe(System.currentTimeMillis());
                int preloadAhead = MemoryAwarePreloadPolicy.clampForDevice(
                        requireContext(),
                        velocityTracker.recommendedPreloadAhead(),
                        app.isUnderMemoryPressure());
                if (binding.feedViewPager.getOffscreenPageLimit() != preloadAhead) {
                    binding.feedViewPager.setOffscreenPageLimit(preloadAhead);
                }
                adapter.setPreloadAheadCount(preloadAhead);
                adapter.setActivePosition(position);
                beginTrackingCardView(adapter.getItem(position));
                prewarmUpcomingMetadata(position, preloadAhead + 1);

                if (!searchMode && !app.isGroupMatchActive()
                        && position >= adapter.getItemCount() - (preloadAhead + 4)) {
                    if (app.isPlatformFilterActive()) {
                        loadNextPlatformCards(16);
                    } else {
                        loadNextCards(PRELOAD_BATCH);
                    }
                }
                // Her 5 kaydırmada bir geride kalan kaydedilmemiş kartları otomatik temizle
                if (position > 0 && position % 5 == 0) {
                    app.pruneCacheAsync(adapter.getActiveWindowIds());
                }
            }
        });

        updateMediaTabsUi();
        updateGroupBannerUi();
        binding.tabAnime.setOnClickListener(v -> switchMediaType(MediaType.ANIME));
        binding.tabMovie.setOnClickListener(v -> switchMediaType(MediaType.MOVIE));
        binding.tabSeries.setOnClickListener(v -> switchMediaType(MediaType.SERIES));
        binding.tabTogether.setOnClickListener(v -> openQuickGroupMatchPicker());
        binding.btnExitGroupMatch.setOnClickListener(v -> {
            app.exitGroupMatch();
            updateGroupBannerUi();
            initialLoad();
        });

        updateTranslateBadge();
        updateCategoryFilterBadge();
        updatePlatformFilterBadge();
        binding.btnCategoryFilter.setOnClickListener(v -> showCategoryFilterDialog());
        binding.btnCategoryFilter.setOnLongClickListener(v -> {
            showMoodPickerDialog();
            return true;
        });
        binding.btnPlatformFilter.setOnClickListener(v -> showTurkeyPlatformFilterDialog());
        binding.btnTranslateToggle.setOnClickListener(v -> showTrailerLanguageDialog());

        binding.btnSearchBar.setOnClickListener(v -> showNaturalSearchDialog());
        binding.btnRefreshFeed.setOnClickListener(v -> forceSyncNewPage());
        binding.btnRetrySync.setOnClickListener(v -> forceSyncNewPage());

        lastFeedContextSignature = computeFeedContextSignature();

        // Yeni profil için oyunlaştırılmış 6 soruluk soğuk başlangıç testi
        if (app.needsColdStartOnboarding(app.getCurrentUser())) {
            launchColdStartDialog();
        } else {
            initialLoad();
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (binding == null || app == null) return;
        if (hidden) {
            flushActiveDwellTime();
            adapter.pauseAll();
            return;
        }
        String currentSig = computeFeedContextSignature();
        if (!currentSig.equals(lastFeedContextSignature)) {
            lastFeedContextSignature = currentSig;
            cancelDwellTracking();
            recreateAdapterForFreshPlayers();
            updateMediaTabsUi();
            updateGroupBannerUi();
            updateTranslateBadge();
            updatePlatformFilterBadge();
            updateCategoryFilterBadge();
            if (app.needsColdStartOnboarding(app.getCurrentUser())) {
                launchColdStartDialog();
            } else {
                initialLoad();
            }
        } else if (adapter.getItemCount() > 0) {
            int pos = binding.feedViewPager.getCurrentItem();
            adapter.setActivePosition(pos);
            beginTrackingCardView(adapter.getItem(pos));
        }
    }

    private void recreateAdapterForFreshPlayers() {
        if (adapter != null) {
            adapter.releaseAll();
        }
        adapter = new FeedAdapter(app, getViewLifecycleOwner().getLifecycle(), this);
        binding.feedViewPager.setAdapter(adapter);
        int preloadAhead = MemoryAwarePreloadPolicy.clampForDevice(
                requireContext(),
                velocityTracker.recommendedPreloadAhead(),
                app.isUnderMemoryPressure());
        binding.feedViewPager.setOffscreenPageLimit(preloadAhead);
        adapter.setPreloadAheadCount(preloadAhead);
    }

    private String computeFeedContextSignature() {
        StringBuilder sb = new StringBuilder();
        sb.append(app.getCurrentUser().getId())
                .append('|').append(app.getActiveMediaType().name())
                .append('|').append(app.getTrailerLanguagePreference().name())
                .append('|').append(app.isGroupMatchActive())
                .append('|').append(app.isPlatformFilterActive());
        for (User u : app.getGroupMatchParticipants()) {
            sb.append(',').append(u.getId());
        }
        sb.append('|');
        for (TurkeyPlatform p : app.getSubscribedPlatforms()) {
            sb.append(',').append(p.name());
        }
        return sb.toString();
    }

    private void beginTrackingCardView(Anime item) {
        cancelDwellTracking();
        if (item == null) return;
        activeDisplayedAnime = item;
        activeCardShownAtMs = System.currentTimeMillis();
        final Anime target = item;
        pendingSeenRunnable = () -> {
            if (app != null && activeDisplayedAnime == target) {
                app.getIoExecutor().execute(() -> app.getCurrentUser().getTasteProfile().markSeen(target));
            }
        };
        mainHandler.postDelayed(pendingSeenRunnable, SEEN_CONFIRM_DELAY_MS);
    }

    private void flushActiveDwellTime() {
        if (pendingSeenRunnable != null) {
            mainHandler.removeCallbacks(pendingSeenRunnable);
            pendingSeenRunnable = null;
        }
        Anime prev = activeDisplayedAnime;
        long shownAt = activeCardShownAtMs;
        activeDisplayedAnime = null;
        activeCardShownAtMs = 0L;
        if (prev != null && shownAt > 0L && app != null) {
            long dwellMs = Math.max(0L, System.currentTimeMillis() - shownAt);
            app.getIoExecutor().execute(() -> {
                if (app.isGroupMatchActive()) {
                    for (User participant : app.getGroupMatchParticipants()) {
                        participant.getTasteProfile().markSeen(prev);
                    }
                } else {
                    app.getCurrentUser().getTasteProfile().applyDwellTime(prev, dwellMs);
                }
            });
        }
    }

    private void cancelDwellTracking() {
        if (pendingSeenRunnable != null) {
            mainHandler.removeCallbacks(pendingSeenRunnable);
            pendingSeenRunnable = null;
        }
        activeDisplayedAnime = null;
        activeCardShownAtMs = 0L;
    }

    private void launchColdStartDialog() {
        ColdStartDialogFragment dialog = new ColdStartDialogFragment();
        dialog.setOnCompleteListener(() -> {
            if (binding == null) return;
            updatePlatformFilterBadge();
            initialLoad();
        });
        dialog.show(getChildFragmentManager(), "cold_start_game");
    }

    private void initialLoad() {
        MediaType targetType = app.getActiveMediaType();
        boolean groupMode = app.isGroupMatchActive();
        boolean platformMode = app.isPlatformFilterActive();
        lastFeedContextSignature = computeFeedContextSignature();
        cancelDwellTracking();
        updateGroupBannerUi();
        updatePlatformFilterBadge();
        binding.feedLoading.setVisibility(View.VISIBLE);
        binding.emptyStateContainer.setVisibility(View.GONE);
        final Set<Integer> queuedIds = new HashSet<>();
        final Set<String> queuedKeys = new HashSet<>();
        app.getIoExecutor().execute(() -> {
            List<Anime> firstBatch;
            if (groupMode) {
                firstBatch = app.computeGroupMatchFeed(targetType, 20);
            } else if (platformMode) {
                firstBatch = app.computePlatformFilteredFeed(targetType, 20);
            } else {
                app.ensureInitialDataLoaded(targetType);
                firstBatch = pullCardsFromFeed(PRELOAD_BATCH, queuedIds, queuedKeys);
            }
            // İlk 3 kartın Türkçe fragmanlarını (Film/Dizi için resmi TR stüdyosu) paralel ön-çöz
            prewarmInitialTurkishTrailers(firstBatch, 3, 2400L);
            mainHandler.post(() -> {
                if (binding == null || app.getActiveMediaType() != targetType) return;
                binding.feedLoading.setVisibility(View.GONE);
                if (firstBatch.isEmpty()) {
                    adapter.replaceItems(new ArrayList<>());
                    binding.emptyStateContainer.setVisibility(View.VISIBLE);
                    binding.tvEmptyMessage.setText(groupMode
                            ? "Bu kategoride ortak izlenmemiş yapım kalmadı."
                            : (platformMode
                                    ? "Seçili Türkiye platformlarında bu türde yeni içerik bulunamadı."
                                    : targetType.getDisplayName() + " listesinde yeni içerik bulunamadı."));
                } else {
                    adapter.replaceItems(firstBatch);
                    beginTrackingCardView(adapter.getItem(0));
                    int cappedAhead = MemoryAwarePreloadPolicy.clampForDevice(
                            requireContext(),
                            velocityTracker.recommendedPreloadAhead(),
                            app.isUnderMemoryPressure());
                    prewarmUpcomingMetadata(0, cappedAhead + 1);
                }
            });
        });
    }

    /**
     * İlk açılıştaki ilk N kartın Türkçe dublaj/altyazılı fragman ID'lerini paralel olarak önden çözer;
     * böylece 1. kart daha ilk kareden itibaren İngilizce yerine doğrudan Türkçe fragmanla başlar.
     */
    private void prewarmInitialTurkishTrailers(List<Anime> batch, int maxCount, long timeoutMs) {
        TrailerLanguagePreference pref = app.getTrailerLanguagePreference();
        if (!pref.searchesTurkishTrailer() || batch == null || batch.isEmpty()) {
            return;
        }
        // Animelerde dış fragman aranmaz; yalnızca orijinal fragmanın ısı haritası önden çözülür
        if (batch.get(0).getMediaType() == MediaType.ANIME) {
            return;
        }
        int count = Math.min(maxCount, batch.size());
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(count);
        for (int i = 0; i < count; i++) {
            Anime item = batch.get(i);
            app.getTurkishTrailerResolver().resolveAsync(item, pref, app.getIoExecutor(), (id, res) -> {
                if (res.getYoutubeId() != null) {
                    app.getHookSceneResolver().preloadAsync(res.getYoutubeId(), app.getIoExecutor(), null);
                }
                latch.countDown();
            });
        }
        try {
            latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private void updateGroupBannerUi() {
        if (binding == null) return;
        if (app.isGroupMatchActive()) {
            String names = app.getGroupMatchParticipants().stream()
                    .map(User::getName)
                    .collect(java.util.stream.Collectors.joining(" + "));
            int compat = app.getGroupCompatibilityPercent();
            binding.groupMatchBanner.setVisibility(View.VISIBLE);
            binding.tvGroupMatchSummary.setText("✦ Ortak: " + names + " (Uyum %" + compat + ")");
            binding.tabTogether.setBackgroundResource(R.drawable.bg_ai_badge);
            binding.tabTogether.setTextColor(android.graphics.Color.WHITE);
        } else {
            binding.groupMatchBanner.setVisibility(View.GONE);
            binding.tabTogether.setBackground(null);
            binding.tabTogether.setTextColor(requireContext().getColor(R.color.accent_amber));
        }
    }

    private void openQuickGroupMatchPicker() {
        List<User> profiles = app.getAllProfiles();
        if (profiles.size() < 2) {
            EditText input = new EditText(requireContext());
            input.setHint("2. kişi adı (örn. Ayşe, Ahmet)");
            input.setPadding(48, 32, 48, 32);
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Birlikte Ne İzlesek?")
                    .setMessage("Ortak eşleştirme için 2. bir profil adı gir (daha fazla seçenek için Profil sekmesini kullanabilirsin):")
                    .setView(input)
                    .setPositiveButton("Oluştur & Eşleştir", (d, w) -> {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) return;
                        User second = app.createProfile(name);
                        app.startGroupMatch(java.util.Arrays.asList(app.getCurrentUser(), second));
                        initialLoad();
                    })
                    .setNegativeButton("İptal", null)
                    .show();
            return;
        }

        String[] names = new String[profiles.size()];
        boolean[] checked = new boolean[profiles.size()];
        for (int i = 0; i < profiles.size(); i++) {
            names[i] = profiles.get(i).getName();
            checked[i] = i < 2;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Birlikte Ne İzlesek? — Profilleri Seç")
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Eşleştir", (d, w) -> {
                    List<User> selected = new ArrayList<>();
                    for (int i = 0; i < profiles.size(); i++) {
                        if (checked[i]) selected.add(profiles.get(i));
                    }
                    if (selected.size() < 2) {
                        Toast.makeText(requireContext(), "En az 2 profil seçmelisin.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    app.startGroupMatch(selected);
                    initialLoad();
                })
                .setNeutralButton("🎉 Canlı Swipe Party", (d, w) -> openSwipePartyDialog())
                .setNegativeButton("Çık / İptal", (d, w) -> {
                    if (app.isGroupMatchActive()) {
                        app.exitGroupMatch();
                        initialLoad();
                    }
                })
                .show();
    }

    private void openSwipePartyDialog() {
        SwipePartyDialogFragment dialog = new SwipePartyDialogFragment();
        dialog.setOnPartyReadyListener(deck -> {
            if (binding == null || deck == null || deck.isEmpty()) return;
            adapter.replaceItems(deck);
            beginTrackingCardView(adapter.getItem(0));
            updateGroupBannerUi();
        });
        dialog.show(getChildFragmentManager(), "feed_swipe_party");
    }

    private void showMoodPickerDialog() {
        MoodContext[] moods = MoodContext.values();
        String[] labels = new String[moods.length];
        MoodContext current = app.getFeedService().getMoodContext();
        int checked = 0;
        for (int i = 0; i < moods.length; i++) {
            labels[i] = moods[i].getDisplayName();
            if (moods[i] == current) checked = i;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("✨ Şu Anki Ruh Halin (MMR Çeşitlilik)")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    MoodContext chosen = moods[which];
                    d.dismiss();
                    viewModel.setMoodContext(chosen);
                    updateCategoryFilterBadge();
                    Toast.makeText(requireContext(), "Ruh hali: " + chosen.getDisplayName(), Toast.LENGTH_SHORT).show();
                    initialLoad();
                })
                .setNegativeButton("Kapat", null)
                .show();
    }

    /**
     * Sıradaki 3–4 kartın YouTube kanca sahnesi ısı haritasını, afiş görselini ve
     * Türkçe çevirisini kullanıcı henüz kaydırmadan arka planda hazırlar.
     */
    private void prewarmUpcomingMetadata(int fromPosition, int countAhead) {
        if (!isAdded()) return;
        TrailerLanguagePreference pref = app.getTrailerLanguagePreference();
        int end = Math.min(adapter.getItemCount(), fromPosition + countAhead + 1);
        for (int i = fromPosition; i < end; i++) {
            Anime item = adapter.getItem(i);
            if (item == null) continue;
            if (pref.searchesTurkishTrailer() && item.getMediaType() != MediaType.ANIME) {
                // Film & Dizide seçili dil tercihine göre TR fragmanı önden bul, ardından ısı haritasını çöz
                app.getTurkishTrailerResolver().resolveAsync(item, pref, app.getIoExecutor(), (id, trResult) -> {
                    String targetYt = trResult.getYoutubeId() != null
                            ? trResult.getYoutubeId() : item.getTrailerYoutubeId();
                    if (targetYt != null && !targetYt.isEmpty()) {
                        app.getHookSceneResolver().preloadAsync(targetYt, app.getIoExecutor(), null);
                    }
                });
            } else if (item.hasTrailer()) {
                app.getHookSceneResolver().preloadAsync(item.getTrailerYoutubeId(), app.getIoExecutor(), null);
            }
            if (!item.getPosterUrl().isEmpty()) {
                Glide.with(this).load(item.getPosterUrl()).preload();
            }
            if (app.isAutoTranslateEnabled() && !item.getSynopsis().isEmpty()) {
                String synopsis = item.getSynopsis();
                app.getIoExecutor().execute(() -> app.getTranslationService().formatSynopsis(synopsis));
            }
            // Canlı Türkiye platform ve altyazı bilgisini (JustWatch TR) kaydırmadan önce hazırla
            app.getTurkeyStreamingResolver().resolveAsync(item, app.getIoExecutor(), null);
        }
    }

    private void switchMediaType(MediaType mediaType) {
        if (app.getActiveMediaType() == mediaType && !searchMode) {
            return;
        }
        searchMode = false;
        app.setActiveMediaType(mediaType);
        updateMediaTabsUi();
        updateCategoryFilterBadge();
        binding.tvSearchText.setText(app.getFeedService().hasGenreFilter()
                ? "Kategori: " + String.join(", ", app.getFeedService().getGenreFilter())
                : getString(R.string.search_hint));
        adapter.pauseAll();
        initialLoad();
    }

    private void updateMediaTabsUi() {
        MediaType active = app.getActiveMediaType();
        styleTab(binding.tabAnime, active == MediaType.ANIME);
        styleTab(binding.tabMovie, active == MediaType.MOVIE);
        styleTab(binding.tabSeries, active == MediaType.SERIES);
    }

    private void styleTab(android.widget.TextView tab, boolean selected) {
        if (selected) {
            tab.setBackgroundResource(R.drawable.bg_ai_badge);
            tab.setTextColor(android.graphics.Color.WHITE);
        } else {
            tab.setBackground(null);
            tab.setTextColor(0xB3FFFFFF);
        }
    }

    private void loadNextCards(int count) {
        if (loadingMore) return;
        loadingMore = true;
        final Set<Integer> queuedIds = adapter.getAllQueuedIds();
        final Set<String> queuedKeys = adapter.getAllQueuedSeriesKeys();
        app.getIoExecutor().execute(() -> {
            List<Anime> batch = pullCardsFromFeed(count, queuedIds, queuedKeys);
            mainHandler.post(() -> {
                loadingMore = false;
                if (binding == null) return;
                if (!batch.isEmpty()) {
                    binding.emptyStateContainer.setVisibility(View.GONE);
                    adapter.addItems(batch);
                    app.pruneCacheAsync(adapter.getActiveWindowIds());
                }
            });
        });
    }

    private void loadNextPlatformCards(int count) {
        if (loadingMore) return;
        MediaType targetType = app.getActiveMediaType();
        if (!app.getTurkeyStreamingResolver().hasMorePlatformCatalog(app.getSubscribedPlatforms(), targetType)) {
            return;
        }
        loadingMore = true;
        final Set<Integer> queuedIds = adapter.getAllQueuedIds();
        final Set<String> queuedKeys = adapter.getAllQueuedSeriesKeys();
        app.getIoExecutor().execute(() -> {
            List<Anime> fetched = app.computePlatformFilteredFeed(targetType, count, false);
            List<Anime> unique = new ArrayList<>();
            for (Anime item : fetched) {
                if (queuedIds.contains(item.getId())) continue;
                String key = com.animeswipe.model.TitleNormalizer.seriesKey(item.getTitle());
                if (!queuedKeys.add(key)) continue;
                queuedIds.add(item.getId());
                unique.add(item);
            }
            mainHandler.post(() -> {
                loadingMore = false;
                if (binding == null || app.getActiveMediaType() != targetType) return;
                if (!unique.isEmpty()) {
                    binding.emptyStateContainer.setVisibility(View.GONE);
                    adapter.addItems(unique);
                }
            });
        });
    }

    private List<Anime> pullCardsFromFeed(int count, Set<Integer> queuedIds, Set<String> queuedKeys) {
        return app.getFeedService().nextBatch(app.getCurrentUser(), count, queuedIds, queuedKeys);
    }

    private void forceSyncNewPage() {
        searchMode = false;
        cancelDwellTracking();
        MediaType targetType = app.getActiveMediaType();
        boolean groupMode = app.isGroupMatchActive();
        boolean platformMode = app.isPlatformFilterActive();
        binding.tvSearchText.setText(app.getFeedService().hasGenreFilter()
                ? "Kategori: " + String.join(", ", app.getFeedService().getGenreFilter())
                : getString(R.string.search_hint));
        binding.feedLoading.setVisibility(View.VISIBLE);
        final Set<Integer> queuedIds = new HashSet<>();
        final Set<String> queuedKeys = new HashSet<>();
        app.getIoExecutor().execute(() -> {
            if (!platformMode) {
                if (app.getFeedService().hasGenreFilter()) {
                    app.getActiveRepository().loadMoreForGenres(app.getFeedService().getGenreFilter());
                } else {
                    app.getActiveRepository().loadMore();
                }
                app.getFeedService().invalidate();
            }
            List<Anime> fresh;
            if (groupMode) {
                fresh = app.computeGroupMatchFeed(targetType, 20);
            } else if (platformMode) {
                fresh = app.computePlatformFilteredFeed(targetType, 20, false);
                if (fresh.isEmpty()) {
                    fresh = app.computePlatformFilteredFeed(targetType, 20, true);
                }
            } else {
                fresh = pullCardsFromFeed(PRELOAD_BATCH, queuedIds, queuedKeys);
            }
            final List<Anime> finalFresh = fresh;
            prewarmInitialTurkishTrailers(finalFresh, 3, 1500L);
            mainHandler.post(() -> {
                if (binding == null || app.getActiveMediaType() != targetType) return;
                binding.feedLoading.setVisibility(View.GONE);
                if (!finalFresh.isEmpty()) {
                    binding.emptyStateContainer.setVisibility(View.GONE);
                    adapter.replaceItems(finalFresh);
                    beginTrackingCardView(adapter.getItem(0));
                    Toast.makeText(requireContext(),
                            groupMode ? "Yeni ortak öneriler hesaplandı!"
                                    : (platformMode ? "Türkiye platform kataloğu güncellendi!" : "Yeni içerikler yüklendi!"),
                            Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(requireContext(), "Yeni içerik alınamadı (internet bağlantısını kontrol edin).", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void showNaturalSearchDialog() {
        EditText input = new EditText(requireContext());
        input.setHint("Örn: karanlık psikolojik gerilim veya komik müzik");
        input.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Doğal Dil ile Ara (AI)")
                .setView(input)
                .setPositiveButton("Ara", (dialog, which) -> {
                    String query = input.getText().toString().trim();
                    if (query.isEmpty()) return;
                    runNaturalSearch(query);
                })
                .setNeutralButton("Akışa Dön", (dialog, which) -> {
                    if (searchMode) {
                        searchMode = false;
                        binding.tvSearchText.setText("Doğal dil ile ara (örn. karanlık psikolojik)");
                        initialLoad();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void runNaturalSearch(String query) {
        binding.feedLoading.setVisibility(View.VISIBLE);
        app.getIoExecutor().execute(() -> {
            List<Anime> results = app.getFeedService().search(query);
            mainHandler.post(() -> {
                if (binding == null) return;
                binding.feedLoading.setVisibility(View.GONE);
                if (results.isEmpty()) {
                    Toast.makeText(requireContext(), "Eşleşen anime bulunamadı.", Toast.LENGTH_SHORT).show();
                } else {
                    searchMode = true;
                    binding.tvSearchText.setText("Arama: " + query + " (" + results.size() + ")");
                    adapter.replaceItems(results);
                }
            });
        });
    }

    private void updateTranslateBadge() {
        binding.btnTranslateToggle.setText(app.getTrailerLanguagePreference().getCompactPillLabel());
    }

    private void showTrailerLanguageDialog() {
        TrailerLanguagePreference[] options = TrailerLanguagePreference.values();
        String[] labels = new String[options.length];
        TrailerLanguagePreference current = app.getTrailerLanguagePreference();
        int checkedIndex = 0;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i].getDialogOptionLabel();
            if (options[i] == current) {
                checkedIndex = i;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("🎬 Fragman & Dil Tercihi")
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    TrailerLanguagePreference chosen = options[which];
                    dialog.dismiss();
                    if (chosen != app.getTrailerLanguagePreference()) {
                        applyTrailerLanguagePreference(chosen);
                    }
                })
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void applyTrailerLanguagePreference(TrailerLanguagePreference chosen) {
        app.setTrailerLanguagePreference(chosen);
        updateTranslateBadge();
        lastFeedContextSignature = computeFeedContextSignature();

        int currentPos = binding.feedViewPager.getCurrentItem();
        List<Anime> snapshot = adapter.getItemsSnapshot();
        recreateAdapterForFreshPlayers();
        if (!snapshot.isEmpty()) {
            int safePos = Math.max(0, Math.min(currentPos, snapshot.size() - 1));
            adapter.replaceItems(snapshot);
            binding.feedViewPager.setCurrentItem(safePos, false);
            adapter.setActivePosition(safePos);
            int preloadAhead = MemoryAwarePreloadPolicy.clampForDevice(
                    requireContext(),
                    velocityTracker.recommendedPreloadAhead(),
                    app.isUnderMemoryPressure());
            prewarmUpcomingMetadata(safePos, preloadAhead + 1);
        }
        Toast.makeText(requireContext(),
                "Fragman tercihi: " + chosen.getDisplayName(),
                Toast.LENGTH_SHORT).show();
    }

    private void updateCategoryFilterBadge() {
        Set<String> active = app.getFeedService().getGenreFilter();
        MoodContext mood = app.getFeedService().getMoodContext();
        if (!active.isEmpty()) {
            binding.btnCategoryFilter.setText("Türler (" + active.size() + ")");
            binding.btnCategoryFilter.setBackgroundResource(R.drawable.bg_ai_badge);
        } else if (mood != MoodContext.BALANCED) {
            binding.btnCategoryFilter.setText(mood.getShortLabel());
            binding.btnCategoryFilter.setBackgroundResource(R.drawable.bg_ai_badge);
        } else {
            binding.btnCategoryFilter.setText("Türler");
            binding.btnCategoryFilter.setBackgroundResource(R.drawable.bg_glass_pill);
        }
    }

    private void updatePlatformFilterBadge() {
        Set<TurkeyPlatform> subscribed = app.getSubscribedPlatforms();
        if (app.isPlatformFilterActive() && !subscribed.isEmpty()) {
            binding.btnPlatformFilter.setText("📺 " + subscribed.size() + " TR");
            binding.btnPlatformFilter.setBackgroundResource(R.drawable.bg_ai_badge);
        } else {
            binding.btnPlatformFilter.setText("📺 TR");
            binding.btnPlatformFilter.setBackgroundResource(R.drawable.bg_glass_pill);
        }
    }

    private void showTurkeyPlatformFilterDialog() {
        TurkeyPlatform[] all = TurkeyPlatform.values();
        String[] labels = new String[all.length];
        Set<TurkeyPlatform> current = new LinkedHashSet<>(app.getSubscribedPlatforms());
        boolean[] checked = new boolean[all.length];
        for (int i = 0; i < all.length; i++) {
            labels[i] = all[i].getDisplayName();
            checked[i] = current.contains(all[i]);
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("🇹🇷 Türkiye Platform Aboneliklerim")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (isChecked) current.add(all[which]);
                    else current.remove(all[which]);
                })
                .setPositiveButton("Sadece Bunları Göster", (dialog, which) -> {
                    app.setSubscribedPlatforms(current);
                    if (current.isEmpty()) {
                        app.setPlatformFilterActive(false);
                        Toast.makeText(requireContext(), "Platform seçilmedi, tüm içerikler gösteriliyor.", Toast.LENGTH_SHORT).show();
                    } else {
                        app.setPlatformFilterActive(true);
                        Toast.makeText(requireContext(),
                                current.size() + " Türkiye platformu filtrelendi!",
                                Toast.LENGTH_SHORT).show();
                    }
                    updatePlatformFilterBadge();
                    initialLoad();
                })
                .setNeutralButton("Tüm İçerikler (Filtre Kapalı)", (dialog, which) -> {
                    app.setSubscribedPlatforms(current);
                    app.setPlatformFilterActive(false);
                    updatePlatformFilterBadge();
                    initialLoad();
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void showCategoryFilterDialog() {
        MediaType activeType = app.getActiveMediaType();
        List<String> allGenres = GenreTranslator.turkishGenresFor(activeType);
        String[] items = allGenres.toArray(new String[0]);
        Set<String> currentSelected = new LinkedHashSet<>(app.getFeedService().getGenreFilter());
        boolean[] checked = new boolean[items.length];
        for (int i = 0; i < items.length; i++) {
            checked[i] = currentSelected.contains(items[i]);
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(activeType.getDisplayName() + " Kategorileri Seç")
                .setMultiChoiceItems(items, checked, (dialog, which, isChecked) -> {
                    if (isChecked) {
                        currentSelected.add(items[which]);
                    } else {
                        currentSelected.remove(items[which]);
                    }
                })
                .setPositiveButton("Uygula", (dialog, which) -> applyCategoryFilter(currentSelected))
                .setNeutralButton("✨ Ruh Hali Modu", (dialog, which) -> showMoodPickerDialog())
                .setNegativeButton("Temizle (Tümü)", (dialog, which) -> applyCategoryFilter(new LinkedHashSet<>()))
                .show();
    }

    private void applyCategoryFilter(Set<String> selectedGenres) {
        searchMode = false;
        MediaType targetType = app.getActiveMediaType();
        app.getFeedService().setGenreFilter(selectedGenres);
        updateCategoryFilterBadge();
        binding.tvSearchText.setText(selectedGenres.isEmpty()
                ? getString(R.string.search_hint)
                : "Kategori: " + String.join(", ", selectedGenres));
        binding.feedLoading.setVisibility(View.VISIBLE);
        binding.emptyStateContainer.setVisibility(View.GONE);

        boolean groupMode = app.isGroupMatchActive();
        boolean platformMode = app.isPlatformFilterActive();
        cancelDwellTracking();
        final Set<Integer> queuedIds = new HashSet<>();
        final Set<String> queuedKeys = new HashSet<>();
        app.getIoExecutor().execute(() -> {
            if (!selectedGenres.isEmpty() && !platformMode) {
                app.getActiveRepository().loadMoreForGenres(selectedGenres);
            }
            List<Anime> filtered;
            if (groupMode) {
                filtered = app.computeGroupMatchFeed(targetType, 20);
            } else if (platformMode) {
                filtered = app.computePlatformFilteredFeed(targetType, 20);
            } else {
                filtered = pullCardsFromFeed(PRELOAD_BATCH, queuedIds, queuedKeys);
            }
            prewarmInitialTurkishTrailers(filtered, 3, 1500L);
            mainHandler.post(() -> {
                if (binding == null || app.getActiveMediaType() != targetType) return;
                binding.feedLoading.setVisibility(View.GONE);
                if (filtered.isEmpty()) {
                    adapter.replaceItems(new ArrayList<>());
                    binding.emptyStateContainer.setVisibility(View.VISIBLE);
                    binding.tvEmptyMessage.setText(groupMode
                            ? "Seçilen kategorilerde ortak izlenmemiş yapım bulunamadı."
                            : "Seçilen kategorilerde yeni "
                            + targetType.getDisplayName().toLowerCase() + " bulunamadı.");
                } else {
                    adapter.replaceItems(filtered);
                    beginTrackingCardView(adapter.getItem(0));
                    Toast.makeText(requireContext(),
                            selectedGenres.isEmpty()
                                    ? "Tüm kategoriler gösteriliyor."
                                    : "Filtrelendi: " + String.join(", ", selectedGenres),
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    @Override
    public void onReaction(Anime anime, Reaction reaction, int position) {
        reactionExecutor.execute(() -> {
            if (app.getSwipePartyEngine().isActive()) {
                app.getSwipePartyEngine().recordLocalReaction(anime, reaction);
            }
            if (app.isGroupMatchActive()) {
                // Ortak modda verilen tepki gruptaki tüm katılımcıların profiline işlenir
                for (User participant : app.getGroupMatchParticipants()) {
                    app.getReactionService().react(participant, anime, reaction);
                }
            } else {
                app.getReactionService().react(app.getCurrentUser(), anime, reaction);
            }
        });

        if (reaction == Reaction.WATCHED
                && anime.getMediaType() != MediaType.MOVIE
                && anime.getEpisodeCount() <= 0) {
            app.getIoExecutor().execute(() -> {
                int resolved = app.getEpisodeCountResolver().resolveTotalEpisodes(anime);
                if (resolved > 0) {
                    reactionExecutor.execute(() -> {
                        List<User> targets = app.isGroupMatchActive()
                                ? new ArrayList<>(app.getGroupMatchParticipants())
                                : Collections.singletonList(app.getCurrentUser());
                        for (User u : targets) {
                            if (u.getLibraryEntry(anime.getId()).isPresent()) {
                                app.getLibraryService().syncTotalEpisodes(u, anime.getId(), resolved);
                                app.getUserRepository().save(u);
                            }
                        }
                    });
                }
            });
        }

        if (reaction == Reaction.WATCHING && anime.getMediaType() != MediaType.MOVIE) {
            showWatchingEpisodePrompt(anime);
            return;
        }

        String msg;
        switch (reaction) {
            case LIKE:
                msg = "Beğenildi (+1): " + anime.getTitle();
                break;
            case DISLIKE:
                msg = "Beğenilmedi (-1): " + anime.getTitle();
                break;
            case WATCHING:
                msg = "İzliyorum (+2) → İzliyorum kütüphanesine eklendi!";
                break;
            case WATCHED:
                msg = "İzledim (+3) → İzledim kütüphanesine aktarıldı!";
                break;
            default:
                msg = "İzlenecek (+2) → İzlenecek kütüphanesine eklendi!";
                break;
        }
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
    }

    private void showWatchingEpisodePrompt(Anime anime) {
        if (binding == null || !isAdded()) return;
        binding.feedViewPager.setUserInputEnabled(false);
        adapter.pauseAll();

        int existingTotal = app.getCurrentUser().getLibraryEntry(anime.getId())
                .map(LibraryEntry::getTotalEpisodes).orElse(0);
        int knownTotal = Math.max(anime.getEpisodeCount(), existingTotal);
        AtomicInteger liveTotal = new AtomicInteger(knownTotal);

        EditText input = new EditText(requireContext());
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(knownTotal > 0 ? "Örn: 4 (0 - " + knownTotal + ")" : "Örn: 4");
        input.setPadding(48, 24, 48, 16);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Kaçıncı Bölümdesin? — " + anime.getTitle())
                .setMessage(knownTotal > 0
                        ? "İzliyorum listesine eklendi. Kaldığın bölümü gir (Toplam " + knownTotal + " bölüm):"
                        : "İzliyorum listesine eklendi. Kaldığın bölümü gir:")
                .setView(input)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String raw = input.getText().toString().trim();
                    if (raw.isEmpty()) {
                        Toast.makeText(requireContext(),
                                "İzliyorum (+2) → İzliyorum kütüphanesine eklendi!",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int parsed;
                    try {
                        parsed = Integer.parseInt(raw);
                    } catch (NumberFormatException e) {
                        return;
                    }
                    final int totalSnapshot = liveTotal.get();
                    final int clamped = totalSnapshot > 0
                            ? Math.max(0, Math.min(parsed, totalSnapshot))
                            : Math.max(0, parsed);
                    reactionExecutor.execute(() -> {
                        List<User> targets = app.isGroupMatchActive()
                                ? new ArrayList<>(app.getGroupMatchParticipants())
                                : Collections.singletonList(app.getCurrentUser());
                        LibraryEntry lastUpdated = null;
                        for (User u : targets) {
                            lastUpdated = app.getLibraryService()
                                    .upsertWatchingWithEpisode(u, anime, clamped, totalSnapshot);
                            app.getUserRepository().save(u);
                        }
                        final LibraryEntry finalEntry = lastUpdated;
                        mainHandler.post(() -> {
                            if (!isAdded() || finalEntry == null) return;
                            int savedWatched = finalEntry.getWatchedEpisodes();
                            int savedTotal = finalEntry.getTotalEpisodes();
                            String toastText;
                            if (savedTotal > 0 && finalEntry.getStatus() == WatchStatus.COMPLETED) {
                                toastText = savedWatched + " / " + savedTotal + " blm → İzledim olarak tamamlandı!";
                            } else if (savedTotal > 0) {
                                toastText = savedWatched + " / " + savedTotal + ". bölüm kaydedildi!";
                            } else {
                                toastText = savedWatched + ". bölüm kaydedildi!";
                            }
                            Toast.makeText(requireContext(), toastText, Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .setNegativeButton("Şimdilik Geç", (d, w) ->
                        Toast.makeText(requireContext(),
                                "İzliyorum (+2) → İzliyorum kütüphanesine eklendi!",
                                Toast.LENGTH_SHORT).show())
                .setOnDismissListener(d -> {
                    if (binding != null) {
                        binding.feedViewPager.setUserInputEnabled(true);
                        adapter.setActivePosition(binding.feedViewPager.getCurrentItem());
                    }
                });

        AlertDialog dialog = builder.show();

        if (knownTotal <= 0) {
            app.getIoExecutor().execute(() -> {
                int resolved = app.getEpisodeCountResolver().resolveTotalEpisodes(anime);
                if (resolved > 0) {
                    liveTotal.set(resolved);
                    app.getRoomAnimeRepository().updateEpisodeCount(anime.getId(), resolved);
                    reactionExecutor.execute(() -> {
                        List<User> targets = app.isGroupMatchActive()
                                ? new ArrayList<>(app.getGroupMatchParticipants())
                                : Collections.singletonList(app.getCurrentUser());
                        for (User u : targets) {
                            if (u.getLibraryEntry(anime.getId()).isPresent()) {
                                app.getLibraryService().syncTotalEpisodes(u, anime.getId(), resolved);
                                app.getUserRepository().save(u);
                            }
                        }
                    });
                    mainHandler.post(() -> {
                        if (isAdded() && dialog.isShowing()) {
                            dialog.setMessage("İzliyorum listesine eklendi. Kaldığın bölümü gir (Toplam "
                                    + resolved + " bölüm):");
                            input.setHint("Örn: 4 (0 - " + resolved + ")");
                        }
                    });
                }
            });
        }
    }

    @Override
    public void onUndoReaction(Anime anime, Reaction reaction, int position) {
        reactionExecutor.execute(() -> {
            if (app.isGroupMatchActive()) {
                for (User participant : app.getGroupMatchParticipants()) {
                    app.getReactionService().undo(participant, anime, reaction);
                }
            } else {
                app.getReactionService().undo(app.getCurrentUser(), anime, reaction);
            }
        });

        String msg;
        switch (reaction) {
            case LIKE:
                msg = "Beğeni geri alındı: " + anime.getTitle();
                break;
            case DISLIKE:
                msg = "Beğenmeme geri alındı: " + anime.getTitle();
                break;
            default:
                msg = "Kütüphaneden çıkarıldı: " + anime.getTitle();
                break;
        }
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onOpenDetail(Anime anime) {
        // PDF Bölüm 3: Panel açıkken kartlar arası kaydırma kapatılır (kaydırma çakışması önlenir)
        binding.feedViewPager.setUserInputEnabled(false);
        adapter.pauseAll();
        DetailSheet sheet = DetailSheet.newInstance(anime.getId());
        sheet.setOnDismissCallback(() -> {
            if (binding != null) {
                binding.feedViewPager.setUserInputEnabled(true);
                adapter.setActivePosition(binding.feedViewPager.getCurrentItem());
            }
        });
        sheet.show(getChildFragmentManager(), "anime_detail");
    }

    @Override
    public void onWhyRecommended(Anime anime) {
        if (app.isGroupMatchActive()) {
            GroupMatchResult match = app.getGroupMatchResult(anime.getId());
            if (match != null) {
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Ortak Eşleşme (%" + match.getMatchPercent() + ") — " + anime.getTitle())
                        .setMessage(match.getExplanation())
                        .setPositiveButton("Harika!", null)
                        .show();
                return;
            }
        }
        app.getIoExecutor().execute(() -> {
            String reason = app.getLlmService().explainRecommendation(anime, app.getCurrentUser().getTasteProfile());
            mainHandler.post(() -> {
                if (!isAdded()) return;
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Neden Önerildi? — " + anime.getTitle())
                        .setMessage(reason)
                        .setPositiveButton("Tamam", null)
                        .show();
            });
        });
    }

    @Override
    public boolean canAutoPlayVideo() {
        if (!app.isWifiOnlyAutoPlay()) {
            return true;
        }
        ConnectivityManager cm = (ConnectivityManager) requireContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    @Override
    public void onPause() {
        super.onPause();
        flushActiveDwellTime();
        if (adapter != null) {
            adapter.pauseAll();
        }
        if (app != null) {
            java.util.Set<Integer> activeIds = adapter != null
                    ? adapter.getActiveWindowIds() : java.util.Collections.emptySet();
            app.getIoExecutor().execute(() -> {
                if (app.isGroupMatchActive()) {
                    for (User participant : app.getGroupMatchParticipants()) {
                        app.getUserRepository().save(participant);
                    }
                } else {
                    app.getUserRepository().save(app.getCurrentUser());
                }
            });
            app.pruneCacheAsync(activeIds);
        }
    }

    @Override
    public void onDestroyView() {
        if (app != null) {
            app.getSwipePartyEngine().removeListener(swipePartyListener);
        }
        super.onDestroyView();
        cancelDwellTracking();
        if (adapter != null) {
            adapter.releaseAll();
        }
        binding = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        reactionExecutor.shutdown();
    }
}

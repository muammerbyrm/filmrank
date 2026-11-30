package com.animeswipe.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.databinding.ItemAnimeCardBinding;
import com.animeswipe.media.ClipPreview;
import com.animeswipe.media.HookScene;
import com.animeswipe.media.HookSceneResolver;
import com.animeswipe.media.MediaPreview;
import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.media.TrailerPreview;
import com.animeswipe.media.TurkishTrailerResolver;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * Her kartın video yaşam döngüsünü (ExoPlayer MP4 klip + YouTube IFrame 13.1.0 +
 * Kanca Sahnesi ısı haritası döngüsü + resmi Türkiye stüdyo aday zinciri +
 * sessiz ön-tamponlama + tam ekran / 16:9 altyazı kadrajı) tek başına yöneten denetleyici.
 */
public class TrailerPlayerController {
    private static final String TAG = "AnimeSwipeVideo";
    private static final long MASK_FADE_MS = 240L;
    private static final long ACTIVE_SWAP_WINDOW_MS = 7000L;
    private static final long REVEAL_SAFETY_TIMEOUT_MS = 1450L;
    private static final float BEZEL_CLEAR_ADVANCE_SEC = 0.70f;

    public interface HostCallbacks {
        boolean isGlobalMuted();
        void toggleGlobalMuted();
        boolean isGlobalSubtitleFraming();
        void toggleGlobalSubtitleFraming();
        boolean canAutoPlayVideo();
    }

    private final ItemAnimeCardBinding binding;
    private final AnimeSwipeApp app;
    private final Handler mainHandler;
    private final HostCallbacks host;

    private ExoPlayer exoPlayer;
    private YouTubePlayer youtubePlayer;
    private boolean youtubeInitialized = false;
    private Anime boundAnime;
    private int boundAnimeId = -1;
    private String pendingYoutubeId;
    private String loadedYoutubeId;
    private String fallbackYoutubeUrl;
    private HookScene hookScene;
    private List<TurkishTrailerResolver.Candidate> candidateChain = new ArrayList<>();
    private int candidateIndex = 0;
    private TurkishTrailerResolver.AudioType currentAudioType = TurkishTrailerResolver.AudioType.ORIGINAL;
    private boolean playingFullTrailer = false;
    private float videoDurationSec = 0f;
    private long activeStartWallTimeMs = 0L;
    private boolean shouldPlayWhenReady;
    private boolean userPaused = false;
    private boolean warmBufferingMode = false;
    private boolean warmBufferedReady = false;
    private boolean embedRestricted = false;
    private boolean youtubePlayingState = false;
    private boolean youtubeFrameRevealed = false;
    private float revealBaseSecond = -1f;
    private final Runnable revealSafetyFallback = () -> {
        if (shouldPlayWhenReady && !userPaused && youtubePlayingState && !youtubeFrameRevealed) {
            youtubeFrameRevealed = true;
            revealVideoSmoothly();
        }
    };

    private final Runnable exoProgressTicker = new Runnable() {
        @Override
        public void run() {
            if (exoPlayer != null && shouldPlayWhenReady && exoPlayer.isPlaying()) {
                long dur = exoPlayer.getDuration();
                long pos = exoPlayer.getCurrentPosition();
                if (dur > 0) {
                    binding.videoProgressBar.setProgress((int) ((pos * 1000L) / dur));
                }
                mainHandler.postDelayed(this, 100L);
            }
        }
    };

    public TrailerPlayerController(ItemAnimeCardBinding binding, AnimeSwipeApp app,
                                   Lifecycle lifecycle, Handler mainHandler, HostCallbacks host) {
        this.binding = binding;
        this.app = app;
        this.mainHandler = mainHandler;
        this.host = host;

        this.binding.youtubePlayerView.setEnableAutomaticInitialization(false);
        lifecycle.addObserver(binding.youtubePlayerView);

        this.binding.videoCanvas.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyYoutubeCinemaScale());
        this.binding.youtubePlayerView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyYoutubeCinemaScale());
        this.binding.bottomInfoPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyYoutubeCinemaScale());
    }

    public int getBoundAnimeId() {
        return boundAnimeId;
    }

    public void bind(Anime anime, boolean isActive, boolean warmAhead) {
        this.boundAnime = anime;
        this.boundAnimeId = anime.getId();
        this.shouldPlayWhenReady = isActive;
        this.userPaused = false;
        this.warmBufferingMode = !isActive && warmAhead;
        this.warmBufferedReady = false;
        this.candidateChain = new ArrayList<>();
        this.candidateIndex = 0;
        this.currentAudioType = TurkishTrailerResolver.AudioType.ORIGINAL;
        this.playingFullTrailer = false;
        this.embedRestricted = false;
        this.youtubePlayingState = false;
        this.youtubeFrameRevealed = false;
        this.revealBaseSecond = -1f;
        mainHandler.removeCallbacks(revealSafetyFallback);
        this.videoDurationSec = 0f;
        this.activeStartWallTimeMs = isActive ? System.currentTimeMillis() : 0L;
        this.loadedYoutubeId = null;
        this.hookScene = null;
        this.fallbackYoutubeUrl = anime.hasTrailer()
                ? "https://www.youtube.com/watch?v=" + anime.getTrailerYoutubeId()
                : null;

        mainHandler.removeCallbacks(exoProgressTicker);
        binding.videoProgressBar.setProgress(0);
        releaseExoPlayer();
        pendingYoutubeId = null;
        if (youtubePlayer != null) {
            youtubePlayer.pause();
        }
        binding.clipPlayerView.setVisibility(View.GONE);
        binding.youtubePlayerView.setVisibility(View.GONE);
        binding.btnMuteToggle.setVisibility(View.GONE);
        binding.btnHookBadge.setVisibility(View.GONE);
        binding.btnSwitchOriginal.setVisibility(View.GONE);
        binding.btnAspectToggle.setVisibility(View.GONE);
        binding.btnOpenYoutube.setVisibility(View.GONE);

        showPosterMaskImmediate();
        hidePauseIndicatorImmediate();

        if (isActive || warmAhead) {
            prepareMedia(isActive, warmAhead);
        }

        binding.btnMuteToggle.setOnClickListener(v -> host.toggleGlobalMuted());
        binding.videoTouchOverlay.setOnClickListener(v -> toggleUserPause());
        binding.btnHookBadge.setOnClickListener(v -> toggleHookVsFull());
        binding.btnSwitchOriginal.setOnClickListener(v -> reportWrongTrailerAndSwitchToOriginal());
        binding.btnAspectToggle.setOnClickListener(v -> host.toggleGlobalSubtitleFraming());
        binding.btnOpenYoutube.setOnClickListener(v -> openExternalYoutube());
    }

    private void prepareMedia(boolean playNow, boolean warmAhead) {
        if (boundAnime == null) return;
        String clipSource = app.getClipCatalog().findClipFor(boundAnime);
        MediaPreview preview = MediaPreview.of(boundAnime, clipSource);
        boolean autoPlayAllowed = host.canAutoPlayVideo();

        if (preview instanceof ClipPreview && autoPlayAllowed) {
            bindClipPreview((ClipPreview) preview, boundAnime, playNow);
        } else if (preview instanceof TrailerPreview && autoPlayAllowed) {
            bindTrailerPreview((TrailerPreview) preview, playNow, warmAhead);
        } else if (autoPlayAllowed && app.getTrailerLanguagePreference().searchesTurkishTrailer()
                && boundAnime.getMediaType() != MediaType.ANIME) {
            // Film/Dizide API fragman ID'si eksikse seçili TR dil tercihine göre resmi/doğrulanmış TR fragman ara
            TrailerLanguagePreference pref = app.getTrailerLanguagePreference();
            TurkishTrailerResolver.Result cachedTr = app.getTurkishTrailerResolver().getCached(boundAnime.getId(), pref);
            if (cachedTr != null && cachedTr.isTurkish() && cachedTr.getYoutubeId() != null) {
                bindTrailerPreview(new TrailerPreview(cachedTr.getYoutubeId(), boundAnime.getPosterUrl()),
                        playNow, warmAhead);
            } else {
                showPosterOnly(false);
                if (cachedTr == null) {
                    final Anime target = boundAnime;
                    app.getTurkishTrailerResolver().resolveAsync(target, pref, app.getIoExecutor(), (itemId, trRes) -> {
                        if (!trRes.isTurkish() || trRes.getYoutubeId() == null) return;
                        mainHandler.post(() -> {
                            if (boundAnimeId == itemId && app.getTrailerLanguagePreference() == pref) {
                                bindTrailerPreview(new TrailerPreview(trRes.getYoutubeId(), target.getPosterUrl()),
                                        shouldPlayWhenReady, warmBufferingMode);
                            }
                        });
                    });
                }
            }
        } else {
            showPosterOnly(boundAnime.hasTrailer());
        }
    }

    private void bindClipPreview(ClipPreview clip, Anime anime, boolean playNow) {
        Context context = binding.getRoot().getContext();
        Uri uri = resolveClipUri(context, clip);
        if (uri == null) {
            if (anime.hasTrailer()) {
                bindTrailerPreview(new TrailerPreview(anime.getTrailerYoutubeId(), anime.getPosterUrl()),
                        playNow, !playNow);
            } else {
                showPosterOnly(false);
            }
            return;
        }

        binding.clipPlayerView.setVisibility(View.VISIBLE);
        binding.btnMuteToggle.setVisibility(View.VISIBLE);
        binding.btnHookBadge.setVisibility(View.GONE);
        updateMuteUi();

        if (exoPlayer == null) {
            exoPlayer = new ExoPlayer.Builder(context).build();
            binding.clipPlayerView.setPlayer(exoPlayer);
            exoPlayer.setRepeatMode(Player.REPEAT_MODE_ONE);
            exoPlayer.setVolume(playNow && !host.isGlobalMuted() ? 1f : 0f);
            exoPlayer.setMediaItem(MediaItem.fromUri(uri));
            exoPlayer.addListener(new Player.Listener() {
                @Override
                public void onRenderedFirstFrame() {
                    if (shouldPlayWhenReady) {
                        revealVideoSmoothly();
                    }
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (isPlaying && shouldPlayWhenReady) {
                        revealVideoSmoothly();
                        mainHandler.removeCallbacks(exoProgressTicker);
                        mainHandler.post(exoProgressTicker);
                    }
                }

                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    Log.e(TAG, "ExoPlayer error for " + anime.getTitle(), error);
                    releaseExoPlayer();
                    binding.clipPlayerView.setVisibility(View.GONE);
                    showPosterMaskImmediate();
                    if (anime.hasTrailer()) {
                        bindTrailerPreview(new TrailerPreview(anime.getTrailerYoutubeId(), anime.getPosterUrl()),
                                shouldPlayWhenReady, warmBufferingMode);
                    } else {
                        showPosterOnly(false);
                    }
                }
            });
            exoPlayer.prepare();
        }
        exoPlayer.setPlayWhenReady(playNow);
    }

    private static Uri resolveClipUri(Context context, ClipPreview clip) {
        if (clip.isLocalRawResource()) {
            int resId = context.getResources().getIdentifier(
                    clip.getRawResourceName(), "raw", context.getPackageName());
            if (resId == 0) return null;
            return Uri.parse("android.resource://" + context.getPackageName() + "/" + resId);
        }
        return Uri.parse(clip.getSourceUrl());
    }

    private void bindTrailerPreview(TrailerPreview trailer, boolean playNow, boolean warmAhead) {
        String effectiveYoutubeId = trailer.getYoutubeId();
        this.candidateChain = new ArrayList<>();
        this.candidateIndex = 0;
        this.currentAudioType = TurkishTrailerResolver.AudioType.ORIGINAL;
        this.candidateChain.add(new TurkishTrailerResolver.Candidate(
                trailer.getYoutubeId(), TurkishTrailerResolver.AudioType.ORIGINAL, 1));

        // Film/Dizide seçili dil tercihi TR Dublaj veya TR Altyazı ise Türkçe fragman çöz;
        // İngilizce/Orijinal modunda veya Animelerde asla dış YouTube araması yapılmaz
        TrailerLanguagePreference pref = app.getTrailerLanguagePreference();
        if (pref.searchesTurkishTrailer() && boundAnime != null
                && boundAnime.getMediaType() != MediaType.ANIME) {
            TurkishTrailerResolver.Result cachedTr = app.getTurkishTrailerResolver().getCached(boundAnime.getId(), pref);
            if (cachedTr != null && !cachedTr.getCandidates().isEmpty()) {
                this.candidateChain = new ArrayList<>(cachedTr.getCandidates());
                this.candidateIndex = 0;
                TurkishTrailerResolver.Candidate primary = candidateChain.get(0);
                effectiveYoutubeId = primary.getYoutubeId();
                this.currentAudioType = primary.getAudioType();
                this.fallbackYoutubeUrl = "https://www.youtube.com/watch?v=" + effectiveYoutubeId;
            } else if (cachedTr == null) {
                final Anime targetAnime = boundAnime;
                app.getTurkishTrailerResolver().resolveAsync(targetAnime, pref, app.getIoExecutor(), (itemId, trResult) -> {
                    if (!trResult.isTurkish() || trResult.getCandidates().isEmpty()) return;
                    String trId = trResult.getYoutubeId();
                    app.getHookSceneResolver().preloadAsync(trId, app.getIoExecutor(), null);
                    mainHandler.post(() -> {
                        if (boundAnimeId != itemId || app.getTrailerLanguagePreference() != pref) return;
                        applyResolvedTurkishResult(trResult);
                    });
                });
            }
        }

        String youtubeId = effectiveYoutubeId;
        this.pendingYoutubeId = youtubeId;
        this.shouldPlayWhenReady = playNow;
        this.warmBufferingMode = !playNow && warmAhead;

        HookScene cachedHook = app.getHookSceneResolver().getCached(youtubeId);
        this.hookScene = cachedHook != null ? cachedHook : HookSceneResolver.fallbackForDuration(0f);

        if (cachedHook == null) {
            app.getHookSceneResolver().preloadAsync(youtubeId, app.getIoExecutor(), (resolvedId, resolvedHook) ->
                    mainHandler.post(() -> {
                        if (!resolvedId.equals(pendingYoutubeId)) return;
                        hookScene = resolvedHook;
                        updateHookBadgeUi();
                        if (!shouldPlayWhenReady && !playingFullTrailer && youtubePlayer != null) {
                            youtubePlayer.mute();
                            youtubePlayer.setVolume(0);
                            warmBufferedReady = false;
                            loadedYoutubeId = resolvedId;
                            youtubePlayer.cueVideo(resolvedId, resolvedHook.getStartSec());
                        }
                    }));
        }

        binding.youtubePlayerView.setVisibility(View.VISIBLE);
        binding.btnMuteToggle.setVisibility(View.VISIBLE);
        binding.btnHookBadge.setVisibility(View.VISIBLE);
        binding.btnAspectToggle.setVisibility(View.VISIBLE);
        binding.btnOpenYoutube.setVisibility(View.GONE);
        updateMuteUi();
        updateHookBadgeUi();
        updateAspectBadgeUi();
        applyYoutubeCinemaScale();

        float startSec = playingFullTrailer ? 0f : hookScene.getStartSec();

        if (youtubePlayer != null) {
            startOrWarmBufferYoutube(youtubePlayer, youtubeId, startSec, playNow);
            return;
        }
        if (youtubeInitialized) {
            return;
        }

        Context context = binding.getRoot().getContext();
        boolean trCaptions = app.getTrailerLanguagePreference().usesTurkishMetadata();
        IFramePlayerOptions options = new IFramePlayerOptions.Builder(context)
                .controls(0)
                .modestBranding(1)
                .rel(0)
                .autoplay(1)
                .mute(playNow && !host.isGlobalMuted() ? 0 : 1)
                .ivLoadPolicy(3)
                .langPref(trCaptions ? "tr" : "en")
                .ccLoadPolicy(trCaptions ? 1 : 0)
                .fullscreen(0)
                .build();

        binding.youtubePlayerView.post(() -> {
            if (youtubeInitialized || pendingYoutubeId == null) return;
            youtubeInitialized = true;
            binding.youtubePlayerView.initialize(new AbstractYouTubePlayerListener() {
                @Override
                public void onReady(@NonNull YouTubePlayer player) {
                    youtubePlayer = player;
                    applyYoutubeCinemaScale();
                    if (pendingYoutubeId != null) {
                        float initialSec = playingFullTrailer || hookScene == null ? 0f : hookScene.getStartSec();
                        startOrWarmBufferYoutube(player, pendingYoutubeId, initialSec, shouldPlayWhenReady);
                    }
                }

                @Override
                public void onVideoDuration(@NonNull YouTubePlayer player, float duration) {
                    videoDurationSec = duration;
                    if (hookScene == null || hookScene.getSource() != HookScene.Source.HEATMAP) {
                        HookScene refined = HookSceneResolver.fallbackForDuration(duration);
                        boolean initialOvershot = hookScene != null
                                && duration > 0f && hookScene.getStartSec() >= duration - 6f;
                        hookScene = refined;
                        mainHandler.post(TrailerPlayerController.this::updateHookBadgeUi);
                        if (initialOvershot && !playingFullTrailer) {
                            player.seekTo(refined.getStartSec());
                        }
                    }
                }

                @Override
                public void onCurrentSecond(@NonNull YouTubePlayer player, float second) {
                    if (!shouldPlayWhenReady || userPaused) return;
                    if (youtubePlayingState && !youtubeFrameRevealed) {
                        if (revealBaseSecond < 0f) {
                            revealBaseSecond = second;
                        }
                        if (second >= Math.max(0.75f, revealBaseSecond + BEZEL_CLEAR_ADVANCE_SEC)) {
                            youtubeFrameRevealed = true;
                            mainHandler.removeCallbacks(revealSafetyFallback);
                            mainHandler.post(TrailerPlayerController.this::revealVideoSmoothly);
                        }
                    }
                    if (!playingFullTrailer && hookScene != null) {
                        if (second >= hookScene.getEndSec()) {
                            binding.videoProgressBar.setProgress(0);
                            player.seekTo(hookScene.getStartSec());
                            return;
                        }
                        float elapsed = Math.max(0f, second - hookScene.getStartSec());
                        int progress = (int) Math.min(1000f, (elapsed / hookScene.getWindowDuration()) * 1000f);
                        binding.videoProgressBar.setProgress(progress);
                    } else if (videoDurationSec > 0f) {
                        int progress = (int) Math.min(1000f, (second / videoDurationSec) * 1000f);
                        binding.videoProgressBar.setProgress(progress);
                    }
                }

                @Override
                public void onStateChange(@NonNull YouTubePlayer player,
                                          @NonNull PlayerConstants.PlayerState state) {
                    if (pendingYoutubeId == null) return;
                    if (state == PlayerConstants.PlayerState.PLAYING) {
                        if (shouldPlayWhenReady && !userPaused) {
                            warmBufferedReady = true;
                            youtubePlayingState = true;
                            applyYoutubeMute(player);
                            if (!youtubeFrameRevealed) {
                                // YouTube başlangıç siyah karesi ve merkez simgesi kaybolana kadar afiş maskesini koru
                                mainHandler.removeCallbacks(revealSafetyFallback);
                                mainHandler.postDelayed(revealSafetyFallback, REVEAL_SAFETY_TIMEOUT_MS);
                            }
                        } else if (userPaused) {
                            youtubePlayingState = false;
                            player.pause();
                        } else if (warmBufferingMode) {
                            warmBufferedReady = true;
                            youtubePlayingState = false;
                            player.mute();
                            player.setVolume(0);
                            player.pause();
                        } else {
                            youtubePlayingState = false;
                            player.pause();
                        }
                    } else if (state == PlayerConstants.PlayerState.VIDEO_CUED) {
                        if (warmBufferingMode && !shouldPlayWhenReady) {
                            warmBufferedReady = true;
                        } else if (shouldPlayWhenReady && !userPaused) {
                            applyYoutubeMute(player);
                            player.play();
                        }
                    } else if (state == PlayerConstants.PlayerState.ENDED && shouldPlayWhenReady && !userPaused) {
                        binding.videoProgressBar.setProgress(0);
                        float loopTarget = playingFullTrailer || hookScene == null ? 0f : hookScene.getStartSec();
                        player.seekTo(loopTarget);
                        player.play();
                    }
                }

                @Override
                public void onError(@NonNull YouTubePlayer player,
                                    @NonNull PlayerConstants.PlayerError error) {
                    Log.e(TAG, "YouTube embed hatası (" + error + ") video=" + pendingYoutubeId);
                    if (tryNextCandidate()) {
                        return;
                    }
                    embedRestricted = true;
                    mainHandler.post(() -> showPosterOnly(fallbackYoutubeUrl != null));
                }
            }, false, options);
        });
    }

    private void startOrWarmBufferYoutube(YouTubePlayer player, String youtubeId, float startSec, boolean playNow) {
        if (playNow) {
            applyYoutubeMute(player);
            if (!youtubeId.equals(loadedYoutubeId)) {
                loadedYoutubeId = youtubeId;
                warmBufferedReady = false;
                player.loadVideo(youtubeId, startSec);
            } else if (!userPaused) {
                player.play();
            }
        } else if (warmBufferingMode) {
            player.mute();
            player.setVolume(0);
            if (!youtubeId.equals(loadedYoutubeId)) {
                loadedYoutubeId = youtubeId;
                warmBufferedReady = false;
                player.cueVideo(youtubeId, startSec);
            }
        }
    }

    private void toggleUserPause() {
        if (embedRestricted || !shouldPlayWhenReady) return;
        boolean hasExo = exoPlayer != null && binding.clipPlayerView.getVisibility() == View.VISIBLE;
        boolean hasYt = youtubePlayer != null && binding.youtubePlayerView.getVisibility() == View.VISIBLE;
        if (!hasExo && !hasYt) return;

        userPaused = !userPaused;
        if (userPaused) {
            mainHandler.removeCallbacks(exoProgressTicker);
            if (hasExo) {
                exoPlayer.setPlayWhenReady(false);
            }
            if (hasYt) {
                youtubePlayer.pause();
            }
            showPauseIndicatorAnimated();
        } else {
            hidePauseIndicatorAnimated();
            if (hasExo) {
                exoPlayer.setVolume(host.isGlobalMuted() ? 0f : 1f);
                exoPlayer.setPlayWhenReady(true);
                mainHandler.post(exoProgressTicker);
            }
            if (hasYt) {
                applyYoutubeMute(youtubePlayer);
                youtubePlayer.play();
            }
        }
    }

    private void showPauseIndicatorAnimated() {
        binding.ivPauseIndicator.animate().cancel();
        binding.ivPauseIndicator.setVisibility(View.VISIBLE);
        binding.ivPauseIndicator.setAlpha(0f);
        binding.ivPauseIndicator.setScaleX(0.84f);
        binding.ivPauseIndicator.setScaleY(0.84f);
        binding.ivPauseIndicator.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .start();
    }

    private void hidePauseIndicatorAnimated() {
        binding.ivPauseIndicator.animate().cancel();
        if (binding.ivPauseIndicator.getVisibility() == View.VISIBLE) {
            binding.ivPauseIndicator.animate()
                    .alpha(0f)
                    .setDuration(130L)
                    .withEndAction(() -> binding.ivPauseIndicator.setVisibility(View.GONE))
                    .start();
        }
    }

    private void hidePauseIndicatorImmediate() {
        binding.ivPauseIndicator.animate().cancel();
        binding.ivPauseIndicator.setAlpha(0f);
        binding.ivPauseIndicator.setVisibility(View.GONE);
    }

    private void toggleHookVsFull() {
        if (youtubePlayer == null || hookScene == null) return;
        playingFullTrailer = !playingFullTrailer;
        updateHookBadgeUi();
        binding.videoProgressBar.setProgress(0);
        youtubePlayer.seekTo(playingFullTrailer ? 0f : hookScene.getStartSec());
        if (shouldPlayWhenReady) {
            youtubePlayer.play();
        }
    }

    private void applyResolvedTurkishResult(TurkishTrailerResolver.Result trResult) {
        List<TurkishTrailerResolver.Candidate> candidates = trResult.getCandidates();
        if (candidates.isEmpty()) return;
        this.candidateChain = new ArrayList<>(candidates);
        this.candidateIndex = 0;
        TurkishTrailerResolver.Candidate primary = candidates.get(0);

        if (youtubePlayer == null) {
            applyCandidateMetadata(primary);
            return;
        }
        boolean withinSwapWindow = activeStartWallTimeMs == 0L
                || (System.currentTimeMillis() - activeStartWallTimeMs) < ACTIVE_SWAP_WINDOW_MS;
        boolean canSwapActive = shouldPlayWhenReady
                && !currentAudioType.isTurkish()
                && (withinSwapWindow || !warmBufferedReady);
        if (!shouldPlayWhenReady || canSwapActive) {
            switchToCandidate(primary);
        }
    }

    private boolean tryNextCandidate() {
        while (candidateIndex + 1 < candidateChain.size()) {
            candidateIndex++;
            TurkishTrailerResolver.Candidate next = candidateChain.get(candidateIndex);
            if (next.getYoutubeId() != null && !next.getYoutubeId().equals(pendingYoutubeId)) {
                mainHandler.post(() -> switchToCandidate(next));
                return true;
            }
        }
        return false;
    }

    private void applyCandidateMetadata(TurkishTrailerResolver.Candidate candidate) {
        this.currentAudioType = candidate.getAudioType();
        this.pendingYoutubeId = candidate.getYoutubeId();
        this.fallbackYoutubeUrl = "https://www.youtube.com/watch?v=" + candidate.getYoutubeId();
        HookScene cached = app.getHookSceneResolver().getCached(candidate.getYoutubeId());
        this.hookScene = cached != null ? cached : HookSceneResolver.fallbackForDuration(0f);
        updateHookBadgeUi();
        updateAspectBadgeUi();
        applyYoutubeCinemaScale();
    }

    private void switchToCandidate(TurkishTrailerResolver.Candidate candidate) {
        youtubePlayingState = false;
        youtubeFrameRevealed = false;
        revealBaseSecond = -1f;
        mainHandler.removeCallbacks(revealSafetyFallback);
        showPosterMaskImmediate();
        applyCandidateMetadata(candidate);
        if (youtubePlayer != null) {
            float startSec = playingFullTrailer || hookScene == null ? 0f : hookScene.getStartSec();
            startOrWarmBufferYoutube(youtubePlayer, candidate.getYoutubeId(), startSec, shouldPlayWhenReady);
        }
    }

    private void reportWrongTrailerAndSwitchToOriginal() {
        if (boundAnime == null) return;
        String badId = pendingYoutubeId;
        if (badId != null && currentAudioType.isTurkish()) {
            app.getTrailerBlacklistStore().blacklist(badId);
            app.getTurkishTrailerResolver().invalidateCacheFor(boundAnime.getId());
        }
        if (boundAnime.hasTrailer() && !boundAnime.getTrailerYoutubeId().equals(badId)) {
            switchToCandidate(new TurkishTrailerResolver.Candidate(
                    boundAnime.getTrailerYoutubeId(),
                    TurkishTrailerResolver.AudioType.ORIGINAL,
                    1,
                    ""));
            android.widget.Toast.makeText(
                    binding.getRoot().getContext(),
                    "Kara listeye alındı — orijinal fragmana geçildi.",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    public void syncFramingState() {
        updateAspectBadgeUi();
        applyYoutubeCinemaScale();
    }

    private void updateAspectBadgeUi() {
        binding.btnAspectToggle.setText(host.isGlobalSubtitleFraming() ? "▭ Altyazı" : "⛶ Tam Ekran");
    }

    private void updateHookBadgeUi() {
        String audioPrefix;
        switch (currentAudioType) {
            case TR_DUBLAJ:
                audioPrefix = "🎙 TR Dublaj • ";
                break;
            case TR_ALTYAZI:
                audioPrefix = "💬 TR Altyazı • ";
                break;
            case TR_GENERIC:
                audioPrefix = "🇹🇷 TR • ";
                break;
            default:
                audioPrefix = "";
                break;
        }
        if (hookScene == null) {
            binding.btnHookBadge.setText(audioPrefix + "⚡ Kanca");
        } else if (playingFullTrailer) {
            binding.btnHookBadge.setText(audioPrefix + "▶ Baştan");
        } else {
            String tag = audioPrefix.isEmpty()
                    ? (hookScene.getSource() == HookScene.Source.HEATMAP ? "⚡ Kanca • " : "⚡ Doruk • ")
                    : "⚡ ";
            binding.btnHookBadge.setText(audioPrefix + tag + hookScene.formatStartTime());
        }
        boolean canSwitchOriginal = currentAudioType.isTurkish()
                && boundAnime != null
                && boundAnime.hasTrailer()
                && !boundAnime.getTrailerYoutubeId().equals(pendingYoutubeId);
        binding.btnSwitchOriginal.setVisibility(canSwitchOriginal ? View.VISIBLE : View.GONE);
    }

    private void applyYoutubeCinemaScale() {
        int canvasH = binding.videoCanvas.getHeight();
        int playerH = binding.youtubePlayerView.getHeight();
        if (canvasH <= 0 || playerH <= 0) return;

        if (host.isGlobalSubtitleFraming()) {
            Context ctx = binding.videoCanvas.getContext();
            float topBound = dpToPx(ctx, app.isGroupMatchActive() ? 216 : 176);
            int bottomPanelTop = binding.bottomInfoPanel.getTop();
            float bottomBound = bottomPanelTop > 0
                    ? bottomPanelTop - dpToPx(ctx, 10)
                    : canvasH - dpToPx(ctx, 235);
            float targetCenterY = (topBound + Math.max(topBound + playerH, bottomBound)) / 2f;
            float shiftY = targetCenterY - (canvasH / 2f);

            binding.youtubePlayerView.setScaleX(1.0f);
            binding.youtubePlayerView.setScaleY(1.0f);
            binding.youtubePlayerView.setTranslationY(shiftY);
        } else {
            float fillRatio = (float) canvasH / (float) playerH;
            float scale = Math.max(1.0f, Math.min(2.65f, fillRatio));
            binding.youtubePlayerView.setTranslationY(0f);
            binding.youtubePlayerView.setScaleX(scale);
            binding.youtubePlayerView.setScaleY(scale);
        }
    }

    private void showPosterMaskImmediate() {
        binding.ivPosterMask.animate().cancel();
        binding.ivPosterMask.setAlpha(1f);
        binding.ivPosterMask.setVisibility(View.VISIBLE);
    }

    private void revealVideoSmoothly() {
        if (binding.ivPosterMask.getVisibility() == View.VISIBLE && binding.ivPosterMask.getAlpha() > 0f) {
            binding.ivPosterMask.animate()
                    .alpha(0f)
                    .setDuration(MASK_FADE_MS)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .withEndAction(() -> binding.ivPosterMask.setVisibility(View.INVISIBLE))
                    .start();
        }
    }

    private void showPosterOnly(boolean hasExternalYoutube) {
        userPaused = false;
        hidePauseIndicatorImmediate();
        showPosterMaskImmediate();
        binding.clipPlayerView.setVisibility(View.GONE);
        binding.youtubePlayerView.setVisibility(View.GONE);
        binding.btnMuteToggle.setVisibility(View.GONE);
        binding.btnHookBadge.setVisibility(View.GONE);
        binding.btnSwitchOriginal.setVisibility(View.GONE);
        binding.btnAspectToggle.setVisibility(View.GONE);
        binding.btnOpenYoutube.setVisibility(hasExternalYoutube ? View.VISIBLE : View.GONE);
    }

    private void applyYoutubeMute(YouTubePlayer player) {
        if (host.isGlobalMuted()) {
            player.mute();
        } else {
            player.unMute();
            player.setVolume(100);
        }
    }

    public void syncMuteState() {
        if (!shouldPlayWhenReady) {
            updateMuteUi();
            return;
        }
        if (exoPlayer != null) {
            exoPlayer.setVolume(host.isGlobalMuted() ? 0f : 1f);
        }
        if (youtubePlayer != null) {
            applyYoutubeMute(youtubePlayer);
        }
        updateMuteUi();
    }

    private void updateMuteUi() {
        binding.ivMuteIcon.setImageResource(host.isGlobalMuted() ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
        binding.tvMuteLabel.setText(host.isGlobalMuted() ? "Sessiz" : "Ses Açık");
    }

    private void openExternalYoutube() {
        if (fallbackYoutubeUrl == null) return;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackYoutubeUrl));
        binding.getRoot().getContext().startActivity(intent);
    }

    public void warmPrebufferIfNeeded() {
        if (shouldPlayWhenReady || embedRestricted) return;
        warmBufferingMode = true;
        if (exoPlayer != null) {
            exoPlayer.setVolume(0f);
            exoPlayer.setPlayWhenReady(false);
            return;
        }
        if (youtubePlayer != null && pendingYoutubeId != null && !warmBufferedReady) {
            float startSec = hookScene == null ? HookSceneResolver.INITIAL_ESTIMATE_START_SEC : hookScene.getStartSec();
            startOrWarmBufferYoutube(youtubePlayer, pendingYoutubeId, startSec, false);
        } else if (!youtubeInitialized && pendingYoutubeId == null) {
            prepareMedia(false, true);
        }
    }

    public void activate() {
        shouldPlayWhenReady = true;
        userPaused = false;
        warmBufferingMode = false;
        hidePauseIndicatorImmediate();
        activeStartWallTimeMs = System.currentTimeMillis();
        if (embedRestricted) {
            showPosterOnly(fallbackYoutubeUrl != null);
            return;
        }
        updateMuteUi();
        updateHookBadgeUi();
        updateAspectBadgeUi();
        if (exoPlayer != null) {
            exoPlayer.setVolume(host.isGlobalMuted() ? 0f : 1f);
            exoPlayer.setPlayWhenReady(true);
            if (exoPlayer.isPlaying()) {
                revealVideoSmoothly();
            }
            mainHandler.post(exoProgressTicker);
        } else if (youtubePlayer != null && pendingYoutubeId != null) {
            binding.youtubePlayerView.setVisibility(View.VISIBLE);
            binding.btnMuteToggle.setVisibility(View.VISIBLE);
            binding.btnHookBadge.setVisibility(View.VISIBLE);
            binding.btnAspectToggle.setVisibility(View.VISIBLE);
            applyYoutubeCinemaScale();
            applyYoutubeMute(youtubePlayer);
            if (!pendingYoutubeId.equals(loadedYoutubeId)) {
                float startSec = playingFullTrailer || hookScene == null ? 0f : hookScene.getStartSec();
                loadedYoutubeId = pendingYoutubeId;
                warmBufferedReady = false;
                youtubePlayer.loadVideo(pendingYoutubeId, startSec);
            } else {
                youtubePlayer.play();
            }
        } else {
            prepareMedia(true, false);
        }
    }

    public void deactivate() {
        shouldPlayWhenReady = false;
        userPaused = false;
        warmBufferingMode = false;
        hidePauseIndicatorImmediate();
        youtubePlayingState = false;
        youtubeFrameRevealed = false;
        revealBaseSecond = -1f;
        mainHandler.removeCallbacks(revealSafetyFallback);
        mainHandler.removeCallbacks(exoProgressTicker);
        showPosterMaskImmediate();
        if (exoPlayer != null) {
            exoPlayer.setVolume(0f);
            exoPlayer.setPlayWhenReady(false);
        }
        if (youtubePlayer != null) {
            youtubePlayer.mute();
            youtubePlayer.pause();
        }
    }

    public void markRecycled() {
        boundAnimeId = -1;
        deactivate();
        releaseExoPlayer();
    }

    public void releaseExoPlayer() {
        mainHandler.removeCallbacks(exoProgressTicker);
        if (exoPlayer != null) {
            binding.clipPlayerView.setPlayer(null);
            exoPlayer.release();
            exoPlayer = null;
        }
    }

    public void releaseAllPlayers() {
        boundAnimeId = -1;
        releaseExoPlayer();
        binding.youtubePlayerView.release();
        youtubePlayer = null;
        youtubeInitialized = false;
    }

    private static int dpToPx(Context ctx, int dp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }
}

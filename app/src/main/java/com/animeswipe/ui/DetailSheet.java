package com.animeswipe.ui;

import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.data.ReleaseScheduleResolver;
import com.animeswipe.data.tmdb.TmdbClient;
import com.animeswipe.databinding.SheetAnimeDetailBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.Review;
import com.animeswipe.streaming.DeepLinkLauncher;
import com.animeswipe.streaming.StreamingAvailability;
import com.animeswipe.streaming.StreamingOffer;
import com.animeswipe.streaming.TurkeyPlatform;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import dagger.hilt.android.AndroidEntryPoint;

/**
 * Alt panele dokunulunca yukarı genişleyen detay ve yorum ekranı (BottomSheet).
 * Spoiler işaretli yorumlar varsayılan olarak gizlenir, dokunulunca açılır.
 */
@AndroidEntryPoint
public class DetailSheet extends BottomSheetDialogFragment {
    private static final String ARG_ANIME_ID = "anime_id";

    private SheetAnimeDetailBinding binding;
    private Runnable onDismissCallback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static DetailSheet newInstance(int animeId) {
        DetailSheet sheet = new DetailSheet();
        Bundle args = new Bundle();
        args.putInt(ARG_ANIME_ID, animeId);
        sheet.setArguments(args);
        return sheet;
    }

    public void setOnDismissCallback(Runnable onDismissCallback) {
        this.onDismissCallback = onDismissCallback;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = SheetAnimeDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        int animeId = getArguments() != null ? getArguments().getInt(ARG_ANIME_ID, -1) : -1;
        AnimeSwipeApp app = (AnimeSwipeApp) requireActivity().getApplication();

        app.getIoExecutor().execute(() -> {
            Anime anime = app.getRoomAnimeRepository().findById(animeId)
                    .orElseGet(() -> app.getNewReleasesRepository().findById(animeId).orElse(null));
            if (anime == null) {
                mainHandler.post(this::dismissAllowingStateLoss);
                return;
            }
            String why = app.getLlmService().explainRecommendation(anime, app.getCurrentUser().getTasteProfile());
            TmdbClient.TmdbRichDetails tmdbDetails = anime.getMediaType() == MediaType.ANIME
                    ? TmdbClient.TmdbRichDetails.EMPTY
                    : app.getTmdbClient().fetchRichDetails(anime);
            int resolvedEpisodes = anime.getEpisodeCount();
            if (anime.getMediaType() != MediaType.MOVIE && resolvedEpisodes <= 0) {
                resolvedEpisodes = app.getEpisodeCountResolver().resolveTotalEpisodes(anime);
                if (resolvedEpisodes > 0) {
                    app.getRoomAnimeRepository().updateEpisodeCount(anime.getId(), resolvedEpisodes);
                }
            }
            final int displayEpisodeCount = resolvedEpisodes;
            ReleaseScheduleResolver.SeasonScheduleInfo schedule =
                    app.getReleaseScheduleResolver().resolveBlocking(anime);
            String rawSynopsis = (!tmdbDetails.getTurkishOverview().isEmpty() && app.isAutoTranslateEnabled())
                    ? tmdbDetails.getTurkishOverview()
                    : anime.getSynopsis();
            String synopsis = app.getTranslationService().formatSynopsis(rawSynopsis);
            List<Review> reviews = loadMergedReviews(app, anime, tmdbDetails);
            String reviewSummary = app.getLlmService().summarizeReviews(anime, reviews);
            StreamingAvailability availability = app.getTurkeyStreamingResolver().resolveBlocking(anime);

            mainHandler.post(() -> {
                if (binding == null) return;
                bindUi(app, anime, why, synopsis, reviewSummary, reviews, availability,
                        tmdbDetails, displayEpisodeCount, schedule);
            });
        });
    }

    private List<Review> loadMergedReviews(AnimeSwipeApp app, Anime anime, TmdbClient.TmdbRichDetails tmdbDetails) {
        List<Review> merged = new ArrayList<>(app.getReviewRepository().findByAnimeId(anime.getId()));
        boolean translate = app.isAutoTranslateEnabled();
        if (anime.getMediaType() == MediaType.ANIME) {
            List<Review> liveReviews = app.getAniListReviewFetcher().fetchReviews(anime.getId());
            for (Review r : liveReviews) {
                String content = translate
                        ? app.getTranslationService().formatSynopsis(r.getContent())
                        : r.getContent();
                merged.add(new Review(r.getId(), r.getAnimeId(), r.getAuthor(), content, r.getRating(), r.isSpoiler()));
            }
        } else if (tmdbDetails != null && !tmdbDetails.getReviews().isEmpty()) {
            for (Review r : tmdbDetails.getReviews()) {
                String content = translate
                        ? app.getTranslationService().formatSynopsis(r.getContent())
                        : r.getContent();
                merged.add(new Review(r.getId(), r.getAnimeId(), r.getAuthor(), content, r.getRating(), r.isSpoiler()));
            }
        }
        return merged;
    }

    private void bindUi(AnimeSwipeApp app, Anime anime, String why, String synopsis,
                        String reviewSummary, List<Review> reviews, StreamingAvailability availability,
                        TmdbClient.TmdbRichDetails tmdbDetails, int displayEpisodeCount,
                        ReleaseScheduleResolver.SeasonScheduleInfo schedule) {
        binding.tvDetailTitle.setText(anime.getTitle());
        String typeLabel = anime.getMediaType().getDisplayName();
        String creator = (tmdbDetails != null && !tmdbDetails.getDirector().isEmpty())
                ? tmdbDetails.getDirector()
                : (anime.getStudio().isEmpty() ? "Bilinmiyor" : anime.getStudio());
        String year = anime.getYear() > 0 ? String.valueOf(anime.getYear()) : "-";
        int runtime = (tmdbDetails != null && tmdbDetails.getRuntimeMinutes() > 0)
                ? tmdbDetails.getRuntimeMinutes() : anime.getDurationMinutes();
        String runtimePart = runtime > 0 ? "  •  " + runtime + " dk" : "";
        String meta = displayEpisodeCount > 0
                ? String.format(Locale.US, "%s  •  ★ %.1f  •  %s  •  %d bölüm  •  %s%s",
                        typeLabel, anime.getScore(), creator, displayEpisodeCount, year, runtimePart)
                : String.format(Locale.US, "%s  •  ★ %.1f  •  %s  •  %s%s",
                        typeLabel, anime.getScore(), creator, year, runtimePart);
        binding.tvDetailMeta.setText(meta);
        binding.tvDetailGenres.setText(String.join("  •  ", anime.getGenres()));

        if (tmdbDetails != null && tmdbDetails.hasCredits()) {
            StringBuilder credits = new StringBuilder();
            if (!tmdbDetails.getDirector().isEmpty()) {
                credits.append("🎬 Yönetmen: ").append(tmdbDetails.getDirector());
            }
            if (!tmdbDetails.getCast().isEmpty()) {
                if (credits.length() > 0) credits.append("\n");
                credits.append("🎭 Oyuncular: ").append(String.join(", ", tmdbDetails.getCast()));
            }
            binding.tvDetailCredits.setText(credits.toString());
            binding.tvDetailCredits.setVisibility(View.VISIBLE);
        } else {
            binding.tvDetailCredits.setVisibility(View.GONE);
        }
        if (schedule != null && schedule.hasInfo()) {
            binding.detailScheduleSection.setVisibility(View.VISIBLE);
            binding.tvDetailSchedule.setText(schedule.getDetailText());
        } else {
            binding.detailScheduleSection.setVisibility(View.GONE);
        }
        bindTurkeyPlatforms(app, anime, availability);
        binding.tvDetailWhy.setText(why);
        binding.tvDetailSynopsis.setText(synopsis.isEmpty() ? "Açıklama bulunmuyor." : synopsis);
        renderReviewsSection(reviewSummary, reviews);

        binding.btnWriteReview.setOnClickListener(v -> showWriteReviewDialog(app, anime));

        binding.btnSheetSave.setOnClickListener(v -> {
            app.getIoExecutor().execute(() -> {
                app.getRoomAnimeRepository().saveAll(java.util.Collections.singletonList(anime));
                app.getReactionService().react(app.getCurrentUser(), anime, Reaction.ADD_TO_LIBRARY);
            });
            Toast.makeText(requireContext(), "Kütüphaneye eklendi (+2)", Toast.LENGTH_SHORT).show();
            dismiss();
        });

        binding.btnSheetWatched.setOnClickListener(v -> {
            app.getIoExecutor().execute(() -> {
                app.getRoomAnimeRepository().saveAll(java.util.Collections.singletonList(anime));
                app.getReactionService().react(app.getCurrentUser(), anime, Reaction.WATCHED);
                if (anime.getMediaType() != MediaType.MOVIE && displayEpisodeCount > 0) {
                    app.getLibraryService().syncTotalEpisodes(
                            app.getCurrentUser(), anime.getId(), displayEpisodeCount);
                    app.getUserRepository().save(app.getCurrentUser());
                }
            });
            Toast.makeText(requireContext(), "İzledim kütüphanesine aktarıldı (+3)", Toast.LENGTH_SHORT).show();
            dismiss();
        });
    }

    private void renderReviewsSection(String reviewSummary, List<Review> reviews) {
        if (binding == null) return;
        binding.tvDetailReviewSummary.setText(reviewSummary);
        binding.reviewsContainer.removeAllViews();
        if (reviews.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setTextColor(requireContext().getColor(R.color.text_secondary));
            empty.setTextSize(13f);
            empty.setPadding(0, 8, 0, 8);
            empty.setText("Henüz yorum yok. İlk yorumu sen yaz!");
            binding.reviewsContainer.addView(empty);
            return;
        }
        for (Review review : reviews) {
            TextView tv = new TextView(requireContext());
            tv.setTextColor(requireContext().getColor(R.color.text_secondary));
            tv.setTextSize(13f);
            tv.setPadding(0, 12, 0, 12);
            if (review.isSpoiler()) {
                tv.setText("⚠ [SPOILER] " + review.getAuthor() + " (" + review.getRating() + "/10) — Görmek için dokun");
                tv.setOnClickListener(v -> tv.setText(review.getAuthor() + " (" + review.getRating() + "/10): " + review.getContent()));
            } else {
                tv.setText("• " + review.getAuthor() + " (" + review.getRating() + "/10): " + review.getContent());
            }
            binding.reviewsContainer.addView(tv);
        }
    }

    private void showWriteReviewDialog(AnimeSwipeApp app, Anime anime) {
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 12);

        EditText etRating = new EditText(requireContext());
        etRating.setHint("Puanın (1-10)");
        etRating.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);

        EditText etContent = new EditText(requireContext());
        etContent.setHint("Yorumun...");
        etContent.setMinLines(3);

        CheckBox cbSpoiler = new CheckBox(requireContext());
        cbSpoiler.setText("Spoiler içerir");

        layout.addView(etRating);
        layout.addView(etContent);
        layout.addView(cbSpoiler);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Yorum Yaz — " + anime.getTitle())
                .setView(layout)
                .setPositiveButton("Paylaş", (d, w) -> {
                    String text = etContent.getText().toString().trim();
                    if (text.isEmpty()) {
                        Toast.makeText(requireContext(), "Yorum metni boş olamaz.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int rating = 8;
                    String ratingStr = etRating.getText().toString().trim();
                    if (!ratingStr.isEmpty()) {
                        try {
                            rating = Math.max(1, Math.min(10, Integer.parseInt(ratingStr)));
                        } catch (NumberFormatException ignored) {
                            rating = 8;
                        }
                    }
                    boolean spoiler = cbSpoiler.isChecked();
                    Review review = new Review(
                            "user-" + UUID.randomUUID().toString().substring(0, 8),
                            anime.getId(),
                            app.getCurrentUser().getName(),
                            text,
                            rating,
                            spoiler
                    );
                    app.getIoExecutor().execute(() -> {
                        app.getJsonReviewRepository().addUserReview(review);
                        TmdbClient.TmdbRichDetails details = anime.getMediaType() == MediaType.ANIME
                                ? TmdbClient.TmdbRichDetails.EMPTY
                                : app.getTmdbClient().fetchRichDetails(anime);
                        List<Review> updated = loadMergedReviews(app, anime, details);
                        String newSummary = app.getLlmService().summarizeReviews(anime, updated);
                        mainHandler.post(() -> {
                            renderReviewsSection(newSummary, updated);
                            Toast.makeText(requireContext(), "Yorumun kaydedildi!", Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void bindTurkeyPlatforms(AnimeSwipeApp app, Anime anime, StreamingAvailability availability) {
        binding.detailPlatformButtonsContainer.removeAllViews();
        Set<TurkeyPlatform> subscribed = app.getSubscribedPlatforms();
        List<StreamingOffer> offers = availability == null
                ? java.util.Collections.emptyList()
                : availability.getOffersPrioritizedFor(subscribed);

        if (offers.isEmpty()) {
            if (subscribed.isEmpty()) {
                binding.tvDetailTrLangStatus.setText(
                        "Şu an Türkiye dijital katalog eşleşmesi bulunamadı. Profil/Akış ekranından platformlarını seçip doğrudan arayabilirsin.");
            } else {
                binding.tvDetailTrLangStatus.setText(
                        "Doğrudan katalog kaydı bulunamadı — abone olduğun platformlarda tek tıkla ara:");
                for (TurkeyPlatform p : subscribed) {
                    MaterialButton btn = createPlatformButton(
                            "🔎 " + p.getDisplayName() + " içinde ara", p.getBrandColor());
                    btn.setOnClickListener(v -> DeepLinkLauncher.openPlatformSearch(
                            requireContext(), p, anime.getTitle()));
                    binding.detailPlatformButtonsContainer.addView(btn);
                }
            }
            return;
        }

        StringBuilder status = new StringBuilder("Türkiye'de aktif " + offers.size() + " platform bulundu");
        if (availability.hasTurkishAudio() && availability.hasTurkishSubtitle()) {
            status.append("  •  🎙 TR Dublaj & 💬 TR Altyazı");
        } else if (availability.hasTurkishAudio()) {
            status.append("  •  🎙 TR Dublaj");
        } else if (availability.hasTurkishSubtitle()) {
            status.append("  •  💬 TR Altyazı");
        }
        binding.tvDetailTrLangStatus.setText(status.toString());

        for (StreamingOffer offer : offers) {
            boolean isSub = subscribed.contains(offer.getPlatform());
            String langTag = offer.formatTurkishLanguageTag();
            StringBuilder label = new StringBuilder();
            label.append(isSub ? "✓ " : "▶ ")
                    .append(offer.getPlatform().getDisplayName())
                    .append(" — ")
                    .append(offer.formatMonetizationLabel());
            if (!langTag.isEmpty()) {
                label.append(" (").append(langTag).append(")");
            }
            MaterialButton btn = createPlatformButton(label.toString(), offer.getPlatform().getBrandColor());
            btn.setOnClickListener(v -> DeepLinkLauncher.open(requireContext(), offer, anime.getTitle()));
            binding.detailPlatformButtonsContainer.addView(btn);
        }
    }

    private MaterialButton createPlatformButton(String text, int bgColor) {
        MaterialButton btn = new MaterialButton(requireContext());
        btn.setText(text);
        btn.setTextColor(android.graphics.Color.WHITE);
        btn.setAllCaps(false);
        btn.setTextSize(13f);
        btn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(bgColor));
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * getResources().getDisplayMetrics().density);
        btn.setLayoutParams(lp);
        return btn;
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (onDismissCallback != null) {
            onDismissCallback.run();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

package com.animeswipe.ui;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.databinding.DialogColdStartBinding;
import com.animeswipe.onboarding.ColdStartGameEngine;
import com.animeswipe.onboarding.TasteDuel;
import com.animeswipe.streaming.TurkeyPlatform;
import com.google.android.material.chip.Chip;

import java.util.EnumSet;
import java.util.Set;

/**
 * Soğuk Başlangıç (Cold Start) problemini 6 hızlı ikili atmosfer karşılaştırmasıyla
 * oyunlaştıran tam ekran onboarding diyaloğu.
 */
public class ColdStartDialogFragment extends DialogFragment {

    public interface OnCompleteListener {
        void onOnboardingCompleted();
    }

    private DialogColdStartBinding binding;
    private AnimeSwipeApp app;
    private final ColdStartGameEngine engine = new ColdStartGameEngine();
    private final Set<TurkeyPlatform> selectedPlatforms = EnumSet.noneOf(TurkeyPlatform.class);
    private OnCompleteListener completeListener;

    public void setOnCompleteListener(OnCompleteListener listener) {
        this.completeListener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = DialogColdStartBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        if (dialog != null && dialog.getWindow() != null) {
            Window w = dialog.getWindow();
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        selectedPlatforms.addAll(app.getSubscribedPlatforms());

        binding.coldStartProgress.setMax(engine.getTotalRounds());

        binding.cardOptionA.setOnClickListener(v -> animateAndPick(v, true));
        binding.cardOptionB.setOnClickListener(v -> animateAndPick(v, false));
        attachHorizontalSwipe(binding.cardOptionA);
        attachHorizontalSwipe(binding.cardOptionB);
        binding.btnPrevRound.setOnClickListener(v -> {
            if (engine.goBack()) {
                renderState();
            }
        });
        binding.btnSkipRound.setOnClickListener(v -> {
            engine.skip();
            renderState();
        });
        binding.btnSkipAll.setOnClickListener(v -> {
            app.markColdStartCompleted(app.getCurrentUser());
            if (completeListener != null) completeListener.onOnboardingCompleted();
            dismissAllowingStateLoss();
        });

        binding.btnFinishOnboarding.setOnClickListener(v -> {
            engine.applyToProfile(app.getCurrentUser());
            if (!selectedPlatforms.isEmpty()) {
                app.setSubscribedPlatforms(selectedPlatforms);
            }
            app.markColdStartCompleted(app.getCurrentUser());
            if (completeListener != null) completeListener.onOnboardingCompleted();
            dismissAllowingStateLoss();
        });

        renderState();
    }

    private void attachHorizontalSwipe(View card) {
        final float swipeThresholdPx = 72f * getResources().getDisplayMetrics().density;
        final float[] downX = {0f};
        final boolean[] swiped = {false};
        card.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX[0] = event.getRawX();
                    swiped[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX[0];
                    if (Math.abs(dx) > 18f) {
                        v.setTranslationX(dx * 0.45f);
                        v.setRotation(Math.max(-10f, Math.min(10f, dx / 40f)));
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float totalDx = event.getRawX() - downX[0];
                    v.animate().translationX(0f).rotation(0f).setDuration(140L).start();
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(totalDx) >= swipeThresholdPx) {
                        swiped[0] = true;
                        boolean chooseLeftOption = totalDx < 0f; // Sola kaydır = Seçenek A, Sağa kaydır = Seçenek B
                        animateAndPick(chooseLeftOption ? binding.cardOptionA : binding.cardOptionB, chooseLeftOption);
                        return true;
                    }
                    return swiped[0];
                default:
                    return false;
            }
        });
    }

    private void animateAndPick(View card, boolean left) {
        card.animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(90L)
                .withEndAction(() -> {
                    if (binding == null) return;
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                    if (left) engine.chooseLeft();
                    else engine.chooseRight();
                    renderState();
                })
                .start();
    }

    private void renderState() {
        if (binding == null) return;
        if (engine.isFinished()) {
            showResultScreen();
            return;
        }
        TasteDuel duel = engine.getCurrentDuel();
        if (duel == null) return;

        binding.duelContainer.setVisibility(View.VISIBLE);
        binding.resultContainer.setVisibility(View.GONE);
        binding.coldStartProgress.setProgress(duel.getRoundIndex() + 1);
        binding.tvDuelPrompt.setText(duel.getPrompt());
        binding.btnPrevRound.setVisibility(engine.canGoBack() ? View.VISIBLE : View.INVISIBLE);

        bindOption(duel.getLeft(), binding.bgOptionA, binding.tvEmojiA,
                binding.tvTitleA, binding.tvSubtitleA, binding.tvTagsA);
        bindOption(duel.getRight(), binding.bgOptionB, binding.tvEmojiB,
                binding.tvTitleB, binding.tvSubtitleB, binding.tvTagsB);

        // Yumuşak giriş animasyonu
        binding.cardOptionA.setAlpha(0.25f);
        binding.cardOptionB.setAlpha(0.25f);
        binding.cardOptionA.animate().alpha(1f).setDuration(180L).start();
        binding.cardOptionB.animate().alpha(1f).setDuration(180L).start();
    }

    private void bindOption(TasteDuel.DuelOption opt, View bg, android.widget.TextView emoji,
                            android.widget.TextView title, android.widget.TextView subtitle,
                            android.widget.TextView tags) {
        GradientDrawable gradient = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{opt.getStartColor(), opt.getEndColor()}
        );
        bg.setBackground(gradient);
        emoji.setText(opt.getEmoji());
        title.setText(opt.getTitle());
        subtitle.setText(opt.getSubtitle());
        tags.setText(opt.getMoodTags());
    }

    private void showResultScreen() {
        binding.duelContainer.setVisibility(View.GONE);
        binding.resultContainer.setVisibility(View.VISIBLE);
        binding.tvArchetypeTitle.setText(engine.getArchetypeTitle());
        binding.tvArchetypeSummary.setText(engine.getArchetypeSummary());

        binding.onboardingPlatformChips.removeAllViews();
        for (TurkeyPlatform platform : TurkeyPlatform.values()) {
            Chip chip = new Chip(requireContext());
            chip.setText(platform.getDisplayName());
            chip.setCheckable(true);
            chip.setChecked(selectedPlatforms.contains(platform));
            chip.setTextColor(Color.WHITE);
            chip.setChipBackgroundColor(ColorStateList.valueOf(
                    selectedPlatforms.contains(platform) ? platform.getBrandColor() : 0x33FFFFFF));
            chip.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) {
                    selectedPlatforms.add(platform);
                    chip.setChipBackgroundColor(ColorStateList.valueOf(platform.getBrandColor()));
                } else {
                    selectedPlatforms.remove(platform);
                    chip.setChipBackgroundColor(ColorStateList.valueOf(0x33FFFFFF));
                }
            });
            binding.onboardingPlatformChips.addView(chip);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

package com.animeswipe.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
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
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.data.ProfileShareCodec;
import com.animeswipe.databinding.FragmentStatsBinding;
import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.streaming.TurkeyPlatform;
import com.animeswipe.ui.viewmodel.StatsViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import dagger.hilt.android.AndroidEntryPoint;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Çoklu profil yönetimi, "Birlikte Ne İzlesek?" ortak eşleştirme başlatıcısı,
 * zevk profili istatistikleri ve uygulama ayarları ekranı.
 */
@AndroidEntryPoint
public class StatsFragment extends Fragment {
    private FragmentStatsBinding binding;
    private AnimeSwipeApp app;
    private StatsViewModel viewModel;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStatsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        viewModel = new ViewModelProvider(this).get(StatsViewModel.class);
        viewModel.getSnapshot().observe(getViewLifecycleOwner(), snap -> {
            if (binding == null || snap == null) return;
            binding.tvActiveProfileTitle.setText(snap.activeProfileTitle);
            binding.tvProfileCount.setText(snap.profileCountText);
            binding.tvSubscribedPlatformsSummary.setText(snap.platformsSummary);
            binding.tvStatsSummary.setText(snap.statsSummary);
            binding.tvGenreWeights.setText(snap.genreWeightsText);
        });

        binding.btnSwitchProfile.setOnClickListener(v -> showSwitchProfileDialog());
        binding.btnCreateProfile.setOnClickListener(v -> showCreateProfileDialog(false));
        binding.btnShareProfile.setOnClickListener(v -> showShareOrImportDialog());
        binding.btnStartColdStartGame.setOnClickListener(v -> launchColdStartGame());
        binding.btnManagePlatforms.setOnClickListener(v -> showPlatformManagerDialog());
        binding.btnStartGroupMatch.setOnClickListener(v -> showGroupMatchPickerDialog());
        binding.btnStartSwipeParty.setOnClickListener(v -> launchSwipePartyDialog());
        binding.btnAboutPrivacy.setOnClickListener(v -> showAboutAndPrivacyDialog());

        syncLanguageChips();
        binding.trailerLanguageChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            TrailerLanguagePreference chosen;
            if (id == R.id.chipLangTrSub) {
                chosen = TrailerLanguagePreference.TR_SUB;
            } else if (id == R.id.chipLangEnglish) {
                chosen = TrailerLanguagePreference.ENGLISH;
            } else {
                chosen = TrailerLanguagePreference.TR_DUB;
            }
            if (chosen != app.getTrailerLanguagePreference()) {
                app.setTrailerLanguagePreference(chosen);
                Toast.makeText(requireContext(),
                        "Fragman tercihi: " + chosen.getDisplayName(),
                        Toast.LENGTH_SHORT).show();
            }
        });

        binding.switchWifiOnly.setChecked(app.isWifiOnlyAutoPlay());
        binding.switchWifiOnly.setOnCheckedChangeListener((btn, isChecked) ->
                app.setWifiOnlyAutoPlay(isChecked));

        binding.btnManualSync.setText("Yeni İçerikleri Çek (Otomatik Budamalı)");
        binding.btnManualSync.setOnClickListener(v -> {
            binding.btnManualSync.setEnabled(false);
            binding.btnManualSync.setText("Senkronize ediliyor...");
            app.getIoExecutor().execute(() -> {
                boolean added = app.getActiveRepository().loadMore();
                app.pruneCacheAsync(java.util.Collections.emptySet());
                int total = app.getRoomAnimeRepository().count();
                mainHandler.post(() -> {
                    if (binding == null) return;
                    binding.btnManualSync.setEnabled(true);
                    binding.btnManualSync.setText("Yeni " + app.getActiveMediaType().getDisplayName() + " Çek");
                    Toast.makeText(requireContext(),
                            added ? "Yeni içerikler eklendi! Toplam havuz: " + total
                                    : "Yeni sayfa çekilemedi (Toplam havuz: " + total + ")",
                            Toast.LENGTH_SHORT).show();
                    refreshStats();
                });
            });
        });

        refreshStats();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && binding != null) {
            syncLanguageChips();
            refreshStats();
        }
    }

    private void syncLanguageChips() {
        if (binding == null || app == null) return;
        TrailerLanguagePreference pref = app.getTrailerLanguagePreference();
        int targetId = pref == TrailerLanguagePreference.TR_SUB
                ? R.id.chipLangTrSub
                : (pref == TrailerLanguagePreference.ENGLISH ? R.id.chipLangEnglish : R.id.chipLangTrDub);
        if (binding.trailerLanguageChips.getCheckedChipId() != targetId) {
            binding.trailerLanguageChips.check(targetId);
        }
    }

    private void showSwitchProfileDialog() {
        List<User> profiles = app.getAllProfiles();
        String[] labels = new String[profiles.size()];
        for (int i = 0; i < profiles.size(); i++) {
            User u = profiles.get(i);
            boolean active = u.getId().equals(app.getCurrentUser().getId());
            labels[i] = u.getName() + (active ? "  (Aktif)" : "")
                    + " • " + u.getTasteProfile().getSeenAnimeIds().size() + " görülen";
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Profil Seç veya Sil")
                .setItems(labels, (dialog, which) -> {
                    User chosen = profiles.get(which);
                    app.switchProfile(chosen.getId());
                    Toast.makeText(requireContext(), "Aktif profil: " + chosen.getName(), Toast.LENGTH_SHORT).show();
                    refreshStats();
                })
                .setNeutralButton("Profil Sil", (d, w) -> showDeleteProfileDialog(profiles))
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void showDeleteProfileDialog(List<User> profiles) {
        if (profiles.size() <= 1) {
            Toast.makeText(requireContext(), "En az 1 profil kalmalıdır.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = profiles.stream().map(User::getName).toArray(String[]::new);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Hangi Profil Silinsin?")
                .setItems(names, (d, which) -> {
                    User target = profiles.get(which);
                    if (app.deleteProfile(target.getId())) {
                        Toast.makeText(requireContext(), target.getName() + " silindi.", Toast.LENGTH_SHORT).show();
                        refreshStats();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void showCreateProfileDialog(boolean openGroupAfter) {
        EditText input = new EditText(requireContext());
        input.setHint("Profil adı (örn. Ayşe, Ahmet, Arkadaşım)");
        input.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Yeni Profil Oluştur")
                .setView(input)
                .setPositiveButton("Oluştur", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    User created = app.createProfile(name);
                    Toast.makeText(requireContext(), created.getName() + " profili oluşturuldu!", Toast.LENGTH_SHORT).show();
                    refreshStats();
                    if (openGroupAfter) {
                        showGroupMatchPickerDialog();
                    } else {
                        new MaterialAlertDialogBuilder(requireContext())
                                .setTitle("⚡ " + created.getName() + " için Zevk Testi")
                                .setMessage(created.getName() + " profiline geçip 10 saniyelik 6 soruluk zevk testini şimdi çözmek ister misin?")
                                .setPositiveButton("Evet, Başlat", (d2, w2) -> {
                                    app.switchProfile(created.getId());
                                    refreshStats();
                                    launchColdStartGame();
                                })
                                .setNegativeButton("Sonra", null)
                                .show();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void showShareOrImportDialog() {
        String[] options = {"Aktif Profil Kodumu Kopyala (Paylaş)", "Arkadaş Profil Kodu İçe Aktar"};
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Profil Paylaş / İçe Aktar")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        String code = ProfileShareCodec.encode(app.getCurrentUser());
                        ClipboardManager cm = (ClipboardManager) requireContext()
                                .getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Reelix Profil", code));
                            Toast.makeText(requireContext(),
                                    "Profil kodun kopyalandı! Arkadaşına gönderip eşleşebilirsin.",
                                    Toast.LENGTH_LONG).show();
                        }
                    } else {
                        showImportCodeDialog();
                    }
                })
                .show();
    }

    private void showImportCodeDialog() {
        EditText input = new EditText(requireContext());
        input.setHint("Arkadaşının AS1:... profil kodunu yapıştır");
        input.setPadding(48, 32, 48, 32);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Arkadaş Profili İçe Aktar")
                .setView(input)
                .setPositiveButton("İçe Aktar", (d, w) -> {
                    try {
                        User imported = app.importProfileFromCode(input.getText().toString());
                        Toast.makeText(requireContext(),
                                imported.getName() + " profili içe aktarıldı! Şimdi ortak eşleştirme yapabilirsin.",
                                Toast.LENGTH_LONG).show();
                        refreshStats();
                    } catch (IllegalArgumentException e) {
                        Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void showGroupMatchPickerDialog() {
        List<User> profiles = app.getAllProfiles();
        if (profiles.size() < 2) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Birlikte Ne İzlesek?")
                    .setMessage("Ortak eşleştirme için en az 2 profil gerekiyor. Yeni bir profil oluşturmak veya arkadaşının kodunu içe aktarmak ister misin?")
                    .setPositiveButton("+ Yeni Profil Ekle", (d, w) -> showCreateProfileDialog(true))
                    .setNeutralButton("Kod İçe Aktar", (d, w) -> showImportCodeDialog())
                    .setNegativeButton("İptal", null)
                    .show();
            return;
        }

        String[] names = new String[profiles.size()];
        boolean[] checked = new boolean[profiles.size()];
        for (int i = 0; i < profiles.size(); i++) {
            User u = profiles.get(i);
            names[i] = u.getName() + " (" + u.getTasteProfile().getGenreWeights().size() + " tür)";
            checked[i] = i < 2; // İlk 2 profil varsayılan seçili
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Kimler Birlikte İzleyecek? (En az 2 kişi)")
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Eşleştir & Keşfet", (dialog, which) -> {
                    List<User> selected = new ArrayList<>();
                    for (int i = 0; i < profiles.size(); i++) {
                        if (checked[i]) selected.add(profiles.get(i));
                    }
                    if (selected.size() < 2) {
                        Toast.makeText(requireContext(), "En az 2 profil seçmelisin.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    app.startGroupMatch(selected);
                    if (requireActivity() instanceof MainActivity) {
                        ((MainActivity) requireActivity()).openFeedTab();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void refreshStats() {
        if (viewModel != null) {
            viewModel.refresh();
        }
    }

    private void launchSwipePartyDialog() {
        SwipePartyDialogFragment dialog = new SwipePartyDialogFragment();
        dialog.setOnPartyReadyListener(deck -> {
            if (requireActivity() instanceof MainActivity) {
                ((MainActivity) requireActivity()).openFeedTab();
            }
        });
        dialog.show(getChildFragmentManager(), "swipe_party");
    }

    private void showAboutAndPrivacyDialog() {
        String text = "Reelix v3.0 — Kişiselleştirilmiş Anime, Film ve Dizi Reels Keşif Uygulaması\n\n"
                + "• Gizlilik Politikası:\n"
                + "  Tüm profillerin, kütüphane kayıtların, bölüm ilerlemen ve zevk vektörün yalnızca "
                + "cihazında (yerel Room / JSON) saklanır. Kişisel verilerin hiçbir üçüncü taraf sunucuya satılmaz.\n\n"
                + "• Veri Kaynakları ve Telif Atıfları:\n"
                + "  - This product uses the TMDB API but is not endorsed or certified by TMDB.\n"
                + "  - Anime katalog, yorum ve yayın takvimi verileri AniList GraphQL API üzerinden sağlanır.\n"
                + "  - Fragmanlar resmi YouTube IFrame Player API ile oynatılır.\n\n"
                + "• İçerik ve Yorum Moderasyonu:\n"
                + "  18+ (yetişkin) içerikler API seviyesinde filtrelenir; yerel kullanıcı yorumları cihazında yönetilir.";
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("ℹ️ Hakkında, Kaynaklar & Gizlilik")
                .setMessage(text)
                .setPositiveButton("Tamam", null)
                .show();
    }

    private void launchColdStartGame() {
        ColdStartDialogFragment dialog = new ColdStartDialogFragment();
        dialog.setOnCompleteListener(() -> {
            if (binding == null) return;
            refreshStats();
            Toast.makeText(requireContext(), "Zevk profilin güncellendi!", Toast.LENGTH_SHORT).show();
        });
        dialog.show(getChildFragmentManager(), "cold_start_from_stats");
    }

    private void showPlatformManagerDialog() {
        TurkeyPlatform[] all = TurkeyPlatform.values();
        String[] labels = new String[all.length];
        Set<TurkeyPlatform> selected = new LinkedHashSet<>(app.getSubscribedPlatforms());
        boolean[] checked = new boolean[all.length];
        for (int i = 0; i < all.length; i++) {
            labels[i] = all[i].getDisplayName();
            checked[i] = selected.contains(all[i]);
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("🇹🇷 Abone Olduğun Platformlar")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                    if (isChecked) selected.add(all[which]);
                    else selected.remove(all[which]);
                })
                .setPositiveButton("Kaydet & Akışı Filtrele", (d, w) -> {
                    app.setSubscribedPlatforms(selected);
                    app.setPlatformFilterActive(!selected.isEmpty());
                    refreshStats();
                    if (!selected.isEmpty() && requireActivity() instanceof MainActivity) {
                        ((MainActivity) requireActivity()).openFeedTab();
                    }
                })
                .setNeutralButton("Sadece Kaydet (Filtresiz)", (d, w) -> {
                    app.setSubscribedPlatforms(selected);
                    app.setPlatformFilterActive(false);
                    refreshStats();
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}

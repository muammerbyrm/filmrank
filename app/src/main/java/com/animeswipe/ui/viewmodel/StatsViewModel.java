package com.animeswipe.ui.viewmodel;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.service.LibraryService;
import com.animeswipe.streaming.TurkeyPlatform;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

/**
 * Profil ve İstatistikler ekranı için MVVM ViewModel.
 */
@HiltViewModel
public class StatsViewModel extends ViewModel {

    public static final class StatsSnapshot {
        public final String activeProfileTitle;
        public final String profileCountText;
        public final String platformsSummary;
        public final String statsSummary;
        public final String genreWeightsText;

        public StatsSnapshot(String activeProfileTitle, String profileCountText,
                             String platformsSummary, String statsSummary, String genreWeightsText) {
            this.activeProfileTitle = activeProfileTitle;
            this.profileCountText = profileCountText;
            this.platformsSummary = platformsSummary;
            this.statsSummary = statsSummary;
            this.genreWeightsText = genreWeightsText;
        }
    }

    private final AnimeSwipeApp app;
    private final LibraryService libraryService;
    private final MutableLiveData<StatsSnapshot> snapshot = new MutableLiveData<>();

    @Inject
    public StatsViewModel(AnimeSwipeApp app, LibraryService libraryService) {
        this.app = app;
        this.libraryService = libraryService;
    }

    public LiveData<StatsSnapshot> getSnapshot() {
        return snapshot;
    }

    public void refresh() {
        app.getIoExecutor().execute(() -> {
            User user = app.getCurrentUser();
            List<User> allProfiles = app.getAllProfiles();
            TasteProfile profile = user.getTasteProfile();
            int animeCount = app.getRoomAnimeRepository().countByType(MediaType.ANIME);
            int movieCount = app.getRoomAnimeRepository().countByType(MediaType.MOVIE);
            int seriesCount = app.getRoomAnimeRepository().countByType(MediaType.SERIES);
            int seenCount = profile.getSeenAnimeIds().size();
            int plan = libraryService.getEntriesByStatus(user, WatchStatus.PLAN_TO_WATCH).size();
            int watching = libraryService.getEntriesByStatus(user, WatchStatus.WATCHING).size();
            int completed = libraryService.getEntriesByStatus(user, WatchStatus.COMPLETED).size();
            double cacheMb = app.getCacheSizeBytes() / (1024.0 * 1024.0);

            String summary = String.format(Locale.US,
                    "Otomatik önbellek: %d Anime  •  %d Film  •  %d Dizi (%.1f MB)\n"
                            + "Görülen kaydedilmemiş kartlar otomatik silinir; kütüphane korunur.\n"
                            + "Görülen kart sayısı: %d\n"
                            + "Kütüphane: %d İzlenecek  •  %d İzliyorum  •  %d İzledim\n"
                            + "En sevilen türler: %s",
                    animeCount, movieCount, seriesCount, cacheMb, seenCount, plan, watching, completed,
                    profile.getTopGenres(3).isEmpty() ? "Henüz belirlenmedi" : String.join(", ", profile.getTopGenres(3)));

            String weights = profile.getGenreWeights().entrySet().stream()
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                    .map(e -> String.format(Locale.US, "%-16s %+.0f puan", e.getKey(), e.getValue()))
                    .collect(Collectors.joining("\n"));

            Set<TurkeyPlatform> subs = app.getSubscribedPlatforms();
            String platformsText;
            if (subs.isEmpty()) {
                platformsText = "Henüz platform seçilmedi (Netflix TR, Max/BluTV, Disney+ TR, tabii, Exxen, GAIN, Crunchyroll TR...)";
            } else {
                String names = subs.stream().map(TurkeyPlatform::getDisplayName).collect(Collectors.joining("  •  "));
                String state = app.isPlatformFilterActive() ? " (Akış Filtresi AÇIK)" : " (Kartlarda Öne Çıkarılır)";
                platformsText = names + state;
            }

            snapshot.postValue(new StatsSnapshot(
                    "Aktif Profil: " + user.getName(),
                    "Kayıtlı profil sayısı: " + allProfiles.size(),
                    platformsText,
                    summary,
                    weights.isEmpty() ? "Kartları beğenip kaydırdıkça zevk profilin burada oluşacak." : weights
            ));
        });
    }
}

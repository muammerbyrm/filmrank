package com.animeswipe.ui.viewmodel;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.data.NewReleasesRepository;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Reaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

/**
 * "Yeniler" sekmesi için MVVM ViewModel: yeni çıkan, devam sezonu gelen ve yakında gelecek
 * Anime/Film/Dizi listelerini filtreler ve tek tıkla "İzlenecek" eklemeyi yönetir.
 */
@HiltViewModel
public class NewReleasesViewModel extends ViewModel {

    public enum FilterBucket {
        ALL,
        AIRING_AND_NEW,
        NEW_SEASON,
        UPCOMING
    }

    private final AnimeSwipeApp app;
    private final MutableLiveData<List<NewReleasesRepository.ReleaseItem>> items =
            new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);

    private volatile List<NewReleasesRepository.ReleaseItem> allLoaded = Collections.emptyList();
    private MediaType selectedMediaType = null;
    private FilterBucket selectedBucket = FilterBucket.ALL;

    @Inject
    public NewReleasesViewModel(AnimeSwipeApp app) {
        this.app = app;
    }

    public LiveData<List<NewReleasesRepository.ReleaseItem>> getItems() {
        return items;
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public void load(boolean forceRefresh) {
        loading.postValue(true);
        app.getIoExecutor().execute(() -> {
            try {
                allLoaded = app.getNewReleasesRepository().fetchAll(forceRefresh);
                applyFilters();
            } finally {
                loading.postValue(false);
            }
        });
    }

    public void setMediaTypeFilter(MediaType mediaType) {
        this.selectedMediaType = mediaType;
        applyFilters();
    }

    public void setBucketFilter(FilterBucket bucket) {
        this.selectedBucket = bucket == null ? FilterBucket.ALL : bucket;
        applyFilters();
    }

    public void quickAddToPlan(Anime anime, Runnable onDone) {
        if (anime == null) return;
        app.getIoExecutor().execute(() -> {
            app.getRoomAnimeRepository().saveAll(Collections.singletonList(anime));
            app.getReactionService().react(app.getCurrentUser(), anime, Reaction.ADD_TO_LIBRARY);
            if (onDone != null) {
                onDone.run();
            }
        });
    }

    private void applyFilters() {
        List<NewReleasesRepository.ReleaseItem> filtered = new ArrayList<>();
        for (NewReleasesRepository.ReleaseItem item : allLoaded) {
            if (selectedMediaType != null && item.getAnime().getMediaType() != selectedMediaType) {
                continue;
            }
            if (!matchesBucket(item.getCategory(), selectedBucket)) {
                continue;
            }
            filtered.add(item);
        }
        items.postValue(filtered);
    }

    private static boolean matchesBucket(NewReleasesRepository.ReleaseCategory cat, FilterBucket bucket) {
        switch (bucket) {
            case AIRING_AND_NEW:
                return cat == NewReleasesRepository.ReleaseCategory.AIRING_NOW
                        || cat == NewReleasesRepository.ReleaseCategory.NEW_RELEASE;
            case NEW_SEASON:
                return cat == NewReleasesRepository.ReleaseCategory.NEW_SEASON;
            case UPCOMING:
                return cat == NewReleasesRepository.ReleaseCategory.UPCOMING
                        || cat == NewReleasesRepository.ReleaseCategory.NEW_SEASON;
            default:
                return true;
        }
    }
}

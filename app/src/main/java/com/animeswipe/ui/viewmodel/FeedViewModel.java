package com.animeswipe.ui.viewmodel;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.media.TrailerLanguagePreference;
import com.animeswipe.recommender.MoodContext;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

/**
 * Akış ekranı (FeedFragment) için MVVM ViewModel: ruh hali (MoodContext) ve
 * fragman dil tercihini yaşam döngüsüne dayanıklı LiveData akışları olarak yönetir.
 */
@HiltViewModel
public class FeedViewModel extends ViewModel {
    private final AnimeSwipeApp app;
    private final MutableLiveData<MoodContext> moodContext = new MutableLiveData<>(MoodContext.BALANCED);
    private final MutableLiveData<TrailerLanguagePreference> trailerLanguage = new MutableLiveData<>();

    @Inject
    public FeedViewModel(AnimeSwipeApp app) {
        this.app = app;
        this.trailerLanguage.setValue(app.getTrailerLanguagePreference());
        this.moodContext.setValue(app.getFeedService().getMoodContext());
    }

    public LiveData<MoodContext> getMoodContext() {
        return moodContext;
    }

    public LiveData<TrailerLanguagePreference> getTrailerLanguage() {
        return trailerLanguage;
    }

    public void setMoodContext(MoodContext mood) {
        MoodContext safe = mood == null ? MoodContext.BALANCED : mood;
        app.setGlobalMoodContext(safe);
        moodContext.setValue(safe);
    }

    public void setTrailerLanguage(TrailerLanguagePreference pref) {
        app.setTrailerLanguagePreference(pref);
        trailerLanguage.setValue(app.getTrailerLanguagePreference());
    }

    public void syncFromApp() {
        trailerLanguage.setValue(app.getTrailerLanguagePreference());
        moodContext.setValue(app.getFeedService().getMoodContext());
    }
}

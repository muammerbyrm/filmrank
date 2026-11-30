package com.animeswipe.di;

import android.content.Context;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.data.tmdb.TmdbClient;
import com.animeswipe.media.TrailerBlacklistStore;
import com.animeswipe.party.SwipePartyEngine;
import com.animeswipe.service.LibraryService;
import com.animeswipe.service.ReactionService;

import javax.inject.Singleton;

import dagger.Module;
import dagger.Provides;
import dagger.hilt.InstallIn;
import dagger.hilt.android.qualifiers.ApplicationContext;
import dagger.hilt.components.SingletonComponent;

/**
 * Hilt bağımlılık enjeksiyonu modülü: çekirdek uygulama servislerini tekilleştirilmiş
 * (@Singleton) sağlayıcılar üzerinden ViewModel ve UI katmanlarına sunar.
 */
@Module
@InstallIn(SingletonComponent.class)
public final class AppModule {

    @Provides
    @Singleton
    public static AnimeSwipeApp provideAnimeSwipeApp(@ApplicationContext Context context) {
        return (AnimeSwipeApp) context.getApplicationContext();
    }

    @Provides
    @Singleton
    public static LibraryService provideLibraryService(AnimeSwipeApp app) {
        return app.getLibraryService();
    }

    @Provides
    @Singleton
    public static ReactionService provideReactionService(AnimeSwipeApp app) {
        return app.getReactionService();
    }

    @Provides
    @Singleton
    public static TmdbClient provideTmdbClient(AnimeSwipeApp app) {
        return app.getTmdbClient();
    }

    @Provides
    @Singleton
    public static TrailerBlacklistStore provideTrailerBlacklistStore(AnimeSwipeApp app) {
        return app.getTrailerBlacklistStore();
    }

    @Provides
    @Singleton
    public static SwipePartyEngine provideSwipePartyEngine(AnimeSwipeApp app) {
        return app.getSwipePartyEngine();
    }
}

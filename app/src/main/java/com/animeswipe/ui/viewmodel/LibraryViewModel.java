package com.animeswipe.ui.viewmodel;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.service.LibraryService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

/**
 * Kişisel Kütüphane ekranı için MVVM ViewModel: filtreleme, canlı arama, sıralama ve
 * bölüm ilerleme (+1) işlemlerini UI yaşam döngüsünden bağımsız yönetir.
 */
@HiltViewModel
public class LibraryViewModel extends ViewModel {

    public enum SortOrder {
        RECENT("⇅ Yeni Eklenen"),
        USER_RATING("⇅ Puanım"),
        IMDB_SCORE("⇅ IMDb");

        private final String label;
        SortOrder(String label) { this.label = label; }
        public String getLabel() { return label; }
        public SortOrder next() {
            SortOrder[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    public static final class LibraryItem {
        public final Anime anime;
        public final LibraryEntry entry;

        public LibraryItem(Anime anime, LibraryEntry entry) {
            this.anime = anime;
            this.entry = entry;
        }
    }

    private final AnimeSwipeApp app;
    private final LibraryService libraryService;
    private final MutableLiveData<List<LibraryItem>> items = new MutableLiveData<>(new ArrayList<>());
    private final Set<Integer> inFlightEpisodeLookups = Collections.synchronizedSet(new HashSet<>());

    private WatchStatus selectedStatus = null;
    private MediaType selectedMediaType = null;
    private String searchQuery = "";
    private SortOrder sortOrder = SortOrder.RECENT;

    @Inject
    public LibraryViewModel(AnimeSwipeApp app, LibraryService libraryService) {
        this.app = app;
        this.libraryService = libraryService;
    }

    public LiveData<List<LibraryItem>> getItems() {
        return items;
    }

    public SortOrder getSortOrder() {
        return sortOrder;
    }

    public void setStatusFilter(WatchStatus status) {
        this.selectedStatus = status;
        refresh();
    }

    public void setMediaTypeFilter(MediaType mediaType) {
        this.selectedMediaType = mediaType;
        refresh();
    }

    public void setSearchQuery(String query) {
        this.searchQuery = query == null ? "" : query.trim();
        refresh();
    }

    public SortOrder cycleSortOrder() {
        this.sortOrder = sortOrder.next();
        refresh();
        return this.sortOrder;
    }

    public void refresh() {
        final String queryLower = searchQuery.toLowerCase(new Locale("tr", "TR"));
        final SortOrder currentSort = sortOrder;
        final WatchStatus statusFilter = selectedStatus;
        final MediaType mediaFilter = selectedMediaType;

        app.getIoExecutor().execute(() -> {
            List<LibraryItem> filtered = new ArrayList<>();
            List<Anime> missingEpisodeCounts = new ArrayList<>();
            boolean normalizedCompleted = false;
            for (Anime anime : libraryService.getLibraryAnimes(app.getCurrentUser())) {
                LibraryEntry entry = app.getCurrentUser().getLibraryEntry(anime.getId()).orElse(null);
                if (entry == null) continue;
                if (anime.getMediaType() != MediaType.MOVIE) {
                    if (entry.getTotalEpisodes() <= 0 && anime.getEpisodeCount() > 0) {
                        entry.setTotalEpisodes(anime.getEpisodeCount());
                        normalizedCompleted = true;
                    }
                    if (entry.getStatus() == WatchStatus.COMPLETED
                            && entry.getTotalEpisodes() > 0
                            && entry.getWatchedEpisodes() < entry.getTotalEpisodes()) {
                        entry.setWatchedEpisodes(entry.getTotalEpisodes());
                        normalizedCompleted = true;
                    }
                    if (entry.getTotalEpisodes() <= 0
                            && anime.getEpisodeCount() <= 0
                            && inFlightEpisodeLookups.add(anime.getId())) {
                        missingEpisodeCounts.add(anime);
                    }
                }
                if (statusFilter != null && entry.getStatus() != statusFilter) continue;
                if (mediaFilter != null && anime.getMediaType() != mediaFilter) continue;
                if (!queryLower.isEmpty() && !matchesQuery(anime, entry, queryLower)) continue;
                filtered.add(new LibraryItem(anime, entry));
            }
            if (normalizedCompleted) {
                app.getUserRepository().save(app.getCurrentUser());
            }
            sortItems(filtered, currentSort);
            items.postValue(filtered);

            // Eksik toplam bölüm sayılarını API'den (Cinemeta / AniList) arka planda çekip kalıcı kaydet
            for (Anime target : missingEpisodeCounts) {
                app.getIoExecutor().execute(() -> {
                    try {
                        int resolved = app.getEpisodeCountResolver().resolveTotalEpisodes(target);
                        if (resolved > 0) {
                            libraryService.syncTotalEpisodes(app.getCurrentUser(), target.getId(), resolved);
                            app.getUserRepository().save(app.getCurrentUser());
                            refresh();
                        }
                    } catch (RuntimeException ignored) {
                        // Ağ yoksa mevcut durum korunur
                    } finally {
                        inFlightEpisodeLookups.remove(target.getId());
                    }
                });
            }
        });
    }

    public void incrementEpisode(int animeId) {
        app.getIoExecutor().execute(() -> {
            libraryService.incrementEpisode(app.getCurrentUser(), animeId);
            app.getUserRepository().save(app.getCurrentUser());
            refresh();
        });
    }

    public void decrementEpisode(int animeId) {
        app.getIoExecutor().execute(() -> {
            libraryService.decrementEpisode(app.getCurrentUser(), animeId);
            app.getUserRepository().save(app.getCurrentUser());
            refresh();
        });
    }

    public void setWatchedEpisodes(int animeId, int count) {
        app.getIoExecutor().execute(() -> {
            libraryService.setWatchedEpisodes(app.getCurrentUser(), animeId, count);
            app.getUserRepository().save(app.getCurrentUser());
            refresh();
        });
    }

    public void syncTotalEpisodes(int animeId, int resolvedTotal) {
        if (resolvedTotal <= 0) return;
        app.getIoExecutor().execute(() -> {
            if (app.getCurrentUser().getLibraryEntry(animeId).isPresent()) {
                libraryService.syncTotalEpisodes(app.getCurrentUser(), animeId, resolvedTotal);
                app.getUserRepository().save(app.getCurrentUser());
                refresh();
            }
        });
    }

    public void updateStatus(int animeId, WatchStatus status) {
        app.getIoExecutor().execute(() -> {
            libraryService.updateStatus(app.getCurrentUser(), animeId, status);
            app.getUserRepository().save(app.getCurrentUser());
            refresh();
        });
    }

    public void removeEntry(int animeId) {
        app.getIoExecutor().execute(() -> {
            libraryService.remove(app.getCurrentUser(), animeId);
            app.getUserRepository().save(app.getCurrentUser());
            refresh();
        });
    }

    private static boolean matchesQuery(Anime anime, LibraryEntry entry, String queryLower) {
        if (anime.getTitle().toLowerCase(Locale.ROOT).contains(queryLower)) return true;
        if (entry.getUserNote().toLowerCase(Locale.ROOT).contains(queryLower)) return true;
        for (String g : anime.getGenres()) {
            if (g.toLowerCase(new Locale("tr", "TR")).contains(queryLower)) return true;
        }
        return false;
    }

    private static void sortItems(List<LibraryItem> list, SortOrder order) {
        if (order == SortOrder.USER_RATING) {
            list.sort(Comparator.comparingInt((LibraryItem i) ->
                    i.entry.getUserRating() == null ? -1 : i.entry.getUserRating()).reversed()
                    .thenComparing(Comparator.comparingLong((LibraryItem i) -> i.entry.getAddedAt()).reversed()));
        } else if (order == SortOrder.IMDB_SCORE) {
            list.sort(Comparator.comparingDouble((LibraryItem i) -> i.anime.getScore()).reversed());
        } else {
            list.sort(Comparator.comparingLong((LibraryItem i) -> i.entry.getAddedAt()).reversed());
        }
    }
}

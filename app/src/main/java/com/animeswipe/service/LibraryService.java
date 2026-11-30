package com.animeswipe.service;

import com.animeswipe.data.AnimeRepository;
import com.animeswipe.exception.AnimeNotFoundException;
import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Kişisel kütüphane işlemleri: ekleme, çıkarma, durum/puan/not güncelleme ve listeleme.
 * Aynı zamanda {@link ReactionListener} olarak "Kütüphaneye Ekle" tepkisini otomatik işler.
 */
public class LibraryService implements ReactionListener {
    private final AnimeRepository animeRepository;

    public LibraryService(AnimeRepository animeRepository) {
        this.animeRepository = Objects.requireNonNull(animeRepository);
    }

    @Override
    public void onReaction(User user, Anime anime, Reaction reaction) {
        if (reaction == Reaction.ADD_TO_LIBRARY) {
            upsertStatus(user, anime, WatchStatus.PLAN_TO_WATCH);
        } else if (reaction == Reaction.WATCHING) {
            upsertStatus(user, anime, WatchStatus.WATCHING);
        } else if (reaction == Reaction.WATCHED) {
            upsertStatus(user, anime, WatchStatus.COMPLETED);
        }
    }

    @Override
    public void onUndoReaction(User user, Anime anime, Reaction reaction) {
        if (reaction == Reaction.ADD_TO_LIBRARY
                || reaction == Reaction.WATCHING
                || reaction == Reaction.WATCHED) {
            user.removeFromLibrary(anime.getId());
        }
    }

    private void upsertStatus(User user, Anime anime, WatchStatus status) {
        java.util.Optional<LibraryEntry> existing = user.getLibraryEntry(anime.getId());
        LibraryEntry entry;
        WatchStatus previousStatus = null;
        if (existing.isPresent()) {
            entry = existing.get();
            previousStatus = entry.getStatus();
            entry.setStatus(status);
        } else {
            entry = new LibraryEntry(anime.getId(), status);
            user.addToLibrary(entry);
        }
        syncEntryWithMedia(entry, anime);
        if (previousStatus == WatchStatus.COMPLETED
                && status == WatchStatus.WATCHING
                && entry.getTotalEpisodes() > 0
                && entry.getWatchedEpisodes() >= entry.getTotalEpisodes()) {
            entry.setWatchedEpisodes(0);
        }
    }

    private void syncEntryWithMedia(LibraryEntry entry, Anime anime) {
        Anime resolvedAnime = anime;
        if (resolvedAnime == null) {
            resolvedAnime = animeRepository.findById(entry.getAnimeId()).orElse(null);
        }
        if (resolvedAnime != null && resolvedAnime.getMediaType() == MediaType.MOVIE) {
            return;
        }
        int knownTotal = 0;
        if (resolvedAnime != null && resolvedAnime.getEpisodeCount() > 0) {
            knownTotal = resolvedAnime.getEpisodeCount();
        }
        if (knownTotal <= 0) {
            Anime fromRepo = animeRepository.findById(entry.getAnimeId()).orElse(null);
            if (fromRepo != null && fromRepo.getMediaType() == MediaType.MOVIE) {
                return;
            }
            if (fromRepo != null && fromRepo.getEpisodeCount() > 0) {
                knownTotal = fromRepo.getEpisodeCount();
            }
        }
        if (knownTotal > 0 && entry.getTotalEpisodes() <= 0) {
            entry.setTotalEpisodes(knownTotal);
        }
        if (entry.getStatus() == WatchStatus.COMPLETED && entry.getTotalEpisodes() > 0) {
            entry.setWatchedEpisodes(entry.getTotalEpisodes());
        }
    }

    /** Animeyi kütüphaneye ekler; zaten varsa mevcut kaydı döndürür. */
    public LibraryEntry add(User user, int animeId, WatchStatus status) {
        Anime anime = requireAnime(animeId);
        LibraryEntry entry = user.getLibraryEntry(animeId).orElseGet(() -> {
            LibraryEntry created = new LibraryEntry(animeId, status);
            user.addToLibrary(created);
            return created;
        });
        syncEntryWithMedia(entry, anime);
        return entry;
    }

    public boolean remove(User user, int animeId) {
        return user.removeFromLibrary(animeId);
    }

    public void updateStatus(User user, int animeId, WatchStatus status) {
        LibraryEntry entry = requireEntry(user, animeId);
        WatchStatus previousStatus = entry.getStatus();
        entry.setStatus(status);
        syncEntryWithMedia(entry, null);
        if (previousStatus == WatchStatus.COMPLETED
                && status == WatchStatus.WATCHING
                && entry.getTotalEpisodes() > 0
                && entry.getWatchedEpisodes() >= entry.getTotalEpisodes()) {
            entry.setWatchedEpisodes(0);
        }
    }

    public void rate(User user, int animeId, int rating) {
        LibraryEntry entry = requireEntry(user, animeId);
        Integer previousRating = entry.getUserRating();
        entry.setUserRating(rating);
        animeRepository.findById(animeId).ifPresent(anime ->
                user.getTasteProfile().applyPersonalRatingDelta(anime, previousRating, rating));
    }

    public void updateNote(User user, int animeId, String note) {
        requireEntry(user, animeId).setUserNote(note);
    }

    /**
     * Bölüm sayacını +1 artırır; toplam bölüm biliniyorsa kesinlikle üst sınırı aşmaz ve
     * toplam bölüme ulaşıldığında durumu otomatik {@link WatchStatus#COMPLETED} yapar.
     *
     * @return güncellenmiş izlenen bölüm sayısı
     */
    public int incrementEpisode(User user, int animeId) {
        LibraryEntry entry = requireEntry(user, animeId);
        animeRepository.findById(animeId).ifPresent(anime -> {
            if (anime.getEpisodeCount() > 0 && entry.getTotalEpisodes() <= 0) {
                entry.setTotalEpisodes(anime.getEpisodeCount());
            }
        });
        int total = entry.getTotalEpisodes();
        int current = entry.getWatchedEpisodes();
        if (total > 0 && current >= total) {
            entry.setWatchedEpisodes(total);
            entry.setStatus(WatchStatus.COMPLETED);
            return total;
        }
        int updated = entry.incrementEpisode();
        if (entry.getStatus() == WatchStatus.PLAN_TO_WATCH && updated > 0) {
            entry.setStatus(WatchStatus.WATCHING);
        }
        if (entry.getTotalEpisodes() > 0 && updated >= entry.getTotalEpisodes()) {
            entry.setStatus(WatchStatus.COMPLETED);
        }
        return updated;
    }

    /** Bölüm sayacını -1 azaltır (0'ın altına inmez). */
    public int decrementEpisode(User user, int animeId) {
        LibraryEntry entry = requireEntry(user, animeId);
        syncEntryWithMedia(entry, null);
        int updated = entry.decrementEpisode();
        if (entry.getStatus() == WatchStatus.COMPLETED
                && entry.getTotalEpisodes() > 0
                && updated < entry.getTotalEpisodes()) {
            entry.setStatus(WatchStatus.WATCHING);
        }
        return updated;
    }

    /** API'den çekilen gerçek toplam bölüm sayısını kayda ve Room önbelleğine işler; taşan sayacı kırpar. */
    public void syncTotalEpisodes(User user, int animeId, int resolvedTotal) {
        if (resolvedTotal <= 0) return;
        LibraryEntry entry = requireEntry(user, animeId);
        entry.setTotalEpisodes(resolvedTotal); // watchedEpisodes > resolvedTotal ise otomatik kırpar
        animeRepository.updateEpisodeCount(animeId, resolvedTotal);
        if (entry.getStatus() == WatchStatus.COMPLETED) {
            entry.setWatchedEpisodes(resolvedTotal);
        } else if (entry.getWatchedEpisodes() >= resolvedTotal) {
            entry.setStatus(WatchStatus.COMPLETED);
        }
    }

    /**
     * Kullanıcı "İzliyorum" durumuna ekleyip kaldığı bölümü girdiğinde kaydı güvenle oluşturur/günceller.
     * Toplam bölüm sayısına ulaşıldıysa otomatik {@link WatchStatus#COMPLETED} yapar.
     */
    public LibraryEntry upsertWatchingWithEpisode(User user, Anime anime, int watchedCount, int resolvedTotalHint) {
        Objects.requireNonNull(user, "Kullanıcı null olamaz.");
        Objects.requireNonNull(anime, "Anime null olamaz.");
        LibraryEntry entry = user.getLibraryEntry(anime.getId()).orElseGet(() -> {
            LibraryEntry created = new LibraryEntry(anime.getId(), WatchStatus.WATCHING);
            user.addToLibrary(created);
            return created;
        });
        entry.setStatus(WatchStatus.WATCHING);
        if (anime.getMediaType() != MediaType.MOVIE) {
            if (resolvedTotalHint > 0) {
                entry.setTotalEpisodes(resolvedTotalHint);
            }
            syncEntryWithMedia(entry, anime);
            entry.setWatchedEpisodes(Math.max(0, watchedCount));
            if (entry.getTotalEpisodes() > 0 && entry.getWatchedEpisodes() >= entry.getTotalEpisodes()) {
                entry.setStatus(WatchStatus.COMPLETED);
            }
        }
        return entry;
    }

    public void setWatchedEpisodes(User user, int animeId, int count) {
        LibraryEntry entry = requireEntry(user, animeId);
        animeRepository.findById(animeId).ifPresent(anime -> {
            if (anime.getEpisodeCount() > 0 && entry.getTotalEpisodes() <= 0) {
                entry.setTotalEpisodes(anime.getEpisodeCount());
            }
        });
        entry.setWatchedEpisodes(count);
        int total = entry.getTotalEpisodes();
        if (total > 0 && entry.getWatchedEpisodes() >= total) {
            entry.setStatus(WatchStatus.COMPLETED);
        } else if (entry.getStatus() == WatchStatus.PLAN_TO_WATCH && entry.getWatchedEpisodes() > 0) {
            entry.setStatus(WatchStatus.WATCHING);
        } else if (entry.getStatus() == WatchStatus.COMPLETED && total > 0 && entry.getWatchedEpisodes() < total) {
            entry.setStatus(WatchStatus.WATCHING);
        }
    }

    /** Kütüphanedeki animeleri en son eklenen önce olacak şekilde döndürür. */
    public List<Anime> getLibraryAnimes(User user) {
        return user.getLibraryEntries().stream()
                .sorted(Comparator.comparingLong(LibraryEntry::getAddedAt).reversed())
                .map(entry -> animeRepository.findById(entry.getAnimeId()))
                .filter(java.util.Optional::isPresent)
                .map(java.util.Optional::get)
                .collect(Collectors.toList());
    }

    /** Belirli izleme durumundaki kayıtları filtreler (ör. sadece "İzliyorum"). */
    public List<LibraryEntry> getEntriesByStatus(User user, WatchStatus status) {
        return user.getLibraryEntries().stream()
                .filter(entry -> entry.getStatus() == status)
                .collect(Collectors.toList());
    }

    private Anime requireAnime(int animeId) {
        return animeRepository.findById(animeId)
                .orElseThrow(() -> new AnimeNotFoundException(animeId));
    }

    private LibraryEntry requireEntry(User user, int animeId) {
        return user.getLibraryEntry(animeId)
                .orElseThrow(() -> new AnimeNotFoundException(animeId));
    }
}

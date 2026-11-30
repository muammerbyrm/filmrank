package com.animeswipe.service;

import com.animeswipe.data.AnimeRepository;
import com.animeswipe.model.Anime;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.User;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Kayan pencere (sliding-window) otomatik önbellek temizleme servisi.
 *
 * <ul>
 *   <li>Kullanıcının kütüphanesine eklediği (<b>İzlenecek, İzliyorum, İzledim</b>) hiçbir kart
 *       <b>asla silinmez</b>.</li>
 *   <li>Ekranda hâlâ açık/tamponlu olan kartlar korunur.</li>
 *   <li>Görülmüş ve kütüphaneye kaydedilmemiş kartlar veritabanından otomatik silinir.</li>
 *   <li>Her içerik türü (Anime / Film / Dizi) için görülmemiş önbellek en fazla
 *       {@link #maxUnseenPerType} kart ile sınırlandırılır; fazlası otomatik budanır.</li>
 * </ul>
 */
public class CachePruningService {
    public static final int DEFAULT_MAX_UNSEEN_PER_TYPE = 45;

    private final AnimeRepository storageRepository;
    private final int maxUnseenPerType;

    public CachePruningService(AnimeRepository storageRepository) {
        this(storageRepository, DEFAULT_MAX_UNSEEN_PER_TYPE);
    }

    public CachePruningService(AnimeRepository storageRepository, int maxUnseenPerType) {
        this.storageRepository = Objects.requireNonNull(storageRepository);
        this.maxUnseenPerType = Math.max(10, maxUnseenPerType);
    }

    /**
     * Tüm içerik türlerinde (Anime, Film, Dizi) otomatik temizlik çalıştırır.
     *
     * @return silinen toplam kart sayısı
     */
    public int pruneAll(User user, Collection<Integer> activeWindowIds) {
        return pruneAll(user, user == null ? Collections.emptyList() : Collections.singletonList(user), activeWindowIds);
    }

    /**
     * Çoklu profil destekli otomatik temizlik: TÜM profillerin kütüphanelerindeki kartlar korunur.
     */
    public int pruneAll(User activeUser, List<User> allUsers, Collection<Integer> activeWindowIds) {
        if (activeUser == null) {
            return 0;
        }
        Set<Integer> protectedIds = buildProtectedIds(allUsers, activeWindowIds);
        List<Anime> allStored = storageRepository.findAll();
        if (allStored.isEmpty()) {
            return 0;
        }

        List<Integer> idsToDelete = new ArrayList<>();
        for (MediaType type : MediaType.values()) {
            List<Anime> unseenCandidates = new ArrayList<>();
            for (Anime item : allStored) {
                if (item.getMediaType() != type) continue;
                int id = item.getId();
                if (protectedIds.contains(id)) {
                    continue; // Herhangi bir profilin kaydettiği veya ekrandaki kartlar dokunulmaz!
                }
                if (activeUser.getTasteProfile().hasSeen(id)) {
                    idsToDelete.add(id);
                } else {
                    unseenCandidates.add(item);
                }
            }

            if (unseenCandidates.size() > maxUnseenPerType) {
                unseenCandidates.sort(Comparator
                        .comparingLong(Anime::getLastUpdated).reversed()
                        .thenComparing(Comparator.comparingDouble(Anime::getScore).reversed()));
                for (int i = maxUnseenPerType; i < unseenCandidates.size(); i++) {
                    idsToDelete.add(unseenCandidates.get(i).getId());
                }
            }
        }

        if (!idsToDelete.isEmpty()) {
            storageRepository.deleteByIds(idsToDelete);
        }
        return idsToDelete.size();
    }

    private static Set<Integer> buildProtectedIds(List<User> allUsers, Collection<Integer> activeWindowIds) {
        Set<Integer> protectedIds = new HashSet<>();
        if (allUsers != null) {
            for (User u : allUsers) {
                for (LibraryEntry entry : u.getLibraryEntries()) {
                    protectedIds.add(entry.getAnimeId());
                }
            }
        }
        if (activeWindowIds != null) {
            protectedIds.addAll(activeWindowIds);
        }
        return Collections.unmodifiableSet(protectedIds);
    }
}

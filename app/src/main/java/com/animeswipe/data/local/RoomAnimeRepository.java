package com.animeswipe.data.local;

import com.animeswipe.data.AnimeRepository;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Room (SQLite) tabanlı {@link AnimeRepository} implementasyonu.
 * İsteğe bağlı olarak belirli bir {@link MediaType} (Anime / Film / Dizi) için filtrelenebilir.
 */
public class RoomAnimeRepository implements AnimeRepository {
    private final AnimeDao animeDao;
    private final MediaType scopedType;

    public RoomAnimeRepository(AnimeDao animeDao) {
        this(animeDao, null);
    }

    public RoomAnimeRepository(AnimeDao animeDao, MediaType scopedType) {
        this.animeDao = animeDao;
        this.scopedType = scopedType;
    }

    @Override
    public List<Anime> findAll() {
        List<AnimeEntity> entities = scopedType == null
                ? animeDao.getAll()
                : animeDao.getByType(scopedType.name());
        return entities.stream()
                .map(AnimeEntity::toModel)
                .collect(Collectors.toList());
    }

    @Override
    public Optional<Anime> findById(int id) {
        AnimeEntity entity = animeDao.findById(id);
        return entity == null ? Optional.empty() : Optional.of(entity.toModel());
    }

    @Override
    public void saveAll(List<Anime> animes) {
        if (animes == null || animes.isEmpty()) {
            return;
        }
        List<AnimeEntity> entities = animes.stream()
                .map(AnimeEntity::fromModel)
                .collect(Collectors.toList());
        animeDao.upsertAll(entities);
    }

    public int count() {
        return scopedType == null ? animeDao.count() : animeDao.countByType(scopedType.name());
    }

    public int countByType(MediaType type) {
        return animeDao.countByType(type.name());
    }

    public void purgeAnimatedCinemaEntries() {
        animeDao.deleteAnimatedCinemaEntries();
    }

    @Override
    public void updateEpisodeCount(int id, int episodeCount) {
        if (episodeCount > 0) {
            animeDao.updateEpisodeCount(id, episodeCount);
        }
    }

    @Override
    public void deleteByIds(java.util.Collection<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<Integer> list = new java.util.ArrayList<>(ids);
        // SQLite parametre sınırını aşmamak için 400'lük parçalar halinde sil
        int chunkSize = 400;
        for (int i = 0; i < list.size(); i += chunkSize) {
            animeDao.deleteByIds(list.subList(i, Math.min(list.size(), i + chunkSize)));
        }
    }
}

package com.animeswipe.data;

import com.animeswipe.model.Anime;

import java.util.List;
import java.util.Optional;

/**
 * Anime verilerine erişim için Repository arayüzü.
 * Yerel JSON, Room (SQLite) veya harici API kaynakları bu arayüzü uygular.
 */
public interface AnimeRepository {
    List<Anime> findAll();

    Optional<Anime> findById(int id);

    void saveAll(List<Anime> animes);

    /**
     * Belirtilen ID'lere sahip kartları yerel önbellekten siler (kaydedilenler hariç otomatik budama için).
     */
    default void deleteByIds(java.util.Collection<Integer> ids) {
    }

    /** API'den sonradan çözülen gerçek toplam bölüm sayısını yerel önbelleğe işler. */
    default void updateEpisodeCount(int id, int episodeCount) {
    }

    /**
     * Uzak API destekli depolarda bir sonraki sayfayı çekip havuzu büyütür.
     * Yeni kayıt eklendiyse {@code true} döner.
     */
    default boolean loadMore() {
        return false;
    }

    /**
     * Seçili kategorilere (türlere) göre uzak API'den yeni sayfa çeker.
     */
    default boolean loadMoreForGenres(java.util.Set<String> genres) {
        return loadMore();
    }

    /**
     * Uzak API destekli depolarda canlı başlık araması yapar ve bulunan yapımları yerel önbelleğe kaydeder.
     */
    default List<Anime> searchRemote(String query) {
        return java.util.Collections.emptyList();
    }
}

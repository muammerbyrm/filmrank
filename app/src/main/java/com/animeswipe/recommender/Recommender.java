package com.animeswipe.recommender;

import com.animeswipe.model.Anime;
import com.animeswipe.model.TasteProfile;

import java.util.List;

/**
 * Öneri algoritmaları için Strategy arayüzü.
 * Farklı algoritmalar (tür ağırlığı, popülerlik, içerik tabanlı...) bu arayüzü uygular
 * ve FeedService'e çalışma anında takılabilir.
 */
public interface Recommender {

    /**
     * Kullanıcının zevk profiline göre havuzdan en fazla {@code limit} adet anime önerir.
     * Daha önce görülen animeler sonuçta yer almaz.
     */
    List<Anime> recommend(TasteProfile profile, List<Anime> pool, int limit);

    /** Raporlama / hata ayıklama için algoritmanın okunabilir adı. */
    String getName();
}

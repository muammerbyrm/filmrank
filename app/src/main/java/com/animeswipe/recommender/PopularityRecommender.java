package com.animeswipe.recommender;

import com.animeswipe.model.Anime;
import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.TitleNormalizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Soğuk başlangıç (cold start) için popülerlik tabanlı algoritma.
 * Kullanıcı henüz hiç tepki vermemişken en yüksek puanlı, görülmemiş ve farklı serilerden animeleri önerir.
 */
public class PopularityRecommender implements Recommender {

    @Override
    public List<Anime> recommend(TasteProfile profile, List<Anime> pool, int limit) {
        if (pool == null || pool.isEmpty() || limit <= 0) {
            return Collections.emptyList();
        }
        List<Anime> sorted = pool.stream()
                .filter(anime -> profile == null || !profile.hasSeen(anime))
                .distinct()
                .sorted(Comparator.comparingDouble(Anime::getScore).reversed())
                .collect(Collectors.toList());

        List<Anime> result = new ArrayList<>();
        List<String> pickedSeriesKeys = new ArrayList<>();
        for (Anime anime : sorted) {
            String key = TitleNormalizer.seriesKey(anime.getTitle());
            int existingIdx = -1;
            if (!key.isEmpty()) {
                for (int i = 0; i < pickedSeriesKeys.size(); i++) {
                    if (TitleNormalizer.isSameSeriesKey(key, pickedSeriesKeys.get(i))) {
                        existingIdx = i;
                        break;
                    }
                }
            }
            if (existingIdx < 0) {
                result.add(anime);
                pickedSeriesKeys.add(key);
            } else if (TitleNormalizer.isBetterCanonicalRoot(anime, result.get(existingIdx))) {
                result.set(existingIdx, anime);
                if (!key.isEmpty() && key.length() < pickedSeriesKeys.get(existingIdx).length()) {
                    pickedSeriesKeys.set(existingIdx, key);
                }
            }
        }
        return result.size() > limit ? result.subList(0, limit) : result;
    }

    @Override
    public String getName() {
        return "Popülerlik Algoritması";
    }
}

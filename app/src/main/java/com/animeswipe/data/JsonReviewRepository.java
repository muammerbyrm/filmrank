package com.animeswipe.data;

import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.Review;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Paketlenmiş başlangıç yorumlarını ({@code assets/reviews.json}) ve kullanıcıların yazdığı
 * kalıcı yorumları ({@code user_reviews.json}) birleştiren, atomik disk yazımlı {@link ReviewRepository}.
 */
public class JsonReviewRepository implements ReviewRepository {
    private static final Type REVIEW_LIST_TYPE = new TypeToken<List<Review>>() {}.getType();

    private final File userReviewsFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<Integer, List<Review>> bundledByAnimeId = new HashMap<>();
    private final List<Review> userReviews = new ArrayList<>();

    public JsonReviewRepository(File userReviewsFile, InputStream bundledStream) {
        this.userReviewsFile = userReviewsFile;
        loadBundled(bundledStream);
        loadUserReviewsFromDisk();
    }

    private void loadBundled(InputStream stream) {
        if (stream == null) return;
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            List<Review> list = gson.fromJson(reader, REVIEW_LIST_TYPE);
            if (list != null) {
                for (Review r : list) {
                    if (r != null) {
                        bundledByAnimeId.computeIfAbsent(r.getAnimeId(), k -> new ArrayList<>()).add(r);
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Başlangıç yorumları okunamazsa boş bırak
        }
    }

    private synchronized void loadUserReviewsFromDisk() {
        userReviews.clear();
        if (userReviewsFile == null) return;
        File source = userReviewsFile.exists() ? userReviewsFile
                : new File(userReviewsFile.getParentFile(), userReviewsFile.getName() + ".bak");
        if (!source.exists() || source.length() == 0) return;

        try (Reader reader = new InputStreamReader(new FileInputStream(source), StandardCharsets.UTF_8)) {
            List<Review> loaded = gson.fromJson(reader, REVIEW_LIST_TYPE);
            if (loaded != null) {
                for (Review r : loaded) {
                    if (r != null) userReviews.add(r);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Bozuk dosya durumunda boş kullanıcı yorumlarıyla devam et
        }
    }

    @Override
    public synchronized List<Review> findByAnimeId(int animeId) {
        List<Review> combined = new ArrayList<>();
        // En yeni kullanıcı yorumları üstte görünsün
        for (int i = userReviews.size() - 1; i >= 0; i--) {
            Review r = userReviews.get(i);
            if (r.getAnimeId() == animeId) {
                combined.add(r);
            }
        }
        List<Review> bundled = bundledByAnimeId.get(animeId);
        if (bundled != null) {
            combined.addAll(bundled);
        }
        return Collections.unmodifiableList(combined);
    }

    @Override
    public synchronized void saveAll(List<Review> reviews) {
        if (reviews == null) return;
        for (Review r : reviews) {
            if (r != null) {
                bundledByAnimeId.computeIfAbsent(r.getAnimeId(), k -> new ArrayList<>()).add(r);
            }
        }
    }

    /** Kullanıcının yazdığı yeni yorumu ekler ve atomik olarak diske kaydeder. */
    public synchronized void addUserReview(Review review) {
        if (review == null) return;
        userReviews.add(review);
        persistUserReviewsAtomically();
    }

    private void persistUserReviewsAtomically() {
        if (userReviewsFile == null) return;
        File parent = userReviewsFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmpFile = new File(parent, userReviewsFile.getName() + ".tmp");
        File bakFile = new File(parent, userReviewsFile.getName() + ".bak");
        try {
            try (FileOutputStream fos = new FileOutputStream(tmpFile);
                 Writer writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                gson.toJson(userReviews, REVIEW_LIST_TYPE, writer);
                writer.flush();
                fos.getFD().sync();
            }
            if (userReviewsFile.exists()) {
                if (bakFile.exists()) bakFile.delete();
                userReviewsFile.renameTo(bakFile);
            }
            if (!tmpFile.renameTo(userReviewsFile)) {
                throw new IOException("Atomik yeniden adlandırma başarısız: " + userReviewsFile.getName());
            }
        } catch (IOException e) {
            throw new DataAccessException("Kullanıcı yorumu diske kaydedilemedi: " + e.getMessage(), e);
        }
    }
}

package com.animeswipe.data;

import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.Anime;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Android API 24+ uyumlu yerel JSON AnimeRepository implementasyonu.
 */
public class JsonAnimeRepository implements AnimeRepository {
    private static final Type ANIME_LIST_TYPE = new TypeToken<List<Anime>>() {}.getType();

    private final Gson gson;
    private final File file;

    public JsonAnimeRepository(File file) {
        this.gson = new GsonBuilder().setPrettyPrinting().create();
        this.file = file;
    }

    public static List<Anime> readFromStream(InputStream stream) {
        if (stream == null) {
            return Collections.emptyList();
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            List<Anime> list = new Gson().fromJson(reader, ANIME_LIST_TYPE);
            return list == null ? Collections.emptyList() : list;
        } catch (IOException e) {
            throw new DataAccessException("JSON akışı okunamadı", e);
        }
    }

    @Override
    public List<Anime> findAll() {
        if (file == null || !file.exists()) {
            return Collections.emptyList();
        }
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            List<Anime> list = gson.fromJson(reader, ANIME_LIST_TYPE);
            return list == null ? Collections.emptyList() : list;
        } catch (IOException e) {
            throw new DataAccessException("Anime JSON dosyası okunamadı: " + file, e);
        }
    }

    @Override
    public Optional<Anime> findById(int id) {
        return findAll().stream()
                .filter(anime -> anime.getId() == id)
                .findFirst();
    }

    @Override
    public void saveAll(List<Anime> animes) {
        if (file == null) {
            throw new UnsupportedOperationException("Dosya yolu belirtilmedi.");
        }
        List<Anime> existing = file.exists() ? findAll() : new ArrayList<>();
        Map<Integer, Anime> merged = new LinkedHashMap<>();
        for (Anime anime : existing) {
            merged.put(anime.getId(), anime);
        }
        if (animes != null) {
            for (Anime anime : animes) {
                merged.put(anime.getId(), anime);
            }
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            gson.toJson(new ArrayList<>(merged.values()), ANIME_LIST_TYPE, writer);
        } catch (IOException e) {
            throw new DataAccessException("Anime JSON dosyasına yazılamadı: " + file, e);
        }
    }
}

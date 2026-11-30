package com.animeswipe.data;

import com.animeswipe.exception.DataAccessException;
import com.animeswipe.model.User;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Android API 24+ uyumlu, atomik (.tmp -> .bak -> hedef) ve eşzamanlılık güvenli yerel JSON çoklu kullanıcı deposu.
 */
public class JsonUserRepository implements UserRepository {
    private static final Type USER_MAP_TYPE = new TypeToken<LinkedHashMap<String, User>>() {}.getType();

    private final Gson gson;
    private final File file;

    public JsonUserRepository(File file) {
        this.gson = new GsonBuilder().setPrettyPrinting().create();
        this.file = file;
    }

    @Override
    public synchronized Optional<User> findById(String userId) {
        return Optional.ofNullable(readAll().get(userId));
    }

    @Override
    public synchronized List<User> findAll() {
        return new ArrayList<>(readAll().values());
    }

    @Override
    public synchronized void save(User user) {
        if (user == null) {
            throw new IllegalArgumentException("Kullanıcı null olamaz.");
        }
        Map<String, User> users = readAll();
        users.put(user.getId(), user);
        writeAll(users);
    }

    @Override
    public synchronized boolean deleteById(String userId) {
        Map<String, User> users = readAll();
        boolean removed = users.remove(userId) != null;
        if (removed) {
            writeAll(users);
        }
        return removed;
    }

    private void writeAll(Map<String, User> users) {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String jsonPayload = serializeSafely(users);
        File tmp = new File(parent, file.getName() + ".tmp");
        File bak = new File(parent, file.getName() + ".bak");

        try {
            try (FileOutputStream fos = new FileOutputStream(tmp);
                 Writer writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                writer.write(jsonPayload);
                writer.flush();
                fos.getFD().sync();
            }

            if (file.exists() && file.length() > 0L) {
                copyFile(file, bak);
            }

            if (!tmp.renameTo(file)) {
                if (file.exists() && !file.delete()) {
                    throw new IOException("Eski kullanıcı JSON dosyası silinemedi: " + file);
                }
                if (!tmp.renameTo(file)) {
                    throw new IOException("Geçici kullanıcı JSON dosyası taşınamadı: " + tmp);
                }
            }
        } catch (IOException e) {
            if (tmp.exists()) {
                tmp.delete();
            }
            throw new DataAccessException("Kullanıcı JSON dosyasına yazılamadı: " + file, e);
        }
    }

    private String serializeSafely(Map<String, User> users) {
        if (users.isEmpty()) {
            return gson.toJson(users, USER_MAP_TYPE);
        }
        List<User> list = new ArrayList<>(users.values());
        return serializeLocked(users, list, 0);
    }

    private String serializeLocked(Map<String, User> users, List<User> list, int index) {
        if (index >= list.size()) {
            return gson.toJson(users, USER_MAP_TYPE);
        }
        User u = list.get(index);
        if (u == null) {
            return serializeLocked(users, list, index + 1);
        }
        synchronized (u) {
            synchronized (u.getTasteProfile()) {
                return serializeLocked(users, list, index + 1);
            }
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        File dstTmp = new File(dst.getParentFile(), dst.getName() + ".part");
        byte[] buf = new byte[8192];
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dstTmp)) {
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            out.flush();
            out.getFD().sync();
        }
        if (!dstTmp.renameTo(dst)) {
            if (dst.exists()) {
                dst.delete();
            }
            if (!dstTmp.renameTo(dst)) {
                dstTmp.delete();
            }
        }
    }

    private Map<String, User> readAll() {
        Map<String, User> primary = tryReadFile(file);
        if (primary != null) {
            return primary;
        }
        File bak = new File(file.getParentFile(), file.getName() + ".bak");
        Map<String, User> backup = tryReadFile(bak);
        if (backup != null) {
            return backup;
        }
        return new LinkedHashMap<>();
    }

    private Map<String, User> tryReadFile(File target) {
        if (target == null || !target.exists() || target.length() == 0L) {
            return null;
        }
        try (Reader reader = new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8)) {
            Map<String, User> map = gson.fromJson(reader, USER_MAP_TYPE);
            return map == null ? null : map;
        } catch (IOException | JsonSyntaxException e) {
            return null;
        }
    }
}

package com.animeswipe.data;

import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.User;
import com.google.gson.Gson;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * İki farklı telefondaki arkadaşların zevk profilini birbirine kolayca aktarabilmesi için
 * API 24+ ve saf JVM uyumlu paylaşılabilir metin kodu ({@code AS1:...}) üretir ve çözer.
 */
public final class ProfileShareCodec {
    private static final String PREFIX = "AS1:";
    private static final Gson GSON = new Gson();
    private static final char[] ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] DEC = new int[128];

    static {
        for (int i = 0; i < DEC.length; i++) DEC[i] = -1;
        for (int i = 0; i < ALPHABET.length; i++) DEC[ALPHABET[i]] = i;
    }

    private ProfileShareCodec() {
    }

    public static String encode(User user) {
        String json = GSON.toJson(user);
        return PREFIX + base64Encode(json.getBytes(StandardCharsets.UTF_8));
    }

    public static User decodeAsImportedProfile(String rawCode) {
        if (rawCode == null) {
            throw new IllegalArgumentException("Profil kodu boş olamaz.");
        }
        String trimmed = rawCode.trim();
        if (!trimmed.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Geçersiz profil kodu formatı (AS1: ile başlamalı).");
        }
        try {
            byte[] decoded = base64Decode(trimmed.substring(PREFIX.length()));
            String json = new String(decoded, StandardCharsets.UTF_8);
            User parsed = GSON.fromJson(json, User.class);
            if (parsed == null || parsed.getName() == null) {
                throw new IllegalArgumentException("Profil verisi okunamadı.");
            }
            User imported = new User("imp-" + UUID.randomUUID().toString().substring(0, 8), parsed.getName());
            parsed.getTasteProfile().getGenreWeights().forEach((g, w) -> {
                if (w != null && w != 0.0) {
                    imported.getTasteProfile().addRawGenreWeight(g, w);
                }
            });
            parsed.getTasteProfile().getStudioWeights().forEach((s, w) -> {
                if (w != null && w != 0.0) {
                    imported.getTasteProfile().addRawStudioWeight(s, w);
                }
            });
            parsed.getTasteProfile().getDecadeWeights().forEach((d, w) -> {
                if (w != null && w != 0.0) {
                    imported.getTasteProfile().addRawDecadeWeight(d, w);
                }
            });
            for (Integer seenId : parsed.getTasteProfile().getSeenAnimeIds()) {
                imported.getTasteProfile().markSeen(seenId);
            }
            for (String key : parsed.getTasteProfile().getSeenSeriesKeys()) {
                imported.getTasteProfile().markSeenSeriesKey(key);
            }
            for (LibraryEntry entry : parsed.getLibraryEntries()) {
                imported.addToLibrary(entry);
            }
            return imported;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Profil kodu çözülemedi: " + e.getMessage(), e);
        }
    }

    private static String base64Encode(byte[] data) {
        StringBuilder out = new StringBuilder(((data.length + 2) / 3) * 4);
        int i = 0;
        while (i < data.length) {
            int b0 = data[i++] & 0xFF;
            int b1 = i < data.length ? (data[i++] & 0xFF) : -1;
            int b2 = i < data.length ? (data[i++] & 0xFF) : -1;

            out.append(ALPHABET[b0 >>> 2]);
            out.append(ALPHABET[((b0 & 0x03) << 4) | (b1 >= 0 ? (b1 >>> 4) : 0)]);
            out.append(b1 >= 0 ? ALPHABET[((b1 & 0x0F) << 2) | (b2 >= 0 ? (b2 >>> 6) : 0)] : '=');
            out.append(b2 >= 0 ? ALPHABET[b2 & 0x3F] : '=');
        }
        return out.toString();
    }

    private static byte[] base64Decode(String input) {
        String s = input.replaceAll("\\s+", "");
        if (s.length() % 4 != 0) {
            throw new IllegalArgumentException("Bozuk Base64 uzunluğu.");
        }
        int pad = s.endsWith("==") ? 2 : (s.endsWith("=") ? 1 : 0);
        byte[] out = new byte[(s.length() / 4) * 3 - pad];
        int outPos = 0;
        for (int i = 0; i < s.length(); i += 4) {
            int c0 = decodeChar(s.charAt(i));
            int c1 = decodeChar(s.charAt(i + 1));
            int c2 = s.charAt(i + 2) == '=' ? 0 : decodeChar(s.charAt(i + 2));
            int c3 = s.charAt(i + 3) == '=' ? 0 : decodeChar(s.charAt(i + 3));
            int triple = (c0 << 18) | (c1 << 12) | (c2 << 6) | c3;
            out[outPos++] = (byte) ((triple >>> 16) & 0xFF);
            if (outPos < out.length) out[outPos++] = (byte) ((triple >>> 8) & 0xFF);
            if (outPos < out.length) out[outPos++] = (byte) (triple & 0xFF);
        }
        return out;
    }

    private static int decodeChar(char c) {
        if (c >= DEC.length || DEC[c] < 0) {
            throw new IllegalArgumentException("Geçersiz karakter: " + c);
        }
        return DEC[c];
    }
}

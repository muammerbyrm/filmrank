package com.animeswipe.service;

import com.animeswipe.model.Anime;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.User;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Kullanıcı tepkilerini işleyen servis (Observer deseninde "Subject").
 * Tepkiyi önce zevk profiline uygular, ardından kayıtlı tüm dinleyicileri bilgilendirir.
 */
public class ReactionService {
    private final List<ReactionListener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(ReactionListener listener) {
        listeners.add(Objects.requireNonNull(listener, "Dinleyici null olamaz."));
    }

    public void removeListener(ReactionListener listener) {
        listeners.remove(listener);
    }

    public void react(User user, Anime anime, Reaction reaction) {
        Objects.requireNonNull(user, "Kullanıcı null olamaz.");
        Objects.requireNonNull(anime, "Anime null olamaz.");
        Objects.requireNonNull(reaction, "Tepki null olamaz.");

        user.getTasteProfile().applyReaction(anime, reaction);
        for (ReactionListener listener : listeners) {
            listener.onReaction(user, anime, reaction);
        }
    }

    /**
     * Daha önce verilen tepkiyi geri alır (toggle-off): zevk ağırlıklarını düşer ve
     * tüm dinleyicileri (kütüphane temizleme, kalıcı kayıt) bilgilendirir.
     */
    public void undo(User user, Anime anime, Reaction reaction) {
        Objects.requireNonNull(user, "Kullanıcı null olamaz.");
        Objects.requireNonNull(anime, "Anime null olamaz.");
        Objects.requireNonNull(reaction, "Tepki null olamaz.");

        user.getTasteProfile().revertReaction(anime, reaction);
        for (ReactionListener listener : listeners) {
            listener.onUndoReaction(user, anime, reaction);
        }
    }
}

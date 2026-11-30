package com.animeswipe.service;

import com.animeswipe.model.Anime;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.User;

/**
 * Observer deseni: kullanıcı bir karta tepki verdiğinde haberdar olmak isteyen bileşenler
 * (kütüphane, kalıcı depolama, analitik...) bu arayüzü uygular.
 */
public interface ReactionListener {
    void onReaction(User user, Anime anime, Reaction reaction);

    /** Kullanıcı aktif bir tepkiyi geri aldığında (toggle-off) çağrılır. */
    default void onUndoReaction(User user, Anime anime, Reaction reaction) {
    }
}

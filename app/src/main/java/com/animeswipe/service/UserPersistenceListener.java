package com.animeswipe.service;

import com.animeswipe.data.UserRepository;
import com.animeswipe.model.Anime;
import com.animeswipe.model.Reaction;
import com.animeswipe.model.User;

import java.util.Objects;

/**
 * Her tepkiden sonra kullanıcı profilini kalıcı depoya yazan dinleyici (Observer).
 * Uygulama kapansa bile zevk profili ve kütüphane kaybolmaz.
 */
public class UserPersistenceListener implements ReactionListener {
    private final UserRepository userRepository;

    public UserPersistenceListener(UserRepository userRepository) {
        this.userRepository = Objects.requireNonNull(userRepository);
    }

    @Override
    public void onReaction(User user, Anime anime, Reaction reaction) {
        userRepository.save(user);
    }

    @Override
    public void onUndoReaction(User user, Anime anime, Reaction reaction) {
        userRepository.save(user);
    }
}

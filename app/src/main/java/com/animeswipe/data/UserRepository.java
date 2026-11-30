package com.animeswipe.data;

import com.animeswipe.model.User;

import java.util.List;
import java.util.Optional;

/**
 * Kullanıcı profillerini ve kütüphane verilerini saklayan çoklu profil destekli Repository arayüzü.
 */
public interface UserRepository {
    Optional<User> findById(String userId);

    List<User> findAll();

    void save(User user);

    boolean deleteById(String userId);
}

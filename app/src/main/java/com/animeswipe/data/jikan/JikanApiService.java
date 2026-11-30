package com.animeswipe.data.jikan;

import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.GET;
import retrofit2.http.Path;
import retrofit2.http.Query;

/**
 * Jikan v4 (MyAnimeList) REST API Retrofit arayüzü.
 * Hız sınırı: 3 istek/saniye, 60 istek/dakika.
 */
public interface JikanApiService {
    String BASE_URL = "https://api.jikan.moe/v4/";

    @GET("top/anime")
    Call<JikanDtos.AnimeListResponse> getTopAnime(@Query("page") int page, @Query("limit") int limit);

    @GET("seasons/now")
    Call<JikanDtos.AnimeListResponse> getSeasonNow(@Query("page") int page, @Query("limit") int limit);

    @GET("anime/{id}/reviews")
    Call<JikanDtos.ReviewListResponse> getAnimeReviews(@Path("id") int malId, @Query("page") int page);

    static JikanApiService create() {
        return create(BASE_URL);
    }

    static JikanApiService create(String baseUrl) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(JikanApiService.class);
    }
}

package com.animeswipe.data.cinemeta;

import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.GET;
import retrofit2.http.Path;

/**
 * Ücretsiz, API anahtarsız ve YouTube fragman destekli Cinemeta Film & Dizi REST API'si.
 * {@code type} parametresi "movie" (Film) veya "series" (Dizi) alır.
 */
public interface CinemetaApiService {
    String BASE_URL = "https://v3-cinemeta.strem.io/";

    @GET("catalog/{type}/top.json")
    Call<CinemetaDtos.CatalogResponse> getTop(@Path("type") String type);

    @GET("catalog/{type}/top/skip={skip}.json")
    Call<CinemetaDtos.CatalogResponse> getTopSkip(@Path("type") String type, @Path("skip") int skip);

    @GET("catalog/{type}/top/genre={genre}.json")
    Call<CinemetaDtos.CatalogResponse> getByGenre(@Path("type") String type, @Path("genre") String genre);

    @GET("catalog/{type}/top/genre={genre}&skip={skip}.json")
    Call<CinemetaDtos.CatalogResponse> getByGenreSkip(
            @Path("type") String type,
            @Path("genre") String genre,
            @Path("skip") int skip
    );

    @GET("catalog/{type}/top/search={query}.json")
    Call<CinemetaDtos.CatalogResponse> search(
            @Path("type") String type,
            @Path("query") String query
    );

    static CinemetaApiService create() {
        return create(BASE_URL);
    }

    static CinemetaApiService create(String baseUrl) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(CinemetaApiService.class);
    }
}

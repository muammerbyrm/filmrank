package com.animeswipe.data.anilist;

import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.Body;
import retrofit2.http.Headers;
import retrofit2.http.POST;

/**
 * AniList GraphQL API Retrofit arayüzü (düz POST ile GraphQL sorgusu).
 */
public interface AniListApiService {
    String BASE_URL = "https://graphql.anilist.co/";

    @Headers({
            "Content-Type: application/json",
            "Accept: application/json"
    })
    @POST("/")
    Call<AniListDtos.Response> query(@Body AniListDtos.GraphQlRequest request);

    static AniListApiService create() {
        return create(BASE_URL);
    }

    static AniListApiService create(String baseUrl) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AniListApiService.class);
    }
}

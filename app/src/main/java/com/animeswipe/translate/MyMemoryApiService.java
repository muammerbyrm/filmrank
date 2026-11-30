package com.animeswipe.translate;

import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.GET;
import retrofit2.http.Query;

/**
 * Ücretsiz MyMemory çeviri API'si (API anahtarı gerektirmez).
 */
public interface MyMemoryApiService {
    String BASE_URL = "https://api.mymemory.translated.net/";

    @GET("get")
    Call<TranslationResponse> translate(@Query("q") String text, @Query("langpair") String langPair);

    class TranslationResponse {
        public ResponseData responseData;
        public int responseStatus;
    }

    class ResponseData {
        public String translatedText;
    }

    static MyMemoryApiService create() {
        return create(BASE_URL);
    }

    static MyMemoryApiService create(String baseUrl) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(MyMemoryApiService.class);
    }
}

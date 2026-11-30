# AnimeSwipe R8 / ProGuard kuralları (v3 Google Play Release)

# Gson ile serileştirilen domain modelleri ve DTO'lar
-keep class com.animeswipe.model.** { *; }
-keep class com.animeswipe.data.anilist.AniListDtos { *; }
-keep class com.animeswipe.data.anilist.AniListDtos$** { *; }
-keep class com.animeswipe.data.cinemeta.CinemetaDtos { *; }
-keep class com.animeswipe.data.cinemeta.CinemetaDtos$** { *; }
-keep class com.animeswipe.data.tmdb.** { *; }
-keep class com.animeswipe.data.ProfileShareCodec$** { *; }
-keep class com.animeswipe.media.ClipCatalog$** { *; }
-keep class com.animeswipe.party.SwipePartyMessage { *; }

# Gson TypeToken ve generic imzalar
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Retrofit servis arayüzleri
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep interface com.animeswipe.data.anilist.AniListApiService { *; }
-keep interface com.animeswipe.data.cinemeta.CinemetaApiService { *; }

# Room veritabanı varlıkları, DAO ve Migration sınıfları
-keep class com.animeswipe.data.local.** { *; }

# Hilt DI & MVVM ViewModels
-keep class com.animeswipe.di.** { *; }
-keep class com.animeswipe.ui.viewmodel.** { *; }
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# WorkManager Worker sınıfları
-keep public class com.animeswipe.sync.DailySyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep public class com.animeswipe.sync.EpisodeReleaseWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# android-youtube-player (IFrame WebView JavaScript köprüsü)
-keep class com.pierfrancescosoffritti.androidyoutubeplayer.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

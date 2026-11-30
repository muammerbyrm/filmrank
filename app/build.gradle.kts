import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("com.google.dagger.hilt.android")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}

fun readSecret(name: String): String {
    val raw = (localProps.getProperty(name) ?: System.getenv(name) ?: "").trim()
    return raw.replace("\\", "\\\\").replace("\"", "\\\"")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.animeswipe"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.animeswipe"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "3.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GEMINI_API_KEY", "\"${readSecret("GEMINI_API_KEY")}\"")
        buildConfigField("String", "GEMINI_PROXY_BASE_URL", "\"${readSecret("GEMINI_PROXY_BASE_URL")}\"")
        buildConfigField("String", "TMDB_API_KEY", "\"${readSecret("TMDB_API_KEY")}\"")
        buildConfigField("String", "TMDB_PROXY_BASE_URL", "\"${readSecret("TMDB_PROXY_BASE_URL")}\"")
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    // Android UI & Navigation
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.fragment:fragment:1.8.5")

    // MVVM (ViewModel + LiveData) & Hilt Dependency Injection
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
    implementation("com.google.dagger:hilt-android:2.59.2")
    annotationProcessor("com.google.dagger:hilt-compiler:2.59.2")

    // Görsel & Video (Glide + Media3 ExoPlayer + YouTube IFrame 13.1.0)
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.pierfrancescosoffritti.androidyoutubeplayer:core:13.1.0")

    // Ağ (Retrofit + Gson)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Yerel Veritabanı (Room SQLite)
    implementation("androidx.room:room-runtime:2.6.1")
    annotationProcessor("androidx.room:room-compiler:2.6.1")

    // Arka Plan Senkronizasyonu & Bildirimler (WorkManager)
    implementation("androidx.work:work-runtime:2.10.0")

    // Testler (JVM + Espresso UI)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation("androidx.test:rules:1.6.1")
}

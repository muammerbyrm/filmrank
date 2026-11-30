# Reelix 🎬✨

**Reelix**, Anime, Film ve Dizi keşfini dikey Reels akışı, kişiselleştirilmiş zevk vektörü, Türkiye odaklı canlı platform/altyazı farkındalığı, canlı **"Swipe Party"** ortak eşleştirme odası ve yapay zeka destekli hibrit arama ile birleştiren bir **Java / OOP Android** uygulamasıdır.

---

## 🚀 Temel Özellikler

- **Dikey Reels Keşif Akışı (`Anime` / `Film` / `Dizi`):**
  - YouTube IFrame 13.1.0 + Media3 ExoPlayer hibrit oynatıcı, YouTube *"Most Replayed"* ısı haritası ile otomatik **Kanca Sahne (Hook Scene)** başlangıcı.
  - Varsayılan **Tam Ekran (16:9 kırpmalı)** Reels kadrajı ve tek dokunuşla **Altyazı Modu (`⛶ Tam Ekran` ↔ `▭ Altyazı`)** geçişi.
  - **Anime:** Yalnızca orijinal AniList resmi fragmanı + YouTube Türkçe altyazı (CC).
  - **Film & Dizi:** Animasyonlar hariç tutulur; yalnızca resmi Türkiye stüdyo/dağıtımcı kanallarının (Warner Bros. Türkiye, UIP, Sony Filmleri Türkiye, Netflix Türkiye, Prime Video Türkiye, Disney+ Türkiye, Box Office Türkiye vb.) fragmanları eşleştirilir.
- **Kişiselleştirilmiş Öneri Motoru (`GenreWeightRecommender` v2):**
  - `tanh` doygunluk eğrisi ile tür + stüdyo + dönem ağırlıkları, kartta kalma süresi (**dwell-time**) sinyali, kişisel kütüphane puanı diferansiyel geri bildirimi ve 7+ gün tembel zaman aşımı (**time decay**).
  - **80/20 Keşif-Sömürü** dengesi (her 5 kartta 1 yüksek puanlı sürpriz yapım).
- **Çoklu Profil & "Birlikte Ne İzlesek?" Modu (`GroupMatchRecommender`):**
  - Birden fazla profil oluşturma, `AS1:` profil paylaşım kodu ile arkadaş profili içe aktarma, iki veya daha fazla zevk vektörünü kesiştirme, **veto koruması** ve ortak *İzlenecek* eşleşmeleri.
- **Oyunlaştırılmış Soğuk Başlangıç (`ColdStartGameEngine`):**
  - 6 turluk ikili atmosfer düellosu, dokunma veya yatay kaydırma (**Tinder-style swipe**), `← Önceki` geri alma yığını ve izleyici arketipi çıkarımı.
- **Türkiye Canlı Platform & Deep Link Farkındalığı (`TurkeyStreamingResolver`):**
  - JustWatch TR GraphQL API üzerinden API anahtarsız canlı platform bilgisi (Netflix TR, Max/BluTV, Disney+ TR, Prime Video TR, Crunchyroll TR, tabii, Exxen, GAIN, TV+, TOD TV, MUBI, puhutv), TR dublaj/altyazı rozeti, Android derin bağlantı (deep link) ve **imleç (`endCursor`) tabanlı sonsuz sayfalama**.
  - Resmi Türkçe dağıtım adı köprüsü (`Esaretin Bedeli` vb.) ile fragman eşleştirme isabeti.
- **Hibrit Canlı Arama & Yapay Zeka (`GeminiLlmClient` + `FallbackLlmClient`):**
  - 3 katmanlı arama: Yerel başlık/stüdyo → Canlı AniList/Cinemeta API araması → LLM doğal dil tür analizi.
  - Opsiyonel `GEMINI_API_KEY` varsa gerçek Google Gemini (`gemini-2.0-flash`), yoksa veya çevrimdışıysa kesintisiz `MockLlmClient` yedeği.
- **Kişisel Kütüphane v2 & Canlı Yorumlar:**
  - Canlı arama, `Anime/Film/Dizi` ve `İzlenecek/İzliyorum/İzledim` filtreleri, sıralama (`Yeni Eklenen` / `Puanım` / `IMDb`), kart dokunuşuyla `DetailSheet`, sola kaydırarak silme ve tepki geri alma (**toggle-off**).
  - Canlı AniList topluluk yorumları (`AniListReviewFetcher`) + atomik disk yazımlı yerel kullanıcı yorumları (`JsonReviewRepository`, spoiler gizleme destekli).

---

## 🏗️ Yazılım Mimarisi & OOP Tasarım Desenleri

| Desen | Sınıflar | Amaç |
|---|---|---|
| **Strategy** | `Recommender` (`GenreWeightRecommender`, `PopularityRecommender`), `LlmClient` (`GeminiLlmClient`, `FallbackLlmClient`, `MockLlmClient`), `Translator` (`GoogleFreeTranslator`, `MyMemoryTranslator`, `FallbackTranslator`) | Algoritma ve harici servis sağlayıcılarını çalışma zamanında değiştirilebilir kılmak |
| **Repository** | `AnimeRepository` (`RoomAnimeRepository`, `AniListAnimeRepository`, `CinemetaRepository`, `JsonAnimeRepository`), `UserRepository` (`JsonUserRepository`), `ReviewRepository` (`JsonReviewRepository`, `InMemoryReviewRepository`) | Veri kaynağını (SQLite, JSON, GraphQL, REST) iş mantığından soyutlamak |
| **Observer** | `ReactionService` (Subject) → `ReactionListener` (`LibraryService`, `UserPersistenceListener`) | Tepki ve geri alma (undo) olaylarını kütüphane ve kalıcı depolamaya gevşek bağlı yaymak |
| **Polymorphism / Inheritance** | `MediaPreview` → `TrailerPreview`, `ClipPreview`, `PosterPreview` | Kart önizleme medyalarını tek arayüz altında yönetmek |
| **Facade / Controller Decomposition** | `FeedAdapter` → `TrailerPlayerController`, `ActionBarController`, `PlatformChipsBinder` | Reels kartının oynatıcı, tepki çubuğu ve platform rozetlerini tek sorumluluklu bileşenlere ayırmak |
| **Atomic Persistence** | `JsonUserRepository`, `JsonReviewRepository` | `.tmp -> fsync -> .bak -> rename` ile güç kesintisi/çökme anında veri bozulmasını önlemek |

---

## 📊 UML Diyagramları

### 1. Kullanım Senaryosu Diyagramı (Use Case)

```mermaid
flowchart LR
    User(("Kullanıcı"))
    Friend(("Arkadaş / Grup"))

    subgraph AnimeSwipe["AnimeSwipe Uygulaması"]
        UC1["6 Turluk Zevk Testi (Cold Start)"]
        UC2["Dikey Reels Akışında Keşfet"]
        UC3["Beğen / Beğenme / Kütüphane + Geri Al"]
        UC4["Hibrit Canlı & AI Doğal Dil Arama"]
        UC5["TR Platform Filtreleme & Deep Link Aç"]
        UC6["Birlikte Ne İzlesek? Grup Eşleştirme"]
        UC7["Detay, Canlı Yorum Oku & Yorum Yaz"]
        UC8["Kütüphane Ara / Filtrele / Puanla / Sil"]
    end

    User --> UC1
    User --> UC2
    User --> UC3
    User --> UC4
    User --> UC5
    User --> UC6
    User --> UC7
    User --> UC8
    Friend --> UC6
```

### 2. Sınıf Diyagramı (Çekirdek Domain & Servisler)

```mermaid
classDiagram
    class User {
        -String id
        -String name
        -TasteProfile tasteProfile
        -Map~Integer, LibraryEntry~ library
        +addToLibrary(LibraryEntry)
        +removeFromLibrary(int)
    }

    class TasteProfile {
        -Map~String, Double~ genreWeights
        -Map~String, Double~ studioWeights
        -Map~String, Double~ decadeWeights
        -Map~Integer, Reaction~ sentimentHistory
        +applyReaction(Anime, Reaction)
        +revertReaction(Anime, Reaction)
        +applyDwellTime(Anime, long)
        +applyPersonalRatingDelta(Anime, Integer, int)
        +applyTimeDecayIfNeeded(long)
    }

    class Anime {
        -int id
        -String title
        -MediaType mediaType
        -List~String~ genres
        -double score
        -String studio
        -int year
        -String trailerYoutubeId
    }

    class ReactionService {
        -List~ReactionListener~ listeners
        +react(User, Anime, Reaction)
        +undo(User, Anime, Reaction)
    }

    class ReactionListener {
        <<interface>>
        +onReaction(User, Anime, Reaction)
        +onUndoReaction(User, Anime, Reaction)
    }

    class Recommender {
        <<interface>>
        +recommend(TasteProfile, List~Anime~, int) List~Anime~
    }

    class LlmClient {
        <<interface>>
        +generate(String) String
    }

    User "1" *-- "1" TasteProfile
    ReactionService --> ReactionListener : notifies
    LibraryService ..|> ReactionListener
    UserPersistenceListener ..|> ReactionListener
    GenreWeightRecommender ..|> Recommender
    PopularityRecommender ..|> Recommender
    GeminiLlmClient ..|> LlmClient
    FallbackLlmClient ..|> LlmClient
    MockLlmClient ..|> LlmClient
    FeedService --> Recommender
    FeedService --> AnimeRepository
    FeedService --> LlmService
    LlmService --> LlmClient
```

### 3. Sıra Diyagramı (Tepki Verme & Geri Alma + Kalıcı Kayıt)

```mermaid
sequenceDiagram
    actor U as Kullanıcı
    participant ABC as ActionBarController
    participant FF as FeedFragment
    participant RS as ReactionService
    participant TP as TasteProfile
    participant LS as LibraryService
    participant UPL as UserPersistenceListener

    U->>ABC: "İzledim" butonuna dokunur
    ABC->>FF: onReaction(anime, WATCHED)
    FF->>RS: react(user, anime, WATCHED)
    RS->>TP: applyReaction(anime, WATCHED)
    RS->>LS: onReaction(user, anime, WATCHED)
    RS->>UPL: onReaction(user, anime, WATCHED)
    UPL-->>UPL: Atomik user.json yazımı (.tmp -> fsync -> rename)

    U->>ABC: Aktif "İzledim" butonuna tekrar dokunur (Toggle-Off)
    ABC->>FF: onUndoReaction(anime, WATCHED)
    FF->>RS: undo(user, anime, WATCHED)
    RS->>TP: revertReaction(anime, WATCHED)
    RS->>LS: onUndoReaction(user, anime, WATCHED)
    RS->>UPL: onUndoReaction(user, anime, WATCHED)
```

---

## 🛠️ Kurulum, Derleme ve Test

### Gereksinimler
- Android Studio (JDK 17 / Android Studio JBR)
- Android SDK `compileSdk = 37`, `minSdk = 24`

### Opsiyonel Gemini API Anahtarı
Gerçek Google Gemini (`gemini-2.0-flash`) yanıtlarını etkinleştirmek için proje kökündeki `local.properties` dosyasına (veya ortam değişkenine) şu satırı ekleyebilirsiniz:

```properties
GEMINI_API_KEY=your_gemini_api_key_here
```

> Anahtar tanımlı değilse veya ağ erişimi yoksa uygulama otomatik olarak `MockLlmClient` ile çevrimdışı çalışmaya devam eder.

- **Bölüm Takibi & Sezon Bildirimleri (`LibraryEntry` v2 + `EpisodeReleaseWorker`):**
  - Kütüphanede `İzliyorum` durumundaki dizi/animeler için ilerleme çubuğu, tek dokunuşla `+1` bölüm artırma ve AniList `nextAiringEpisode` verisiyle yeni bölüm yerel bildirimi.
- **Gerçek Zamanlı "Birlikte Ne İzlesek?" Odası (`Swipe Party`):**
  - Soyut `SwipePartyTransport` + yerel Wi-Fi/LAN TCP JSON soket taşıyıcısıyla 2 cihazın aynı desteyi canlı kaydırması ve ortak beğenide anında **"🎉 ORTAK EŞLEŞME!"** patlatması.
- **TMDB Resmi API + Play Store Güvenli Proxy & Sertleştirilmiş Fragman Çözümleyici (v3):**
  - `TmdbClient` (IMDb ID → `tr-TR` resmi fragman, yönetmen, oyuncu kadrosu, süre ve canlı Film/Dizi yorumları) + `cloudflare-worker/animeswipe-proxy.js` (APK içine anahtar gömmeden Play Store yayını).
  - Resmi stüdyo dışı kanallar kapalı, çift yönlü başlık kesinliği & yükleme yılı koruması, tek dokunuşla `"✕ Yanlış mı? Orijinale Geç"` ve kalıcı yerel kara liste (`TrailerBlacklistStore`).
  - YouTube siyah kare eliminasyonu (`PLAYING` + `onCurrentSecond` ilerleme doğrulaması + 240ms yumuşak fade-out).
- **Öneri Motoru v3 (MMR Çeşitlilik & `MoodContext`) + Hilt DI + MVVM + Room Migration:**
  - `MoodContext` (`Dengeli`, `Hafif`, `Sürükleyici`, `Kısa <100 dk`, `Karanlık`), MMR çeşitlilik yeniden sıralaması, Hilt `@HiltAndroidApp`/`@HiltViewModel`, `LiveData` ViewModel'ler ve veri kayıpsız Room `MIGRATION_1_2` / `MIGRATION_2_3`.

---

### Google Play Store & Cloudflare Worker Proxy Kurulumu

Üretim (Play Store) yayınında `TMDB_API_KEY` ve `GEMINI_API_KEY` anahtarlarını APK içine gömmemek için `cloudflare-worker/animeswipe-proxy.js` dosyasını ücretsiz Cloudflare Workers'a yükleyip `local.properties` dosyasına yalnızca Worker URL'sini yazabilirsiniz:

```properties
TMDB_PROXY_BASE_URL=https://animeswipe-proxy.<hesabin>.workers.dev/tmdb
GEMINI_PROXY_BASE_URL=https://animeswipe-proxy.<hesabin>.workers.dev/gemini
```

Release `.aab` imzalama için proje köküne opsiyonel `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) eklenebilir.

### Derleme ve Birim Testleri (Windows PowerShell)

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat --no-daemon assembleDebug testDebugUnitTest compileDebugAndroidTestJavaWithJavac --console=plain
```

- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`
- **Birim Testleri:** `app/src/test/java/com/animeswipe/CoreSmokeTest.java` (**29 JUnit testi**)
- **Espresso UI Testleri:** `app/src/androidTest/java/com/animeswipe/MainUiEspressoTest.java`
- **Release R8 Optimizasyonu:** `app/proguard-rules.pro` ile `isMinifyEnabled = true` ve `isShrinkResources = true` yapılandırılmıştır.

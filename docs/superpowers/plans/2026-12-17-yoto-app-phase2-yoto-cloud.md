# Yoto Maker Android App — Phase 2 (Yoto Cloud API и БГ съдържание) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавяне на официална интеграция с Yoto Developer API (`yoto.dev`), създаване и редакция на MYO плейлисти (вкл. зареждане на съществуващи облачни плейлисти през `GET /content`), 4 легални източника на аудио (локални файлове + Share, диктофон, 9 БГ детски RSS подкаста за офлайн карти, детски онлайн радиа), фоново качване чрез `WorkManager` и директен преход към Фаза 1 Clone Wizard.

**Architecture:** Разширява проекта `com.yotomaker.app` от Фаза 1 с `YotoAuthManager` (AppAuth-Android OAuth2 PKCE + криптирано съхранение), Retrofit/OkHttp API клиент (`YotoApiService`), Room миграция v1→v2 за единична активна чернова (`PlaylistDraftEntity` + `TrackDraftEntity` + `PodcastFeedEntity`), фонов `PlaylistPublishWorker` с идемпотентни повторения и Compose UI за екрана `Създай`, заменяйки placeholder-а от Фаза 1.

**Tech Stack:** Kotlin 2.0, AppAuth-Android (`net.openid:appauth`), Retrofit + Kotlinx Serialization Converter, OkHttp + MockWebServer (тестове), WorkManager, AndroidX Security Crypto (`EncryptedSharedPreferences`), `MediaRecorder` / `MediaMetadataRetriever`, `XmlPullParser`.

**Spec:** [2026-12-17-yoto-android-app-design.md](file:///Users/tstoianov/Documents/yotoApp/docs/superpowers/specs/2026-12-17-yoto-android-app-design.md)  
**Prerequisite:** План 1 (`2026-12-17-yoto-app-phase1-nfc-vault.md`) е завършен и зелен.

## Global Constraints

- Автентикация: OAuth 2.0 Authorization Code + PKCE (`S256`) към `https://login.yotoplay.com/authorize` и `https://login.yotoplay.com/oauth/token`, redirect URI `yotoapp://oauth/callback`, scopes `user:content:manage family:library:view offline_access`, `client_id` конфигуриран в Настройки.
- Yoto API: base URL `https://api.yotoplay.com`. `PUT <uploadUrl>` НЕ праща Yoto Bearer header.
- Yoto MYO лимити: макс. **100 трака** на карта, макс. **60 мин. (`3600s`)** и **100 MB** на отделен качван трак, макс. **500 MB** общо на карта, заглавие `≤ 140` знака. Поддържани формати за качване: `.mp3`, `.m4a`, `.aac`.
- Без FFmpeg в v1; без YouTube/Spotify/Storytel/DRM.
- Структура на глави: плоският списък тракове в `Създай` се записва като **1-track chapters** (1 глава за всеки трак, с индивидуална или наследена 16×16 иконка).
- Живите радио потоци (`RADIO_STREAM`) не се смесват с офлайн/крайни тракове; *Детското.БНР* (`http://`) е скрито зад експериментална опция в Настройки.
- Една активна чернова + редакция на облачни плейлисти (`GET /content` → `EXISTING_REMOTE`, без повторно качване на старите тракове).

## Review Focus

1. **Изтекъл access token / HTTP 401 по време на API заявка** → `AuthInterceptor` опреснява токена точно веднъж чрез `YotoAuthManager` (без безкраен loop) и връща ясно българско съобщение за повторен вход при неуспешен refresh (тест в Task 2).
2. **Смесване на `RADIO_STREAM` с офлайн тракове, надвишен MYO лимит (вкл. размера на `EXISTING_REMOTE`) или неподдържан формат (`.flac`/`.ogg`/`.wav`)** → `PlaylistLimitValidator` блокира публикуването с точно българско съобщение (тест в Task 4).
3. **Повторен опит (retry) на `PlaylistPublishWorker` след частичен срив или `RSS_OFFLINE` MP3 файл > 100 MB / > 500 MB** → пази `transcodedSha256` на вече качените тракове, пропуска `EXISTING_REMOTE`, отказва невалидния епизод и трие временните кеш файлове в `finally` (тест в Task 6).
4. **Зареждане на съществуващ многотраков облачен плейлист от `GET /content` (`editingCardId != null`) и последващо натискане на `[+Нов]`** → преобразува траковете в `EXISTING_REMOTE`, нормализира до 1-track chapters при запис и изчиства `editingCardId` при `[+Нов]`, за да не презапише по грешка стария плейлист (тест в Task 3 и Task 7).
5. **RSS фийдове без `<itunes:duration>` / `<enclosure length>` или не-аудио `<item>` + невалидни радио URL-и (`.m3u`, `.pls`, HTML, `http://` при изключена експериментална отметка)** → `RssFeedParser` парсва безопасно, а `RadioStreamValidator` отхвърля невалидните адреси (тест в Task 5).

---

## File Structure

- `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml` — нови зависимости (`appauth`, `retrofit`, `okhttp`, `work-runtime-ktx`, `security-crypto`, `mockwebserver`), `RedirectUriReceiverActivity`, `RECORD_AUDIO` / `INTERNET` / `POST_NOTIFICATIONS`, `ACTION_SEND` / `ACTION_SEND_MULTIPLE`.
- `app/src/main/java/com/yotomaker/app/auth/AppSettingsStore.kt`, `YotoAuthManager.kt` — `client_id`, експериментален HTTP радио флаг, криптиран `AuthState` и PKCE вход/refresh.
- `app/src/main/java/com/yotomaker/app/network/YotoApiModels.kt`, `YotoApiService.kt`, `AuthInterceptor.kt`, `AudioBinaryUploader.kt`, `YotoTranscodePoller.kt` — Yoto REST клиент и transcode поток.
- `app/src/main/java/com/yotomaker/app/data/cloud/DraftEntities.kt`, `DraftDao.kt`, `PodcastFeedDao.kt`, `BulgarianPodcastSeed.kt`, `YotoContentMapper.kt` — Room v2 таблици, seed на 9-те БГ подкаста и двупосочно map-ване `PlaylistDraft <-> YotoContentPayload`.
- `app/src/main/java/com/yotomaker/app/data/vault/YotoDatabase.kt` — Room `version = 2` с `MIGRATION_1_2`.
- `app/src/main/java/com/yotomaker/app/media/PlaylistLimitValidator.kt`, `LocalAudioInspector.kt`, `VoiceRecorderManager.kt` — валидация на MYO лимити, метаданни на локални файлове и `.m4a` диктофон.
- `app/src/main/java/com/yotomaker/app/podcasts/RssFeedParser.kt`, `PodcastRepository.kt` — парсване и обновяване на БГ RSS подкасти.
- `app/src/main/java/com/yotomaker/app/radio/RadioPresets.kt`, `RadioStreamValidator.kt` — *Briefley Radio*, експериментално *Детското.БНР*, валидация на stream URL.
- `app/src/main/java/com/yotomaker/app/worker/PlaylistPublishWorker.kt`, `PlaylistPublishCoordinator.kt` — фоново сваляне/качване/транскодиране/публикуване.
- `app/src/main/java/com/yotomaker/app/ui/create/...` — `CreatePlaylistViewModel`, `CreatePlaylistScreen`, `MyYotoPlaylistsSheet`, `PodcastBrowserSheet`, `VoiceRecorderSheet`, `RadioPickerSheet`, `IconPickerSheet`, `PublishHandoffScreen`, `SettingsSheet`.

---

### Task 1: Yoto OAuth2 PKCE (`AppAuth-Android`), `AppSettingsStore` & Settings Sheet

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/yotomaker/app/auth/AppSettingsStore.kt`
- Create: `app/src/main/java/com/yotomaker/app/auth/YotoAuthManager.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/settings/SettingsSheet.kt`
- Modify: `app/src/main/java/com/yotomaker/app/AppContainer.kt`, `app/src/main/java/com/yotomaker/app/ui/inspector/InspectorScreen.kt`
- Test: `app/src/test/java/com/yotomaker/app/auth/YotoAuthManagerTest.kt`

**Interfaces:**
- Consumes: `AppContainer` от Фаза 1.
- Produces:
  - `class AppSettingsStore(context: Context) { fun getClientId(): String; fun setClientId(id: String); fun isExperimentalHttpRadioEnabled(): Boolean; fun setExperimentalHttpRadioEnabled(enabled: Boolean) }`
  - `interface AuthTokenProvider { suspend fun getValidAccessToken(): Result<String>; suspend fun forceRefreshAccessToken(): Result<String> }`
  - `class YotoAuthManager(...) : AuthTokenProvider { fun buildAuthorizationIntent(clientId: String): Intent; suspend fun handleAuthorizationResponse(intent: Intent): Result<Unit>; val isSignedIn: StateFlow<Boolean>; fun signOut() }`

- [ ] **Step 1: Добави Phase 2 зависимостите и manifest конфигурациите**

Добави в `libs.versions.toml` и `app/build.gradle.kts`: `net.openid:appauth:0.11.1`, `com.squareup.retrofit2:retrofit:2.11.0`, `com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter:1.0.0`, `com.squareup.okhttp3:okhttp:4.12.0`, `androidx.work:work-runtime-ktx:2.10.0`, `androidx.security:security-crypto:1.1.0-alpha06`, и `testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")`.
В `app/build.gradle.kts` добави `manifestPlaceholders["appAuthRedirectScheme"] = "yotoapp"`. В `AndroidManifest.xml` добави `INTERNET`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_DATA_SYNC`, и `net.openid.appauth.RedirectUriReceiverActivity` с scheme `yotoapp`, host `oauth`, path `/callback`.

- [ ] **Step 2: Напиши failing тест `YotoAuthManagerTest.kt`**

Провери, че `buildAuthorizationRequest(clientId)` генерира request към `https://login.yotoplay.com/authorize`, `redirectUri == "yotoapp://oauth/callback"`, `scope` съдържа `user:content:manage`, `family:library:view`, `offline_access`, и PKCE `codeChallengeMethod == "S256"`. Провери, че `getValidAccessToken()` връща грешка при липсващо `AuthState`.

- [ ] **Step 3: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.auth.YotoAuthManagerTest"`
Expected: FAIL (unresolved `YotoAuthManager`).

- [ ] **Step 4: Имплементирай `AppSettingsStore.kt`, `YotoAuthManager.kt` и `SettingsSheet.kt`**

- `AppSettingsStore` и `YotoAuthManager` ползват `EncryptedSharedPreferences` (`MasterKey.KeyScheme.AES256_GCM`).
- `YotoAuthManager` пази сериализиран `AuthState` JSON и реализира `forceRefreshAccessToken()` чрез `AuthorizationService.performTokenRequest` с `Mutex` за защита от паралелен refresh.
- `SettingsSheet` се отваря от бутона `[Настр.]` в Инспектор: поле за `client_id` (с кратка инструкция за `dashboard.yoto.dev` и redirect URI `yotoapp://oauth/callback`), бутон „Вход с Yoto“ / „Изход“, и превключвател „Покажи експериментални HTTP потоци (Детското.БНР)“.

- [ ] **Step 5: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.auth.YotoAuthManagerTest"`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add gradle/ app/build.gradle.kts app/src/main/AndroidManifest.xml app/src/main/java/com/yotomaker/app/ app/src/test/java/com/yotomaker/app/auth/
git commit -m "feat(auth): add Yoto OAuth2 PKCE manager, encrypted settings store and settings UI"
```

---

### Task 2: `YotoApiService`, `AuthInterceptor`, `AudioBinaryUploader` & `YotoTranscodePoller`

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/network/YotoApiModels.kt`
- Create: `app/src/main/java/com/yotomaker/app/network/YotoApiService.kt`
- Create: `app/src/main/java/com/yotomaker/app/network/AuthInterceptor.kt`
- Create: `app/src/main/java/com/yotomaker/app/network/AudioBinaryUploader.kt`
- Create: `app/src/main/java/com/yotomaker/app/network/YotoTranscodePoller.kt`
- Test: `app/src/test/java/com/yotomaker/app/network/YotoApiClientTest.kt`

**Interfaces:**
- Consumes: `AuthTokenProvider` (Task 1).
- Produces:
  - `@Serializable` модели: `UploadUrlResponse`, `TranscodedResponse`, `YotoContentPayload`, `YotoChapterDto`, `YotoTrackDto`, `YotoIconDto`, `YotoCardSummaryDto`.
  - `interface YotoApiService` (`GET /media/transcode/audio/uploadUrl`, `GET /media/upload/{uploadId}/transcoded`, `POST /content`, `GET /content`, `GET /content/{cardId}`, `GET /icons`).
  - `class AudioBinaryUploader { suspend fun uploadFile(uploadUrl: String, file: File, contentType: String): Result<Unit> }`
  - `class YotoTranscodePoller { suspend fun awaitTranscoded(uploadId: String, timeoutMs: Long = 120_000L): Result<TranscodedMediaInfo> }`

- [ ] **Step 1: Напиши failing тестове в `YotoApiClientTest.kt` с `MockWebServer`**

Включи 4 теста (покриващи и Review Focus #1):
- `AudioBinaryUploader sends PUT without Authorization Bearer header`
- `AuthInterceptor refreshes token once on 401 and retries request; stops without looping if retry also returns 401` (Review Focus #1)
- `YotoTranscodePoller polls until transcodedSha256 is non-null`
- `YotoTranscodePoller fails with timeout message after timeoutMs`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.network.YotoApiClientTest"`
Expected: FAIL (unresolved `YotoApiService`, `AuthInterceptor`).

- [ ] **Step 3: Имплементирай `YotoApiModels.kt`, `YotoApiService.kt`, `AuthInterceptor.kt`, `AudioBinaryUploader.kt` и `YotoTranscodePoller.kt`**

- `AuthInterceptor` добавя `Authorization: Bearer <token>`; при `401` извиква `tokenProvider.forceRefreshAccessToken()` и повтаря заявката **точно веднъж** (маркира повторената заявка с header или проверка в `Authenticator`, така че никога да не циклят 401).
- `AudioBinaryUploader` ползва чист `OkHttpClient` без `AuthInterceptor`.
- `YotoTranscodePoller` ползва backoff стъпки `2000ms -> 3000ms -> 5000ms` (конфигурируеми в конструктора за бързи тестове).

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.network.YotoApiClientTest"`
Expected: PASS (4 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/network/ app/src/test/java/com/yotomaker/app/network/
git commit -m "feat(network): add YotoApiService, single-retry AuthInterceptor, uploader and transcode poller"
```

---

### Task 3: Room v2 Migration (`PlaylistDraft`, `TrackDraft`, `PodcastFeed`), 9 BG Podcasts Seed & `YotoContentMapper`

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/data/cloud/DraftEntities.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/cloud/DraftDao.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/cloud/PodcastFeedDao.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/cloud/BulgarianPodcastSeed.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/cloud/YotoContentMapper.kt`
- Modify: `app/src/main/java/com/yotomaker/app/data/vault/YotoDatabase.kt`
- Test: `app/src/test/java/com/yotomaker/app/data/cloud/YotoContentMapperTest.kt`

**Interfaces:**
- Consumes: `YotoDatabase` (Фаза 1), `YotoContentPayload` / `YotoChapterDto` / `YotoTrackDto` (Task 2).
- Produces:
  - `enum class TrackSourceType { LOCAL_FILE, VOICE_RECORDING, RSS_OFFLINE, RSS_STREAM, RADIO_STREAM, EXISTING_REMOTE }`
  - `enum class TrackUploadStatus { PENDING, DOWNLOADING, UPLOADING, TRANSCODING, DONE, FAILED }`
  - `@Entity(tableName = "playlist_drafts") data class PlaylistDraftEntity(val id: Long = 1L, val title: String = "", val editingCardId: String? = null, val coverIcon16x16: String? = null, val publishedCardId: String? = null, val updatedAt: Long = 0L)`
  - `@Entity(tableName = "track_drafts") data class TrackDraftEntity(...)` (с всички полета от спецификацията §7.3 вкл. `icon16x16`, `transcodedSha256`, `transcodedFormat`, `transcodedSize`, `transcodedDuration`)
  - `@Entity(tableName = "podcast_feeds") data class PodcastFeedEntity(val id: Long = 0, val title: String, val author: String, val rssUrl: String, val description: String, val isBuiltIn: Boolean)`
  - `object BulgarianPodcastSeed { val FEEDS: List<PodcastFeedEntity> }` (точните 9 RSS фийда от `docs/bg-kids-audio-sources.md`)
  - `object YotoContentMapper { fun toYotoPayload(draft: PlaylistDraftEntity, tracks: List<TrackDraftEntity>): YotoContentPayload; fun fromYotoContent(remote: YotoContentPayload): Pair<PlaylistDraftEntity, List<TrackDraftEntity>> }`

- [ ] **Step 1: Напиши failing тестове в `YotoContentMapperTest.kt`**

Включи 4 теста (покриващи и Review Focus #4):
- `toYotoPayload serializes N tracks as N 1-track chapters inheriting draft icon when track icon is null`
- `toYotoPayload maps EXISTING_REMOTE and RSS_OFFLINE to yoto:#sha256 audio tracks and RADIO_STREAM to type=stream`
- `fromYotoContent flattens multi-track Yoto chapters into EXISTING_REMOTE TrackDraftEntity list preserving sha256, size, duration, icon16x16 and sets editingCardId` (Review Focus #4)
- `BulgarianPodcastSeed contains all 9 verified Bulgarian RSS URLs`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.data.cloud.YotoContentMapperTest"`
Expected: FAIL (unresolved `YotoContentMapper`, `BulgarianPodcastSeed`).

- [ ] **Step 3: Имплементирай `DraftEntities.kt`, `DraftDao.kt`, `PodcastFeedDao.kt`, `BulgarianPodcastSeed.kt`, `YotoContentMapper.kt` и обнови `YotoDatabase.kt` на `version = 2` с `MIGRATION_1_2`**

В `YotoDatabase` добави `MIGRATION_1_2`, създаваща таблиците `playlist_drafts`, `track_drafts` и `podcast_feeds` без загуба на `saved_cards`. При `onCreate` (и при празна `podcast_feeds`) seed-ни `BulgarianPodcastSeed.FEEDS`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.data.cloud.YotoContentMapperTest"`
Expected: PASS (4 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/data/ app/src/test/java/com/yotomaker/app/data/cloud/
git commit -m "feat(db): add Room v2 migration, draft/podcast entities, 9 BG feeds seed and YotoContentMapper"
```

---

### Task 4: `PlaylistLimitValidator`, `LocalAudioInspector` (+ Share Intent) & `VoiceRecorderManager`

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/media/PlaylistLimitValidator.kt`
- Create: `app/src/main/java/com/yotomaker/app/media/LocalAudioInspector.kt`
- Create: `app/src/main/java/com/yotomaker/app/media/VoiceRecorderManager.kt`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/yotomaker/app/MainActivity.kt`
- Test: `app/src/test/java/com/yotomaker/app/media/PlaylistLimitValidatorTest.kt`

**Interfaces:**
- Consumes: `PlaylistDraftEntity`, `TrackDraftEntity`, `TrackSourceType`.
- Produces:
  - `data class LocalAudioMetadata(val title: String, val format: String, val durationSec: Int, val fileSizeBytes: Long)`
  - `class PlaylistLimitValidator { fun validate(title: String, tracks: List<TrackDraftEntity>): Result<Unit>; fun validateSingleAudio(format: String, durationSec: Int, fileSizeBytes: Long): Result<Unit> }`
  - `class LocalAudioInspector(context: Context) { fun inspectUri(uri: Uri): Result<LocalAudioMetadata> }`
  - `class VoiceRecorderManager(context: Context) { fun startRecording(outputName: String): Result<File>; fun pause(); fun resume(); fun stop(): Result<File> }`

- [ ] **Step 1: Напиши failing тестове в `PlaylistLimitValidatorTest.kt`**

Включи 6 теста (покриващи и Review Focus #2):
- `validate rejects empty title or title over 140 chars`
- `validate rejects more than 100 tracks`
- `validate rejects mixing RADIO_STREAM with LOCAL_FILE or RSS_OFFLINE` (Review Focus #2)
- `validate rejects unsupported format like flac or ogg` (Review Focus #2)
- `validate rejects track over 60 minutes 3600s or over 100 MB`
- `validate rejects total size over 500 MB including EXISTING_REMOTE transcodedSize` (Review Focus #2)

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.media.PlaylistLimitValidatorTest"`
Expected: FAIL (unresolved `PlaylistLimitValidator`).

- [ ] **Step 3: Имплементирай `PlaylistLimitValidator.kt`, `LocalAudioInspector.kt`, `VoiceRecorderManager.kt` и Share Intent приемане**

- `LocalAudioInspector` чете `OpenableColumns` (име/размер), проверява разширение/MIME за `mp3`/`m4a`/`aac` (при `.wav`/`.flac`/`.ogg`/`.m4b` връща ясно българско съобщение, че v1 приема директно `.mp3`, `.m4a`, `.aac`) и извлича `METADATA_KEY_DURATION` с `MediaMetadataRetriever`.
- `VoiceRecorderManager` записва в `context.filesDir/recordings/<timestamp>.m4a` (`MPEG_4`, `AAC`, `44100` Hz, `128000` bps, `1` channel).
- `AndroidManifest.xml` + `MainActivity`: приема `ACTION_SEND` и `ACTION_SEND_MULTIPLE` (`audio/*`) и подава URI списъка към активната чернова.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.media.PlaylistLimitValidatorTest"`
Expected: PASS (6 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/media/ app/src/main/AndroidManifest.xml app/src/main/java/com/yotomaker/app/MainActivity.kt app/src/test/java/com/yotomaker/app/media/
git commit -m "feat(media): add PlaylistLimitValidator, LocalAudioInspector, Share handler and VoiceRecorderManager"
```

---

### Task 5: `RssFeedParser`, `PodcastRepository` & `RadioStreamValidator`

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/podcasts/RssFeedParser.kt`
- Create: `app/src/main/java/com/yotomaker/app/podcasts/PodcastRepository.kt`
- Create: `app/src/main/java/com/yotomaker/app/radio/RadioPresets.kt`
- Create: `app/src/main/java/com/yotomaker/app/radio/RadioStreamValidator.kt`
- Test: `app/src/test/java/com/yotomaker/app/podcasts/RssFeedParserTest.kt`
- Test: `app/src/test/java/com/yotomaker/app/radio/RadioStreamValidatorTest.kt`

**Interfaces:**
- Consumes: `PodcastFeedDao`, `OkHttpClient`, `AppSettingsStore`.
- Produces:
  - `data class RssEpisode(val title: String, val audioUrl: String, val mimeType: String?, val lengthBytes: Long?, val durationSec: Int?, val pubDate: String?)`
  - `class RssFeedParser { fun parse(xmlInputStream: InputStream): Result<List<RssEpisode>> }`
  - `class PodcastRepository(private val dao: PodcastFeedDao, private val httpClient: OkHttpClient, private val parser: RssFeedParser)`
  - `data class RadioPreset(val id: String, val title: String, val streamUrl: String, val format: String, val isExperimentalHttp: Boolean)`
  - `object RadioPresets { val ALL: List<RadioPreset> }` (*Briefley Radio* + *Детското.БНР*)
  - `class RadioStreamValidator { fun validateCustomStreamUrl(url: String, allowExperimentalHttp: Boolean): Result<String> }`

- [ ] **Step 1: Напиши failing тестове в `RssFeedParserTest.kt` и `RadioStreamValidatorTest.kt`**

Включи 5 теста (покриващи и Review Focus #5):
- `RssFeedParser extracts episode title, enclosure url/length, and parses itunes duration HH:MM:SS or seconds`
- `RssFeedParser skips items without audio enclosure and succeeds when duration and length are missing` (Review Focus #5)
- `RadioStreamValidator accepts valid https mp3/aac stream URL`
- `RadioStreamValidator rejects .m3u, .pls, and non-URL strings` (Review Focus #5)
- `RadioStreamValidator rejects http:// URL when allowExperimentalHttp is false and allows it when true` (Review Focus #5)

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.podcasts.*" --tests "com.yotomaker.app.radio.*"`
Expected: FAIL (unresolved `RssFeedParser`, `RadioStreamValidator`).

- [ ] **Step 3: Имплементирай `RssFeedParser.kt`, `PodcastRepository.kt`, `RadioPresets.kt` и `RadioStreamValidator.kt`**

`RssFeedParser` ползва `XmlPullParserFactory` (без външни XML библиотеки), поддържа форматите на `<itunes:duration>` (`"320"`, `"05:20"`, `"01:05:20"`) и приема `<enclosure type="audio/...">` или URL завършващ на `.mp3`/`.m4a`/`.aac`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.podcasts.*" --tests "com.yotomaker.app.radio.*"`
Expected: PASS (5 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/podcasts/ app/src/main/java/com/yotomaker/app/radio/ app/src/test/java/com/yotomaker/app/
git commit -m "feat(sources): add RSS podcast parser/repository and radio stream presets/validator"
```

---

### Task 6: `PlaylistPublishWorker` (`WorkManager` Foreground Upload Pipeline)

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/worker/PlaylistPublishWorker.kt`
- Create: `app/src/main/java/com/yotomaker/app/worker/PlaylistPublishCoordinator.kt`
- Test: `app/src/test/java/com/yotomaker/app/worker/PlaylistPublishWorkerTest.kt`

**Interfaces:**
- Consumes: `DraftDao`, `YotoApiService`, `AudioBinaryUploader`, `YotoTranscodePoller`, `YotoContentMapper`, `PlaylistLimitValidator`.
- Produces:
  - `class PlaylistPublishCoordinator { fun enqueuePublish(draftId: Long): UUID }`
  - `class PlaylistPublishWorker(...) : CoroutineWorker` (делегира логиката към тестваем `PublishPipelineExecutor` клас, за да се тества на чист JVM без Android WorkManager test harness).

- [ ] **Step 1: Напиши failing тестове в `PlaylistPublishWorkerTest.kt`**

Тествай `PublishPipelineExecutor` с fake `DraftDao` и `MockWebServer` / fake API (покриващи Review Focus #3):
- `execute skips upload for already-DONE tracks with transcodedSha256 and for EXISTING_REMOTE tracks` (Review Focus #3)
- `execute downloads RSS_OFFLINE episode to temp file, validates size <= 100 MB, uploads, polls transcode, updates Room, and deletes temp file in finally` (Review Focus #3)
- `execute fails cleanly without deleting completed tracks if RSS_OFFLINE download exceeds 100 MB and still deletes temp file` (Review Focus #3)
- `execute calls POST /content with editingCardId when updating existing playlist and stores returned cardId`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.worker.PlaylistPublishWorkerTest"`
Expected: FAIL (unresolved `PublishPipelineExecutor` / `PlaylistPublishWorker`).

- [ ] **Step 3: Имплементирай `PlaylistPublishWorker.kt` и `PlaylistPublishCoordinator.kt`**

- При `RSS_OFFLINE` сваля файла в `context.cacheDir/rss_tmp_<trackId>.mp3` в `try { ... } finally { tmpFile.delete() }`.
- Проверява размера на сваления файл (`<= 100 MB` и общо за плейлиста `<= 500 MB`) преди `PUT <uploadUrl>`.
- Обновява `TrackDraftEntity` след всяка стъпка (`DOWNLOADING` → `UPLOADING` → `TRANSCODING` → `DONE` със запазен `transcodedSha256`), и накрая праща `POST /content` и записва `publishedCardId`.
- `PlaylistPublishWorker` създава Notification Channel на български и показва прогрес *„Качване X/N: <име>...“*.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.worker.PlaylistPublishWorkerTest"`
Expected: PASS (4 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/worker/ app/src/test/java/com/yotomaker/app/worker/
git commit -m "feat(worker): add idempotent foreground PlaylistPublishWorker pipeline"
```

---

### Task 7: Phase 2 Compose UI (`Създай`, Моите плейлисти, Модали & Handoff към `Копирай`)

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/ui/create/CreatePlaylistViewModel.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/CreatePlaylistScreen.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/MyYotoPlaylistsSheet.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/PodcastBrowserSheet.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/VoiceRecorderSheet.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/RadioPickerSheet.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/IconPickerSheet.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/create/PublishHandoffScreen.kt`
- Modify: `app/src/main/java/com/yotomaker/app/AppContainer.kt`, `app/src/main/java/com/yotomaker/app/ui/navigation/YotoNavHost.kt`
- Test: `app/src/test/java/com/yotomaker/app/ui/create/CreatePlaylistViewModelTest.kt`

**Interfaces:**
- Consumes: `YotoAuthManager`, `YotoApiService`, `DraftDao`, `PodcastRepository`, `LocalAudioInspector`, `VoiceRecorderManager`, `PlaylistLimitValidator`, `PlaylistPublishCoordinator`, `YotoContentMapper`, `CloneViewModel.preparePrefill`.
- Produces: Пълният екран `Създай`, включен в `YotoNavHost`, и плавен преход към таб `Копирай`.

- [ ] **Step 1: Напиши failing тестове в `CreatePlaylistViewModelTest.kt`**

Включи 4 теста (покриващи и Review Focus #4):
- `loadExistingPlaylist populates editingCardId and EXISTING_REMOTE tracks from GET /content` (Review Focus #4)
- `startNewPlaylist clears editingCardId and all tracks so subsequent publish creates new card` (Review Focus #4)
- `addLocalFiles appends validated tracks and surfaces error message for unsupported format`
- `onCloneToBlankCardClick invokes navigation callback with title and publishedCardId`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.ui.create.CreatePlaylistViewModelTest"`
Expected: FAIL (unresolved `CreatePlaylistViewModel`).

- [ ] **Step 3: Имплементирай `CreatePlaylistViewModel`, всички модални листове (`MyYotoPlaylistsSheet`, `PodcastBrowserSheet`, `VoiceRecorderSheet`, `RadioPickerSheet`, `IconPickerSheet`), `PublishHandoffScreen` и `CreatePlaylistScreen`**

- Ако `client_id` не е въведен или потребителят не е влязъл в Yoto, `CreatePlaylistScreen` показва ясна стартова карта с бутони към Настройки / „Вход с Yoto“ (но разрешава локално събиране на чернова и диктофон).
- Бутон **`[Моите]`** зарежда MYO плейлистите от `GET /content` в `MyYotoPlaylistsSheet`; изборът на плейлист зарежда траковете и показва банер **`Редактираш: <cardId>  [+Нов]`**.
- В `PodcastBrowserSheet`: показва 9-те БГ подкаста + бутон „Добави RSS адрес“, епизодите и превключвател **„Офлайн за карта (препоръчано)“ / „Онлайн стрийм“**.
- В `PublishHandoffScreen`: 3-те стъпки от спецификацията §7.5 — бутон „Отвори Yoto приложението“ (`com.yotoplay.yoto` + fallback), напомняне за Wi-Fi кеша на плеъра, и бутон **„Клонирай на празна карта“** → `navController` към `Копирай` + `CloneViewModel.preparePrefill(title, cardId)`.

- [ ] **Step 4: Свържи `AppContainer` и `YotoNavHost.kt` (премахни Phase-2 stub-а)**

- [ ] **Step 5: Изпълни пълния тест набор за Фаза 1 + Фаза 2 и билдни Debug APK**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS (`BUILD SUCCESSFUL`) — всички unit тестове на Фаза 1 и Фаза 2 минават и `app/build/outputs/apk/debug/app-debug.apk` се компилира успешно.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/ app/src/test/java/com/yotomaker/app/
git commit -m "feat(cloud): implement Phase 2 Create Playlist UI, cloud editor and clone handoff"
```

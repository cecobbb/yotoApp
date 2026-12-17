# Yoto Maker Android App — Phase 1 (NFC ядро и Библиотека) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Изграждане на инсталируемо Android APK (Фаза 1) за проверка на NFC чипове, автоматично форматиране на `MF0UL11 (48B)`, безопасно клониране с 2 докосвания от 1 оригинална Yoto карта-мост и локален Vault архив в Room с JSON бекъп.

**Architecture:** Нативно Kotlin + Jetpack Compose (Material 3) приложение с ръчен `AppContainer` върху `YotoMakerApplication` и чиста изолация на нисконивовия NFC протокол зад интерфейс `NfcTagTransport`. Това позволява цялата логика за разпознаване на чипове (`ChipInspector`), NDEF TLV кодиране (`YotoNdefCodec`), форматиране (`Mf0Ul11Formatter`) и защита на картата-мост (`CardWriter`) да се тества 100% чрез бързи JVM unit тестове без физически телефон, преди да се свърже с `NfcAdapter.enableReaderMode`.

**Tech Stack:** Kotlin 2.0, Jetpack Compose BOM + Material 3, Room + KSP, Kotlinx Serialization JSON, JUnit 4, kotlinx-coroutines-test, Homebrew `openjdk@17` + Android Command-Line Tools (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`).

**Spec:** [2026-12-17-yoto-android-app-design.md](file:///Users/tstoianov/Documents/yotoApp/docs/superpowers/specs/2026-12-17-yoto-android-app-design.md)

## Global Constraints

- Пакетно име: `com.yotomaker.app`.
- Android SDK: `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`.
- UI език: изцяло на български, Material 3, за възрастен/родител; лично sideload APK (без Google Play).
- NFC чип за запис: единствено **NXP MIFARE Ultralight EV1 с 48 байта потребителска памет (`MF0UL11`, 80 байта общо)**. `NTAG213/215/216`, `MF0UL21 (128B)` и `MIFARE Classic` не се записват.
- Твърда защита на страниците: приложението никога не пише в страници `< 3` (`0..2`, UID и lock bytes) или `> 15` (`16..19`, config/password) и никога не активира lock битове.
- Твърда защита на оригиналната карта-мост: Стъпка 1 само чете; Стъпка 2 отказва запис, ако `targetUid == sourceTagUid`.
- Без FFmpeg в v1.

## Review Focus

1. **`GET_VERSION` (`0x60`) хвърля `IOException` / `TagLostException`** (напр. при `MIFARE Classic` или по-стар Ultralight без EV1) → `ChipInspector` връща `ChipCompatibility.UNKNOWN_OR_UNSUPPORTED` без crash (тест в Task 2).
2. **Целевата карта има същия `UID` като картата-мост (`blockedSourceUid`)** → `CardWriter` прекъсва операцията преди изпращане на каквато и да е `0xA2` команда за запис (тест в Task 4).
3. **Кодираният NDEF TLV надвишава 48 байта, хостът не е `yoto.io` / `share.yoto.co` или липсва TLV terminator `0xFE`** → `YotoNdefCodec` връща `Result.failure` с ясно българско съобщение (тест в Task 3).
4. **Опит за запис в страница `< 3` или `> 15`** (защита на UID/lock bytes `0..2` и config `16..19`) → `PageWriteGuard` хвърля `IllegalArgumentException` преди `transceive` (тест в Task 4).
5. **Повреден JSON, неподдържана `schemaVersion != 1` или дублиран `yotoUri` при Vault импорт** → `VaultBackupCodec` / `VaultRepository` връща контролирана грешка или дедупликира без създаване на дублирани записи (тест в Task 5).

---

## File Structure

- `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `app/build.gradle.kts` — Gradle KTS конфигурация, Compose/Room/Serialization зависимости.
- `app/src/main/AndroidManifest.xml` — `NFC` permission + `uses-feature` (`required="false"` или `true` — използваме `required="true"`, тъй като приложението е за NFC телефон).
- `app/src/main/java/com/yotomaker/app/YotoMakerApplication.kt`, `MainActivity.kt`, `AppContainer.kt` — старт на приложението и ръчно DI.
- `app/src/main/java/com/yotomaker/app/nfc/NfcTagTransport.kt` — абстракция за `uid`, `atqa`, `sak`, `transceive(cmd)` + `PageWriteGuard`.
- `app/src/main/java/com/yotomaker/app/nfc/AndroidNfcATransport.kt` — реална `NfcA` имплементация с 3000 ms timeout.
- `app/src/main/java/com/yotomaker/app/nfc/ChipInspector.kt` — `GET_VERSION` (`0x60`), page 3 `CC` проверка (`0x30 0x03`), `ChipInspectionResult`.
- `app/src/main/java/com/yotomaker/app/nfc/YotoNdefCodec.kt` — 48-байтов NDEF TLV parser/serializer и `yoto.io` / `share.yoto.co` валидатор.
- `app/src/main/java/com/yotomaker/app/nfc/Mf0Ul11Formatter.kt` — 3-те `0xA2` команди за форматиране на страници `3..5`.
- `app/src/main/java/com/yotomaker/app/nfc/CardWriter.kt` — UID guard, чип проверка, авто-формат, запис `4..15`, read-back верификация `3..15`.
- `app/src/main/java/com/yotomaker/app/nfc/NfcReaderController.kt` — `NfcAdapter.enableReaderMode` (`FLAG_READER_NFC_A or FLAG_READER_SKIP_NDEF_CHECK`) на `Dispatchers.IO`.
- `app/src/main/java/com/yotomaker/app/data/vault/SavedCardEntity.kt`, `SavedCardDao.kt`, `YotoDatabase.kt`, `VaultRepository.kt`, `VaultBackupCodec.kt` — Room Vault и SAF JSON export/import.
- `app/src/main/java/com/yotomaker/app/ui/theme/YotoMakerTheme.kt`, `ui/navigation/YotoNavHost.kt` — Material 3 тема и 4-таб навигация (`Копирай`, `Библиотека`, `Създай` stub, `Инспектор`).
- `app/src/main/java/com/yotomaker/app/ui/clone/CloneViewModel.kt`, `CloneScreen.kt` — 2-стъпков Clone Wizard.
- `app/src/main/java/com/yotomaker/app/ui/vault/VaultViewModel.kt`, `VaultScreen.kt` — списък, търсене, 1-tap запис, редакция, изтриване, SAF JSON бекъп.
- `app/src/main/java/com/yotomaker/app/ui/inspector/InspectorViewModel.kt`, `InspectorScreen.kt` — диагностика на чип и ръчно форматиране.
- `app/src/test/java/com/yotomaker/app/...` — unit тестове за всички слоеве.

---

### Task 1: Local Android Toolchain Setup & Gradle Project Skeleton

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `local.properties` (gitignored), `.gitignore`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/yotomaker/app/YotoMakerApplication.kt`, `app/src/main/java/com/yotomaker/app/MainActivity.kt`
- Test: `app/src/test/java/com/yotomaker/app/SmokeTest.kt`

**Interfaces:**
- Produces: Gradle проект `com.yotomaker.app` (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`) с `./gradlew` wrapper, работещ `:app:testDebugUnitTest` и `:app:assembleDebug`.

- [ ] **Step 1: Инсталирай JDK 17 и Android SDK Command-Line Tools на Mac-а**

Run:
```bash
brew install openjdk@17
brew install --cask android-commandlinetools
mkdir -p "$HOME/Library/Android/sdk"
export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
yes | sdkmanager --sdk_root="$HOME/Library/Android/sdk" --licenses
sdkmanager --sdk_root="$HOME/Library/Android/sdk" "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```
Expected: `java -version` показва OpenJDK 17, а `adb --version` и `platforms/android-35` присъстват в `~/Library/Android/sdk`.

- [ ] **Step 2: Инициализирай git и създай `.gitignore` + `local.properties`**

```gitignore
.gradle/
build/
*/build/
local.properties
*.iml
.idea/
*.keystore
*.jks
```
Run `git init` в `/Users/tstoianov/Documents/yotoApp`, запиши `sdk.dir=/Users/tstoianov/Library/Android/sdk` в `local.properties`.

- [ ] **Step 3: Напиши failing smoke test `SmokeTest.kt`**

```kotlin
package com.yotomaker.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test
    fun `application id matches yoto maker package`() {
        assertEquals("com.yotomaker.app", YotoMakerApplication.APP_ID)
    }
}
```

- [ ] **Step 4: Създай Gradle файловете (`gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`), генерирай `./gradlew` и провери, че тестът се проваля преди `YotoMakerApplication`**

В `gradle/libs.versions.toml` дефинирай: AGP `8.7.3`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, Compose BOM `2024.12.01`, Navigation Compose `2.8.5`, Room `2.6.1`, Kotlinx Serialization `1.7.3`, Coroutines `1.9.0`, JUnit `4.13.2`. В `app/build.gradle.kts` включи `kotlin-compose`, `kotlin-serialization`, `ksp` и `android.buildFeatures.compose = true`.
Run: `./gradlew :app:testDebugUnitTest`
Expected: FAIL (unresolved reference `YotoMakerApplication`).

- [ ] **Step 5: Създай `AndroidManifest.xml`, `YotoMakerApplication.kt` и минимална `MainActivity.kt`**

- `AndroidManifest.xml`: `uses-permission android:name="android.permission.NFC"`, `uses-feature android:name="android.hardware.nfc" android:required="true"`, `android:name=".YotoMakerApplication"`.
- `YotoMakerApplication`: съдържа `companion object { const val APP_ID = "com.yotomaker.app" }`.
- `MainActivity : ComponentActivity`: показва `Text("Yoto Maker")`.

- [ ] **Step 6: Провери тестовете и Debug APK билда**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS (`BUILD SUCCESSFUL`) и генериран `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 7: Commit**

```bash
git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradle/ gradlew gradlew.bat app/
git commit -m "chore: scaffold Android Kotlin Compose project and toolchain"
```

---

### Task 2: `NfcTagTransport` Abstraction & `ChipInspector`

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/nfc/NfcTagTransport.kt`
- Create: `app/src/main/java/com/yotomaker/app/nfc/AndroidNfcATransport.kt`
- Create: `app/src/main/java/com/yotomaker/app/nfc/ChipInspector.kt`
- Test: `app/src/test/java/com/yotomaker/app/nfc/ChipInspectorTest.kt`

**Interfaces:**
- Consumes: `android.nfc.tech.NfcA` (само в `AndroidNfcATransport`).
- Produces:
  - `interface NfcTagTransport { val uid: ByteArray; val atqa: ByteArray; val sak: Short; fun transceive(command: ByteArray): ByteArray }`
  - `object PageWriteGuard { fun requireSafeUserPage(page: Int) }`
  - `enum class ChipCompatibility { COMPATIBLE_MF0UL11, INCOMPATIBLE_MF0UL21, INCOMPATIBLE_NTAG, UNKNOWN_OR_UNSUPPORTED }`
  - `data class ChipInspectionResult(val uidHex: String, val atqaHex: String, val sakHex: String, val compatibility: ChipCompatibility, val chipLabel: String, val page3Bytes: ByteArray?, val isNdefFormattedFor48B: Boolean)`
  - `class ChipInspector { fun inspect(transport: NfcTagTransport): ChipInspectionResult }`

- [ ] **Step 1: Напиши failing тестове в `ChipInspectorTest.kt`**

Включи 5 теста (покриващи и Review Focus #1):
- `inspect detects MF0UL11 48B as COMPATIBLE_MF0UL11 and valid CC` (`GET_VERSION` връща `00 04 03 01 01 00 0B 03`; `READ 0x30 0x03` връща `E1 10 06 00` + 12 байта → `COMPATIBLE_MF0UL11`, `isNdefFormattedFor48B == true`).
- `inspect detects MF0UL11 with blank CC as COMPATIBLE_MF0UL11 and not formatted` (`READ 0x30 0x03` започва с `00 00 00 00` → `isNdefFormattedFor48B == false`).
- `inspect rejects MF0UL21 128B as INCOMPATIBLE_MF0UL21` (`GET_VERSION` `byte[2] == 0x03`, `byte[6] == 0x0E`).
- `inspect rejects NTAG215 as INCOMPATIBLE_NTAG` (`GET_VERSION` `byte[2] == 0x04`).
- `inspect returns UNKNOWN_OR_UNSUPPORTED without throwing when GET_VERSION throws IOException` (Review Focus #1).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.ChipInspectorTest"`
Expected: FAIL (unresolved `ChipInspector`, `NfcTagTransport`).

- [ ] **Step 3: Имплементирай `NfcTagTransport.kt`, `AndroidNfcATransport.kt` и `ChipInspector.kt`**

- В `NfcTagTransport.kt` добави и `PageWriteGuard.requireSafeUserPage(page: Int)` (`require(page in 3..15) { "Забранен запис в страница $page. Разрешени са само страници 3..15." }`).
- В `AndroidNfcATransport.kt` имплементирай `NfcTagTransport` върху `NfcA` (`timeout = 3000`, делегира `uid`, `atqa`, `sak`, `transceive`).
- В `ChipInspector.kt`:
  - Форматира `uidHex` като `04:A1:B2:...` (uppercase).
  - Праща `byteArrayOf(0x60)` (`GET_VERSION`) в `try/catch (IOException)` — при успех проверява `resp.size >= 7 && resp[1] == 0x04`: `resp[2] == 0x03 && resp[6] == 0x0B` → `COMPATIBLE_MF0UL11`; `resp[2] == 0x03 && resp[6] == 0x0E` → `INCOMPATIBLE_MF0UL21`; `resp[2] == 0x04` → `INCOMPATIBLE_NTAG`; иначе `UNKNOWN_OR_UNSUPPORTED`.
  - Ако е `COMPATIBLE_MF0UL11`, праща `byteArrayOf(0x30, 0x03)` (`READ` от стр. 3) и проверява `cc == byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00)`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.ChipInspectorTest"`
Expected: PASS (5 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/nfc/ app/src/test/java/com/yotomaker/app/nfc/ChipInspectorTest.kt
git commit -m "feat(nfc): add NfcTagTransport abstraction and ChipInspector"
```

---

### Task 3: `YotoNdefCodec` (48-Byte NDEF TLV Parse, Validate & Serialize)

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/nfc/YotoNdefCodec.kt`
- Test: `app/src/test/java/com/yotomaker/app/nfc/YotoNdefCodecTest.kt`

**Interfaces:**
- Consumes: 48-байтови масиви (страници `4..15`).
- Produces:
  - `data class YotoCardPayload(val uri: String, val cardId: String, val payloadByteCount: Int)`
  - `class YotoNdefCodec { fun decodeFromUserMemory(bytes48: ByteArray): Result<YotoCardPayload>; fun encodeToUserMemory(uri: String): Result<ByteArray> }`

- [ ] **Step 1: Напиши failing тестове в `YotoNdefCodecTest.kt`**

Включи 5 теста (покриващи и Review Focus #3):
- `encodeToUserMemory then decodeFromUserMemory round-trips real 45-byte yoto URI` (напр. `"https://yoto.io/7IgEA?AbCdEfGhIjKl=1234567890abc"`, проверява `encoded.size == 48`, започва с `0x03`, завършва с `0xFE` преди zero-padding, и `decodeFromUserMemory` връща `cardId == "7IgEA"` и точния `uri`).
- `decodeFromUserMemory accepts share.yoto.co host and http prefix 0x03` (`https://share.yoto.co/p/xyz12`).
- `encodeToUserMemory fails when TLV payload exceeds 48 bytes` (Review Focus #3).
- `decodeFromUserMemory fails when host is not yoto.io or share.yoto.co` (напр. `https://example.com/abc` — Review Focus #3).
- `decodeFromUserMemory fails when 0xFE TLV terminator is missing or input is not 48 bytes` (Review Focus #3).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.YotoNdefCodecTest"`
Expected: FAIL (unresolved `YotoNdefCodec`).

- [ ] **Step 3: Имплементирай `YotoNdefCodec.kt`**

- Декодиране: проверява `bytes48.size == 48`, намира TLV `0x03` (игнорира водещи `0x00` NULL TLVs), чете 1-байтова дължина `len`, проверява наличие на `0xFE` след `ndefRecord`, парсва NDEF Short Record (`MB|ME|SR`, `TNF=0x01`, `type='U'`), преобразува URI prefix (`0x04 -> "https://"`, `0x03 -> "http://"`, `0x00 -> ""`), валидира хоста (`yoto.io` или `share.yoto.co`) и извлича `cardId` (първия path segment, или втория при `/p/<id>` или `/s/<id>`).
- Кодиране: валидира хоста, компресира префикса с `0x04` (`https://`) или `0x03` (`http://`), сглобява Short NDEF URI Record (`0xD1, 0x01, payloadLen, 0x55, prefixCode, ...`), обвива с `0x03, recordLen, ..., 0xFE`, проверява обща дължина `<= 48` и допълва до 48 байта с `0x00`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.YotoNdefCodecTest"`
Expected: PASS (5 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/nfc/YotoNdefCodec.kt app/src/test/java/com/yotomaker/app/nfc/YotoNdefCodecTest.kt
git commit -m "feat(nfc): add 48-byte YotoNdefCodec with URL and size validation"
```

---

### Task 4: `Mf0Ul11Formatter` & `CardWriter` (Page Guard, UID Guard & Read-Back Verify)

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/nfc/Mf0Ul11Formatter.kt`
- Create: `app/src/main/java/com/yotomaker/app/nfc/CardWriter.kt`
- Test: `app/src/test/java/com/yotomaker/app/nfc/CardWriterTest.kt`

**Interfaces:**
- Consumes: `NfcTagTransport`, `PageWriteGuard`, `ChipInspector`, `YotoNdefCodec`.
- Produces:
  - `class Mf0Ul11Formatter { fun format(transport: NfcTagTransport): Result<Unit>; fun writePage(transport: NfcTagTransport, page: Int, fourBytes: ByteArray) }`
  - `class CardWriter(private val inspector: ChipInspector, private val formatter: Mf0Ul11Formatter, private val codec: YotoNdefCodec) { fun readYotoCard(transport: NfcTagTransport): Result<Pair<ChipInspectionResult, YotoCardPayload>>; fun writeYotoCard(transport: NfcTagTransport, yotoUri: String, blockedSourceUid: String?): Result<ChipInspectionResult> }`

- [ ] **Step 1: Напиши failing тестове в `CardWriterTest.kt`**

Използвай `FakeNfcTagTransport` (масив от 20 страници × 4 байта, записващ история на всички `transceive` команди). Включи 6 теста (покриващи Review Focus #2 и #4):
- `PageWriteGuard throws IllegalArgumentException for page 2 and page 16 before transceive` (Review Focus #4).
- `Mf0Ul11Formatter sends exact A2 03, A2 04, A2 05 hex commands` (проверява точните байтове: `A2 03 E1 10 06 00`, `A2 04 03 04 D8 00`, `A2 05 00 00 FE 00`).
- `writeYotoCard rejects target card whose UID matches blockedSourceUid with zero 0xA2 writes` (Review Focus #2).
- `writeYotoCard rejects NTAG215 chip with zero 0xA2 writes`.
- `writeYotoCard auto-formats blank MF0UL11, writes pages 4..15, and passes read-back verification`.
- `writeYotoCard fails when read-back verification sees corrupted page byte`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.CardWriterTest"`
Expected: FAIL (unresolved `Mf0Ul11Formatter`, `CardWriter`).

- [ ] **Step 3: Имплементирай `Mf0Ul11Formatter.kt` и `CardWriter.kt`**

- `Mf0Ul11Formatter.writePage`: извиква `PageWriteGuard.requireSafeUserPage(page)`, проверява `fourBytes.size == 4`, изпраща `byteArrayOf(0xA2.toByte(), page.toByte()) + fourBytes`.
- `Mf0Ul11Formatter.format`: изпраща 3-те команди за страници `3`, `4`, `5` в ред `3 -> 4 -> 5`.
- `CardWriter.readYotoCard`: проверява `ChipInspector` (изисква не-`UNKNOWN_OR_UNSUPPORTED`, приема четене на официална Yoto карта дори ако е стар Ultralight при валиден NDEF), чете страници `4`, `8`, `12` (`0x30 0x04`, `0x30 0x08`, `0x30 0x0C` -> 48 байта) и декодира с `YotoNdefCodec`.
- `CardWriter.writeYotoCard`:
  1. `inspector.inspect(transport)` → изисква `COMPATIBLE_MF0UL11`.
  2. Ако `blockedSourceUid != null && inspection.uidHex.equals(blockedSourceUid, ignoreCase = true)` → връща `Result.failure` с българско предупреждение за картата-мост.
  3. Кодира `yotoUri` чрез `codec.encodeToUserMemory`.
  4. Ако `!inspection.isNdefFormattedFor48B`, извиква `formatter.format(transport)`.
  5. Записва страници `4..15` чрез `formatter.writePage`.
  6. Чете обратно страници `3` (`0x30 0x03` — проверява `CC == E1 10 06 00`) и `4`, `8`, `12` (сравнява 48-те байта с `expected48Bytes.contentEquals(actual48Bytes)`).

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.nfc.CardWriterTest"`
Expected: PASS (6 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/nfc/Mf0Ul11Formatter.kt app/src/main/java/com/yotomaker/app/nfc/CardWriter.kt app/src/test/java/com/yotomaker/app/nfc/CardWriterTest.kt
git commit -m "feat(nfc): add Mf0Ul11Formatter and CardWriter with UID/page guards and read-back verification"
```

---

### Task 5: Room Database (`Vault`) & SAF JSON Backup (`VaultBackupCodec`)

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/data/vault/SavedCardEntity.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/vault/SavedCardDao.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/vault/YotoDatabase.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/vault/VaultBackupCodec.kt`
- Create: `app/src/main/java/com/yotomaker/app/data/vault/VaultRepository.kt`
- Test: `app/src/test/java/com/yotomaker/app/data/vault/VaultBackupCodecTest.kt`
- Test: `app/src/test/java/com/yotomaker/app/data/vault/VaultRepositoryTest.kt`

**Interfaces:**
- Consumes: Room, Kotlinx Serialization.
- Produces:
  - `@Entity(tableName = "saved_cards") data class SavedCardEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val cardId: String, val yotoUri: String, val sourceTagUid: String?, val yotoPlaylistId: String?, val notes: String?, val createdAt: Long, val lastWrittenAt: Long?)`
  - `class VaultBackupCodec { fun encode(cards: List<SavedCardEntity>): String; fun decode(json: String): Result<List<SavedCardEntity>> }`
  - `class VaultRepository(private val dao: SavedCardDao, private val backupCodec: VaultBackupCodec) { fun observeCards(query: String): Flow<List<SavedCardEntity>>; suspend fun saveOrUpdateCard(card: SavedCardEntity): Long; suspend fun markWritten(id: Long, timestamp: Long); suspend fun deleteCard(id: Long); suspend fun exportBackupJson(): String; suspend fun importBackupJson(json: String): Result<Int> }`

- [ ] **Step 1: Напиши failing тестове в `VaultBackupCodecTest.kt` и `VaultRepositoryTest.kt`**

Включи 5 теста (покриващи и Review Focus #5):
- `encode and decode round-trip preserves all SavedCardEntity fields with schemaVersion 1`
- `decode fails gracefully on corrupt JSON` (Review Focus #5)
- `decode fails on unsupported schemaVersion != 1` (Review Focus #5)
- `importBackupJson deduplicates existing yotoUri rows and returns count of newly imported cards` (използва in-memory fake `SavedCardDao` — Review Focus #5)
- `observeCards filters by title or cardId case-insensitively`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.data.vault.*"`
Expected: FAIL (unresolved `SavedCardEntity`, `VaultBackupCodec`, `VaultRepository`).

- [ ] **Step 3: Имплементирай Room entity/DAO/DB, `VaultBackupCodec.kt` и `VaultRepository.kt`**

- `SavedCardDao`: `@Query("SELECT * FROM saved_cards WHERE title LIKE '%' || :query || '%' OR cardId LIKE '%' || :query || '%' ORDER BY createdAt DESC")`, `upsert`, `findByUri`, `updateLastWrittenAt`, `deleteById`, `getAllOnce`.
- `YotoDatabase`: `@Database(entities = [SavedCardEntity::class], version = 1, exportSchema = true)`.
- `VaultBackupCodec`: `@Serializable data class VaultBackupEnvelope(val schemaVersion: Int = 1, val exportedAt: Long, val cards: List<VaultBackupCard>)`; проверява `schemaVersion == 1`.
- `VaultRepository.importBackupJson`: декодира, проверява за вече съществуващ `yotoUri` (при съвпадение пропуска или запазва съществуващия без дублиране) и връща броя новодобавени карти.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.data.vault.*"`
Expected: PASS (5 tests passed).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/data/ app/src/test/java/com/yotomaker/app/data/
git commit -m "feat(vault): add Room database and JSON backup import/export"
```

---

### Task 6: `NfcReaderController`, `AppContainer` & 4-Tab Compose Navigation Shell

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/nfc/NfcReaderController.kt`
- Create: `app/src/main/java/com/yotomaker/app/AppContainer.kt`
- Modify: `app/src/main/java/com/yotomaker/app/YotoMakerApplication.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/theme/YotoMakerTheme.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/navigation/YotoNavHost.kt`
- Modify: `app/src/main/java/com/yotomaker/app/MainActivity.kt`

**Interfaces:**
- Consumes: `ChipInspector`, `YotoNdefCodec`, `Mf0Ul11Formatter`, `CardWriter`, `VaultRepository`.
- Produces:
  - `class NfcReaderController { val tagEvents: SharedFlow<NfcTagTransport>; val nfcAvailable: Boolean; val nfcEnabled: Boolean; fun startReader(activity: Activity); fun stopReader(activity: Activity) }`
  - `class AppContainer(context: Context)` (държи singleton зависимостите: `database`, `vaultRepository`, `chipInspector`, `ndefCodec`, `formatter`, `cardWriter`, `nfcReaderController`).
  - `enum class MainTab(val route: String, val label: String)` (`CLONE("clone", "Копирай")`, `VAULT("vault", "Библиотека")`, `CREATE("create", "Създай")`, `INSPECTOR("inspector", "Инспектор")`).

- [ ] **Step 1: Създай `NfcReaderController.kt`**

Използва `NfcAdapter.getDefaultAdapter(context)`, в `startReader(activity)` пуска `enableReaderMode` с `NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK` и излъчва `AndroidNfcATransport(nfcA)` в `MutableSharedFlow` на `Dispatchers.IO` (с коректно `stopReader` в `onPause` / `DisposableEffect`).

- [ ] **Step 2: Създай `AppContainer.kt` и свържи с `YotoMakerApplication.kt`**

`YotoMakerApplication` инициализира `lateinit var container: AppContainer` в `onCreate()`.

- [ ] **Step 3: Създай `YotoMakerTheme.kt` и `YotoNavHost.kt` и обнови `MainActivity.kt`**

- Material 3 `Scaffold` с `NavigationBar` с 4-те таба (`Копирай`, `Библиотека`, `Създай`, `Инспектор`).
- Таб `Създай` засега показва чист Phase-2 placeholder на български (*„Създаване и качване на Yoto плейлисти — идва във Фаза 2“*), а останалите 3 таба приемат composable слотове.
- `MainActivity` управлява `NfcReaderController.startReader(this)` / `stopReader(this)` в `onResume` / `onPause` и подава `AppContainer` към `YotoNavHost`.

- [ ] **Step 4: Провери компилацията и тестовете**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS (`BUILD SUCCESSFUL`).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/
git commit -m "feat(app): add NfcReaderController, AppContainer and 4-tab Material 3 navigation"
```

---

### Task 7: Phase 1 Compose Screens (`Копирай`, `Библиотека`, `Инспектор`) & End-to-End Verification

**Files:**
- Create: `app/src/main/java/com/yotomaker/app/ui/clone/CloneViewModel.kt`, `CloneScreen.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/vault/VaultViewModel.kt`, `VaultScreen.kt`
- Create: `app/src/main/java/com/yotomaker/app/ui/inspector/InspectorViewModel.kt`, `InspectorScreen.kt`
- Modify: `app/src/main/java/com/yotomaker/app/ui/navigation/YotoNavHost.kt`
- Test: `app/src/test/java/com/yotomaker/app/ui/clone/CloneViewModelTest.kt`
- Test: `app/src/test/java/com/yotomaker/app/ui/vault/VaultViewModelTest.kt`

**Interfaces:**
- Consumes: `CardWriter`, `ChipInspector`, `Mf0Ul11Formatter`, `VaultRepository`, `NfcReaderController`.
- Produces:
  - `CloneViewModel`: управлява състоянието на 2-стъпковия Clone Wizard (`WAIT_SOURCE`, `READY_TO_WRITE`, `WRITE_SUCCESS`, `ERROR`), запазва `sourceTagUid` за защита на оригинала, поддържа `saveSourceToVault(title)`, `preparePrefill(title: String?, yotoPlaylistId: String?)` (за Фаза 2 handoff).
  - `VaultViewModel`: търсене, 1-tap write modal (при активен write target слуша `nfcReaderController.tagEvents` и вика `CardWriter.writeYotoCard`), редакция, изтриване, SAF export/import.
  - `InspectorViewModel`: показва `ChipInspectionResult` + декодиран NDEF (ако има) и бутон „Форматирай празна карта (0xA2)“ за `COMPATIBLE_MF0UL11`.

- [ ] **Step 1: Напиши failing тестове `CloneViewModelTest.kt` и `VaultViewModelTest.kt`**

Включи тестове за:
- `CloneViewModel reads bridge card in step 1, blocks writing back to same UID in step 2, and succeeds on distinct blank MF0UL11`
- `CloneViewModel exposes Wi-Fi Download Quirk reminder after successful write`
- `VaultViewModel search filters saved cards and 1-tap write updates lastWrittenAt`

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.yotomaker.app.ui.*"`
Expected: FAIL (unresolved `CloneViewModel`, `VaultViewModel`).

- [ ] **Step 3: Имплементирай `CloneViewModel` + `CloneScreen`, `VaultViewModel` + `VaultScreen`, `InspectorViewModel` + `InspectorScreen` и ги свържи в `YotoNavHost.kt`**

- Всички текстове на български, точни предупреждения при несъвместим чип, червена карта за защита на оригинала по UID, напомняне за Wi-Fi кеш след успешен запис, SAF `CreateDocument("application/json")` и `OpenDocument` за Vault бекъп.
- При липса/изключен NFC показва банер в горната част с бутон към `Settings.ACTION_NFC_SETTINGS`.

- [ ] **Step 4: Изпълни пълния тест и APK билд**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS — всички unit тестове (Tasks 1–7) преминават успешно и се генерира `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/yotomaker/app/ app/src/test/java/com/yotomaker/app/
git commit -m "feat(ui): implement Phase 1 Clone, Vault and Inspector screens"
```

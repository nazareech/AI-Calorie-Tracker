# NutriKey — Local-First BYOK AI Calorie & Nutrition Tracker

**NutriKey** is a 100% **Local-First**, **Zero-Backend**, **Bring-Your-Own-Key (BYOK)** AI nutrition, hydration, activity, and progress tracker built with **Kotlin Multiplatform (KMP)** and **truly native UIs** (**Jetpack Compose + Material 3** on Android, **SwiftUI** on iOS via **Touchlab SKIE**).

No accounts, no cloud database, no subscription middleware, and no proxy servers: every meal photo, weight log, chat message, and API key stays strictly on your device, and AI requests go directly from the device to the AI provider of your choice.

---

## Core Architectural Principles

- **100% Local-First & Zero-Backend (BYOK):** Zero proprietary backend, auth server, cloud database, or AI proxy. All data lives locally in **Room KMP** (`BundledSQLiteDriver`) and all secrets stay in hardware-backed OS key stores (**Android Keystore + Tink AEAD** / **iOS Keychain**).
- **Shared KMP Core + Native Platform UIs:** All domain calculators, Room entities/DAOs, repositories, Ktor clients, AI adapters, prompts, cryptography, and MVI ViewModels live in `shared/commonMain`. Android (`androidApp`) uses Jetpack Compose (Material 3) & Jetpack Glance; iOS (`iosApp`) uses SwiftUI & WidgetKit/AppIntents connected through **Touchlab SKIE**.
- **7 AI Providers via 3 Unified Adapters:** One active provider across the entire app, served cleanly by `OpenAiCompatibleAdapter`, `GeminiAdapter`, and `ClaudeAdapter`.
- **Zero Background AI Calls:** Weekly local notifications (`WorkManager` on Android, `UNUserNotificationCenter` on iOS) operate 100% offline. Monday's weekly review notification opens `nutrikey://weekly-report/generate`, where 7-day analytics render instantaneously from Room and AI narrative generation runs **strictly in foreground** when tapped.
- **Non-Destructive Progress Controls:** Toggling `progressTrackingEnabled` off immediately cancels both weekly local notifications and hides the Progress tab and weekly prompt banner without ever deleting historical `weight_logs` or `weekly_reports`.

---

## Supported AI Providers (BYOK)

NutriKey supports **7 major AI providers** through **3 clean Ktor adapters**, with automatic input sanitization, JSON response cleanup (including single automatic retry on malformed JSON), secret redaction in HTTP logs, and typed error mapping:

| Adapter | Provider | Default Model | Vision Support | Endpoint Auth |
| :--- | :--- | :--- | :---: | :--- |
| `GeminiAdapter` | **Google Gemini** | `gemini-flash-latest` (`gemini-2.5-flash`, `gemini-2.5-pro`) | Yes | `x-goog-api-key` header |
| `OpenAiCompatibleAdapter` | **OpenAI (ChatGPT)** | `gpt-4o-mini` (`gpt-4.1-mini`, `gpt-4o`) | Yes | `Authorization: Bearer` |
| `OpenAiCompatibleAdapter` | **Kimi (Moonshot AI)** | `moonshot-v1-8k-vision-preview` (`moonshot-v1-8k`) | Model-dependent | `Authorization: Bearer` |
| `OpenAiCompatibleAdapter` | **DeepSeek** | `deepseek-chat` (`deepseek-reasoner`) | Text-only | `Authorization: Bearer` |
| `OpenAiCompatibleAdapter` | **Qwen (Alibaba DashScope)** | `qwen-vl-max` (`qwen-vl-plus`, `qwen-plus`) | Model-dependent | `Authorization: Bearer` |
| `OpenAiCompatibleAdapter` | **Groq** | `qwen/qwen3.8-27b` (`openai/gpt-oss-120b`, `openai/gpt-oss-20b`) | Model-dependent | `Authorization: Bearer` |
| `ClaudeAdapter` | **Anthropic Claude** | `claude-sonnet-4-20250514` (`claude-3-5-haiku-20241022`) | Yes | `x-api-key` + `anthropic-version` |

> When a text-only model (`supportsVision == false`, such as `deepseek-chat`) is active, photo analysis is gracefully gated in the UI with a helpful banner while text AI meal analysis, barcode scanning, AI chat with Function Calling, and weekly AI reports continue working seamlessly.

---

## Features

### 1. Personalized Targets & Historical Snapshots
- **Mifflin–St Jeor** BMR/TDEE calculator supporting biological sex, age, height, weight, 5 activity levels, and goal presets (*Lose*, *Maintain*, *Gain*) with clinical safety floors (1200 kcal female / 1500 kcal male).
- Automatic protein/fat/carb split and hydration goal calculation.
- Daily target snapshots (`daily_target_snapshots`) preserve historical goals when your weight or targets change in the future.

### 2. Four Ways to Log Meals (Draft → Edit/Scale → Save)
1. **Photo AI Analysis:** Compresses meal images locally (`max 1024px`, JPEG 80%, EXIF rotation corrected), supports user clarifications (e.g., *"180g chicken breast, cooked dry without oil"*), and extracts dish macros + per-ingredient breakdown.
2. **Text AI Analysis:** Natural-language meal logging into structured editable macro drafts.
3. **Barcode Scanner + Open Food Facts:** Native **CameraX + ML Kit** (Android) and **AVFoundation** (iOS) barcode scanning backed by Open Food Facts API v2 with local Room caching (`barcode_products_cache`) and manual fallback.
4. **Manual Entry:** Full offline meal creation with portion scaling and ingredient editing.

### 3. AI Nutrition Coach with Function Calling & Instant Undo
- Context-aware chat receiving today's calorie/macro consumption, remaining targets, water intake, steps/activity, and recent history.
- Structured tool calling (`log_meal`, `log_water`, `log_weight`) across all 3 AI adapters with local range validation before writing to Room.
- Interactive action cards linked via `linked_entity_id` allow one-tap **Undo** (reverting meals, water entries, or weight logs and recalculating targets atomically).

### 4. Offline & AI Weekly Reviews (Mon–Sun)
- Instant **100% offline** aggregation (`WeeklyStatsAggregator`) over completed Monday–Sunday weeks: average/daily calorie chart vs. target, macro adherence, consistency score, hydration, steps, and weight trend.
- Optional quick weigh-in prompt before generating the foreground Markdown AI summary (`GenerateWeeklyReportUseCase`) cached locally in Room.

### 5. Fitness Integration & Burned Calories Toggle
- **Android:** Health Connect (`StepsRecord`, `ActiveCaloriesBurnedRecord`) with automatic fallback to hardware `SensorManager` (`TYPE_STEP_COUNTER`).
- **iOS:** HealthKit (`HKQuantityTypeIdentifier.stepCount`, `.activeEnergyBurned`) with automatic fallback to `CMPedometer`.
- Configurable `addBurnedCaloriesToTarget` switch dynamically adjusts daily calorie targets and refreshes widgets immediately.

### 6. Interactive Home Screen Widgets
- **Android:** Jetpack Glance (`DailyProgressGlanceWidget`, Medium & Large) with direct `+250 ml` water button (`ActionCallback`) that updates Room and refreshes the widget without opening the app, plus midnight refresh (`WorkManager`) and deep-link taps.
- **iOS:** WidgetKit + `AppIntents` (`NutriKeyWidgetExtension`, `.systemMedium` & `.systemLarge`) sharing snapshots through App Group `group.com.nazareech.nutrikey.shared` with interactive `+250 ml` hydration logging (`AddWaterIntent`) reconciled on app foreground.

### 7. Local JSON Backup & Serverless E2EE Friends (Nostr NIP-78)
- **Transactional JSON Backup:** Exports all 13 local Room tables into a versioned `nutrikey_backup_YYYY-MM-DD.json` via Android SAF (`CreateDocument` / `OpenDocument`) or iOS `UIDocumentPicker` (`UTType.json`). **API keys and private keys are never exported.** Imports validate `schemaVersion`, preview record counts, and execute in a single atomic SQLite transaction with full rollback on error (`REPLACE_ALL` or `MERGE`).
- **Serverless E2EE Friends Sync:** Pure-Kotlin `secp256k1` keypair generation, QR code contact exchange (`nutrikey://friend?pub=<hex>&name=<nickname>`), ECDH + HKDF-SHA256 + AES-256-GCM encryption, and BIP-340 Schnorr-signed Nostr NIP-78 replaceable events (`kind: 30078`) over public WebSocket relays. Only encrypted aggregate daily metrics (calories %, protein %, water %, steps, streak — with optional exact-number privacy toggle) are ever transmitted.

### 8. Full Trilingual Localization (`uk`, `en`, `pl`)
- Instant language switching across **Ukrainian**, **English**, and **Polish** covering native UI strings, home-screen widget labels, offline local push notifications, and AI prompt response language (`AppLanguage.aiLanguageName`).

---

## Architecture Overview

```mermaid
flowchart TB
    subgraph Android["androidApp (Native Android)"]
        Compose["Jetpack Compose (Material 3)<br/>Onboarding, 5 Tabs, AddMeal, WeeklyReport"]
        Glance["Jetpack Glance Widget<br/>Medium / Large + '+250 ml' ActionCallback"]
        AndroidSensors["CameraX + ML Kit / ZXing / SAF"]
    end

    subgraph iOS["iosApp (Native iOS via XcodeGen)"]
        SwiftUI["SwiftUI Views<br/>Onboarding, 5 Tabs, AddMeal, WeeklyReport"]
        WidgetKit["NutriKeyWidgetExtension<br/>WidgetKit + AppIntents (App Group)"]
        iOSSensors["AVFoundation / PhotosUI / DocumentPicker"]
    end

    subgraph Shared["shared (Kotlin Multiplatform + Touchlab SKIE)"]
        Presentation["Shared MVI ViewModels (StateFlow)<br/>AppLaunch, Onboarding, Dashboard, AddMeal,<br/>Chat, Progress, WeeklyReport, Friends, Settings"]
        Domain["Domain Layer<br/>NutritionCalculator, UseCases, AiToolExecutor,<br/>WeeklyStatsAggregator, PromptBuilder"]
        Data["Data Layer<br/>Room KMP (13 Entities, BundledSQLiteDriver)<br/>AiProviderRepository, JsonBackupManager,<br/>WidgetSnapshotPublisher, OpenFoodFactsClient"]
        AI["3 Unified AI Adapters (Ktor Client)<br/>OpenAiCompatibleAdapter | GeminiAdapter | ClaudeAdapter"]
        Crypto["Pure-Kotlin Crypto & Nostr NIP-78<br/>secp256k1 ECDH, BIP-340 Schnorr, AES-256-GCM"]
        ExpectActual["Platform Bridges (expect/actual)<br/>Keystore/Keychain, Health Connect/HealthKit,<br/>WorkManager/UNUserNotificationCenter, Glance/WidgetKit"]
    end

    Compose --> Presentation
    Glance --> Data
    SwiftUI -->|"Touchlab SKIE"| Presentation
    WidgetKit -->|"App Group JSON"| ExpectActual
    Presentation --> Domain
    Domain --> Data
    Domain --> AI
    Domain --> Crypto
    Data --> ExpectActual
```

### Module Layout

```text
├── shared/
│   ├── src/commonMain/kotlin/com/nazareech/nutrikey/shared/
│   │   ├── core/          # Crypto, fitness contracts, localization, media, notifications, time
│   │   ├── data/          # Room KMP entities/DAOs, repositories, 3 AI adapters, OFF, Nostr, backup, widget
│   │   ├── di/            # Koin modules (Core, Database, Ai, Domain, Presentation)
│   │   ├── domain/        # NutritionCalculator, models, prompts, chat tools, weekly aggregator, UseCases
│   │   └── presentation/  # 9 SKIE-friendly ViewModels + DeepLinkParser + PresentationError
│   ├── src/androidMain/   # Tink Keystore, Health Connect/SensorManager, WorkManager, OkHttp, ImageCompressor
│   ├── src/iosMain/       # Keychain, HealthKit/CMPedometer, UNUserNotificationCenter, Darwin, KoinHelper
│   ├── src/commonTest/    # Pure-KMP unit tests (calculators, adapters, crypto, ViewModels, policies)
│   └── src/androidHostTest/ # Room KMP integration tests (Wasm SQLite driver, backup, chat tools, widgets)
├── androidApp/            # Jetpack Compose Material 3 app, CameraX/ML Kit scanner, Jetpack Glance widget
└── iosApp/                # SwiftUI app, NutriKeyWidgetExtension, project.yml (XcodeGen, no CocoaPods)
```

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language & Build** | Kotlin `2.3.21`, Gradle `9.6`, AGP `9.4.1`, KSP `2.3.12` |
| **KMP Interop** | Touchlab SKIE `0.10.16`, Koin `4.2.2` |
| **Local Database** | AndroidX Room KMP `2.8.5`, `androidx.sqlite:sqlite-bundled:2.7.1` (`SQLITE_OPEN_FULLMUTEX`, FK enforcement) |
| **Networking & Serialization** | Ktor Client `3.1.0` (OkHttp / Darwin / WebSockets), `kotlinx.serialization 1.8.0`, `kotlinx.datetime 0.7.1` |
| **Android UI & Platform** | Jetpack Compose BOM `2026.06.01` (Material 3), Navigation Compose `2.9.7`, Jetpack Glance `1.1.1`, Health Connect `1.1.0`, WorkManager `2.11.0`, CameraX `1.5.2`, ML Kit Barcode `17.3.0`, ZXing `3.5.3`, Google Tink `1.24.0` |
| **iOS UI & Platform** | SwiftUI (iOS 16+), WidgetKit + AppIntents, HealthKit, CoreMotion (`CMPedometer`), AVFoundation, CoreImage, Keychain Services, XcodeGen |

---

## Deep Links (`nutrikey://`)

Both Android (`MainActivity` intent filters) and iOS (`NutriKeyApp.onOpenURL`) route through the shared `DeepLinkParser`:

| URI | Destination |
| :--- | :--- |
| `nutrikey://dashboard` | Today's Dashboard |
| `nutrikey://add-meal?mode=photo` | Add Meal screen (`photo`, `text`, `barcode`, or `manual`) |
| `nutrikey://update-progress` | Progress tab with quick weight-logging dialog opened |
| `nutrikey://weekly-report/generate` | Weekly Report screen for the previous completed week (Mon–Sun) |
| `nutrikey://friend?pub=<64-hex>&name=<nickname>` | Friends tab with pre-filled friend invite confirmation |

---

## Getting Started & Build Instructions

### Prerequisites
- **JDK 17+** (recommended: JDK 21)
- **Android Studio** (Meerkat / Narwhal or newer) with Android SDK 36
- **macOS + Xcode 16+ + XcodeGen** (`brew install xcodegen`) for iOS builds

### 1. Android Build & Verification

```bash
# Run shared unit & Room KMP integration tests on JVM host
./gradlew :shared:testAndroidHostTest

# Assemble debug APK
./gradlew :androidApp:assembleDebug

# Run Android Lint checks
./gradlew :androidApp:lintDebug
```

Open the project root in Android Studio and run the `androidApp` configuration on an emulator or physical Android device (API 26+).

### 2. iOS Build & Verification (macOS only, XcodeGen — no CocoaPods)

```bash
# 1. Generate NutriKey.xcodeproj from iosApp/project.yml
cd iosApp
xcodegen generate

# 2. Open in Xcode (or build via xcodebuild)
open NutriKey.xcodeproj
```

Xcode automatically invokes `./gradlew :shared:embedAndSignAppleFrameworkForXcode` during the pre-build phase to compile and embed `Shared.framework` (with Touchlab SKIE Swift bindings) for both `iosApp` and `NutriKeyWidgetExtension`.

To run shared KMP tests on the iOS Simulator on macOS:

```bash
./gradlew :shared:iosSimulatorArm64Test
```

### 3. Configuring an AI Provider (BYOK)
1. Complete the initial onboarding flow to compute your personalized daily targets.
2. Open **Settings → AI Provider (BYOK)**, select one of the 7 supported providers (e.g., Google Gemini with default `gemini-flash-latest` or Groq with `qwen/qwen3.8-27b`), and paste your API key.
3. Tap **Test Connection** to verify credentials directly against the provider API, then **Save & Activate**.

---

## Security & Privacy Model

- **Hardware-Backed Secret Storage:** API keys (`ai_key_<PROVIDER>`) and your Nostr identity private key (`friend_sync_privkey`) are encrypted with **Android Keystore + Tink AEAD** (Android) or stored in **iOS Keychain** (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`) — never in Room SQLite, `SharedPreferences`, `UserDefaults`, or JSON backups.
- **Strict Log Redaction:** Ktor's `Logging` plugin sanitizes `Authorization`, `x-api-key`, and `x-goog-api-key` headers and redacts any `?key=` query token before emitting logs.
- **Minimal E2EE Friend Payloads:** Public Nostr relays only receive AES-256-GCM ciphertext of aggregated daily completion percentages, steps, and streak — never meal photos, chat transcripts, notes, or exact body weight.

---

## Medical Disclaimer

> **NutriKey is intended strictly for informational and personal nutrition/fitness tracking purposes.** Nutritional estimates generated by third-party AI models, calorie/macro calculations (Mifflin–St Jeor), and weekly AI summaries are approximations and **do not constitute medical, clinical, or dietary advice, diagnosis, or treatment**. Always consult a qualified healthcare professional or registered dietitian before making significant changes to your diet, exercise routine, or health regimen.

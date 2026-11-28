# AGENTS.md — Інструкції та правила розробки для AI-агента

Цей документ визначає обов'язкові правила, архітектурні обмеження, Git-політику та робочий процес для AI-агента, який реалізує проєкт **`NutriKey`** (Kotlin Multiplatform AI Calorie Tracker).

> **Єдине джерело істини (Single Source of Truth):** `TECHNICAL_SPECIFICATION.md`.
> Перед початком будь-якої фази або задачі агент **зобов'язаний** звіритися з відповідним розділом `TECHNICAL_SPECIFICATION.md`. Якщо виникає суперечність між припущенням агента та специфікацією — пріоритет завжди має специфікація.

## 1. Непорушні архітектурні інваріанти

Порушення будь-якого з цих правил вважається критичним дефектом:

1. **100% Local-First та BYOK (без власного бекенду):**
   * Не створювати жодного власного сервера, Firebase Auth, Firestore, Supabase, FCM або проміжного AI-проксі.
   * Усі AI-запити виконуються напряму з пристрою на API обраного користувачем провайдера.

2. **Нативний UI + Спільне KMP-ядро:**
   * Android UI пишеться виключно на **Jetpack Compose (Material 3)** у модулі `androidApp`.
   * iOS UI пишеться виключно на **SwiftUI** у модулі `iosApp`, підключаючись до `shared` через **Touchlab SKIE**.
   * **Заборонено** додавати Compose Multiplatform UI у `shared`.
   * Уся бізнес-логіка, БД, мережеві клієнти, промпти, калькулятори, криптографія та ViewModel-логіка живуть у `shared/commonMain`.

3. **Єдиний активний AI-провайдер через 3 адаптери:**
   * Вся підтримка 6 провайдерів (`OPENAI`, `GEMINI`, `CLAUDE`, `KIMI`, `DEEPSEEK`, `QWEN`) має бути реалізована рівно через **3 адаптери**: `OpenAiCompatibleAdapter`, `GeminiAdapter`, `ClaudeAdapter`.
   * У будь-який момент активним є рівно один провайдер на весь застосунок.
   * Якщо активна модель має `supportsVision == false` (наприклад, `deepseek-chat`), фото-аналіз коректно блокується в UI із підказкою, але текстовий AI-ввід, штрих-код, чат із Function Calling та тижневі звіти працюють повноцінно.

4. **Zero Background AI Calls (заборона фонових AI-запитів):**
   * Жоден фоновий процес (`WorkManager`, `BGAppRefreshTask`, `AlarmManager`) не має права викликати `AiProvider` або звертатися до зовнішніх AI API.
   * Щотижневі push-сповіщення є 100% локальними (офлайн). Понеділкове сповіщення відкриває екран `nutrikey://weekly-report/generate`, де локальна статистика рахується з Room миттєво, а AI-звіт генерується **виключно у foreground** після натискання кнопки користувачем.

5. **Керування відстеженням прогресу (`progressTrackingEnabled`):**
   * Вимкнення `progressTrackingEnabled` має негайно скасовувати обидва типи щотижневих локальних сповіщень (`weekly_progress_reminder` та `weekly_report_prompt`), ховати банер тижневого звіту та переводити вкладку «Прогрес» у вимкнений стан.
   * Історичні дані (`weight_logs`, `weekly_reports`) при цьому **ніколи не видаляються**.

6. **Синхронізація інтерактивного віджета:**
   * Кожна мутація даних за поточний день (їжа, вода, вага/перерахунок норм, перемикач `addBurnedCaloriesToTarget`, зміна мови, імпорт бекапу) повинна викликати `WidgetSnapshotPublisher.publishTodaySnapshot()`.
   * Кнопка `+250 ml` на віджеті (Jetpack Glance / WidgetKit `AppIntent`) має працювати без відкриття основного UI.

7. **Локальна БД — Room KMP:**
   * Використовувати виключно **Room KMP** (`androidx.room`) із `BundledSQLiteDriver` та схемою, визначеною в Розділі 4 `TECHNICAL_SPECIFICATION.md`.

## 2. Правила безпеки та приватності (Security Guardrails)

* **Зберігання секретів:** API-ключі AI (`ai_key_<PROVIDER>`) та приватний ключ синхронізації друзів (`friend_sync_privkey`) зберігаються **тільки** через `SecureKeyStorage` (Android Keystore / iOS Keychain). Категорично заборонено зберігати їх у Room SQLite, DataStore, `UserDefaults`, логах або хардкодити в коді.
* **Маскування логів:** У Ktor `Logging` обов'язково приховувати заголовки `Authorization`, `x-api-key` та query-параметр `key` (для Gemini). Ніколи не виводити API-ключі чи приватні ключі у `println` / `Log` / `NSLog`.
* **JSON-бекапи:**
  * API-ключі AI **ніколи** не експортуються у JSON-бекап.
  * Імпорт JSON-бекапу обов'язково перевіряє `schemaVersion` та виконується в одній SQLite-транзакції (`withTransaction`) із повним rollback у разі помилки.
* **E2EE для друзів (Nostr NIP-78):**
  * На публічні релеї (`kind: 30078`) дозволено відправляти лише зашифровані (ECDH + AES-256-GCM) агреговані метрики дня.
  * Заборонено передавати фото страв, історію чату, текстові нотатки чи точну вагу користувача.
* **Безпека AI Function Calling:**
  * Усі параметри tool calls (`log_meal`, `log_water`, `log_weight`) перед записом у Room мають проходити локальну валідацію діапазонів (наприклад, калорії $\ge 0$, вода $1\text{--}5000\text{ ml}$, вага $30\text{--}300\text{ kg}$).
  * Кожна автоматична дія чату повинна зберігати `linked_entity_id` для миттєвого `Undo` з UI.

## 3. Стандарти коду та технологічні правила

### 3.1. `shared/commonMain` (Kotlin Multiplatform)

* **Чистий мультиплатформний код:** Жодних імпортів `java.*`, `android.*`, `UIKit.*` чи `Foundation.*` у `commonMain`. Для часу використовувати лише `kotlinx-datetime`, для JSON — `kotlinx.serialization`, для HTTP/WS — `Ktor Client`, для DI — `Koin`.
* **Формат дат:** Усі поля `date` у БД, DTO та бекапах мають формат ISO `YYYY-MM-DD` у локальному часовому поясі пристрою.
* **Стан UI (MVI / Unidirectional Data Flow):**
  * Спільні ViewModel експонують один іммутабельний `StateFlow<UiState>` та одноразові події (`SharedFlow<UiEffect>` або `Channel`).
  * Всі моделі стану, призначені для SwiftUI через SKIE, мають бути простими `data class` та `sealed interface` / `sealed class` без складних вкладених дженериків.
* **Обробка помилок AI:**
  * Усі мережеві та провайдерські винятки перехоплюються в адаптерах і повертаються як `Result<T>` із типізованим `AiError` (`InvalidApiKey`, `QuotaOrRateLimitExceeded`, `VisionNotSupported`, `NetworkUnavailable`, `MalformedResponse`).
  * Перед десеріалізацією JSON від LLM завжди застосовувати санітизатор (видалення обгорток ```` ```json ```` / ```` ``` ````) і налаштування `Json { ignoreUnknownKeys = true; isLenient = true }`. При `MalformedResponse` робити рівно 1 автоматичний retry.

### 3.2. Локалізація (`uk`, `en`, `pl`)

* **Нуль хардкоду текстів у UI:** Усі рядки інтерфейсу, підписи віджетів та тексти локальних push-сповіщень мають бути локалізовані на всі 3 мови (`uk`, `en`, `pl`).
* **Мова відповідей AI:** Кожен виклик `PromptBuilder` зобов'язаний підставляти поточну активну `AppLanguage.aiLanguageName` (`Ukrainian`, `English`, `Polish`).

### 3.3. Нативні модулі (`androidApp`, `iosApp`)

* **Тонкий UI-шар:** Composable-екрани та SwiftUI View не містять бізнес-логіки, формул БЖВ чи прямих запитів до Room/Ktor — вони лише рендерять стан із спільного ViewModel та передають інтенти користувача.
* **Android:** Дотримуватися Material 3, runtime-дозволів (`CAMERA`, `ACTIVITY_RECOGNITION`, `POST_NOTIFICATIONS` для API 33+, Health Connect permissions) та підтримувати навігацію за Deep Links (`nutrikey://dashboard`, `nutrikey://add-meal?mode=photo`, `nutrikey://update-progress`, `nutrikey://weekly-report/generate`, `nutrikey://friend`).
* **iOS:** Дотримуватися Human Interface Guidelines, налаштувати App Group (`group.com.nazareech.nutrikey.shared`) між `iosApp` та `NutriKeyWidgetExtension`, додати всі необхідні ключі в `Info.plist` (`NSCameraUsageDescription`, `NSHealthShareUsageDescription`, `NSMotionUsageDescription`, URL scheme `nutrikey`).
* **Конфігурація iOS-проєкту (`XcodeGen`, без CocoaPods):** Конфігурація таргетів (`iosApp`, `NutriKeyWidgetExtension`), файлів `.swift`, App Groups і build phases описується декларативно у `iosApp/project.yml` для генерації `.xcodeproj` на macOS через `xcodegen generate`. Не використовувати CocoaPods; зв'язку між `:shared` та `iosApp` налаштовувати виключно через `:shared:embedAndSignAppleFrameworkForXcode` / `XCFramework`.

## 4. Git Workflow, стратегія гілок та Conventional Commits

Репозиторій ведеться за професійним стандартом **GitFlow** + **Conventional Commits 1.0.0**, оскільки історія комітів і гілок є частиною інженерного портфоліо на GitHub.

### 4.1. Стратегія гілок (Branching Strategy)

| Гілка | Базується на | Призначення та правила |
| ----- | ----- | ----- |
| `master` | — | Стабільна релізна гілка. **Прямі коміти заборонені** (окрім першого ініціалізаційного коміту). Оновлюється лише через `--no-ff` merge із `develop` (або `release/*` / `hotfix/*`) після повного проходження тестів і перевірки збірки. |
| `develop` | `master` | Основна інтеграційна гілка розробки. Усі завершені фічі, виправлення та фази зливаються сюди. |
| `feat/<scope>-<short-name>` | `develop` | Розробка нової функціональності або підзадачі фази (наприклад, `feat/room-database-schema`, `feat/ai-adapters`, `feat/android-glance-widget`). |
| `fix/<scope>-<short-name>` | `develop` | Виправлення дефектів у поточній розробці (наприклад, `fix/ai-json-sanitizer`). |
| `refactor/<scope>-<short-name>` | `develop` | Рефакторинг без зміни зовнішньої поведінки. |
| `test/<scope>-<short-name>` | `develop` | Додавання або розширення тестів. |
| `docs/<short-name>` | `develop` | Оновлення специфікації, `README.md`, `AGENTS.md`. |
| `chore/<short-name>` | `develop` | Налаштування Gradle, `.gitignore`, залежностей, CI. |
| `release/v<X.Y.Z>` | `develop` | Підготовка релізу (фінальне полірування, версії, changelog) перед злиттям у `master` та `develop` і створенням тегу `vX.Y.Z`. |
| `hotfix/<short-name>` | `master` | Термінові виправлення для стабільної версії з обов'язковим злиттям назад у `master` і `develop`. |

#### Ініціалізація репозиторію (виконується на старті, якщо гілки ще не створені)

1. Перевірити/створити коректний `.gitignore` для KMP, Android (Gradle, `.gradle/`, `build/`, `local.properties`, `*.keystore`, `*.jks`) та iOS (`DerivedData/`, `*.xcuserstate`, `Pods/`, `.DS_Store`).
2. Зробити базовий коміт у `master` (наприклад, `chore(repo): initialize project structure and documentation`).
3. Створити інтеграційну гілку `develop` від `master` (`git checkout -b develop`).
4. Для кожної логічної задачі створювати окрему робочу гілку від `develop`, робити атомарні коміти, після проходження тестів зливати її в `develop` (`git merge --no-ff <branch>`) і видаляти локальну робочу гілку (`git branch -d <branch>`).
5. У `master` виконувати merge лише на стабільних віхах (наприклад, завершення MVP / реліз `v1.0.0`) із тегуванням (`git tag -a v1.0.0 -m "Release v1.0.0"`).

### 4.2. Політика комітів (Conventional Commits)

Кожен коміт **зобов'язаний** містити структурований **Summary** (заголовок) та змістовний **Description** (тіло коміту):

```text
<type>(<scope>): <summary>

<description>

[optional footer(s)]
```

#### Дозволені типи (`type`)

* `feat` — нова функціональність або компонент для користувача/системи.
* `fix` — виправлення помилки.
* `refactor` — зміна структури коду без додавання фіч і без виправлення багів.
* `test` — додавання або оновлення тестів (`commonTest`, UI/інтеграційні тести).
* `docs` — зміни в документації (`TECHNICAL_SPECIFICATION.md`, `AGENTS.md`, `README.md`).
* `build` — зміни в системі збірки, Gradle, версіях залежностей, Xcode-конфігурації.
* `ci` — конфігурація CI/CD (GitHub Actions тощо).
* `perf` — оптимізація продуктивності або споживання пам'яті/токенів.
* `style` — форматування коду (відступи, імпорти) без зміни логіки.
* `chore` — допоміжні задачі (налаштування `.gitignore`, скрипти, шаблони).
* `revert` — відкат попереднього коміту.

#### Рекомендовані скоупи (`scope`)

`repo`, `shared`, `domain`, `room`, `ai`, `chat`, `weekly`, `barcode`, `fitness`, `friends`, `backup`, `widget`, `notifications`, `android`, `ios`, `l10n`, `deps`, `docs`.

#### Вимоги до Summary та Description

* **Мова комітів:** Англійська (індустріальний стандарт для відкритого GitHub-портфоліо).
* **Summary (1-й рядок):**
  * Наказовий спосіб (imperative mood): `implement`, `add`, `fix`, `update` (не `implemented`, не `adds`).
  * З малої літери після `<type>(<scope>): `, без крапки в кінці.
  * Довжина не більше **72 символів** (оптимально до 50).
* **Description (тіло коміту — обов'язково після порожнього рядка):**
  * Коротко й конкретно пояснює **що саме реалізовано/змінено** та **чому** (архітектурний контекст або бізнес-правило).
  * Для переліку змін використовувати маркери `-` (перенос рядків до 72–80 символів).
* **Footer (опціонально):**
  * Посилання на вимоги специфікації або фазу: `Refs: FR-4, FR-11, Phase 4`.
  * Для несумісних змін схеми/API: `BREAKING CHANGE: <опис>`.
* **Атомарність:** Один коміт = одна логічно завершена, тестована зміна. Не змішувати непов'язані рефакторинги, оновлення залежностей та нові фічі в одному коміті. Кожен коміт має залишати проєкт у стані, що компілюється.

#### Приклад еталонного коміту

```text
feat(ai): implement unified OpenAI-compatible adapter for 4 providers

Add OpenAiCompatibleAdapter in shared/commonMain to serve ChatGPT,
Kimi, DeepSeek, and Qwen through a single configurable Ktor client
with parameterized baseUrl and model capabilities.

- Support text and vision meal analysis with strict JSON sanitization
- Implement tool definitions parsing for log_meal, log_water, and log_weight
- Map HTTP 401/402/429/400 responses into typed AiError sealed hierarchy
- Add Ktor MockEngine unit tests in commonTest covering retry logic

Refs: FR-3, FR-4, FR-5, Phase 2
```

## 5. Робочий протокол агента (Workflow)

Агент працює суворо ітеративно за фазами з Розділу 9 `TECHNICAL_SPECIFICATION.md` (**Phase 1 -> Phase 6**).

### Алгоритм виконання кожної підзадачі

1. **Гілка:** Переконатися, що робота ведеться у відповідній робочій гілці, створеній від актуального `develop` (наприклад, `feat/domain-nutrition-calculator`).
2. **Планування:** Перед написанням коду стисло перелічити файли, які будуть створені або змінені в рамках поточної підзадачі.
3. **Реалізація:** Писати мінімальний, чистий, ідіоматичний код без заглушок `TODO()` у критичних шляхах (якщо заглушка тимчасова для наступної фази — явно задокументувати це).
4. **Тестування:** Одразу писати юніт-тести в `shared/src/commonTest` для всієї нової доменної, парсингової, криптографічної та агрегаційної логіки.
5. **Верифікація збірки:** Запустити відповідні команди перевірки перед комітом.
6. **Атомарний коміт:** Створити коміт за стандартом Conventional Commits (Summary + Description), переконавшись через `git status` та `git diff --staged`, що у коміт не потрапили зайві файли чи секрети.
7. **Інтеграція та прогрес:** Після завершення логічної одиниці злити робочу гілку в `develop` (`--no-ff`), видалити тимчасову гілку та позначити виконані пункти `[x]` у Розділі 9 `TECHNICAL_SPECIFICATION.md`.

### Обов'язкові команди верифікації

```bash
# 1. Запуск усіх юніт-тестів спільного модуля (обов'язково перед кожним комітом у shared)
./gradlew :shared:allTests

# 2. Збірка Android-додатка та перевірка компіляції Compose + Glance
./gradlew :androidApp:assembleDebug

# 3. Перевірка Android lint (перед завершенням фази UI)
./gradlew :androidApp:lintDebug

# 4. Компіляція iOS-фреймворку (якщо середовище підтримує macOS / Xcode)
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64
```

### Обмеження Windows-хосту (середовище без macOS / Xcode)

Оскільки поточна розробка ведеться на Windows без macOS та Xcode:

* **Заборонено запускати** `xcodebuild`, `pod install`, `compileKotlinIos*`, `:shared:linkDebugFrameworkIos*` та `:shared:allTests` (оскільки `allTests` підтягує iOS-тести й завантаження Kotlin/Native на Windows).
* **Заборонено використовувати CocoaPods:** інтеграція `:shared` з `iosApp` виконується виключно через `:shared:embedAndSignAppleFrameworkForXcode` / `XCFramework` і декларативний `iosApp/project.yml` (`XcodeGen`).
* **Обов'язкова верифікація на Windows:** виконувати `./gradlew :shared:testAndroidHostTest`, `./gradlew :androidApp:assembleDebug` і `./gradlew :androidApp:lintDebug`.
* **Статична перевірка та маркування iOS-коду:** для `iosMain` та `iosApp` проводити ретельну статичну перевірку відповідності `expect`/`actual` сигнатур, SKIE-сумісності, `XcodeGen`-схеми (`iosApp/project.yml`) і Swift-синтаксису, а у кожному звіті явно позначати код `iosMain` та `iosApp` тегом **`[Unverified on macOS]`**.

## 6. Обов'язкове покриття тестами (`commonTest`)

Агент **не має права** закрити відповідну фазу без зелених тестів для цих компонентів:

| Фаза | Компонент | Що має бути перевірено тестами |
| ----- | ----- | ----- |
| **Phase 1** | `NutritionCalculator` | Формула Міффліна — Сан-Жеора (чоловіки/жінки), усі 5 рівнів активності, цілі `LOSE` (із перевіркою безпечного мінімуму $1200$/$1500$ ккал), `MAINTAIN`, `GAIN`, розподіл БЖВ, формула води з округленням до $50\text{ ml}$. |
| **Phase 2** | AI Adapters + Parser | Парсинг чистого JSON та JSON у markdown-обгортці, retry при `MalformedResponse`, коректний мапінг HTTP `401`/`402`/`429`/`400` у `AiError` через Ktor `MockEngine`, маскування секретів. |
| **Phase 3** | Вага та Баркоди | Перерахунок денних норм при додаванні найновішої ваги (без перезапису історичних `DAILY_TARGET_SNAPSHOTS`); пропорційний перерахунок БЖВ продукту зі $100\text{ г}$ на довільну вагу. |
| **Phase 4** | Tool Calls & Weekly Stats | Валідація `log_meal`/`log_water`/`log_weight`, відкат `Undo`, агрегація рівно за межами тижня Пн–Нд (`WeeklyStatsAggregator`) включно з порожніми днями. |
| **Phase 5** | Widget, Backup, E2EE | Розрахунок `caloriesRemaining` (включно з перевищенням норми та перемикачем `addBurnedCaloriesToTarget`) у `WidgetDailySnapshot`; round-trip експорт/імпорт JSON без витоку API-ключів і з rollback при битому JSON; шифрування/розшифрування `FriendPayloadCrypto` (ECDH + AES-GCM). |

## 7. Чорний список дій (Strict "Do NOT")

* **НЕ** додавай залежності Compose Multiplatform (`org.jetbrains.compose`) для UI.
* **НЕ** підключай CocoaPods та **НЕ** запускай `xcodebuild`, `pod install` або `compileKotlinIos*` на Windows-хості.
* **НЕ** редагуй `project.pbxproj` вручну — описуй таргети, файли та App Groups у `iosApp/project.yml` (`XcodeGen`).
* **НЕ** змінюй схему Room БД без оновлення ER-діаграми в `TECHNICAL_SPECIFICATION.md` та коректної версії/міграції.
* **НЕ** ігноруй падаючі тести та **НЕ** видаляй/спрощуй асерти, щоб «підігнати» тест під баг.
* **НЕ** виконуй мережеві виклики у `WeeklyReminderWorker` чи `WeeklyReportPromptWorker`.
* **НЕ** вставляй захардкоджені тестові API-ключі або реальні токени у код чи тести.
* **НЕ** роби прямих комітів у `master`, не використовуй `git push --force` на `master` або `develop` і не обходь перевірки через `--no-verify`.
* **НЕ** пиши розмиті повідомлення комітів без Description (`wip`, `fix`, `update`, `changes`) і не коміть артефакти збірки (`build/`, `.gradle/`, `local.properties`, `*.keystore`).
* **НЕ** створюй «божественних» файлів на 1000+ рядків — тримай класи модульними, короткими й орієнтованими на одну відповідальність (SRP), оскільки репозиторій використовуватиметься як інженерне портфоліо на GitHub.

## 8. Формат звіту агента після кожної ітерації

Після завершення підзадачі або фази агент надає короткий структурований звіт:

1. **Що зроблено:** список створених/змінених модулів і ключових файлів.
2. **Git-статус:** активна/злита гілка, хеші та Summary виконаних Conventional Commits.
3. **Результати перевірки:** які Gradle/тестові команди виконано та їхній статус (PASS / FAIL / SKIPPED з причиною).
4. **Наступний крок:** наступний пункт з Implementation Roadmap у `TECHNICAL_SPECIFICATION.md`.
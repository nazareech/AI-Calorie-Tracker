# Технічна специфікація: AI-трекер калорій (Kotlin Multiplatform)

> **Робоча назва проєкту:** `NutriKey` 
>
> **Архітектурна модель:** 100% Local-First, BYOK (Bring Your Own Key), Serverless P2P Friend Sync
>
> **Цільові платформи:** Android (API 26+) та iOS (iOS 16+)
>
> **Призначення документа:** Вичерпне технічне завдання (SRS + Architecture Design Document) для реалізації AI-агентом та документація для GitHub-портфоліо.

---

## 1. Огляд проєкту та ключові принципи

**`NutriKey`** — кросплатформний мобільний застосунок для підрахунку калорій, макронутрієнтів (БЖВ), контролю ваги, водного балансу та фізичної активності з вбудованим AI-асистентом.

### Ключові відмінності системи

1. **BYOK (Bring Your Own Key):** Користувач додає власний API-ключ обраної нейромережі (ChatGPT, Gemini, Claude, Kimi, DeepSeek або Qwen) та активує **одного провайдера на весь застосунок**. Запити йдуть напряму з пристрою до API провайдера — без проміжних серверів і підписок.
2. **100% Local-First:** Усі дані користувача (профіль, щоденник харчування, фото страв, журнал ваги, історія чату, звіти) зберігаються локально в SQLite через **Room KMP**. Резервне копіювання реалізовано через локальний експорт/імпорт файлів JSON.
3. **Нативний UI + Спільне ядро:** Інтерфейс реалізовано нативно — **Jetpack Compose** (Android) та **SwiftUI** (iOS), тоді як бізнес-логіка, мережа, БД, AI-адаптери та ViewModel повністю спільні в модулі `shared` (`commonMain`).
4. **Інтерактивні віджети та надійні локальні сповіщення:** Нативні віджети на головний екран телефону відображають актуальні калорії, білки, вуглеводи, воду та залишок до денної цілі з можливістю швидкої взаємодії. Щотижневі локальні push-сповіщення нагадують оновити дані прогресу та заохочують у понеділок запустити генерацію тижневої статистики в активному вікні застосунку (без ненадійних фонових AI-запитів). Відстеження прогресу можна повністю вимкнути в налаштуваннях.
5. **Безсерверна синхронізація з друзями:** Обмін денним прогресом із друзями через інтернет без підняття власного бекенду — за допомогою E2EE (End-to-End Encrypted) подій через публічні децентралізовані Nostr-релеї поверх Ktor WebSockets.
6. **Активний AI-асистент:** Підтримує **Function Calling** для прямого додавання записів у щоденник із чату та формує **понеділковий аналітичний звіт** за останні 7 днів за підтвердженням користувача.

---

## 2. Архітектура системи та технологічний стек

### 2.1. Технологічний стек

| Компонент | Технологія / Бібліотека | Область застосування |
| :--- | :--- | :--- |
| **Спільне ядро** | Kotlin Multiplatform (KMP), Kotlin Coroutines & Flow | `shared/commonMain` |
| **Android UI** | Jetpack Compose (Material 3), Navigation Compose | `androidApp` |
| **iOS UI** | SwiftUI, Observation / Combine | `iosApp` |
| **KMP $\leftrightarrow$ Swift міст** | **Touchlab SKIE** | Нативна підтримка `StateFlow`, `sealed class`, `suspend` у Swift |
| **Локальна БД** | **Room KMP** (`androidx.room`) + `BundledSQLiteDriver` | `shared/commonMain` + фабрики в `androidMain`/`iosMain` |
| **Мережа та WebSockets** | **Ktor Client** (`OkHttp` Android / `Darwin` iOS) | AI API, Open Food Facts API, Nostr Relays |
| **Серіалізація** | `kotlinx.serialization` (JSON) | AI DTO, Function Calling, JSON Backup, P2P-події, знімок віджета |
| **Дата та час** | `kotlinx-datetime` | Календар, тижневі вікна (Пн–Нд), таймштампи |
| **DI (Dependency Injection)** | **Koin** (`koin-core`, `koin-android`, `koin-compose`) | Збірка графа залежностей |
| **Сховище секретів** | Android Keystore (Tink / EncryptedPrefs) / iOS Keychain | API-ключі провайдерів, приватний ключ P2P-профілю |
| **Фітнес-інтеграція** | Android Health Connect + `SensorManager` / iOS HealthKit + `CMPedometer` | Кроки та активні спалені калорії |
| **Сканер штрих-кодів** | ML Kit Barcode Scanning (Android) / VisionKit (iOS) + **Open Food Facts API** | Додавання фасованих продуктів |
| **Інтерактивні віджети** | **Jetpack Glance** (Android) / **WidgetKit + AppIntents** + App Groups (iOS) | Віджети головного екрана з інтерактивними діями |
| **Локальні push-сповіщення** | **WorkManager / AlarmManager** + `NotificationCompat` (Android) / `UNUserNotificationCenter` (iOS) | Щотижневі нагадування оновити дані та заохочення згенерувати тижневу статистику |

### 2.2. Діаграма архітектури модулів KMP

```mermaid
flowchart TB
    subgraph AndroidApp["androidApp (Native Android UI)"]
        ACompose["Jetpack Compose Screens (Material 3)"]
        AGlance["Jetpack Glance Interactive Widget"]
        AHealth["Health Connect / Step Sensor"]
        ACam["CameraX + ML Kit Barcode"]
    end

    subgraph IOSApp["iosApp (Native iOS UI)"]
        ISwiftUI["SwiftUI Views"]
        IWidget["WidgetKit + AppIntents Extension"]
        IHealth["HealthKit / CMPedometer"]
        ICam["AVFoundation / VisionKit Barcode"]
    end

    subgraph Shared["shared (Kotlin Multiplatform)"]
        subgraph Common["commonMain"]
            VM["Shared ViewModels (MVI / StateFlow)"]
            Domain["Domain Layer (UseCases, BMR/TDEE Engine, Prompts)"]
            subgraph DataLayer["Data Layer"]
                RoomDB["Room KMP (SQLite)"]
                AiAdapters["AI Adapters (OpenAI-Compat, Gemini, Claude)"]
                OFF["Open Food Facts Client"]
                P2P["E2EE Friend Sync (Ktor WebSockets)"]
                Backup["JSON Backup Exporter / Importer"]
                WidgetSync["Widget Snapshot Publisher"]
            end
        end

        subgraph PlatformActuals["expect / actual Implementations"]
            AMain["androidMain (OkHttp, Keystore, Room, Notifications, Glance Bridge)"]
            IMain["iosMain (Darwin, Keychain, Room, UNUserNotification, App Group Bridge)"]
        end
    end

    subgraph External["External APIs & Relays (No Own Backend)"]
        LLM["Selected AI Provider API (OpenAI / Gemini / Claude / Kimi / DeepSeek / Qwen)"]
        OFFApi["Open Food Facts REST API"]
        Relays["Public Nostr Relays (wss://...)"]
    end

    ACompose --> VM
    AGlance --> AMain
    ISwiftUI -- "Touchlab SKIE" --> VM
    IWidget --> IMain
    AHealth --> AMain
    ACam --> AMain
    IHealth --> IMain
    ICam --> IMain

    VM --> Domain
    Domain --> DataLayer
    DataLayer --> PlatformActuals
    WidgetSync --> PlatformActuals

    AiAdapters --> LLM
    OFF --> OFFApi
    P2P --> Relays
```

### 2.3. Рекомендована структура директорій

```text
root/
├── androidApp/
│   └── src/main/kotlin/com/nutrikey/android/
│       ├── ui/ (onboarding, dashboard, meal_add, chat, weight, water, weekly_report, friends, settings)
│       ├── widget/ (DailyProgressWidget.kt, WidgetActions.kt, DailyProgressWidgetReceiver.kt)
│       ├── notifications/ (WeeklyReminderWorker.kt, WeeklyReportPromptWorker.kt, NotificationChannels.kt)
│       ├── platform/ (CameraCapture, BarcodeScanner, HealthConnectBridge, FilePicker)
│       └── MainActivity.kt
├── iosApp/
│   ├── iosApp/
│   │   ├── Views/ (OnboardingView, DashboardView, AddMealView, ChatView, WeeklyReportView, FriendsView, SettingsView)
│   │   ├── Platform/ (HealthKitBridge.swift, BarcodeScannerView.swift, ImagePicker.swift)
│   │   └── NutriKeyApp.swift
│   └── NutriKeyWidgetExtension/
│       ├── DailyProgressWidget.swift
│       ├── AddWaterAppIntent.swift
│       └── WidgetSnapshotReader.swift
└── shared/
    └── src/
        ├── commonMain/kotlin/com/nutrikey/shared/
        │   ├── core/ (crypto, localization, result, utils)
        │   ├── data/
        │   │   ├── local/ (room/AppDatabase.kt, dao/, entity/)
        │   │   ├── remote/ai/ (AiProvider.kt, OpenAiCompatibleAdapter.kt, GeminiAdapter.kt, ClaudeAdapter.kt)
        │   │   ├── remote/barcode/ (OpenFoodFactsApi.kt)
        │   │   ├── remote/friends/ (NostrSyncClient.kt, FriendPayloadCrypto.kt)
        │   │   ├── backup/ (JsonBackupManager.kt)
        │   │   ├── widget/ (WidgetSnapshotPublisher.kt, WidgetDailySnapshot.kt)
        │   │   └── repository/
        │   ├── domain/
        │   │   ├── calculator/ (NutritionCalculator.kt)
        │   │   ├── model/
        │   │   ├── prompts/ (PromptBuilder.kt, ToolDefinitions.kt)
        │   │   └── usecase/
        │   ├── presentation/ (DashboardViewModel, AddMealViewModel, ChatViewModel, WeeklyReportViewModel, etc.)
        │   └── di/ (AppModule.kt)
        ├── androidMain/kotlin/com/nutrikey/shared/
        │   └── platform/ (SecureStorage.android.kt, DatabaseBuilder.android.kt, ImageCompressor.android.kt, ActivityTracker.android.kt, WidgetBridge.android.kt, NotificationScheduler.android.kt)
        ├── iosMain/kotlin/com/nutrikey/shared/
        │   └── platform/ (SecureStorage.ios.kt, DatabaseBuilder.ios.kt, ImageCompressor.ios.kt, ActivityTracker.ios.kt, WidgetBridge.ios.kt, NotificationScheduler.ios.kt)
        └── commonTest/kotlin/com/nutrikey/shared/
            ├── NutritionCalculatorTest.kt
            ├── AiResponseParserTest.kt
            ├── JsonBackupManagerTest.kt
            ├── WidgetSnapshotTest.kt
            └── FriendPayloadCryptoTest.kt
```

---

## 3. Функціональна специфікація (FR)

### FR-1. Онбординг, біометрія та розрахунок добових норм

При першому запуску користувач проходить покроковий онбординг:

1. Вибір мови інтерфейсу (**Українська**, **English**, **Polski**).
2. Прийняття медичного дисклеймера (розрахунки є орієнтовними).
3. Введення антропометричних даних:
   * Стать (`MALE`, `FEMALE`).
   * Дата народження (для автоматичного розрахунку віку $a$ у роках).
   * Зріст $h$ (см, діапазон $100\text{--}250$).
   * Поточна вага $m$ (кг, діапазон $30.0\text{--}300.0$) та опціонально цільова вага.
   * Рівень фізичної активності (коефіцієнт $k_{act}$):
     * `SEDENTARY` (сидячий) — $1.2$
     * `LIGHT` (1–3 тренування/тиждень) — $1.375$
     * `MODERATE` (3–5 тренувань/тиждень) — $1.55$
     * `ACTIVE` (6–7 тренувань/тиждень) — $1.725$
     * `VERY_ACTIVE` (фізична робота / 2 тренування на день) — $1.9$
   * Ціль (`LOSE` — схуднення, `MAINTAIN` — підтримка, `GAIN` — набір маси).
4. Налаштування AI-провайдера (введення API-ключа; крок можна пропустити, щоб спочатку користуватись ручним введенням/штрих-кодом).
5. Запит дозволу на локальні сповіщення (для щотижневих нагадувань оновити дані та пропозиції згенерувати тижневу статистику — можна пропустити або налаштувати пізніше).

#### Математична модель розрахунків (`NutritionCalculator`)

Базовий обмін речовин (**BMR**) за формулою Міффліна — Сан-Жеора:

* Для чоловіків:
  $$BMR = 10 \cdot m + 6.25 \cdot h - 5 \cdot a + 5$$
* Для жінок:
  $$BMR = 10 \cdot m + 6.25 \cdot h - 5 \cdot a - 161$$

Загальна добова витрата енергії (**TDEE**):

$$TDEE = BMR \cdot k_{act}$$

Цільова калорійність ($K_{target}$):

* `LOSE`: $K_{target} = \max(K_{min}, \; TDEE \cdot 0.85)$ (дефіцит $15\%$, де безпечний мінімум $K_{min} = 1200\text{ kcal}$ для жінок і $1500\text{ kcal}$ для чоловіків).
* `MAINTAIN`: $K_{target} = TDEE$.
* `GAIN`: $K_{target} = TDEE \cdot 1.12$ (профіцит $+12\%$).

Базовий розподіл БЖВ (може бути скоригований користувачем у налаштуваннях):

* Білки ($4\text{ kcal/g}$): $30\%$ (`LOSE`), $25\%$ (`MAINTAIN` / `GAIN`).
* Жири ($9\text{ kcal/g}$): $25\%$ (`LOSE` / `GAIN`), $30\%$ (`MAINTAIN`).
* Вуглеводи ($4\text{ kcal/g}$): залишок калорій ($45\%$).

---

### FR-2. Журнал динаміки ваги та трекінг води

#### Журнал ваги

* Користувач фіксує зважування (вага в кг, дата, опціональна нотатка).
* Відображення графіка динаміки ваги за 7 днів / 30 днів / 90 днів / весь період (коли активне відстеження прогресу, див. **FR-11**).
* **Автоматичний перерахунок норм:** При додаванні нового запису ваги, який є найновішим за датою, система:
  1. Оновлює `currentWeightKg` у `user_profile`.
  2. Перераховує $BMR$, $TDEE$, $K_{target}$ та норми БЖВ.
  3. Застосовує нову норму починаючи з поточного дня (історичні дні зберігають свої старі цільові показники у знімках, щоб не спотворювати минулу статистику).
  4. Оновлює знімок віджета на головному екрані.

#### Трекінг води

* Базова добова норма води розраховується автоматично:
  $$W_{target} = \text{round}_{50}(m \cdot 33)$$
  (у мілілітрах, округлено до $50\text{ ml}$, із можливістю ручного редагування).
* Швидкі кнопки на головному екрані: `+150 ml`, `+250 ml`, `+500 ml`, а також довільне значення, скасування останнього запису та швидке додавання `+250 ml` безпосередньо з інтерактивного віджета.

---

### FR-3. Чотири способи додавання прийому їжі

Усі 4 способи приводять користувача на уніфікований **екран підтвердження та редагування страви (`MealConfirmationScreen`)**, де можна змінити тип прийому їжі (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`), відкоригувати вагу, БЖВ або склад інгредієнтів перед збереженням.

1. **Фото + Текстове уточнення (AI Vision):**
   * Фото з камери або галереї + опціональний коментар (*«200 г гречки, курка на грилі без олії, 1 ст. л. соусу»*).
   * Перед відправкою зображення локально стискається (довга сторона $\le 1024\text{ px}$, JPEG quality $80\%$, кодування Base64). Фото зберігається у локальній директорії файлів застосунку (`meals/{uuid}.jpg`).
   * Якщо поточна активна модель не підтримує Vision (`supportsVision == false`), кнопка фото відображає попередження з пропозицією скористатися текстовим AI-вводом або змінити модель у налаштуваннях.
2. **Текстовий опис (AI Text):**
   * Користувач описує прийом їжі текстом (*«Вівсянка на воді 60 г сухої, 1 банан, 15 г арахісової пасти»*).
   * Працює з **усіма** 6 провайдерами (включно з текстовими моделями DeepSeek).
3. **Сканер штрих-кодів (Open Food Facts):**
   * Нативний сканер зчитує EAN-13 / EAN-8 / UPC-A.
   * Спочатку перевіряється локальний кеш `barcode_products_cache` у Room; при відсутності — GET-запит до `https://world.openfoodfacts.org/api/v2/product/{code}.json?fields=product_name,brands,nutriments,serving_size`.
   * Користувач вводить з'їдену вагу в грамах — система пропорційно перераховує калорії та БЖВ зі значень на $100\text{ г}$.
   * Якщо штрих-код не знайдено — пропонується зберегти продукт вручну (він потрапить у локальний кеш для майбутніх сканувань).
4. **Ручне введення:**
   * Форма для введення назви страви, ваги (опціонально), калорій, білків, жирів та вуглеводів (працює 100% офлайн).

---

### FR-4. AI-асистент: Чат, Function Calling та Понеділковий тижневий звіт

#### Контекстний чат

* Асистент отримує динамічний системний промпт, який містить:
  * Профіль користувача (ціль, вага, цільові калорії та БЖВ).
  * Детальний список прийомів їжі за **сьогодні**, поточний залишок калорій/БЖВ.
  * Кількість випитої води, кроків та спалених калорій за сьогодні.
  * Обов'язкову інструкцію мови відповіді (`Ukrainian` / `English` / `Polish`).
* Ковзне вікно діалогу: передаються останні $15$ повідомлень поточної сесії для економії токенів.

#### Function Calling (прямий запис у щоденник із чату)

Асистент має доступ до визначених інструментів (Tools):

* `log_meal` — додавання прийому їжі з розрахунком БЖВ (наприклад, на фразу *«Додай мені 200 г кисломолочного сиру 5% і яблуко на перекус»*).
* `log_water` — додавання випитої води (наприклад, *«Випив пів літра води»*).
* `log_weight` — запис нової ваги (наприклад, *«Сьогодні важу 78.4 кг»*).

> **Правило безпеки UX:** Після отримання tool call від AI застосунок виконує локальну валідацію параметрів, зберігає запис у Room (за замовчуванням **миттєвий запис із кнопкою «Скасувати / Редагувати»** прямо в бульбашці повідомлення), оновлює віджет на головному екрані і повертає AI результат `tool_result` для фінальної відповіді користувачу.

#### Понеділковий тижневий звіт (Weekly Digest — інтерактивна генерація у foreground)

Щоб повністю уникнути системних обмежень фонової роботи iOS/Android, обривів з'єднання та неочікуваного списання BYOK-токенів, тижневий звіт **ніколи не генерується у фоні** — він запускається за явним підтвердженням користувача у відкритому застосунку:

* **Точка входу (Тригери):**
  1. Натискання на понеділкове локальне push-сповіщення (Deep Link `nutrikey://weekly-report/generate`, див. **FR-11**).
  2. Інтерактивний банер на Дашборді або у вкладці AI-чату, який з'являється з понеділка, якщо за завершений тиждень (Пн–Нд) ще не створено запис у `weekly_reports` (за умови `progressTrackingEnabled == true` та наявності хоча б одного запису харчування за минулий тиждень).
* **Локальна агрегація (миттєво, офлайн):**
  При відкритті екрана генерації звіту `WeeklyStatsAggregator` одразу рахує та показує базові цифри з Room за попередні 7 днів (понеділок–неділя):
  * Кількість днів із записами (консистентність).
  * Середня калорійність та середнє відхилення від цілі ($\%$).
  * Середні БЖВ (виконання норми білка).
  * Зміна ваги за тиждень ($\Delta m$).
  * Середня кількість кроків та води на день.
  * Найкращий та найважчий день тижня.
* **Швидке оновлення ваги перед генерацією (опціонально):** Якщо користувач ще не записував вагу останні $48$ годин, на цьому ж екрані відображається компактна картка для швидкого внесення поточної ваги, щоб актуальна $\Delta m$ одразу потрапила в тижневий аналіз.
* **Foreground-генерація AI-аналізу:**
  Користувач натискає кнопку **«Згенерувати AI-статистику тижня»** (із відображенням назви активного провайдера/моделі). Агрегований JSON передається AI-асистенту в активній сесії з індикатором прогресу та зрозумілою кнопкою «Повторити» у разі відсутності мережі чи помилки API. Готовий Markdown-звіт із 3 рекомендаціями зберігається в `weekly_reports` та архівується у вкладці чату й прогресу.

---

### FR-5. Управління AI-провайдером (BYOK — Єдиний активний провайдер)

* У налаштуваннях користувач обирає **одного активного провайдера** зі списку:
  1. **ChatGPT (OpenAI)**
  2. **Gemini (Google)**
  3. **Claude (Anthropic)**
  4. **Kimi (Moonshot AI)**
  5. **DeepSeek**
  6. **Qwen (Alibaba DashScope)**
* Для кожного провайдера доступний вибір рекомендованої моделі зі списку (із бейджем `Vision + Text` або `Text Only`) або ручне введення `customModelId` та опціонального `customBaseUrl`.
* Ключі всіх провайдерів можуть бути збережені в захищеному сховищі (для швидкого перемикання), але активним у будь-який момент є **рівно один** провайдер.
* Обов'язкова кнопка **«Перевірити підключення»** (`validateApiKey()`), яка робить мінімальний тестовий запит і показує статус (валідний / невірний ключ / немає балансу / помилка мережі).

---

### FR-6. Інтеграція фітнес-браслетів та датчиків телефону

Застосунок інтегрується із системними агрегаторами здоров'я, куди синхронізуються Apple Watch, Mi Band/Xiaomi, Garmin, Samsung Galaxy Watch, Fitbit та самі смартфони:

* **Android:** Google **Health Connect** (`StepsRecord`, `ActiveCaloriesBurnedRecord`). Fallback при відсутності Health Connect — апаратний `Sensor.TYPE_STEP_COUNTER` (дозвіл `ACTIVITY_RECOGNITION`).
* **iOS:** Apple **HealthKit** (`HKQuantityTypeIdentifierStepCount`, `HKQuantityTypeIdentifierActiveEnergyBurned`). Fallback — `CMPedometer` (`CoreMotion`).

#### Логіка врахування спалених калорій

* **За замовчуванням (`addBurnedCaloriesToTarget = false`):** Кроки та активні спалені калорії відображаються **лише для статистики** на дашборді та передаються в контекст AI-чату. Денний ліміт калорій залишається рівним $K_{target}$.
* **Опція в налаштуваннях (перемикач `addBurnedCaloriesToTarget = true`):** Активні спалені калорії ($K_{burned}$) автоматично додаються до денного ліміту:
  $$K_{effective} = K_{target} + K_{burned}$$

---

### FR-7. Безсерверна синхронізація прогресу з друзями

Для перегляду денного прогресу друзів через інтернет **без власного сервера та без акаунтів** застосовується децентралізований E2EE-протокол поверх публічних Nostr-релеїв (детальна криптографія та діаграма — у розділі 6).

* Кожен пристрій генерує локальну криптографічну пару ключів (анонімний `FriendIdentity`) і дозволяє встановити публічний нікнейм (наприклад, *«Олег»*).
* **Додавання друга:** Сканування QR-коду або перехід за invite-посиланням `nutrikey://friend?pub=<hex>&name=<encoded>`. Для взаємного перегляду обидва користувачі додають ключі одне одного.
* **Що саме синхронізується (Приватність за замовчуванням):** Передаються **лише агреговані показники дня** (без фото їжі, без історії чату, без точної ваги в кг):
  * Відсоток виконання норми калорій та БЖВ.
  * Спожиті калорії / цільові калорії (можна приховати абсолютні числа й ділитися лише відсотками — перемикач приватності).
  * Кількість кроків за день.
  * Відсоток виконання норми води.
  * Поточний стрік (кількість днів поспіль із заповненим щоденником).

---

### FR-8. Локальний експорт та імпорт резервних копій (JSON)

* **Експорт:** Генерація єдиного файлу `nutrikey_backup_YYYY-MM-DD.json` через системний File Picker (`ACTION_CREATE_DOCUMENT` на Android / `UIDocumentPickerViewController` на iOS).
* **Безпека:** API-ключі AI-провайдерів **ніколи не включаються** у JSON-бекап. Приватний ключ профілю друзів може бути включений опціонально за окремим чекбоксом із попередженням.
* **Імпорт:** Валідація `schemaVersion`, попередній перегляд кількості записів у файлі та вибір режиму: **«Замінити всі дані»** або **«Об'єднати (додати відсутні за UUID)»**.

---

### FR-9. Локалізація

* Підтримувані мови інтерфейсу:
  * **Українська (`uk`)**
  * **Англійська (`en`)**
  * **Польська (`pl`)**
* Перемикання мови доступне всередині застосунку без перезапуску ОС (Android `AppCompatDelegate.setApplicationLocales` / iOS локалізовані ресурси + реактивний стан `AppLanguage` у `shared`).
* **AI-локалізація та віджети/сповіщення:** Поточна активна мова інтерфейсу завжди передається в `PromptBuilder`, а також автоматично застосовується до підписів у віджеті на головному екрані та текстів щотижневих push-сповіщень.

---

### FR-10. Інтерактивний віджет на головний екран (Home Screen Widget)

Користувач може додати нативний віджет **`[NutriKey]`** на головний екран Android або iOS для миттєвого перегляду денного стану та швидких дій без відкриття всього застосунку.

#### Відображувані дані (обов'язкові поля)

* **Калорії:** спожито за сьогодні ($K_{consumed}$) та **скільки залишилось до денної цілі** ($K_{remaining} = K_{effective} - K_{consumed}$; якщо ліміт перевищено — відображається червоним як $+X\text{ kcal}$ понад норму).
* **Білки (г):** спожито / ціль (з індикатором прогресу).
* **Вуглеводи (г):** спожито / ціль (з індикатором прогресу).
* **Вода (мл / л):** випито / ціль (з індикатором прогресу).
* *(Опціонально у великому розмірі віджета)*: жири (г) та кроки за день.

#### Інтерактивність віджета

1. **Швидке додавання води (`+250 ml`):**
   * Натискання кнопки `+250 ml` безпосередньо на віджеті **без відкриття застосунку** записує новий `WaterLog` у Room KMP (Android — через `ActionCallback` у Jetpack Glance; iOS — через `AppIntent` у WidgetKit iOS 17+ із записом у спільний App Group контейнер / синхронізацією при старті) та миттєво перемальовує індикатор води на віджеті.
2. **Швидке додавання їжі (Deep Links):**
   * Кнопка камери відкриває екран фото-аналізу (`nutrikey://add-meal?mode=photo`).
   * Тап по основній області віджета відкриває Дашборд (`nutrikey://dashboard`).

#### Формати та синхронізація

* **Розміри:**
  * `Medium` (Android `4x2`, iOS `.systemMedium`): кільце/рядок калорій із акцентом на **залишок до цілі**, компактні шкали **Білки**, **Вуглеводи**, **Вода**, а також інтерактивні кнопки `+250 ml` та `+ Їжа`.
  * `Large` (Android `4x4`, iOS `.systemLarge`): розширена візуалізація всіх показників + жири + останні прийоми їжі за день.
* **Тригери оновлення віджета:**
  * `WidgetSnapshotPublisher` у `commonMain` формує легкий JSON-знімок (`WidgetDailySnapshot`) і викликає `WidgetBridge.updateWidget()` при кожній мутації: додаванні/видаленні їжі, додаванні води, зміні ваги/норми, перемиканні `addBurnedCaloriesToTarget`, зміні мови або імпорті бекапу.
  * **Опівнічне скидання:** Заплановане оновлення о `00:01` локального часу (Android `WorkManager` / iOS `TimelineProvider` з entry на початок наступної доби), щоб зранку віджет завжди показував $0$ спожитих калорій і повну ціль на новий день.

---

### FR-11. Щотижневі локальні Push-сповіщення та керування відстеженням прогресу

Оскільки архітектура є 100% Local-First (без власного push-сервера), а AI-провайдери працюють за моделлю BYOK, усі сповіщення реалізуються як **легкі локальні системні push-сповіщення** (`NotificationCompat` + `WorkManager`/`AlarmManager` на Android та `UNUserNotificationCenter` на iOS).

> **Архітектурне правило (Zero Background AI Calls):** Жодні мережеві запити до AI-провайдерів не виконуються у фонових воркерах. Сповіщення працюють 100% офлайн і слугують точкою входу в активний інтерфейс, де користувач свідомо запускає оновлення чи генерацію звіту без ризику тайм-аутів ОС (обмеження ~30 с на iOS `BGAppRefreshTask` або Android Doze Mode).

#### Два типи щотижневих локальних сповіщень

1. **Нагадування оновити дані для прогресу (`weekly_progress_reminder`):**
   * **Призначення:** Раз на тиждень нагадувати користувачу оновити свої актуальні параметри (вагу, рівень активності або ціль) для точного відстеження динаміки та перерахунку денної норми калорій.
   * **Розклад за замовчуванням:** Щонеділі о `09:00` (день тижня `1..7` та час налаштовуються).
   * **Anti-spam перевірка:** Якщо користувач уже оновив вагу протягом останніх $48$ годин, нагадування пропускається (на Android перевірка у `WeeklyReminderWorker`; на iOS при додаванні `WeightLog` тригер переплановується на наступний тиждень).
   * **Deep Link по кліку:** `nutrikey://update-progress` — відкриває екран швидкого оновлення ваги та параметрів тіла.
   * **Приклад локалізації (`uk`):** *«Час оновити ваші дані» — «Зафіксуйте поточну вагу, щоб оновити графік прогресу та скоригувати норму калорій.»*

2. **Заохочення згенерувати статистику минулого тижня (`weekly_report_prompt`):**
   * **Призначення:** Раз на тиждень у понеділок заохотити користувача підбити підсумки завершеного тижня (Пн–Нд) та сформувати AI-звіт.
   * **Розклад за замовчуванням:** Щопонеділка о `10:00` (час можна змінити в налаштуваннях).
   * **Розумна перевірка:** Не показується, якщо звіт за минулий тиждень уже збережено в `weekly_reports` (на Android — перевірка в локальному `WeeklyReportPromptWorker` лише по Room без мережі; на iOS — скасування/перепланування на наступний понеділок після збереження звіту).
   * **Deep Link по кліку:** `nutrikey://weekly-report/generate` — відкриває екран **генерації тижневої статистики**, де миттєво відображаються локально підраховані показники минулого тижня (середні калорії, БЖВ, вода, кроки) і кнопка **«Згенерувати AI-статистику минулого тижня»** для безпечного запуску у foreground.
   * **Приклад локалізації (`uk`):** *«Підсумки тижня чекають на вас» — «Минулий тиждень завершено! Натисніть, щоб згенерувати статистику та персональні поради від AI.»*

#### Вимкнення відстеження прогресу в налаштуваннях

У розділі **«Налаштування $\rightarrow$ Прогрес і сповіщення»** передбачено чітку ієрархію перемикачів:

1. **Головний перемикач `progressTrackingEnabled` («Відстеження прогресу»):**
   * За замовчуванням: `true` (увімкнено).
   * Якщо користувач **вимикає** цей перемикач:
     * Негайно скасовуються всі заплановані щотижневі push-сповіщення (як про оновлення ваги, так і понеділкові пропозиції генерації звіту).
     * Приховується понеділковий банер нагадування про генерацію звіту.
     * Вкладка **«Прогрес»** (графіки динаміки ваги, тренди, відхилення від цілі) переводиться у вимкнений стан із лаконічною заглушкою та кнопкою повторного ввімкнення.
     * Застосунок продовжує повноцінно працювати як щоденний лічильник калорій, БЖВ, води та AI-помічник.
     * Усі раніше зібрані історичні дані (`weight_logs`, `weekly_reports`) **не видаляються** — при повторному ввімкненні користувач знову бачить свою історію.
2. **Дочірній перемикач `weeklyReminderEnabled` («Нагадування оновити дані»):**
   * Доступний, коли `progressTrackingEnabled == true`.
   * Керує сповіщенням про оновлення ваги/параметрів (із вибором дня тижня та часу).
3. **Дочірній перемикач `weeklyReportPromptEnabled` («Понеділкове заохочення до статистики»):**
   * Доступний, коли `progressTrackingEnabled == true`.
   * Керує понеділковим push-сповіщенням із пропозицією згенерувати тижневий звіт (із вибором часу).

---

## 4. Проєктування локальної бази даних (Room KMP / SQLite)

### 4.1. ER-діаграма бази даних

```mermaid
erDiagram
    USER_PROFILE {
        INTEGER id PK
        TEXT nickname
        TEXT gender
        TEXT birth_date
        INTEGER height_cm
        REAL current_weight_kg
        REAL target_weight_kg
        TEXT activity_level
        TEXT goal_type
        INTEGER daily_calorie_target
        REAL protein_target_g
        REAL fat_target_g
        REAL carbs_target_g
        INTEGER water_target_ml
        INTEGER add_burned_calories_to_target
        INTEGER progress_tracking_enabled
        INTEGER weekly_reminder_enabled
        INTEGER weekly_reminder_day_of_week
        TEXT weekly_reminder_time
        INTEGER weekly_report_prompt_enabled
        TEXT weekly_report_prompt_time
        TEXT app_language
        INTEGER updated_at
    }

    MEAL_ENTRIES {
        TEXT id PK
        TEXT date
        INTEGER timestamp
        TEXT meal_type
        TEXT input_source
        TEXT dish_name
        TEXT user_comment
        TEXT photo_local_path
        INTEGER total_calories
        REAL protein_g
        REAL fat_g
        REAL carbs_g
        INTEGER is_manually_edited
    }

    MEAL_INGREDIENTS {
        TEXT id PK
        TEXT meal_entry_id FK
        TEXT name
        INTEGER weight_grams
        INTEGER calories
        REAL protein_g
        REAL fat_g
        REAL carbs_g
    }

    WEIGHT_LOGS {
        TEXT id PK
        TEXT date
        REAL weight_kg
        TEXT note
        INTEGER timestamp
    }

    WATER_LOGS {
        TEXT id PK
        TEXT date
        INTEGER amount_ml
        INTEGER timestamp
    }

    DAILY_ACTIVITY {
        TEXT date PK
        INTEGER steps_count
        INTEGER active_calories_burned
        TEXT source
        INTEGER last_synced_at
    }

    DAILY_TARGET_SNAPSHOTS {
        TEXT date PK
        INTEGER calorie_target
        REAL protein_target_g
        REAL fat_target_g
        REAL carbs_target_g
        INTEGER water_target_ml
    }

    CHAT_MESSAGES {
        TEXT id PK
        TEXT date
        TEXT role
        TEXT content
        TEXT tool_call_json
        TEXT linked_entity_id
        TEXT provider_type
        INTEGER timestamp
    }

    WEEKLY_REPORTS {
        TEXT id PK
        TEXT week_start_date
        TEXT week_end_date
        TEXT stats_json
        TEXT markdown_report
        TEXT provider_type
        INTEGER created_at
    }

    AI_PROVIDER_CONFIGS {
        TEXT provider_type PK
        TEXT selected_model
        TEXT custom_base_url
        INTEGER supports_vision
        INTEGER is_active
    }

    BARCODE_PRODUCTS_CACHE {
        TEXT barcode PK
        TEXT product_name
        TEXT brand
        INTEGER kcal_per_100g
        REAL protein_per_100g
        REAL fat_per_100g
        REAL carbs_per_100g
        INTEGER cached_at
    }

    FRIENDS {
        TEXT public_key PK
        TEXT display_name
        INTEGER share_exact_numbers
        INTEGER added_at
    }

    FRIEND_DAILY_PROGRESS {
        TEXT id PK
        TEXT friend_public_key FK
        TEXT date
        INTEGER calories_consumed
        INTEGER calorie_target
        REAL calories_percent
        REAL protein_percent
        INTEGER steps_count
        REAL water_percent
        INTEGER streak_days
        INTEGER synced_at
    }

    MEAL_ENTRIES ||--o{ MEAL_INGREDIENTS : "contains"
    FRIENDS ||--o{ FRIEND_DAILY_PROGRESS : "reports"
```

### 4.2. Примітки до схеми БД для реалізації

* **Дати (`date`):** Зберігаються у стандартному ISO-форматі `YYYY-MM-DD` (локальний часовий пояс пристрою) для швидкої індексації та групування по днях.
* **Налаштування прогресу й сповіщень у `USER_PROFILE`:**
  * `progress_tracking_enabled`: `1` (true) за замовчуванням; `0` вимикає відстеження прогресу та скасовує обидва типи щотижневих сповіщень.
  * `weekly_reminder_enabled`: `1` (true) за замовчуванням (нагадування оновити вагу/параметри).
  * `weekly_reminder_day_of_week`: ISO-день тижня `1..7` (`1` = Понеділок, `7` = Неділя; за замовчуванням `7`).
  * `weekly_reminder_time`: формат `HH:mm` (за замовчуванням `"09:00"`).
  * `weekly_report_prompt_enabled`: `1` (true) за замовчуванням (понеділкове заохочення згенерувати тижневу статистику).
  * `weekly_report_prompt_time`: формат `HH:mm` (за замовчуванням `"10:00"` щопонеділка).
* **Індекси:** Обов'язково додати `@Index` на поля `date` у `meal_entries`, `weight_logs`, `water_logs`, `chat_messages`, а також унікальний індекс `(friend_public_key, date)` у `friend_daily_progress` та унікальний індекс `week_start_date` у `weekly_reports`.
* **Каскадне видалення:** `meal_ingredients.meal_entry_id` має `onDelete = ForeignKey.CASCADE`; `friend_daily_progress.friend_public_key` має `onDelete = ForeignKey.CASCADE`.
* **Зберігання секретів:** API-ключі (`ai_key_<PROVIDER>`) та приватний ключ P2P (`friend_sync_privkey`) зберігаються **виключно** через `expect/actual SecureKeyStorage` (Android Keystore / iOS Keychain) і ніколи не потрапляють у Room SQLite.

---

## 5. Контракт AI-шару, адаптери та системні промпти

### 5.1. Матриця провайдерів та зведення до 3 адаптерів

Замість 6 окремих HTTP-клієнтів система реалізує **3 уніфіковані адаптери**, що покривають усіх 6 провайдерів:

| Провайдер | `AiProviderType` | Адаптер | Базовий URL за замовчуванням | Рекомендована модель за замовчуванням | Vision | Tool Calling |
| :--- | :--- | :--- | :--- | :--- | :---: | :---: |
| **ChatGPT** | `OPENAI` | `OpenAiCompatibleAdapter` | `https://api.openai.com/v1` | `gpt-4o-mini` / `gpt-4.1-mini` | Так | Так |
| **Gemini** | `GEMINI` | `GeminiAdapter` | `https://generativelanguage.googleapis.com/v1beta` | `gemini-2.5-flash` | Так | Так |
| **Claude** | `CLAUDE` | `ClaudeAdapter` | `https://api.anthropic.com/v1` | `claude-sonnet-4-20250514` | Так | Так |
| **Kimi** | `KIMI` | `OpenAiCompatibleAdapter` | `https://api.moonshot.ai/v1` | `moonshot-v1-8k-vision-preview` | Так\* | Так |
| **DeepSeek** | `DEEPSEEK` | `OpenAiCompatibleAdapter` | `https://api.deepseek.com/v1` | `deepseek-chat` | Ні | Так |
| **Qwen** | `QWEN` | `OpenAiCompatibleAdapter` | `https://dashscope-intl.aliyuncs.com/compatible-mode/v1` | `qwen-vl-max` / `qwen-vl-plus` | Так\* | Так |

*\*Залежить від обраної моделі (текстові моделі позначаються `supportsVision = false`).*

*Якщо користувач активує DeepSeek (`deepseek-chat`), UI позначає режим як `Text Only`: текстовий аналіз їжі, штрих-код, чат із Function Calling та понеділкові звіти працюють повноцінно, а при спробі фото-аналізу показується підказка.*

### 5.2. Kotlin-контракти (`commonMain`)

```kotlin
enum class AiProviderType { OPENAI, GEMINI, CLAUDE, KIMI, DEEPSEEK, QWEN }

enum class AppLanguage(val code: String, val aiLanguageName: String) {
    UK("uk", "Ukrainian"),
    EN("en", "English"),
    PL("pl", "Polish")
}

@Serializable
data class WidgetDailySnapshot(
    val date: String, // YYYY-MM-DD
    val caloriesConsumed: Int,
    val caloriesTarget: Int,
    val caloriesRemaining: Int, // може бути від'ємним при перевищенні
    val proteinConsumedG: Int,
    val proteinTargetG: Int,
    val carbsConsumedG: Int,
    val carbsTargetG: Int,
    val fatConsumedG: Int,
    val fatTargetG: Int,
    val waterConsumedMl: Int,
    val waterTargetMl: Int,
    val languageCode: String, // "uk", "en", "pl"
    val updatedAtEpochSec: Long
)

@Serializable
data class MealAnalysisResult(
    val dishName: String,
    val totalCalories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val confidenceScore: Double, // 0.0 .. 1.0
    val ingredients: List<AnalyzedIngredient>,
    val aiNotes: String? = null
)

@Serializable
data class AnalyzedIngredient(
    val name: String,
    val estimatedWeightGrams: Int,
    val calories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double
)

@Serializable
sealed class AiToolCall {
    @Serializable
    data class LogMeal(
        val callId: String,
        val mealType: String, // BREAKFAST, LUNCH, DINNER, SNACK
        val dishName: String,
        val totalCalories: Int,
        val proteinGrams: Double,
        val fatGrams: Double,
        val carbsGrams: Double,
        val ingredients: List<AnalyzedIngredient> = emptyList()
    ) : AiToolCall()

    @Serializable
    data class LogWater(
        val callId: String,
        val amountMl: Int
    ) : AiToolCall()

    @Serializable
    data class LogWeight(
        val callId: String,
        val weightKg: Double,
        val note: String? = null
    ) : AiToolCall()
}

data class AiChatResponse(
    val textContent: String?,
    val toolCalls: List<AiToolCall> = emptyList()
)

interface AiProvider {
    val providerType: AiProviderType

    suspend fun validateApiKey(config: ActiveAiConfig): Result<Unit>

    suspend fun analyzeMealFromPhoto(
        config: ActiveAiConfig,
        imageJpegBytes: ByteArray,
        userComment: String?,
        language: AppLanguage
    ): Result<MealAnalysisResult>

    suspend fun analyzeMealFromText(
        config: ActiveAiConfig,
        mealDescription: String,
        language: AppLanguage
    ): Result<MealAnalysisResult>

    suspend fun sendChat(
        config: ActiveAiConfig,
        systemPrompt: String,
        messages: List<AiMessagePayload>,
        tools: List<AiToolDefinition>
    ): Result<AiChatResponse>

    suspend fun generateWeeklyReport(
        config: ActiveAiConfig,
        systemPrompt: String,
        weeklyStatsJson: String
    ): Result<String>
}
```

### 5.3. Системні промпти та Tool Definitions

#### Промпт 1: Аналіз їжі (Фото + Коментар або Текст)

```text
You are a certified clinical nutritionist and food recognition engine.
Analyze the provided meal (photo and/or user text description) and estimate its nutritional values.

CRITICAL RULES:
1. User text clarifications (exact grams, oil usage, sauces, cooking method) ALWAYS override visual estimates.
2. Account for hidden calories (e.g., frying oil ~90 kcal per tbsp) unless the user explicitly states it was cooked without oil.
3. Return ONLY a valid JSON object matching the exact schema below. Do not wrap in markdown code fences or add commentary outside JSON.
4. All human-readable fields ("dishName", "ingredients[].name", "aiNotes") MUST be written strictly in {{aiLanguageName}}.

JSON SCHEMA:
{
  "dishName": "string",
  "totalCalories": integer,
  "proteinGrams": number,
  "fatGrams": number,
  "carbsGrams": number,
  "confidenceScore": number (0.0 to 1.0),
  "ingredients": [
    {
      "name": "string",
      "estimatedWeightGrams": integer,
      "calories": integer,
      "proteinGrams": number,
      "fatGrams": number,
      "carbsGrams": number
    }
  ],
  "aiNotes": "string or null"
}
```

#### Промпт 2: AI-асистент у чаті (з Function Calling)

```text
You are a supportive, evidence-based personal nutrition coach inside a calorie tracking app.
Respond strictly in {{aiLanguageName}}. Be concise, practical, and empathetic.

USER CONTEXT (TODAY: {{currentDate}}):
- Goal: {{goalType}} | Current weight: {{currentWeightKg}} kg
- Daily Target: {{effectiveCalorieTarget}} kcal (P: {{proteinTarget}}g, F: {{fatTarget}}g, C: {{carbsTarget}}g)
- Consumed Today: {{consumedKcal}} kcal (P: {{consumedP}}g, F: {{consumedF}}g, C: {{consumedC}}g)
- Remaining Today: {{remainingKcal}} kcal (P: {{remainingP}}g)
- Water: {{waterConsumedMl}} / {{waterTargetMl}} ml
- Activity: {{stepsCount}} steps, {{activeBurnedKcal}} active kcal burned (added to target: {{addBurnedToggle}})
- Today's Meals: {{todaysMealsCompactJson}}

CAPABILITIES & RULES:
1. Suggest foods to reach remaining macro/calorie targets, propose lower-calorie alternatives if a craving exceeds limits, and motivate the user to avoid binge eating.
2. If the user asks you to add/log a meal, water intake, or weight measurement, YOU MUST invoke the corresponding tool (`log_meal`, `log_water`, `log_weight`) instead of only writing text.
3. Never give medical diagnoses or prescribe restrictive crash diets.
```

#### Промпт 3: Понеділковий тижневий звіт

```text
You are an analytical nutrition coach generating a Weekly Progress Review for the completed week ({{weekStart}} to {{weekEnd}}).
Respond strictly in {{aiLanguageName}} using clean Markdown (headings, bullet points, bold highlights).

Structure the report into 4 concise sections:
1. Summary & Adherence (calories, macros, consistency score).
2. Activity, Water & Weight Trend.
3. Key Wins (what went well).
4. 3 Actionable Focus Points for the new week.
```

### 5.4. Sequence-діаграма: Аналіз фото страви з уточненням

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as Native UI (Compose/SwiftUI)
    participant VM as AddMealViewModel
    participant Img as ImageCompressor (actual)
    participant AI as Active AiProvider
    participant DB as Room KMP (SQLite)
    participant W as WidgetSnapshotPublisher

    User->>UI: Робить фото + вводить уточнення ("180г курки, без олії")
    UI->>VM: submitMealPhoto(rawPhotoUri, comment)
    VM->>Img: compressAndSaveLocal(rawPhotoUri, maxPx=1024, quality=80)
    Img-->>VM: Pair(localFilePath, jpegBytes)
    VM->>VM: Перевіряє supportsVision активної моделі
    VM->>AI: analyzeMealFromPhoto(config, jpegBytes, comment, appLanguage)
    AI-->>VM: Result<MealAnalysisResult> (JSON розпарсено та санітизовано)
    VM-->>UI: State = ConfirmationReady(analysisResult)
    User->>UI: Перевіряє/редагує грами або БЖВ та натискає "Зберегти"
    UI->>VM: confirmAndSaveMeal(editedMeal)
    VM->>DB: insertMealWithIngredients(mealEntry, ingredients)
    DB-->>VM: Success
    VM->>W: publishTodaySnapshot() -> оновлює Glance / WidgetKit
    VM-->>UI: Navigate back to Dashboard (оновлений денний прогрес)
```

### 5.5. Sequence-діаграма: AI-чат із Function Calling та Понеділковий звіт

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant OS as Local Push Notification
    participant UI as Native UI (Compose/SwiftUI)
    participant VM as Chat / WeeklyReport VM
    participant UC as ToolExecutor / StatsAggregator
    participant DB as Room KMP
    participant AI as Active AiProvider

    Note over VM,DB: Сценарій A: Прямий запис у щоденник через Function Calling
    User->>UI: "Додай 200г сиру 5% на вечерю і 300мл води"
    UI->>VM: sendMessage(text)
    VM->>DB: saveMessage(role=USER) & loadDailyContext()
    VM->>AI: sendChat(systemPromptWithContext, history, tools=[log_meal, log_water, log_weight])
    AI-->>VM: AiChatResponse(toolCalls=[LogMeal(...), LogWater(300)])
    VM->>UC: executeTools(toolCalls)
    UC->>DB: insertMeal(...) + insertWaterLog(300) + updateWidget()
    DB-->>UC: savedEntityIds
    UC-->>VM: toolResultsJson
    VM->>AI: sendChat(..., toolResultsJson)
    AI-->>VM: AiChatResponse(text="Додав сир (242 ккал, 36г білка) та 300 мл води! Залишок на сьогодні...")
    VM->>DB: saveMessage(role=ASSISTANT, linkedEntityIds)
    VM-->>UI: Відображає відповідь + чіпи "Записано (Скасувати)"

    Note over OS,AI: Сценарій B: Понеділкове push-заохочення та foreground-генерація звіту
    OS-->>User: Локальний Push (Пн 10:00): "Підсумки тижня чекають! Натисніть, щоб згенерувати"
    User->>UI: Клікає по сповіщенню (Deep Link: nutrikey://weekly-report/generate)
    UI->>VM: loadWeeklyPreview(lastMon..lastSun)
    VM->>UC: aggregateLast7DaysStats() [100% локально, без мережі]
    UC->>DB: queryMeals, queryWater, queryWeight, queryActivity
    DB-->>UC: rawWeeklyRecords
    UC-->>VM: WeeklyLocalStats
    VM-->>UI: Показує локальні цифри тижня + кнопку "Згенерувати AI-статистику"
    User->>UI: Натискає "Згенерувати AI-статистику"
    UI->>VM: generateWeeklyAiReport()
    VM->>AI: generateWeeklyReport(prompt, weeklyStatsJson) [Foreground]
    AI-->>VM: Result<markdownReport>
    VM->>DB: insertWeeklyReport(markdownReport)
    VM-->>UI: Відображає готовий звіт + 3 рекомендації на новий тиждень
```

---

## 6. Безсерверна синхронізація друзів та JSON-бекап

### 6.1. Протокол синхронізації з друзями без власного сервера (E2EE over Nostr Relays)

Оскільки мобільні пристрої рідко перебувають онлайн одночасно (прямий WebRTC P2P не працюватиме при закритому додатку друга), для асинхронної доставки даних **без власного бекенду** використовується протокол **Nostr (NIP-78 `kind: 30078` — Application-Specific Replaceable Data)** поверх публічних WebSocket-релеїв (наприклад, `wss://relay.damus.io`, `wss://nos.lol`, `wss://relay.primal.net` — список можна редагувати в налаштуваннях).

#### Механізм роботи та безпеки

1. **Ідентичність:** При першому ввімкненні функції друзів пристрій генерує пару ключів `secp256k1` (`privKey` у Keystore/Keychain, `pubKey` — публічний ідентифікатор).
2. **Обмін контактами:** Друзі сканують QR-код одне одного (`nutrikey://friend?pub=<hex>&name=<nickname>`).
3. **Наскрізне шифрування (E2EE):** Для кожного друга формується спільний секрет через ECDH (`sharedSecret = ECDH(myPrivKey, friendPubKey)`), після чого JSON-знімок прогресу за день шифрується алгоритмом **AES-256-GCM** (або NIP-44 ChaCha20). Публічні релеї бачать лише зашифрований текст і не мають доступу до даних здоров'я.
4. **Замінюваність подій (d-tag):** Використовується тег `["d", "nutrikey:progress:<friendPubKeyShort>:<YYYY-MM-DD>"]` — при оновленні прогресу протягом дня релей автоматично замінює стару подію новою, не накопичуючи сміття.

#### Формат розшифрованого JSON-пакета прогресу

```json
{
  "v": 1,
  "date": "2026-11-28",
  "caloriesPercent": 78.5,
  "proteinPercent": 84.0,
  "caloriesConsumed": 1650,
  "calorieTarget": 2100,
  "steps": 8420,
  "waterPercent": 75.0,
  "streakDays": 12,
  "updatedAt": 1795865000
}
```

*(Якщо у налаштуваннях вимкнено `shareExactNumbers`, поля `caloriesConsumed` та `calorieTarget` передаються як `null`.)*

#### Sequence-діаграма синхронізації з друзями

```mermaid
sequenceDiagram
    autonumber
    participant A as Пристрій A (Друг 1)
    participant Relay as Публічний Nostr Relay (WSS)
    participant B as Пристрій B (Друг 2)

    Note over A,B: Попередньо: A та B обмінялись pubKey через QR-код
    A->>A: Користувач A додає прийом їжі / оновлює кроки
    A->>A: Шифрує DailyProgressJson ключем ECDH(privA, pubB)
    A->>Relay: WS ["EVENT", {kind: 30078, pubkey: pubA, tags: [["p", pubB], ["d", "..."]], content: ciphertext, sig: ...}]
    Relay-->>A: ["OK", eventId, true]

    Note over B: Пізніше користувач B відкриває вкладку "Друзі"
    B->>Relay: WS ["REQ", subId, {kinds: [30078], authors: [pubA], "#p": [pubB], since: todayStart}]
    Relay-->>B: ["EVENT", subId, encryptedEvent]
    B->>B: Перевіряє підпис Schnorr(pubA) та розшифровує ECDH(privB, pubA)
    B->>B: Зберігає в Room (friend_daily_progress) та оновлює UI
```

### 6.2. Специфікація локального JSON-бекапу

Структура експортованого файлу `nutrikey_backup_YYYY-MM-DD.json`:

```json
{
  "schemaVersion": 1,
  "exportedAt": "2026-11-28T12:30:00Z",
  "appVersion": "1.0.0",
  "userProfile": { ... },
  "aiProviderConfigs": [
    { "providerType": "GEMINI", "selectedModel": "gemini-2.5-flash", "isActive": true }
  ],
  "mealEntries": [ ... ],
  "mealIngredients": [ ... ],
  "weightLogs": [ ... ],
  "waterLogs": [ ... ],
  "dailyActivity": [ ... ],
  "dailyTargetSnapshots": [ ... ],
  "chatMessages": [ ... ],
  "weeklyReports": [ ... ],
  "barcodeProductsCache": [ ... ],
  "friends": [ ... ]
}
```

* **Правило імпорту:** Операція виконується всередині єдиної SQLite-транзакції (`database.withTransaction`). У разі помилки парсингу або несумісної `schemaVersion` виконується повний rollback без пошкодження поточних даних. Після успішного імпорту переплановуються локальні сповіщення та оновлюється віджет.

---

## 7. Платформні специфікації (`expect`/`actual`) та Нативний UI

### 7.1. Платформні інтерфейси в `shared`

| Інтерфейс (`commonMain`) | Реалізація Android (`androidMain`) | Реалізація iOS (`iosMain`) |
| :--- | :--- | :--- |
| `SecureKeyStorage` | `EncryptedSharedPreferences` / Tink AEAD + Android Keystore | `SecItemAdd`, `SecItemCopyMatching`, `SecItemDelete` (Keychain) |
| `ActivityTracker` | `HealthConnectClient` (`StepsRecord`, `ActiveCaloriesBurnedRecord`) + fallback `SensorManager` | `HKHealthStore` (`stepCount`, `activeEnergyBurned`) + fallback `CMPedometer` |
| `ImageCompressor` | `BitmapFactory` + `ExifInterface` (корекція повороту) + `Bitmap.compress(JPEG, 80)` | `UIImage` resize через `UIGraphicsImageRenderer` + `jpegData(compressionQuality: 0.8)` |
| `DatabaseDriverFactory` | `Room.databaseBuilder<AppDatabase>(context, dbFile)` + `BundledSQLiteDriver()` | `Room.databaseBuilder<AppDatabase>(name = dbPath)` + `BundledSQLiteDriver()` |
| `FileBackupBridge` | `ActivityResultContracts.CreateDocument` / `OpenDocument` | `UIDocumentPickerViewController` (`UTType.json`) |
| `WidgetBridge` | Збереження `WidgetDailySnapshot` у DataStore + виклик `DailyProgressWidget().updateAll(context)` (Jetpack Glance) | Запис `widget_snapshot.json` у спільний App Group (`group.com.nutrikey.shared`) + `WidgetCenter.shared.reloadAllTimelines()` |
| `LocalNotificationScheduler` | `WorkManager` (`WeeklyReminderWorker` та `WeeklyReportPromptWorker` — **тільки локальні перевірки Room без мережі**) + `NotificationCompat` (канали `weekly_progress_reminder`, `weekly_report_prompt`) | `UNUserNotificationCenter` із двома локальними `UNCalendarNotificationTrigger` (для оновлення даних і понеділкового заохочення до генерації звіту) з переплануванням при збереженні ваги/звіту |

### 7.2. Карта навігації (Нативний UI)

Обидві платформи реалізують ідентичну інформаційну архітектуру з урахуванням гайдлайнів (Material 3 для Android, Human Interface Guidelines для iOS):

1. **Tab 1 — Дашборд (`Dashboard`):**
   * Понеділковий банер *«Минулий тиждень завершено — згенерувати статистику?»* (якщо звіт ще не створено і `progressTrackingEnabled == true`).
   * Кільцевий індикатор калорій (спожито / залишок) + горизонтальні прогрес-бари БЖВ.
   * Картка активності (кроки, спалені калорії; індикатор режиму «+ до ліміту», якщо перемикач увімкнено).
   * Віджет води зі швидкими кнопками `+150`, `+250`, `+500 ml`.
   * Список прийомів їжі за обраний день (перемикач дат у хедері).
   * **FAB / Кнопка `+`** із вибором 4 режимів: *Фото (AI)*, *Текст (AI)*, *Штрих-код*, *Вручну*.
2. **Tab 2 — AI-чат (`Assistant`):**
   * Чат із дієтологом, інтерактивні картки виконаних дій Function Calling із кнопкою `Undo`.
   * Секція **тижневих звітів** (кнопка переходу до генерації за останній тиждень + архів збережених звітів).
3. **Tab 3 — Прогрес (`Progress`):**
   * Якщо `progressTrackingEnabled == true`: графік динаміки ваги + швидке додавання нового зважування, графіки споживання калорій і БЖВ за 7 / 30 днів, картка переходу до тижневого звіту.
   * Якщо `progressTrackingEnabled == false`: інформаційний екран про вимкнене відстеження прогресу з кнопкою *«Увімкнути відстеження прогресу»*.
4. **Tab 4 — Друзі (`Friends`):**
   * Список друзів із їхнім прогресом за сьогодні (калорії %, кроки, вода %, стрік).
   * Кнопки *«Мій QR-код»*, *«Додати друга»* (сканер QR) та *«Оновити»*.
5. **Tab 5 — Налаштування (`Settings`):**
   * Профіль, ціль, параметри тіла.
   * **Прогрес і сповіщення:**
     * Перемикач *«Відстеження прогресу»* (`progressTrackingEnabled`).
     * Перемикач *«Щотижневе нагадування оновити дані»* (`weeklyReminderEnabled`) + вибір дня тижня й часу.
     * Перемикач *«Понеділкове заохочення згенерувати статистику»* (`weeklyReportPromptEnabled`) + вибір часу.
   * **AI-провайдер (BYOK):** вибір активного провайдера, моделі, поле API-ключа, тест з'єднання.
   * **Фітнес-інтеграція:** дозволи Health Connect / HealthKit + перемикач *«Додавати спалені калорії до денної норми»*.
   * **Віджет головного екрана:** швидка кнопка закріплення віджета на Android (`AppWidgetManager.requestPinAppWidget`) та інструкція додавання на iOS.
   * **Мова інтерфейсу:** `Українська` / `English` / `Polski`.
   * **Резервне копіювання:** Експорт JSON / Імпорт JSON.

---

## 8. Нефункціональні вимоги, обробка помилок та безпека

### 8.1. Матриця обробки помилок AI API

Всі адаптери транслюють мережеві та провайдерські помилки у спільний `sealed class AiError`:

| Код / Причина | `AiError` тип | Поведінка UI (локалізована) |
| :--- | :--- | :--- |
| HTTP `401` / `403` | `InvalidApiKey` | Повідомлення про невалідний API-ключ + кнопка швидкого переходу в Налаштування AI. |
| HTTP `402` / `429` | `QuotaOrRateLimitExceeded` | Повідомлення про вичерпання ліміту/балансу у провайдера; пропозиція повторити пізніше або поповнити баланс. |
| HTTP `400` (Vision unsupported) | `VisionNotSupported` | Пояснення, що обрана модель не підтримує фото; пропозиція переключитись на текстовий AI-ввід або іншу модель. |
| Timeout / No Internet | `NetworkUnavailable` | Інформація про відсутність мережі; пропозиція скористатися офлайн-режимом (ручне введення / локальна тижнева статистика). |
| Невалідний JSON від LLM | `MalformedResponse` | 1 автоматична спроба retry із суворішим промптом; при повторній невдачі — показати зрозумілу помилку з кнопкою повтору. |

### 8.2. Вимоги до безпеки, дозволів та релізу в сторах

* **Заборона логування секретів:** У Ktor `Logging` плагіні заголовки `Authorization`, `x-api-key` та query-параметр `key` (для Gemini) мають бути примусово замасковані через `sanitizeHeader`.
* **Санітизація JSON-відповідей:** Парсер перед викликом `Json.decodeFromString` видаляє markdown-обгортки ```` ```json ```` та ```` ``` ```` і працює з прапорцем `ignoreUnknownKeys = true`.
* **Заборона фонових AI-запитів:** Генерація тижневого звіту та всі інші виклики `AiProvider` виконуються **виключно у foreground** за ініціативою користувача, що гарантує прозорість витрат на API та відсутність збоїв через обмеження фонових процесів ОС.
* **Дозволи для сповіщень та віджетів:**
  * **Android:** Дозвіл `android.permission.POST_NOTIFICATIONS` (runtime-запит на Android 13+ / API 33+) запитується контекстно при увімкненні щотижневих сповіщень.
  * **iOS:** Запит `UNUserNotificationCenter.requestAuthorization(options: [.alert, .sound])` при увімкненні сповіщень; налаштування Entitlement **App Groups** (`group.com.nutrikey.shared`) для обох таргетів (`iosApp` та `NutriKeyWidgetExtension`).
* **Вимоги Google Play / App Store (Health & Fitness):**
  * Обов'язковий медичний дисклеймер при онбордингу та у розділі «Про програму».
  * Прозорі описи причин запиту дозволів (`NSCameraUsageDescription`, `NSHealthShareUsageDescription`, декларація Health Connect у Google Play Console).

---

## 9. План поетапної реалізації для AI-агента (Implementation Roadmap)

AI-агент повинен реалізовувати проєкт послідовно за фазами, перевіряючи збірку (`./gradlew :shared:allTests` та збірку Android/iOS) після завершення кожної фази.

### Phase 1: Каркас KMP, Room KMP та Доменне ядро
- [x] Ініціалізувати мультимодульний проєкт KMP (`shared`, `androidApp`, `iosApp`) із підключенням **Touchlab SKIE**, **Room KMP**, **Ktor**, **Koin**, `kotlinx.serialization`, `kotlinx-datetime`.
- [x] Реалізувати всі сутності Room (включно з полями `progress_tracking_enabled`, `weekly_reminder_*`, `weekly_report_prompt_*` у `UserProfile`), DAO та `AppDatabase` згідно з ER-діаграмою (Розділ 4).
- [x] Реалізувати `NutritionCalculator` (Міффлін — Сан-Жеор, TDEE, цілі, БЖВ, норма води) та покрити юніт-тестами у `commonTest`.
- [x] Реалізувати `expect/actual SecureKeyStorage` (Keystore / Keychain) та систему локалізації (`uk`, `en`, `pl`).

### Phase 2: AI-шар (BYOK, 3 Адаптери, Промпти)
- [x] Реалізувати `OpenAiCompatibleAdapter` (ChatGPT, Kimi, DeepSeek, Qwen), `GeminiAdapter` та `ClaudeAdapter`.
- [x] Реалізувати `PromptBuilder`, JSON-санітизатор відповідей, мапінг `AiError` та `validateApiKey()`.
- [x] Покрити парсинг відповідей та обробку помилок тестами в `commonTest` (з мок-двигуном Ktor `MockEngine`).

### Phase 3: Чотири способи додавання їжі, Вага та Вода
- [x] Реалізувати `expect/actual ImageCompressor` + локальне збереження фото страв.
- [ ] Реалізувати клієнт **Open Food Facts** із кешуванням у `barcode_products_cache` та нативні сканери штрих-кодів (ML Kit / VisionKit).
- [x] Реалізувати UseCases для фото-аналізу, текстового AI-аналізу, ручного введення, трекінгу води та журналу ваги з автоперерахунком денних норм.

### Phase 4: AI-чат (Function Calling) та Понеділковий тижневий звіт
- [x] Реалізувати визначення інструментів (`log_meal`, `log_water`, `log_weight`) для всіх 3 адаптерів та `AiToolExecutor` із підтримкою Undo.
- [x] Реалізувати `WeeklyStatsAggregator` (миттєва офлайн-агрегація за Пн–Нд) та `WeeklyReportViewModel` для інтерактивної foreground-генерації звіту (з опціональним швидким оновленням ваги перед генерацією).

### Phase 5: Фітнес-інтеграція, Сповіщення, Міст віджетів, JSON-бекап та E2EE-друзі
- [ ] Реалізувати `expect/actual ActivityTracker` (Health Connect + `SensorManager` на Android; HealthKit + `CMPedometer` на iOS) та логіку перемикача `addBurnedCaloriesToTarget`.
- [ ] Реалізувати `WidgetSnapshotPublisher` (`commonMain`) + `expect/actual WidgetBridge` (Android Glance / iOS App Group + WidgetKit) і покрити формування знімка тестами у `commonTest`.
- [ ] Реалізувати `expect/actual LocalNotificationScheduler` для двох локальних щотижневих сповіщень (оновлення даних прогресу з anti-spam 48 год + понеділкове заохочення згенерувати тижневу статистику з Deep Link `nutrikey://weekly-report/generate`, без жодних фонових AI-викликів) та їхнє повне скасування при вимкненні `progressTrackingEnabled`.
- [ ] Реалізувати `JsonBackupManager` (експорт/імпорт із транзакційністю та валідацією схеми) + тести round-trip у `commonTest`.
- [ ] Реалізувати `FriendPayloadCrypto` (ECDH + AES-256-GCM) та `NostrSyncClient` (Ktor WebSockets, `kind: 30078`) + QR-обмін ключами.

### Phase 6: Нативний UI (Jetpack Compose + SwiftUI), Віджети та Полірування
- [ ] Зібрати всі 5 вкладок, екран генерації тижневої статистики (`WeeklyReportScreen`), флоу онбордингу та налаштування прогресу/сповіщень на **Jetpack Compose (Material 3)** в `androidApp`.
- [ ] Реалізувати інтерактивний віджет на **Jetpack Glance** (`Medium` + `Large`: калорії, залишок до цілі, білки, вуглеводи, вода, інтерактивна кнопка `+250 ml`, deep-link на фото/дашборд).
- [ ] Зібрати всі 5 вкладок, екран тижневої статистики (`WeeklyReportView`) та флоу онбордингу на **SwiftUI** в `iosApp`, підключивши спільні ViewModel через SKIE.
- [ ] Реалізувати таргет `NutriKeyWidgetExtension` на **WidgetKit + AppIntents** (`.systemMedium` + `.systemLarge`) із синхронізацією через App Group та інтерактивним додаванням води.
- [ ] Провести перевірку на всіх 3 мовах (`uk`, `en`, `pl`), перевірити офлайн-сценарії, опівнічне скидання віджета, переходи за deep-link із понеділкового сповіщення та підготувати фінальний `README.md` зі скріншотами для GitHub.
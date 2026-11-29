package com.nazareech.nutrikey.shared.data.widget

import android.content.Context
import android.content.SharedPreferences
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/**
 * Android [WidgetBridge] persisting [WidgetDailySnapshot] JSON into private SharedPreferences,
 * scheduling an offline 00:01 local midnight refresh via WorkManager (FR-10), and delegating
 * Jetpack Glance updates to a decoupled [WidgetReloadTrigger] registered by `androidApp`.
 */
class AndroidWidgetBridge(
    context: Context,
    private val reloadTrigger: WidgetReloadTrigger,
    private val dateTimeProvider: DateTimeProvider,
    private val json: Json = NutriKeyJson,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WidgetBridge {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override suspend fun writeSnapshot(snapshot: WidgetDailySnapshot) {
        withContext(ioDispatcher) {
            val encoded = json.encodeToString(snapshot)
            prefs.edit().putString(KEY_SNAPSHOT_JSON, encoded).apply()
            scheduleNextMidnightRefresh(appContext, dateTimeProvider)
        }
    }

    override suspend fun readSnapshot(): WidgetDailySnapshot? =
        withContext(ioDispatcher) {
            val raw = prefs.getString(KEY_SNAPSHOT_JSON, null) ?: return@withContext null
            runCatching { json.decodeFromString<WidgetDailySnapshot>(raw) }.getOrNull()
        }

    override suspend fun triggerWidgetReload() {
        try {
            reloadTrigger.reloadWidgets()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
        }
    }

    companion object {
        const val PREFS_NAME: String = "nutrikey_widget_snapshot"
        const val KEY_SNAPSHOT_JSON: String = "daily_snapshot_json"
        const val MIDNIGHT_REFRESH_WORK_NAME: String = "nutrikey_widget_midnight_refresh"

        internal fun scheduleNextMidnightRefresh(
            context: Context,
            dateTimeProvider: DateTimeProvider,
        ) {
            runCatching {
                val timeZone = dateTimeProvider.currentTimeZone()
                val tomorrow = dateTimeProvider.todayLocalDate().plus(DatePeriod(days = 1))
                val targetMs = LocalDateTime(tomorrow, LocalTime(hour = 0, minute = 1))
                    .toInstant(timeZone)
                    .toEpochMilliseconds()
                val delayMs = (targetMs - dateTimeProvider.nowEpochMs()).coerceAtLeast(MIN_DELAY_MS)

                val request = OneTimeWorkRequestBuilder<WidgetMidnightRefreshWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    MIDNIGHT_REFRESH_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
            }
        }

        private const val MIN_DELAY_MS: Long = 60_000L
    }
}

/**
 * Lightweight 100% offline WorkManager worker running at 00:01 local time to refresh
 * the home-screen widget snapshot for the new day (FR-10). Performs zero network or AI calls.
 */
class WidgetMidnightRefreshWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val publisher = koin.getOrNull<TodayWidgetPublisher>()
        val dateTimeProvider = koin.getOrNull<DateTimeProvider>()

        publisher?.publishTodaySnapshot()
        if (dateTimeProvider != null) {
            AndroidWidgetBridge.scheduleNextMidnightRefresh(applicationContext, dateTimeProvider)
        }
        return Result.success()
    }
}

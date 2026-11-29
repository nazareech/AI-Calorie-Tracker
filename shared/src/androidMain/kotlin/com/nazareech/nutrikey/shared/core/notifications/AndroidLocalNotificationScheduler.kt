package com.nazareech.nutrikey.shared.core.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.DomainMessageKey
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/**
 * Host-provided Android notification icon configuration so `:shared` renders monochrome
 * notifications without depending on `androidApp`'s `R` resources.
 */
data class AndroidNotificationConfig(
    val smallIconResId: Int = android.R.drawable.ic_dialog_info,
)

/**
 * 100% offline local notification scheduler on Android using `WorkManager` + `NotificationCompat`.
 *
 * Strictly enforces the Zero Background AI Calls invariant (FR-11): scheduled workers read
 * exclusively from local Room tables and never access network or AI providers.
 */
class AndroidLocalNotificationScheduler(
    context: Context,
    private val dateTimeProvider: DateTimeProvider,
    private val stringsProvider: LocalizedStringsProvider,
    private val localeController: PlatformLocaleController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LocalNotificationScheduler {

    private val appContext: Context = context.applicationContext

    override suspend fun applySchedule(plan: NotificationSchedulePlan) {
        withContext(ioDispatcher) {
            val activeLanguage = AppLanguage.fromCode(localeController.getSystemLanguageTag())
            ensureNotificationChannels(
                context = appContext,
                language = activeLanguage,
                stringsProvider = stringsProvider,
            )

            val workManager = runCatching { WorkManager.getInstance(appContext) }.getOrNull()
                ?: return@withContext

            val nowMs = dateTimeProvider.nowEpochMs()

            val weightPlan = plan.weightReminder
            if (weightPlan != null) {
                val delayMs = (weightPlan.nextTriggerEpochMillis - nowMs).coerceAtLeast(0L)
                val request = OneTimeWorkRequestBuilder<WeeklyProgressReminderWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .build()
                workManager.enqueueUniqueWork(
                    WORK_WEEKLY_PROGRESS_REMINDER,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
            } else {
                workManager.cancelUniqueWork(WORK_WEEKLY_PROGRESS_REMINDER)
                NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_WEIGHT_REMINDER)
            }

            val reportPlan = plan.weeklyReportPrompt
            if (reportPlan != null) {
                val delayMs = (reportPlan.nextTriggerEpochMillis - nowMs).coerceAtLeast(0L)
                val request = OneTimeWorkRequestBuilder<WeeklyReportPromptWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .build()
                workManager.enqueueUniqueWork(
                    WORK_WEEKLY_REPORT_PROMPT,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
            } else {
                workManager.cancelUniqueWork(WORK_WEEKLY_REPORT_PROMPT)
                NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_WEEKLY_REPORT)
            }
        }
    }

    override suspend fun cancelAllProgressNotifications() {
        withContext(ioDispatcher) {
            runCatching { WorkManager.getInstance(appContext) }.getOrNull()?.let { wm ->
                wm.cancelUniqueWork(WORK_WEEKLY_PROGRESS_REMINDER)
                wm.cancelUniqueWork(WORK_WEEKLY_REPORT_PROMPT)
            }
            val manager = NotificationManagerCompat.from(appContext)
            manager.cancel(NOTIFICATION_ID_WEIGHT_REMINDER)
            manager.cancel(NOTIFICATION_ID_WEEKLY_REPORT)
        }
    }

    override suspend fun hasNotificationPermission(): Boolean =
        hasPostNotificationsPermission(appContext)

    companion object {
        const val CHANNEL_WEEKLY_PROGRESS_REMINDER: String = "weekly_progress_reminder"
        const val CHANNEL_WEEKLY_REPORT_PROMPT: String = "weekly_report_prompt"

        const val WORK_WEEKLY_PROGRESS_REMINDER: String = NotificationSchedulingPolicy.WEIGHT_REMINDER_ID
        const val WORK_WEEKLY_REPORT_PROMPT: String = NotificationSchedulingPolicy.WEEKLY_REPORT_PROMPT_ID

        const val NOTIFICATION_ID_WEIGHT_REMINDER: Int = 1001
        const val NOTIFICATION_ID_WEEKLY_REPORT: Int = 1002

        internal fun hasPostNotificationsPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return false
            }
            return NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

        internal fun ensureNotificationChannels(
            context: Context,
            language: AppLanguage,
            stringsProvider: LocalizedStringsProvider,
        ) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val reminderChannel = NotificationChannel(
                CHANNEL_WEEKLY_PROGRESS_REMINDER,
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE, language),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = stringsProvider.get(
                    DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY,
                    language,
                )
            }

            val reportChannel = NotificationChannel(
                CHANNEL_WEEKLY_REPORT_PROMPT,
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE, language),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = stringsProvider.get(
                    DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY,
                    language,
                )
            }

            manager.createNotificationChannel(reminderChannel)
            manager.createNotificationChannel(reportChannel)
        }

        @SuppressLint("MissingPermission")
        internal fun showDeepLinkNotification(
            context: Context,
            channelId: String,
            notificationId: Int,
            title: String,
            body: String,
            deepLinkUri: String,
            smallIconResId: Int,
        ) {
            if (!hasPostNotificationsPermission(context)) return

            val intent = Intent(Intent.ACTION_VIEW, deepLinkUri.toUri()).apply {
                setPackage(context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(smallIconResId)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

/**
 * 100% offline worker for weekly weight/progress update reminders (FR-11).
 * Reads Room locally, enforces the 48-hour anti-spam rule, posts a localized deep-link
 * notification (`nutrikey://update-progress`), and reschedules for next week.
 * Never performs network or AI calls.
 */
class WeeklyProgressReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val profileRepository = koin.getOrNull<UserProfileRepository>() ?: return Result.success()
        val weightRepository = koin.getOrNull<WeightRepository>() ?: return Result.success()
        val policy = koin.getOrNull<NotificationSchedulingPolicy>() ?: NotificationSchedulingPolicy()
        val stringsProvider = koin.getOrNull<LocalizedStringsProvider>() ?: LocalizedStringsProvider()
        val dateTimeProvider = koin.getOrNull<DateTimeProvider>() ?: return Result.success()
        val rescheduler = koin.getOrNull<ProgressNotificationRescheduler>()
        val config = koin.getOrNull<AndroidNotificationConfig>() ?: AndroidNotificationConfig()

        val profile = profileRepository.getProfile()
        if (profile != null && profile.progressTrackingEnabled && profile.weeklyReminderEnabled) {
            val latestWeight = weightRepository.getLatest()
            val suppressed = policy.isWeightReminderSuppressedByAntiSpam(
                lastWeightLogEpochMs = latestWeight?.timestamp,
                referenceEpochMs = dateTimeProvider.nowEpochMs(),
            )
            if (!suppressed) {
                val language = profile.appLanguage
                AndroidLocalNotificationScheduler.ensureNotificationChannels(
                    context = applicationContext,
                    language = language,
                    stringsProvider = stringsProvider,
                )
                AndroidLocalNotificationScheduler.showDeepLinkNotification(
                    context = applicationContext,
                    channelId = AndroidLocalNotificationScheduler.CHANNEL_WEEKLY_PROGRESS_REMINDER,
                    notificationId = AndroidLocalNotificationScheduler.NOTIFICATION_ID_WEIGHT_REMINDER,
                    title = stringsProvider.get(
                        DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE,
                        language,
                    ),
                    body = stringsProvider.get(
                        DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY,
                        language,
                    ),
                    deepLinkUri = NotificationSchedulingPolicy.WEIGHT_REMINDER_DEEP_LINK,
                    smallIconResId = config.smallIconResId,
                )
            }
        }

        rescheduler?.reschedule()
        return Result.success()
    }
}

/**
 * 100% offline worker for Monday weekly summary prompts (FR-11).
 * Checks Room `weekly_reports` for the completed Mon..Sun week; skips if a report already exists,
 * otherwise posts a localized notification opening `nutrikey://weekly-report/generate` where
 * AI digest generation happens strictly in foreground upon user tap.
 * Never performs network or AI calls.
 */
class WeeklyReportPromptWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val profileRepository = koin.getOrNull<UserProfileRepository>() ?: return Result.success()
        val weeklyReportRepository = koin.getOrNull<WeeklyReportRepository>() ?: return Result.success()
        val stringsProvider = koin.getOrNull<LocalizedStringsProvider>() ?: LocalizedStringsProvider()
        val dateTimeProvider = koin.getOrNull<DateTimeProvider>() ?: return Result.success()
        val rescheduler = koin.getOrNull<ProgressNotificationRescheduler>()
        val config = koin.getOrNull<AndroidNotificationConfig>() ?: AndroidNotificationConfig()

        val profile = profileRepository.getProfile()
        if (profile != null && profile.progressTrackingEnabled && profile.weeklyReportPromptEnabled) {
            val previousWeek = WeeklyCalendarBounds.previousCompletedWeek(
                dateTimeProvider.todayLocalDate(),
            )
            val alreadyGenerated = weeklyReportRepository.existsForWeek(previousWeek.startDate)
            if (!alreadyGenerated) {
                val language = profile.appLanguage
                AndroidLocalNotificationScheduler.ensureNotificationChannels(
                    context = applicationContext,
                    language = language,
                    stringsProvider = stringsProvider,
                )
                AndroidLocalNotificationScheduler.showDeepLinkNotification(
                    context = applicationContext,
                    channelId = AndroidLocalNotificationScheduler.CHANNEL_WEEKLY_REPORT_PROMPT,
                    notificationId = AndroidLocalNotificationScheduler.NOTIFICATION_ID_WEEKLY_REPORT,
                    title = stringsProvider.get(
                        DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE,
                        language,
                    ),
                    body = stringsProvider.get(
                        DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY,
                        language,
                    ),
                    deepLinkUri = NotificationSchedulingPolicy.WEEKLY_REPORT_DEEP_LINK,
                    smallIconResId = config.smallIconResId,
                )
            }
        }

        rescheduler?.reschedule()
        return Result.success()
    }
}

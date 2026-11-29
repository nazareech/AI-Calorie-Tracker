package com.nazareech.nutrikey.android.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.widget.WidgetBridge
import com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot
import com.nazareech.nutrikey.shared.data.widget.WidgetLocalizedLabels
import org.koin.core.context.GlobalContext
import kotlin.math.abs

/**
 * Native Android home-screen widget built with Jetpack Glance (Material 3).
 *
 * Displays today's calories (consumed / target & remaining or over-target), protein, carbs,
 * water (plus fat in Large 4x4 layout), interactive `+250 ml` button without launching the app,
 * `+ Meal` deep link (`nutrikey://add-meal?mode=photo`), and dashboard tap (`nutrikey://dashboard`).
 */
class DailyProgressGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadEffectiveSnapshot()
        val dashboardIntent = buildDeepLinkIntent(context, DASHBOARD_DEEP_LINK)
        val addMealIntent = buildDeepLinkIntent(context, ADD_MEAL_PHOTO_DEEP_LINK)

        provideContent {
            GlanceTheme {
                DailyProgressWidgetContent(
                    snapshot = snapshot,
                    dashboardIntent = dashboardIntent,
                    addMealIntent = addMealIntent,
                )
            }
        }
    }

    private suspend fun loadEffectiveSnapshot(): WidgetDailySnapshot {
        val koin = GlobalContext.getOrNull()
        val bridge = koin?.getOrNull<WidgetBridge>()
        val dateTimeProvider = koin?.getOrNull<DateTimeProvider>()
        val stringsProvider = koin?.getOrNull<LocalizedStringsProvider>() ?: LocalizedStringsProvider()
        val localeController = koin?.getOrNull<PlatformLocaleController>()

        val todayIso = dateTimeProvider?.todayIsoDate() ?: ""
        val nowMs = dateTimeProvider?.nowEpochMs() ?: 0L
        val stored = bridge?.readSnapshot()
        if (stored != null) {
            return if (todayIso.isNotEmpty()) {
                stored.forDate(todayIsoDate = todayIso, nowEpochMillis = nowMs)
            } else {
                stored
            }
        }

        val fallbackLanguage = AppLanguage.fromCode(localeController?.getSystemLanguageTag())
        return WidgetDailySnapshot(
            date = todayIso,
            caloriesConsumed = 0,
            caloriesTarget = 0,
            caloriesRemaining = 0,
            proteinConsumedG = 0,
            proteinTargetG = 0,
            carbsConsumedG = 0,
            carbsTargetG = 0,
            fatConsumedG = 0,
            fatTargetG = 0,
            waterConsumedMl = 0,
            waterTargetMl = 0,
            languageCode = fallbackLanguage.code,
            labels = WidgetLocalizedLabels.forLanguage(fallbackLanguage, stringsProvider),
            updatedAtEpochMillis = nowMs,
        )
    }

    private fun buildDeepLinkIntent(context: Context, uri: String): Intent =
        Intent(Intent.ACTION_VIEW, uri.toUri()).apply {
            setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    companion object {
        const val DASHBOARD_DEEP_LINK: String = "${AppConfig.DEEP_LINK_SCHEME}://dashboard"
        const val ADD_MEAL_PHOTO_DEEP_LINK: String = "${AppConfig.DEEP_LINK_SCHEME}://add-meal?mode=photo"
        internal val LARGE_HEIGHT_THRESHOLD = 210.dp
    }
}

@Composable
private fun DailyProgressWidgetContent(
    snapshot: WidgetDailySnapshot,
    dashboardIntent: Intent,
    addMealIntent: Intent,
) {
    val size: DpSize = LocalSize.current
    val showExtendedLargeMetrics = size.height >= DailyProgressGlanceWidget.LARGE_HEIGHT_THRESHOLD
    val isOverTarget = snapshot.caloriesRemaining < 0
    val remainingValueText = if (isOverTarget) {
        "+${abs(snapshot.caloriesRemaining)} kcal"
    } else {
        "${snapshot.caloriesRemaining} kcal"
    }
    val remainingCaption = if (isOverTarget) {
        snapshot.labels.overTargetLabel
    } else {
        snapshot.labels.remainingLabel
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(16.dp)
            .background(GlanceTheme.colors.widgetBackground)
            .clickable(actionStartActivity(dashboardIntent))
            .padding(12.dp),
        verticalAlignment = Alignment.Vertical.Top,
    ) {
        // Header: Brand + Remaining / Over-target highlight
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = AppConfig.APP_NAME,
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = "${snapshot.caloriesConsumed} / ${snapshot.caloriesTarget} kcal",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                )
            }
            Column(horizontalAlignment = Alignment.Horizontal.End) {
                Text(
                    text = remainingValueText,
                    style = TextStyle(
                        color = if (isOverTarget) {
                            GlanceTheme.colors.error
                        } else {
                            GlanceTheme.colors.onSurface
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Text(
                    text = remainingCaption,
                    style = TextStyle(
                        color = if (isOverTarget) {
                            GlanceTheme.colors.error
                        } else {
                            GlanceTheme.colors.onSurfaceVariant
                        },
                        fontSize = 10.sp,
                    ),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        // Compact Protein & Carbs row
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            MetricProgressItem(
                label = snapshot.labels.proteinLabel,
                valueText = "${snapshot.proteinConsumedG}/${snapshot.proteinTargetG}g",
                progress = computeProgress(snapshot.proteinConsumedG, snapshot.proteinTargetG),
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            MetricProgressItem(
                label = snapshot.labels.carbsLabel,
                valueText = "${snapshot.carbsConsumedG}/${snapshot.carbsTargetG}g",
                progress = computeProgress(snapshot.carbsConsumedG, snapshot.carbsTargetG),
                modifier = GlanceModifier.defaultWeight(),
            )
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        // Water (and Fat in Large 4x4 size)
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            MetricProgressItem(
                label = snapshot.labels.waterLabel,
                valueText = "${snapshot.waterConsumedMl}/${snapshot.waterTargetMl} ml",
                progress = computeProgress(snapshot.waterConsumedMl, snapshot.waterTargetMl),
                modifier = GlanceModifier.defaultWeight(),
            )
            if (showExtendedLargeMetrics) {
                Spacer(modifier = GlanceModifier.width(8.dp))
                MetricProgressItem(
                    label = snapshot.labels.fatLabel,
                    valueText = "${snapshot.fatConsumedG}/${snapshot.fatTargetG}g",
                    progress = computeProgress(snapshot.fatConsumedG, snapshot.fatTargetG),
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        // Interactive Quick Actions: +250 ml (no Activity launch) and + Meal (photo deep link)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .cornerRadius(10.dp)
                    .background(GlanceTheme.colors.secondaryContainer)
                    .clickable(actionRunCallback<AddWaterWidgetActionCallback>())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = snapshot.labels.addWater250Label,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
            Spacer(modifier = GlanceModifier.width(8.dp))
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .cornerRadius(10.dp)
                    .background(GlanceTheme.colors.primaryContainer)
                    .clickable(actionStartActivity(addMealIntent))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = snapshot.labels.addMealLabel,
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

@Composable
private fun MetricProgressItem(
    label: String,
    valueText: String,
    progress: Float,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = label,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 10.sp,
                ),
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                text = valueText,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
        Spacer(modifier = GlanceModifier.height(2.dp))
        LinearProgressIndicator(
            progress = progress,
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(4.dp),
            color = GlanceTheme.colors.primary,
            backgroundColor = GlanceTheme.colors.surfaceVariant,
        )
    }
}

private fun computeProgress(consumed: Int, target: Int): Float {
    if (target <= 0) return 0f
    return (consumed.toFloat() / target.toFloat()).coerceIn(0f, 1f)
}

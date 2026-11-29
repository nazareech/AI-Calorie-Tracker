package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.mp.KoinPlatformTools
import kotlin.concurrent.Volatile

object KoinHelper {
    @Volatile
    private var koinApp: KoinApplication? = null

    fun start() {
        if (koinApp == null && KoinPlatformTools.defaultContext().getOrNull() == null) {
            koinApp = initKoin()
        }
    }

    private fun resolveKoin(): Koin? =
        koinApp?.koin ?: KoinPlatformTools.defaultContext().getOrNull()

    suspend fun syncPendingWidgetActions(): Int {
        val koin = resolveKoin() ?: return 0
        val useCase = koin.getOrNull<SyncPendingWidgetActionsUseCase>() ?: return 0
        return useCase().getOrDefault(0)
    }

    suspend fun refreshWidgetSnapshot() {
        val koin = resolveKoin() ?: return
        val publisher = koin.getOrNull<TodayWidgetPublisher>() ?: return
        publisher.publishTodaySnapshot()
    }

    suspend fun rescheduleNotifications() {
        val koin = resolveKoin() ?: return
        val useCase = koin.getOrNull<RescheduleNotificationsUseCase>() ?: return
        useCase()
    }
}

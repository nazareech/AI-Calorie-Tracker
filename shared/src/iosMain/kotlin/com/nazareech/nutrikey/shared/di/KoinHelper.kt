package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import org.koin.core.context.GlobalContext

object KoinHelper {
    fun start() {
        if (GlobalContext.getOrNull() == null) {
            initKoin()
        }
    }

    suspend fun syncPendingWidgetActions(): Int {
        val koin = GlobalContext.getOrNull() ?: return 0
        val useCase = koin.getOrNull<SyncPendingWidgetActionsUseCase>() ?: return 0
        return useCase().getOrDefault(0)
    }

    suspend fun refreshWidgetSnapshot() {
        val koin = GlobalContext.getOrNull() ?: return
        val publisher = koin.getOrNull<TodayWidgetPublisher>() ?: return
        publisher.publishTodaySnapshot()
    }

    suspend fun rescheduleNotifications() {
        val koin = GlobalContext.getOrNull() ?: return
        val useCase = koin.getOrNull<RescheduleNotificationsUseCase>() ?: return
        useCase()
    }
}

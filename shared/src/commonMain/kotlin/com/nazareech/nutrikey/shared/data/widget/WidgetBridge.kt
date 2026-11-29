package com.nazareech.nutrikey.shared.data.widget

/**
 * Platform bridge persisting [WidgetDailySnapshot] JSON and triggering native widget refreshes:
 * - Android: private SharedPreferences + Jetpack Glance `updateAll`.
 * - iOS: App Group `NSUserDefaults` (`group.com.nazareech.nutrikey.shared`) + `WidgetCenter.shared.reloadAllTimelines()`.
 */
interface WidgetBridge {
    suspend fun writeSnapshot(snapshot: WidgetDailySnapshot)
    suspend fun readSnapshot(): WidgetDailySnapshot?
    suspend fun triggerWidgetReload()

    /**
     * Reads offline queued water increments recorded by the iOS WidgetKit `AddWaterIntent`.
     */
    suspend fun readPendingWaterDeltas(): List<PendingWidgetWaterDelta> = emptyList()

    /**
     * Removes only the deltas whose IDs have been safely persisted to Room, preserving any
     * concurrent taps recorded while synchronization was in flight.
     */
    suspend fun clearPendingWaterDeltas(processedIds: Set<String>) = Unit
}

object NoOpWidgetBridge : WidgetBridge {
    override suspend fun writeSnapshot(snapshot: WidgetDailySnapshot) = Unit
    override suspend fun readSnapshot(): WidgetDailySnapshot? = null
    override suspend fun triggerWidgetReload() = Unit
}

/**
 * Decoupled hook registered by native host apps (`androidApp` Glance / `iosApp` WidgetKit)
 * so `:shared` triggers widget UI reloads without depending on platform UI frameworks.
 */
fun interface WidgetReloadTrigger {
    suspend fun reloadWidgets()
}

package com.nazareech.nutrikey.shared.data.widget

import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import kotlinx.serialization.json.Json
import platform.Foundation.NSUserDefaults
import kotlin.concurrent.Volatile

/**
 * Lightweight callback holder allowing `iosApp` (`NutriKeyApp.swift`) to register
 * `WidgetCenter.shared.reloadAllTimelines()` without exposing WidgetKit to `:shared`.
 */
object IosWidgetReloadBridge {
    @Volatile
    private var reloadHandler: (() -> Unit)? = null

    fun registerReloadHandler(onReload: () -> Unit) {
        reloadHandler = onReload
    }

    fun reload() {
        reloadHandler?.invoke()
    }
}

/**
 * iOS [WidgetBridge] persisting [WidgetDailySnapshot] JSON and reading offline queued
 * `PendingWidgetWaterDelta` entries from App Group `NSUserDefaults`
 * (`group.com.nazareech.nutrikey.shared`).
 *
 * The WidgetKit extension never opens Room SQLite directly; instead `AddWaterIntent` writes
 * optimistic updates + deltas into this App Group container, which `SyncPendingWidgetActionsUseCase`
 * drains into Room on app activation.
 */
class IosWidgetBridge(
    private val json: Json = NutriKeyJson,
) : WidgetBridge {

    private val defaults: NSUserDefaults by lazy {
        runCatching { NSUserDefaults(suiteName = AppConfig.APP_GROUP_ID) }
            .getOrElse { NSUserDefaults.standardUserDefaults }
    }

    override suspend fun writeSnapshot(snapshot: WidgetDailySnapshot) {
        val encoded = json.encodeToString(snapshot)
        defaults.setObject(encoded, forKey = KEY_SNAPSHOT_JSON)
    }

    override suspend fun readSnapshot(): WidgetDailySnapshot? {
        val raw = defaults.stringForKey(KEY_SNAPSHOT_JSON) ?: return null
        return runCatching { json.decodeFromString<WidgetDailySnapshot>(raw) }.getOrNull()
    }

    override suspend fun triggerWidgetReload() {
        IosWidgetReloadBridge.reload()
    }

    override suspend fun readPendingWaterDeltas(): List<PendingWidgetWaterDelta> {
        val raw = defaults.stringForKey(KEY_PENDING_WATER_DELTAS) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PendingWidgetWaterDelta>>(raw)
        }.getOrDefault(emptyList())
    }

    override suspend fun clearPendingWaterDeltas(processedIds: Set<String>) {
        if (processedIds.isEmpty()) return
        val current = readPendingWaterDeltas()
        val remaining = current.filterNot { it.id in processedIds }
        if (remaining.isEmpty()) {
            defaults.removeObjectForKey(KEY_PENDING_WATER_DELTAS)
        } else {
            val encoded = json.encodeToString(remaining)
            defaults.setObject(encoded, forKey = KEY_PENDING_WATER_DELTAS)
        }
    }

    companion object {
        const val KEY_SNAPSHOT_JSON: String = "nutrikey_widget_snapshot_json"
        const val KEY_PENDING_WATER_DELTAS: String = "pending_widget_water_deltas"
    }
}

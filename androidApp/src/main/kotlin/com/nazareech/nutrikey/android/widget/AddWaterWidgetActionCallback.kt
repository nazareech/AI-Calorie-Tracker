package com.nazareech.nutrikey.android.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import org.koin.core.context.GlobalContext

/**
 * Interactive Glance widget action logging `+250 ml` of water directly into Room KMP
 * without opening the main Activity (FR-10, AGENTS.md Invariant #6).
 */
class AddWaterWidgetActionCallback : ActionCallback {

    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val koin = GlobalContext.getOrNull() ?: return
        val waterTrackingUseCase = koin.getOrNull<WaterTrackingUseCase>() ?: return

        waterTrackingUseCase.addWater(amountMl = QUICK_ADD_WATER_ML)
        DailyProgressGlanceWidget().update(context, glanceId)
    }

    companion object {
        const val QUICK_ADD_WATER_ML: Int = 250
    }
}

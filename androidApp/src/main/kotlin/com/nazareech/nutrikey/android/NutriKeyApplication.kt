package com.nazareech.nutrikey.android

import android.app.Application
import androidx.glance.appwidget.updateAll
import com.nazareech.nutrikey.android.widget.DailyProgressGlanceWidget
import com.nazareech.nutrikey.shared.core.notifications.AndroidNotificationConfig
import com.nazareech.nutrikey.shared.data.widget.WidgetReloadTrigger
import com.nazareech.nutrikey.shared.di.initKoin
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

class NutriKeyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val androidAppModule = module {
            single<WidgetReloadTrigger> {
                WidgetReloadTrigger {
                    DailyProgressGlanceWidget().updateAll(this@NutriKeyApplication)
                }
            }
            single {
                AndroidNotificationConfig(
                    smallIconResId = R.drawable.ic_notification_nutrikey,
                )
            }
        }
        initKoin {
            androidContext(this@NutriKeyApplication)
            modules(androidAppModule)
        }
    }
}

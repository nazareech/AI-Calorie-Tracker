package com.nazareech.nutrikey.shared.di

import android.content.Context
import com.nazareech.nutrikey.shared.core.crypto.AndroidSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.fitness.ActivityTracker
import com.nazareech.nutrikey.shared.core.fitness.AndroidActivityTracker
import com.nazareech.nutrikey.shared.core.localization.AndroidLocaleController
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.AndroidImageCompressor
import com.nazareech.nutrikey.shared.core.media.AndroidMealPhotoStorage
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.notifications.AndroidLocalNotificationScheduler
import com.nazareech.nutrikey.shared.core.notifications.LocalNotificationScheduler
import com.nazareech.nutrikey.shared.data.widget.AndroidWidgetBridge
import com.nazareech.nutrikey.shared.data.widget.WidgetBridge
import com.nazareech.nutrikey.shared.data.widget.WidgetReloadTrigger
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformCoreModule: Module = module {
    single<SecureKeyStorage> { AndroidSecureKeyStorage(get()) }
    single<PlatformLocaleController> { AndroidLocaleController() }
    single<ImageCompressor> { AndroidImageCompressor() }
    single<MealPhotoStorage> { AndroidMealPhotoStorage(context = get<Context>()) }
    single<ActivityTracker> { AndroidActivityTracker(get(), get(), get()) }
    single<WidgetBridge> {
        AndroidWidgetBridge(
            context = get(),
            reloadTrigger = getOrNull<WidgetReloadTrigger>() ?: WidgetReloadTrigger {},
            dateTimeProvider = get(),
            json = get(),
        )
    }
    single<LocalNotificationScheduler> {
        AndroidLocalNotificationScheduler(
            context = get(),
            dateTimeProvider = get(),
            stringsProvider = get(),
            localeController = get(),
        )
    }
}

package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.crypto.IosSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.fitness.ActivityTracker
import com.nazareech.nutrikey.shared.core.fitness.IosActivityTracker
import com.nazareech.nutrikey.shared.core.localization.IosLocaleController
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.media.IosImageCompressor
import com.nazareech.nutrikey.shared.core.media.IosMealPhotoStorage
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.notifications.IosLocalNotificationScheduler
import com.nazareech.nutrikey.shared.core.notifications.LocalNotificationScheduler
import com.nazareech.nutrikey.shared.data.widget.IosWidgetBridge
import com.nazareech.nutrikey.shared.data.widget.WidgetBridge
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformCoreModule: Module = module {
    single<SecureKeyStorage> { IosSecureKeyStorage() }
    single<PlatformLocaleController> { IosLocaleController() }
    single<ImageCompressor> { IosImageCompressor() }
    single<MealPhotoStorage> { IosMealPhotoStorage() }
    single<ActivityTracker> { IosActivityTracker() }
    single<WidgetBridge> { IosWidgetBridge(json = get()) }
    single<LocalNotificationScheduler> { IosLocalNotificationScheduler(dateTimeProvider = get()) }
}

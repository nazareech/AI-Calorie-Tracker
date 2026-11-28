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
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformCoreModule: Module = module {
    single<SecureKeyStorage> { IosSecureKeyStorage() }
    single<PlatformLocaleController> { IosLocaleController() }
    single<ImageCompressor> { IosImageCompressor() }
    single<MealPhotoStorage> { IosMealPhotoStorage() }
    single<ActivityTracker> { IosActivityTracker() }
}

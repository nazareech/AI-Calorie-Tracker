package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.crypto.IosSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.localization.IosLocaleController
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformCoreModule: Module = module {
    single<SecureKeyStorage> { IosSecureKeyStorage() }
    single<PlatformLocaleController> { IosLocaleController() }
}

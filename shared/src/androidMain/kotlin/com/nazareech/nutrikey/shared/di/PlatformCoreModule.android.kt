package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.crypto.AndroidSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.localization.AndroidLocaleController
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformCoreModule: Module = module {
    single<SecureKeyStorage> { AndroidSecureKeyStorage(get()) }
    single<PlatformLocaleController> { AndroidLocaleController() }
}

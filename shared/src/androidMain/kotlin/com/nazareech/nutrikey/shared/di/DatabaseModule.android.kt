package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.platform.DatabaseDriverFactory
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformDatabaseModule: Module = module {
    single { DatabaseDriverFactory(get()) }
}

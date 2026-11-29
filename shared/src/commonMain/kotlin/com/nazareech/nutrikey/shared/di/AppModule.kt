package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.fitness.StepCounterDailyOffsetCalculator
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.core.time.SystemDateTimeProvider
import com.nazareech.nutrikey.shared.core.time.UuidIdGenerator
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import kotlinx.serialization.json.Json
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val sharedCoreModule: Module = module {
    single<Json> { NutriKeyJson }
    single<DateTimeProvider> { SystemDateTimeProvider() }
    single<IdGenerator> { UuidIdGenerator() }
    single { StepCounterDailyOffsetCalculator() }
    single { NutritionCalculator() }
    single { LocalizedStringsProvider() }
    single { NotificationSchedulingPolicy(get()) }
    single { AppLanguageManager(get(), get(), get(), get(), get()) }
}

fun sharedModules(): List<Module> = listOf(
    sharedCoreModule,
    platformCoreModule,
    platformDatabaseModule,
    sharedDatabaseModule,
    sharedAiModule,
    sharedMediaBarcodeModule,
    sharedDomainModule,
    sharedPresentationModule,
)

fun initKoin(appDeclaration: KoinAppDeclaration = {}): KoinApplication =
    startKoin {
        appDeclaration()
        modules(sharedModules())
    }

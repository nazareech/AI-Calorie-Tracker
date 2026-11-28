package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import kotlinx.serialization.json.Json
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val sharedCoreModule: Module = module {
    single<Json> { NutriKeyJson }
    single { NutritionCalculator() }
}

fun sharedModules(): List<Module> = listOf(
    sharedCoreModule,
    platformDatabaseModule,
    sharedDatabaseModule,
)

fun initKoin(appDeclaration: KoinAppDeclaration = {}): KoinApplication =
    startKoin {
        appDeclaration()
        modules(sharedModules())
    }

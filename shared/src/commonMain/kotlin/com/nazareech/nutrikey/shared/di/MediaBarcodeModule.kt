package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeRemoteDataSource
import com.nazareech.nutrikey.shared.data.remote.barcode.OpenFoodFactsClient
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.domain.calculator.BarcodeNutritionCalculator
import org.koin.core.module.Module
import org.koin.dsl.module

val sharedMediaBarcodeModule: Module = module {
    single { BarcodeNutritionCalculator() }
    single<BarcodeRemoteDataSource> { OpenFoodFactsClient(get(), get()) }
    single { BarcodeProductRepository(get(), get(), get(), get()) }
}

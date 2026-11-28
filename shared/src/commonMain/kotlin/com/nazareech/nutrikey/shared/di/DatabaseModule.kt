package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.platform.DatabaseDriverFactory
import org.koin.core.module.Module
import org.koin.dsl.module

expect val platformDatabaseModule: Module

val sharedDatabaseModule: Module = module {
    single<AppDatabase> { buildAppDatabase(get<DatabaseDriverFactory>().createBuilder()) }
    single<DatabaseTransactionRunner> { RoomDatabaseTransactionRunner(get()) }
    single { get<AppDatabase>().userProfileDao() }
    single { get<AppDatabase>().mealDao() }
    single { get<AppDatabase>().weightLogDao() }
    single { get<AppDatabase>().waterLogDao() }
    single { get<AppDatabase>().dailyActivityDao() }
    single { get<AppDatabase>().dailyTargetSnapshotDao() }
    single { get<AppDatabase>().chatMessageDao() }
    single { get<AppDatabase>().weeklyReportDao() }
    single { get<AppDatabase>().aiProviderConfigDao() }
    single { get<AppDatabase>().barcodeProductCacheDao() }
    single { get<AppDatabase>().friendDao() }
}

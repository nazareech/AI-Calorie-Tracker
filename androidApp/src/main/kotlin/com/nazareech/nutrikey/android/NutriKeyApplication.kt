package com.nazareech.nutrikey.android

import android.app.Application
import com.nazareech.nutrikey.shared.di.initKoin
import org.koin.android.ext.koin.androidContext

class NutriKeyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin {
            androidContext(this@NutriKeyApplication)
        }
    }
}

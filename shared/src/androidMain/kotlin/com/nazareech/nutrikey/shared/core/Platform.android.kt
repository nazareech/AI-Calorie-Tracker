package com.nazareech.nutrikey.shared.core

import android.os.Build

actual fun platformName(): String = "Android ${Build.VERSION.SDK_INT}"

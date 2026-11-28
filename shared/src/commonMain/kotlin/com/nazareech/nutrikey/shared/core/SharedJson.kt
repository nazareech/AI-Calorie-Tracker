package com.nazareech.nutrikey.shared.core

import kotlinx.serialization.json.Json

val NutriKeyJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

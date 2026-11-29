package com.nazareech.nutrikey.shared.data.remote.http

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin

internal actual fun createPlatformHttpEngine(): HttpClientEngine = Darwin.create()

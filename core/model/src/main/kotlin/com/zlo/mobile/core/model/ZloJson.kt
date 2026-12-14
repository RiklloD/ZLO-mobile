package com.zlo.mobile.core.model

import kotlinx.serialization.json.Json

object ZloJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
        explicitNulls = false
        coerceInputValues = true
    }
}

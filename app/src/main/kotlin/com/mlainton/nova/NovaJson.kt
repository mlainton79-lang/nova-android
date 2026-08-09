package com.mlainton.nova

import kotlinx.serialization.json.Json

/**
 * Shared JSON configuration for Nova backend payloads.
 *
 * Both configs tolerate additive backend drift (unknown keys ignored),
 * omit nulls on write, and require valid JSON syntax. `backend` is the
 * default for engine/admin decoding; `safeReadModel` remains available
 * as an alias for user-facing read-model parsing.
 */
object NovaJson {

    val backend: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = false
    }

    /**
     * Additive-compatible decoding for user-facing read models. The approval
     * inbox deliberately models only fields that are safe to render; all
     * other backend fields are discarded during decoding.
     */
    val safeReadModel: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = false
    }
}

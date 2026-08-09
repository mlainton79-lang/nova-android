package com.mlainton.nova

import kotlinx.serialization.json.Json

/**
 * Shared JSON configuration for Nova backend payloads.
 *
 * `strict` tolerates additive backend drift:
 * - `ignoreUnknownKeys = true` — a backend that adds a new field (e.g.
 *   Tony Status gaining a `disabled` key) is silently accepted at parse
 *   time. Brick 1 inverted the previous fail-on-drift posture after the
 *   Tony Status screen crashed on a new key: a shipped APK must keep
 *   working when the backend evolves additively, so contract drift is
 *   caught by evals / observability rather than end-user parse crashes.
 * - `explicitNulls = false` — when writing, fields with null values are
 *   omitted. Read-side: missing keys for nullable-with-default fields are
 *   treated as null. Required-non-default fields still throw if missing.
 * - `isLenient = false` — JSON syntax must be valid; no quote-less keys,
 *   no trailing commas. The backend emits standard JSON; we don't accept
 *   anything else.
 */
object NovaJson {

    val strict: Json = Json {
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

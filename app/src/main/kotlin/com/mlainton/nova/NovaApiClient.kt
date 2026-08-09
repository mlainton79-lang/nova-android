package com.mlainton.nova

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.UUID

data class VintedListingRequest(
    val imagePaths: List<String>,
    val platform: String,
    val condition: String = "good",
    val userNotes: String = "",
    val idempotencyKey: String = UUID.randomUUID().toString()
)

data class VintedListingResult(
    val ok: Boolean,
    val itemName: String,
    val brand: String?,
    val title: String,
    val description: String,
    val suggestedPrice: String,
    val condition: String,
    val category: String,
    val confidence: String,
    val needsManualVerification: Boolean,
    val warnings: List<String>,
    val rawJson: String?,
    val errorCode: String?,
    val errorMessage: String?
)

object NovaApiClient {
    const val BASE_URL = "https://web-production-be42b.up.railway.app"
    val DEV_TOKEN: String = BuildConfig.DEV_TOKEN

    data class HistoryItem(val role: String, val content: String)

    data class CouncilFailure(
        val errorClass: String,
        val message: String,
        val stage: String? = null
    )

    data class DarkSeat(
        val name: String,
        val errorClass: String
    )

    data class CouncilHealthData(
        val seats: Int,
        val responded: Int,
        val chair: String?,
        val dark: List<DarkSeat>
    )

    data class CouncilDebugData(
        val decidingBrain: String,
        val round1: Map<String, String>,
        val challenge: String,
        val round2Refined: Map<String, String>,
        val failures: Map<String, CouncilFailure> = emptyMap(),
        val councilHealth: CouncilHealthData? = null
    )

    data class ChatResult(
        val ok: Boolean,
        val provider: String,
        val reply: String,
        val latencyMs: Int? = null,
        val error: String? = null,
        val councilDebug: CouncilDebugData? = null
    )

    data class MemoryEntry(
        val id: String,
        val category: String,
        val text: String,
        val createdAt: String
    )

    fun sendChat(
        provider: String,
        message: String,
        history: List<HistoryItem>,
        context: String? = null,
        documentText: String? = null,
        documentBase64: String? = null,
        documentName: String? = null,
        documentMime: String? = null,
        imageBase64: String? = null
    ): ChatResult {
        return try {
            val url = URL("$BASE_URL/api/v1/chat")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val historyJson = JSONArray()
            history.forEach { item ->
                historyJson.put(JSONObject().apply {
                    put("role", item.role)
                    put("content", item.content)
                })
            }

            val body = JSONObject().apply {
                put("provider", provider)
                put("message", message)
                put("history", historyJson)
                if (!context.isNullOrBlank()) put("context", context)
                if (!documentText.isNullOrBlank()) put("document_text", documentText)
                if (!documentBase64.isNullOrBlank()) put("document_base64", documentBase64)
                if (!documentName.isNullOrBlank()) put("document_name", documentName)
                if (!documentMime.isNullOrBlank()) put("document_mime", documentMime)
                if (!imageBase64.isNullOrBlank()) put("image_base64", imageBase64)
            }

            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val json = JSONObject(responseText.ifBlank { "{}" })

            ChatResult(
                ok = json.optBoolean("ok", statusCode in 200..299),
                provider = provider,
                reply = json.optString("reply", if (statusCode in 200..299) "" else "Tony is having trouble connecting right now. Please try again."),
                latencyMs = if (json.has("latency_ms")) json.optInt("latency_ms") else null,
                error = if (json.has("error")) json.optString("error") else null
            )
        } catch (e: Exception) {
            ChatResult(ok = false, provider = provider, reply = "Tony is having trouble connecting right now. Please try again or switch provider.", error = e.message)
        }
    }

    // Streaming chat — calls onChunk for each word/chunk as it arrives, onDone when complete
    fun sendChatStream(
        provider: String,
        message: String,
        history: List<HistoryItem>,
        location: String? = null,
        context: String? = null,
        documentText: String? = null,
        documentBase64: String? = null,
        documentName: String? = null,
        documentMime: String? = null,
        imageBase64: String? = null,
        onChunk: (String) -> Unit,
        onDone: (ok: Boolean, fullText: String, error: String?, resolvedProvider: String?) -> Unit
    ) {
        try {
            val url = URL("$BASE_URL/api/v1/chat/stream")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/event-stream")
            }

            val historyJson = JSONArray()
            history.forEach { item ->
                historyJson.put(JSONObject().apply {
                    put("role", item.role)
                    put("content", item.content)
                })
            }

            val body = JSONObject().apply {
                put("provider", provider)
                put("message", message)
                put("history", historyJson)
                if (!location.isNullOrBlank()) put("location", location)
                if (!context.isNullOrBlank()) put("context", context)
                if (!documentText.isNullOrBlank()) put("document_text", documentText)
                if (!documentBase64.isNullOrBlank()) put("document_base64", documentBase64)
                if (!documentName.isNullOrBlank()) put("document_name", documentName)
                if (!documentMime.isNullOrBlank()) put("document_mime", documentMime)
                if (!imageBase64.isNullOrBlank()) put("image_base64", imageBase64)
            }

            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val err = readAll(connection.errorStream)
                onDone(false, "", "HTTP $statusCode: $err", null)
                return
            }

            val fullText = StringBuilder()
            var resolvedProvider: String? = null
            val reader = BufferedReader(InputStreamReader(connection.inputStream))
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line ?: continue
                if (!l.startsWith("data:")) continue
                val data = l.removePrefix("data:").trim()
                if (data.isBlank()) continue
                try {
                    val json = JSONObject(data)
                    val type = json.optString("type")
                    val providerHint = if (type == "provider") {
                        json.optString("name").ifBlank { json.optString("provider") }.ifBlank { json.optString("text") }
                    } else {
                        json.optString("provider")
                    }
                    if (providerHint.isNotBlank()) resolvedProvider = providerHint
                    when (type) {
                        "chunk" -> {
                            val chunk = json.optString("text", "")
                            if (chunk.isNotEmpty()) {
                                fullText.append(chunk)
                                onChunk(chunk)
                            }
                        }
                        "error" -> {
                            val errText = json.optString("text", "Unknown error")
                            onDone(false, fullText.toString(), errText, resolvedProvider)
                            return
                        }
                        "done" -> {
                            onDone(true, fullText.toString(), null, resolvedProvider)
                            return
                        }
                    }
                } catch (_: Exception) { }
            }
            onDone(true, fullText.toString(), null, resolvedProvider)
        } catch (e: Exception) {
            onDone(false, "", e.message, null)
        }
    }

    fun sendCouncil(
        message: String,
        history: List<HistoryItem>,
        location: String? = null,
        context: String? = null,
        documentText: String? = null,
        documentBase64: String? = null,
        documentName: String? = null,
        documentMime: String? = null,
        imageBase64: String? = null
    ): ChatResult {
        return try {
            val url = URL("$BASE_URL/api/v1/council")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                doInput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val historyJson = JSONArray()
            history.forEach { item ->
                historyJson.put(JSONObject().apply {
                    put("role", item.role)
                    put("content", item.content)
                })
            }

            val body = JSONObject().apply {
                put("message", message)
                put("history", historyJson)
                put("debug", true)
                if (!location.isNullOrBlank()) put("location", location)
                if (!context.isNullOrBlank()) put("context", context)
                if (!documentText.isNullOrBlank()) put("document_text", documentText)
                if (!documentBase64.isNullOrBlank()) put("document_base64", documentBase64)
                if (!documentName.isNullOrBlank()) put("document_name", documentName)
                if (!documentMime.isNullOrBlank()) put("document_mime", documentMime)
                if (!imageBase64.isNullOrBlank()) put("image_base64", imageBase64)
            }

            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val json = JSONObject(responseText.ifBlank { "{}" })

            // Backend `failures` shape: {provider: {stage, error_class, message}}
            // (app/providers/council.py::_provider_failure). Previous parsing
            // used optString on the value and got "" — a silent contract drift.
            val failures = mutableMapOf<String, CouncilFailure>()
            json.optJSONObject("failures")?.let { f ->
                f.keys().forEach { k ->
                    val obj = f.optJSONObject(k) ?: return@forEach
                    failures[k] = CouncilFailure(
                        errorClass = obj.optString("error_class", "Unknown"),
                        message = obj.optString("message", ""),
                        stage = obj.optString("stage", "").takeIf { it.isNotBlank() }
                    )
                }
            }

            // council_health lives at the top level of the response, not
            // inside debug — it ships on every council reply (healthy or
            // degraded) so the debug panel can render seat status even
            // when debug=false. See _build_council_health in council.py.
            val councilHealth = json.optJSONObject("council_health")?.let { h ->
                val darkList = mutableListOf<DarkSeat>()
                h.optJSONArray("dark")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val entry = arr.optJSONObject(i) ?: continue
                        darkList.add(
                            DarkSeat(
                                name = entry.optString("name", ""),
                                errorClass = entry.optString("error_class", "Unknown")
                            )
                        )
                    }
                }
                CouncilHealthData(
                    seats = h.optInt("seats", 0),
                    responded = h.optInt("responded", 0),
                    chair = h.optString("chair", "").takeIf { it.isNotBlank() },
                    dark = darkList
                )
            }

            val debugData = json.optJSONObject("debug")?.let { d ->
                val round1 = mutableMapOf<String, String>()
                d.optJSONObject("round1")?.let { r -> r.keys().forEach { k -> round1[k] = r.optString(k) } }
                val round2 = mutableMapOf<String, String>()
                d.optJSONObject("round2_refined")?.let { r -> r.keys().forEach { k -> round2[k] = r.optString(k) } }
                CouncilDebugData(
                    decidingBrain = d.optString("deciding_brain", "gemini"),
                    round1 = round1,
                    challenge = d.optString("challenge", ""),
                    round2Refined = round2,
                    failures = failures,
                    councilHealth = councilHealth
                )
            } ?: if (councilHealth != null || failures.isNotEmpty()) {
                // Even without debug=true the seat health envelope may be
                // present (degraded/all-failed paths). Surface it in a
                // minimal CouncilDebugData so the panel can render it.
                CouncilDebugData(
                    decidingBrain = "",
                    round1 = emptyMap(),
                    challenge = "",
                    round2Refined = emptyMap(),
                    failures = failures,
                    councilHealth = councilHealth
                )
            } else null

            ChatResult(
                ok = json.optBoolean("ok", statusCode in 200..299),
                provider = "council",
                reply = json.optString("reply", "Council is unavailable right now."),
                latencyMs = if (json.has("latency_ms")) json.optInt("latency_ms") else null,
                error = if (json.has("error")) json.optString("error") else null,
                councilDebug = debugData
            )
        } catch (e: Exception) {
            ChatResult(ok = false, provider = "council", reply = "Council is having trouble connecting right now. Please try again.", error = e.message)
        }
    }

    fun summarise(messages: List<HistoryItem>): List<String> {
        return try {
            val url = URL("$BASE_URL/api/v1/summarise/")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val messagesJson = JSONArray()
            messages.forEach { item ->
                messagesJson.put(JSONObject().apply {
                    put("role", item.role)
                    put("content", item.content)
                })
            }

            val body = JSONObject().apply { put("messages", messagesJson) }
            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val json = JSONObject(responseText.ifBlank { "{}" })
            val factsArray = json.optJSONArray("facts") ?: return emptyList()
            val facts = mutableListOf<String>()
            for (i in 0 until factsArray.length()) {
                val fact = factsArray.optString(i)
                if (fact.isNotBlank()) facts.add(fact)
            }
            facts
        } catch (_: Exception) { emptyList() }
    }

    fun syncCodebase(files: Map<String, String>): Boolean {
        return try {
            val url = URL("$BASE_URL/api/v1/codebase/sync")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val filesArray = JSONArray()
            files.forEach { (path, content) ->
                filesArray.put(JSONObject().apply {
                    put("path", path)
                    put("content", content)
                })
            }

            val body = JSONObject().apply { put("files", filesArray) }
            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val json = JSONObject(responseText.ifBlank { "{}" })
            json.optBoolean("ok", false)
        } catch (_: Exception) { false }
    }

    fun getMemories(): List<MemoryEntry>? {
        return try {
            val url = URL("$BASE_URL/api/v1/facts?limit=100")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 300000
                readTimeout = 300000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Accept", "application/json")
            }
            val responseText = readAll(connection.inputStream)
            val json = JSONObject(responseText)
            val array = json.optJSONArray("facts") ?: return emptyList()
            val result = mutableListOf<MemoryEntry>()
            for (i in 0 until array.length()) {
                val fact = array.optJSONObject(i) ?: continue
                val subject = fact.optString("subject", "")
                val predicate = fact.optString("predicate", "").replace('_', ' ')
                val value = fact.optString("object", "")
                val text = listOf(subject, predicate, value).filter { it.isNotBlank() }.joinToString(" ")
                result.add(MemoryEntry(
                    id = fact.optInt("id", 0).toString(),
                    category = "facts",
                    text = text,
                    createdAt = fact.optString("last_confirmed_at", "")
                ))
            }
            result
        } catch (_: Exception) { null }
    }

    fun addMemory(category: String, text: String): Boolean {
        // /api/v1/memory doesn't exist on production. /api/v1/facts/extract
        // is the closest available endpoint: it runs LLM extraction over a
        // synthesized conversation turn and saves any facts it infers. The
        // server may save zero or multiple facts from one call, and the
        // stored form is structured (subject/predicate/object) rather than
        // the raw text. Local MemoryStore remains the source of truth for
        // the verbatim string.
        return try {
            val url = URL("$BASE_URL/api/v1/facts/extract")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
            }
            val json = JSONObject().apply {
                put("user_message", "Remember: $text")
                put("assistant_reply", "I will remember that.")
                put("save", true)
            }
            connection.outputStream.use { it.write(json.toString().toByteArray()); it.flush() }
            connection.responseCode in 200..299
        } catch (_: Exception) { false }
    }

    fun deleteMemory(id: String): Boolean {
        val factId = id.toIntOrNull() ?: return false
        return try {
            val url = URL("$BASE_URL/api/v1/facts/delete")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
            }
            val json = JSONObject().apply { put("fact_id", factId) }
            connection.outputStream.use { it.write(json.toString().toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            // The backend returns HTTP 200 even when the delete fails (it wraps
            // DB errors in {"ok": false, ...}). Parse the body and trust the
            // ok field — not just the status code.
            val responseText = readAll(
                if (statusCode in 200..299) connection.inputStream else connection.errorStream
            )
            val body = JSONObject(responseText.ifBlank { "{}" })
            statusCode in 200..299 && body.optBoolean("ok", false)
        } catch (_: Exception) { false }
    }

    fun forgetFactsMatching(query: String): Int {
        val needle = query.trim().lowercase(java.util.Locale.ROOT)
        if (needle.isEmpty()) return 0
        val facts = getMemories() ?: return 0
        var removed = 0
        for (fact in facts) {
            if (fact.text.lowercase(java.util.Locale.ROOT).contains(needle)) {
                if (deleteMemory(fact.id)) removed++
            }
        }
        return removed
    }

    fun getMorningReport(): String? {
        return try {
            val url = URL("$BASE_URL/api/v1/think/morning")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 300000
                readTimeout = 300000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Accept", "application/json")
            }
            val responseText = readAll(connection.inputStream)
            val json = JSONObject(responseText)
            if (json.optBoolean("ok", false)) {
                val report = json.optJSONObject("report")
                if (report != null && report.has("summary")) {
                    val summary = report.optString("summary", "")
                    if (summary.isNotBlank()) summary else null
                } else null
            } else null
        } catch (_: Exception) { null }
    }

    fun formatTranscript(chatJson: String): String? {
        return try {
            val url = URL("$BASE_URL/api/v1/chat/transcript/format")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 300000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/markdown")
            }
            connection.outputStream.use { it.write(chatJson.toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                null
            } else {
                readAll(connection.inputStream).ifBlank { null }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun createVintedListingMulti(req: VintedListingRequest): VintedListingResult {
        val imagesArray = JSONArray()
        for (path in req.imagePaths) {
            val file = File(path)
            if (!file.exists()) continue
            val b64 = downscaleJpegToBase64(file) ?: continue
            imagesArray.put(JSONObject().apply {
                put("base64", b64)
                put("mime", "image/jpeg")
            })
        }

        if (imagesArray.length() == 0) {
            return VintedListingResult(
                ok = false, itemName = "", brand = null, title = "", description = "",
                suggestedPrice = "", condition = "", category = "", confidence = "",
                needsManualVerification = true, warnings = emptyList(),
                rawJson = null, errorCode = "no_images_readable",
                errorMessage = "Couldn't read any of your photos. Try retaking."
            )
        }

        val body = JSONObject().apply {
            put("platform", req.platform)
            put("condition", req.condition)
            put("user_notes", req.userNotes)
            put("images", imagesArray)
        }.toString()

        return try {
            val url = URL("$BASE_URL/api/v1/vinted/create-listing")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30000
                readTimeout = 300000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("X-Idempotency-Key", req.idempotencyKey)
            }

            connection.outputStream.use { it.write(body.toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            when {
                statusCode in 200..299 -> {
                    val responseText = readAll(connection.inputStream)
                    parseVintedListingResult(responseText)
                }
                statusCode == 401 || statusCode == 403 -> VintedListingResult(
                    ok = false, itemName = "", brand = null, title = "", description = "",
                    suggestedPrice = "", condition = "", category = "", confidence = "",
                    needsManualVerification = true, warnings = emptyList(),
                    rawJson = null, errorCode = "auth_error",
                    errorMessage = "Auth issue — check token. Photos kept."
                )
                statusCode == 422 -> VintedListingResult(
                    ok = false, itemName = "", brand = null, title = "", description = "",
                    suggestedPrice = "", condition = "", category = "", confidence = "",
                    needsManualVerification = true, warnings = emptyList(),
                    rawJson = null, errorCode = "invalid_payload",
                    errorMessage = "Photos couldn't be sent (invalid format). Photos kept."
                )
                statusCode in 500..599 -> VintedListingResult(
                    ok = false, itemName = "", brand = null, title = "", description = "",
                    suggestedPrice = "", condition = "", category = "", confidence = "",
                    needsManualVerification = true, warnings = emptyList(),
                    rawJson = null, errorCode = "backend_error",
                    errorMessage = "Tony's having trouble. Photos kept — try again."
                )
                else -> VintedListingResult(
                    ok = false, itemName = "", brand = null, title = "", description = "",
                    suggestedPrice = "", condition = "", category = "", confidence = "",
                    needsManualVerification = true, warnings = emptyList(),
                    rawJson = null, errorCode = "unexpected_status",
                    errorMessage = "Unexpected response from Tony (HTTP $statusCode). Photos kept."
                )
            }
        } catch (e: SocketTimeoutException) {
            android.util.Log.e("NovaApiClient", "createVintedListingMulti timeout", e)
            VintedListingResult(
                ok = false, itemName = "", brand = null, title = "", description = "",
                suggestedPrice = "", condition = "", category = "", confidence = "",
                needsManualVerification = true, warnings = emptyList(),
                rawJson = null, errorCode = "timeout",
                errorMessage = "Tony took too long. Photos kept — try again."
            )
        } catch (e: java.io.IOException) {
            android.util.Log.e("NovaApiClient", "createVintedListingMulti IO error", e)
            VintedListingResult(
                ok = false, itemName = "", brand = null, title = "", description = "",
                suggestedPrice = "", condition = "", category = "", confidence = "",
                needsManualVerification = true, warnings = emptyList(),
                rawJson = null, errorCode = "network_error",
                errorMessage = "Couldn't reach Tony. Photos kept — try again."
            )
        } catch (e: Exception) {
            android.util.Log.e("NovaApiClient", "createVintedListingMulti unknown error", e)
            VintedListingResult(
                ok = false, itemName = "", brand = null, title = "", description = "",
                suggestedPrice = "", condition = "", category = "", confidence = "",
                needsManualVerification = true, warnings = emptyList(),
                rawJson = null, errorCode = "unknown_error",
                errorMessage = "Something went wrong. Photos kept."
            )
        }
    }

    private fun parseVintedListingResult(rawBody: String): VintedListingResult {
        return try {
            val root = JSONObject(rawBody)
            val item = root.optJSONObject("item") ?: JSONObject()
            val listing = root.optJSONObject("listing") ?: JSONObject()
            val warningsArray = root.optJSONArray("warnings")
            val warnings = mutableListOf<String>()
            if (warningsArray != null) {
                for (i in 0 until warningsArray.length()) {
                    val w = warningsArray.optString(i, "")
                    if (w.isNotBlank()) warnings.add(w)
                }
            }

            val itemName = item.optString("item_name", "").takeIf { it.isNotBlank() }
                ?: listing.optString("title", "").takeIf { it.isNotBlank() }
                ?: "Unknown item"

            val brand = item.optString("brand", "").takeIf { it.isNotBlank() }

            val title = listing.optString("title", "").takeIf { it.isNotBlank() } ?: itemName
            val description = listing.optString("description", "")

            val rawPrice: Any? = if (listing.has("suggested_price") && !listing.isNull("suggested_price")) {
                listing.opt("suggested_price")
            } else if (item.has("suggested_uk_resale_price") && !item.isNull("suggested_uk_resale_price")) {
                item.opt("suggested_uk_resale_price")
            } else null
            val suggestedPrice = when (rawPrice) {
                is Int -> "£$rawPrice"
                is Double -> "£${rawPrice.toInt()}"
                is Long -> "£$rawPrice"
                is String -> if (rawPrice.startsWith("£")) rawPrice else "£$rawPrice"
                null -> ""
                else -> "£$rawPrice"
            }

            val condition = listing.optString("condition", "").takeIf { it.isNotBlank() }
                ?: item.optString("condition_visible", "").takeIf { it.isNotBlank() }
                ?: "good"

            val category = listing.optString("category_suggestion", "").takeIf { it.isNotBlank() }
                ?: item.optString("category", "").takeIf { it.isNotBlank() }
                ?: ""

            val confidence = item.optString("confidence", "")
            val needsManualVerification = item.optBoolean("needs_manual_verification", false)

            val parseOk = title.isNotBlank() && description.isNotBlank()

            VintedListingResult(
                ok = parseOk,
                itemName = itemName,
                brand = brand,
                title = title,
                description = description,
                suggestedPrice = suggestedPrice,
                condition = condition,
                category = category,
                confidence = confidence,
                needsManualVerification = needsManualVerification,
                warnings = warnings,
                rawJson = rawBody,
                errorCode = if (parseOk) null else "incomplete_response",
                errorMessage = if (parseOk) null else "Tony returned an incomplete draft. Photos kept — try again."
            )
        } catch (e: Exception) {
            android.util.Log.e("NovaApiClient", "parseVintedListingResult failed", e)
            VintedListingResult(
                ok = false, itemName = "", brand = null, title = "", description = "",
                suggestedPrice = "", condition = "", category = "", confidence = "",
                needsManualVerification = true, warnings = emptyList(),
                rawJson = rawBody, errorCode = "parse_error",
                errorMessage = "Couldn't read Tony's response. Photos kept — try again."
            )
        }
    }

    private fun downscaleJpegToBase64(file: File, maxEdgePx: Int = 1600, quality: Int = 85): String? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOptions)

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) return null

            var sampleSize = 1
            while ((boundsOptions.outWidth / sampleSize) > maxEdgePx * 2 ||
                   (boundsOptions.outHeight / sampleSize) > maxEdgePx * 2) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val sampledBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null

            val w = sampledBitmap.width
            val h = sampledBitmap.height
            val scale = if (w >= h) maxEdgePx.toFloat() / w else maxEdgePx.toFloat() / h
            val finalBitmap = if (scale < 1.0f) {
                Bitmap.createScaledBitmap(sampledBitmap, (w * scale).toInt(), (h * scale).toInt(), true)
            } else {
                sampledBitmap
            }

            val baos = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            val bytes = baos.toByteArray()

            if (finalBitmap !== sampledBitmap) sampledBitmap.recycle()
            finalBitmap.recycle()

            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (e: Exception) {
            android.util.Log.e("NovaApiClient", "downscaleJpegToBase64 failed for ${file.absolutePath}", e)
            null
        }
    }

    private fun readAll(stream: InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream)).use { reader ->
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line).append("\n")
            }
            sb.toString()
        }
    }

    // =========================================================================
    // N1.email-draft-B: Email drafts UI surface.
    // Wraps the v1 backend (commits 4ec826c + 64dc2aa + ab3317b) so Matthew
    // can list, send (with optional edits), dismiss, and trigger autonomous
    // scans of pending email drafts from the Android app.
    // =========================================================================

    /**
     * Tolerant JSON parse. Returns null on any parse failure (blank text,
     * non-object root, invalid JSON, stray characters). Used by the draft
     * endpoints so a 2xx HTTP success isn't overruled by a body-parse
     * exception.
     */
    private fun parseJsonOrNull(text: String): JSONObject? {
        if (text.isBlank()) return null
        return try { JSONObject(text) } catch (e: Exception) { null }
    }

    data class EmailDraft(
        val id: Int,
        val account: String,
        val from: String,
        val originalSubject: String,
        val draftTo: String,
        val draftSubject: String,
        val draftBody: String,
        val reasoning: String,
        val status: String,
        val createdAt: String
    )

    data class DraftListResult(
        val ok: Boolean,
        val drafts: List<EmailDraft>,
        val error: String? = null
    )

    data class DraftActionResult(
        val ok: Boolean,
        val message: String? = null,
        val error: String? = null
    )

    data class DraftScanResult(
        val ok: Boolean,
        val draftsCreated: Int = 0,
        val emailsChecked: Int = 0,
        val errors: List<String> = emptyList(),
        val error: String? = null
    )

    fun listEmailDrafts(): DraftListResult {
        return try {
            val url = URL("$BASE_URL/api/v1/drafts")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 30000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Accept", "application/json")
            }
            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            if (!httpOk) {
                // Non-2xx: prefer parsed error, fall back to raw body / status.
                val err = json?.optString("error", null)
                    ?: responseText.take(200).ifBlank { "HTTP $statusCode" }
                return DraftListResult(false, emptyList(), err)
            }
            // 2xx: trust HTTP success. Body parse is best-effort for the list.
            // Missing/non-array "drafts" is treated as empty list, not failure.
            val drafts = mutableListOf<EmailDraft>()
            val arr = json?.optJSONArray("drafts") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                drafts.add(
                    EmailDraft(
                        id = o.optInt("id", 0),
                        account = o.optString("account", ""),
                        from = o.optString("from", ""),
                        originalSubject = o.optString("original_subject", ""),
                        draftTo = o.optString("draft_to", ""),
                        draftSubject = o.optString("draft_subject", ""),
                        draftBody = o.optString("draft_body", ""),
                        reasoning = o.optString("reasoning", ""),
                        status = o.optString("status", "pending"),
                        createdAt = o.optString("created_at", "")
                    )
                )
            }
            // Respect explicit json.ok=false on a 2xx (rare backend pattern).
            val ok = if (json != null && json.has("ok")) json.optBoolean("ok", true) else true
            DraftListResult(ok, drafts)
        } catch (e: Exception) {
            DraftListResult(false, emptyList(), e.message ?: "network error")
        }
    }

    fun sendEmailDraft(draftId: Int, finalSubject: String?, finalBody: String?): DraftActionResult {
        return try {
            val url = URL("$BASE_URL/api/v1/drafts/$draftId/send")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 60000
                readTimeout = 60000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            // Body: include only non-null overrides. Backend treats absent
            // fields as "use stored draft fields" (trust anchors locked DB-side).
            val body = JSONObject()
            if (finalSubject != null) body.put("final_subject", finalSubject)
            if (finalBody != null) body.put("final_body", finalBody)
            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            // Trust HTTP status. Only override to false if a 2xx body
            // explicitly says ok=false (rare backend pattern). Parse failure
            // on a 2xx is silently ignored — the email already left the server.
            val ok = if (json != null && json.has("ok")) {
                json.optBoolean("ok", httpOk)
            } else {
                httpOk
            }
            DraftActionResult(
                ok = ok,
                message = if (ok) (json?.optString("message", "Sent.") ?: "Sent.") else null,
                error = if (!ok) {
                    json?.optString("error", null)
                        ?: responseText.take(200).ifBlank { "HTTP $statusCode" }
                } else null
            )
        } catch (e: Exception) {
            DraftActionResult(false, error = e.message ?: "network error")
        }
    }

    fun dismissEmailDraft(draftId: Int): DraftActionResult {
        return try {
            val url = URL("$BASE_URL/api/v1/drafts/$draftId/dismiss")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30000
                readTimeout = 30000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write("{}".toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            val ok = if (json != null && json.has("ok")) {
                json.optBoolean("ok", httpOk)
            } else {
                httpOk
            }
            DraftActionResult(
                ok = ok,
                message = if (ok) (json?.optString("message", "Dismissed.") ?: "Dismissed.") else null,
                error = if (!ok) {
                    json?.optString("error", null)
                        ?: responseText.take(200).ifBlank { "HTTP $statusCode" }
                } else null
            )
        } catch (e: Exception) {
            DraftActionResult(false, error = e.message ?: "network error")
        }
    }

    // =========================================================================
    // R2-frontend foundation: engine/admin endpoints typed via kotlinx.serialization.
    // First consumers: TonyStatusActivity (status + worker_log). Pattern is the
    // template for the capabilities / gaps / builder-pending screens to follow:
    // synchronous HTTP, wrap exceptions into ApiCall.Failure, never throw.
    // =========================================================================

    /**
     * Tony Status snapshot for the operational screen.
     *
     * Returns ApiCall<TonyStatusResult>. Never throws — every failure path
     * (network, non-2xx, JSON parse, contract drift via strict-mode
     * SerializationException) collapses into ApiCall.Failure.
     */
    fun getTonyStatus(): ApiCall<TonyStatusResult> = httpGetSerialized(
        path = "/api/v1/status",
        deserialize = { NovaJson.backend.decodeFromString(TonyStatusResult.serializer(), it) },
    )

    /**
     * Recent rows from tony_worker_log.
     *
     * @param hours window in hours (defaults to 24, backend caps at 168).
     */
    fun getWorkerLogRecent(hours: Int = 24): ApiCall<WorkerLogResult> = httpGetSerialized(
        path = "/api/v1/admin/worker_log/recent?hours=$hours",
        deserialize = { NovaJson.backend.decodeFromString(WorkerLogResult.serializer(), it) },
    )

    /** Actionable daily focus view: briefing, next actions, health flags, approvals. */
    fun getTodayBrief(): ApiCall<TodayBriefResult> = httpGetSerialized(
        path = "/api/v1/briefing/now",
        safeFailureMessages = true,
        deserialize = {
            NovaJson.safeReadModel.decodeFromString(TodayBriefResult.serializer(), it)
        },
    )

    /** End-of-day review and follow-up actions. */
    fun getDailyReview(): ApiCall<DailyReviewResult> = httpGetSerialized(
        path = "/api/v1/review/today",
        safeFailureMessages = true,
        deserialize = {
            NovaJson.safeReadModel.decodeFromString(DailyReviewResult.serializer(), it)
        },
    )

    /** Deterministic daily-loop quality gate for Capture / Now / Review. */
    fun getDailyLoopQuality(): ApiCall<DailyLoopQualityResult> = httpGetSerialized(
        path = "/api/v1/evals/daily-loop",
        safeFailureMessages = true,
        deserialize = {
            NovaJson.safeReadModel.decodeFromString(DailyLoopQualityResult.serializer(), it)
        },
    )

    /** Save a guarded low-risk note to Nova memory. */
    fun captureNote(text: String, category: String = "capture"): ApiCall<CaptureNoteResult> {
        val body = JSONObject().apply {
            put("text", text)
            put("category", category)
        }
        return httpPostJsonSerialized(
            path = "/api/v1/capture/note",
            body = body,
            failureVerb = "save this note",
            deserialize = {
                NovaJson.safeReadModel.decodeFromString(CaptureNoteResult.serializer(), it)
            },
        )
    }

    /** Read-only, sanitized view of approvals currently waiting for review. */
    fun getPendingApprovals(): ApiCall<ApprovalInboxResult> = httpGetSerialized(
        path = "/api/v1/approvals/pending",
        safeFailureMessages = true,
        deserialize = {
            NovaJson.safeReadModel.decodeFromString(ApprovalInboxResult.serializer(), it)
        },
    )

    /** Reject one pending approval without approving or executing it. */
    fun rejectPendingApproval(pendingId: String): ApiCall<ApprovalRejectResult> {
        if (pendingId.isBlank()) {
            return ApiCall.Failure(message = "Could not reject this approval.")
        }
        val encodedId = Uri.encode(pendingId)
        return httpPostSerialized(
            path = "/api/v1/approvals/$encodedId/reject",
            failureVerb = "reject",
            deserialize = {
                NovaJson.safeReadModel.decodeFromString(ApprovalRejectResult.serializer(), it)
            },
        )
    }

    /** Mark one pending approval as approved without executing or resuming it. */
    fun approvePendingApproval(pendingId: String): ApiCall<ApprovalApproveResult> {
        if (pendingId.isBlank()) {
            return ApiCall.Failure(message = "Could not approve this approval.")
        }
        val encodedId = Uri.encode(pendingId)
        return httpPostSerialized(
            path = "/api/v1/approvals/$encodedId/approve",
            failureVerb = "approve",
            deserialize = {
                NovaJson.safeReadModel.decodeFromString(ApprovalApproveResult.serializer(), it)
            },
        )
    }

    /** Bodyless POST helper for approval mark-only endpoints. */
    private fun <T> httpPostSerialized(
        path: String,
        failureVerb: String,
        deserialize: (String) -> T,
    ): ApiCall<T> {
        return try {
            val url = URL("$BASE_URL$path")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Accept", "application/json")
            }
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                return ApiCall.Failure(
                    message = "Could not $failureVerb this approval (HTTP $statusCode).",
                    statusCode = statusCode,
                )
            }
            val text = readAll(connection.inputStream)
            ApiCall.Success(body = deserialize(text))
        } catch (e: Exception) {
            ApiCall.Failure(
                message = "Could not $failureVerb this approval. Check your connection and try again.",
                cause = e,
            )
        }
    }

    /** JSON POST helper for typed engine endpoints. */
    private fun <T> httpPostJsonSerialized(
        path: String,
        body: JSONObject,
        failureVerb: String,
        deserialize: (String) -> T,
    ): ApiCall<T> {
        return try {
            val url = URL("$BASE_URL$path")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { stream ->
                stream.write(body.toString().toByteArray())
                stream.flush()
            }
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                return ApiCall.Failure(
                    message = "Could not $failureVerb (HTTP $statusCode).",
                    statusCode = statusCode,
                )
            }
            val text = readAll(connection.inputStream)
            ApiCall.Success(body = deserialize(text))
        } catch (e: Exception) {
            ApiCall.Failure(
                message = "Could not $failureVerb. Check your connection and try again.",
                cause = e,
            )
        }
    }

    /**
     * Shared HTTP-GET helper for the typed engine endpoints. Bearer auth,
     * standard timeouts, exception-free contract.
     *
     * Deliberately NOT touching the existing HttpURLConnection blocks in
     * sendChat/sendCouncil/etc. — those have per-method timeouts and
     * response-shape parsing that would need careful migration. This helper
     * is opt-in for new typed methods only.
     */
    private fun <T> httpGetSerialized(
        path: String,
        safeFailureMessages: Boolean = false,
        deserialize: (String) -> T,
    ): ApiCall<T> {
        return try {
            val url = URL("$BASE_URL$path")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Accept", "application/json")
            }
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val message = if (safeFailureMessages) {
                    "Could not load approvals (HTTP $statusCode)."
                } else {
                    val errBody = readAll(connection.errorStream).take(200).ifBlank { "HTTP $statusCode" }
                    "HTTP $statusCode: $errBody"
                }
                return ApiCall.Failure(
                    message = message,
                    statusCode = statusCode,
                )
            }
            val text = readAll(connection.inputStream)
            ApiCall.Success(body = deserialize(text))
        } catch (e: Exception) {
            ApiCall.Failure(
                message = if (safeFailureMessages) {
                    "Could not load approvals. Check your connection and try again."
                } else {
                    e.message ?: "network or parse error"
                },
                cause = e,
            )
        }
    }

    fun scanInboxForDrafts(): DraftScanResult {
        return try {
            val url = URL("$BASE_URL/api/v1/drafts/scan")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 90000
                readTimeout = 90000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write("{}".toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            val ok = if (json != null && json.has("ok")) {
                json.optBoolean("ok", httpOk)
            } else {
                httpOk
            }
            val errors = mutableListOf<String>()
            json?.optJSONArray("errors")?.let {
                for (i in 0 until it.length()) errors.add(it.optString(i))
            }
            DraftScanResult(
                ok = ok,
                draftsCreated = json?.optInt("drafts_created", 0) ?: 0,
                emailsChecked = json?.optInt("emails_checked", 0) ?: 0,
                errors = errors,
                error = if (!ok) {
                    json?.optString("error", null)
                        ?: responseText.take(200).ifBlank { "HTTP $statusCode" }
                } else null
            )
        } catch (e: Exception) {
            DraftScanResult(false, error = e.message ?: "network error")
        }
    }

    data class CalendarEvent(
        val eventId: String,
        val calendarId: String,
        val calendarName: String?,
        val accountName: String?,
        val title: String,
        val startMs: Long,
        val endMs: Long,
        val allDay: Boolean,
        val location: String?,
        val description: String?
    )

    data class CalendarSyncResult(
        val ok: Boolean,
        val syncedCount: Int = 0,
        val error: String? = null
    )

    data class PushTokenRegistrationResult(
        val ok: Boolean,
        val error: String? = null,
    )

    fun registerPushToken(token: String): PushTokenRegistrationResult {
        return try {
            val url = URL("$BASE_URL/api/v1/push/register")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30000
                readTimeout = 30000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            val body = JSONObject().apply {
                put("token", token)
                put("platform", "android")
                put("app_package", "com.mlainton.nova")
                put("source", "nova_android")
                put("device_model", android.os.Build.MODEL)
                put("sdk_int", android.os.Build.VERSION.SDK_INT)
            }
            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }
            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            val ok = if (json != null && json.has("ok")) json.optBoolean("ok", httpOk) else httpOk
            PushTokenRegistrationResult(ok, if (!ok) "HTTP $statusCode" else null)
        } catch (e: Exception) {
            PushTokenRegistrationResult(false, e.message ?: "network error")
        }
    }

    fun syncCalendarEvents(events: List<CalendarEvent>): CalendarSyncResult {
        return try {
            val url = URL("$BASE_URL/api/v1/calendar/sync")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30000
                readTimeout = 60000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $DEV_TOKEN")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            val eventsArray = JSONArray()
            events.forEach { e ->
                eventsArray.put(JSONObject().apply {
                    put("event_id", e.eventId)
                    put("calendar_id", e.calendarId)
                    if (!e.calendarName.isNullOrBlank()) put("calendar_name", e.calendarName)
                    if (!e.accountName.isNullOrBlank()) put("account_name", e.accountName)
                    put("title", e.title)
                    put("start_ms", e.startMs)
                    put("end_ms", e.endMs)
                    put("all_day", e.allDay)
                    if (!e.location.isNullOrBlank()) put("location", e.location)
                    if (!e.description.isNullOrBlank()) put("description", e.description)
                })
            }
            val body = JSONObject().apply { put("events", eventsArray) }
            connection.outputStream.use { it.write(body.toString().toByteArray()); it.flush() }

            val statusCode = connection.responseCode
            val responseText = readAll(if (statusCode in 200..299) connection.inputStream else connection.errorStream)
            val httpOk = statusCode in 200..299
            val json = parseJsonOrNull(responseText)
            val ok = if (json != null && json.has("ok")) json.optBoolean("ok", httpOk) else httpOk
            CalendarSyncResult(
                ok = ok,
                syncedCount = json?.optInt("synced_count", 0) ?: 0,
                error = if (!ok) {
                    json?.optString("error", null)
                        ?: responseText.take(200).ifBlank { "HTTP $statusCode" }
                } else null
            )
        } catch (e: Exception) {
            CalendarSyncResult(false, error = e.message ?: "network error")
        }
    }
}

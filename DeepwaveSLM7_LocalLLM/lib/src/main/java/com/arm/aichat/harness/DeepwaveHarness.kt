package com.arm.aichat.harness

import org.json.JSONObject
import java.io.File
import kotlin.math.ceil

enum class HarnessPreset(val id: String, val systemPrompt: String, val requiredKeys: List<String>) {
    ASSISTANT(
        id = "assistant",
        systemPrompt = "You are DeepwaveSLM, a concise on-device Android assistant.",
        requiredKeys = emptyList()
    ),
    EXTRACTOR(
        id = "extractor",
        systemPrompt = "Return ONLY a JSON object with keys: documentType, identifier, totalAmount, currency, confidence.",
        requiredKeys = listOf("documentType", "identifier", "confidence")
    ),
    SPATIAL_XR(
        id = "spatial_xr",
        systemPrompt = "Return ONLY a JSON object for Android XR with keys: intent, target, anchor, spokenConfirmation.",
        requiredKeys = listOf("intent", "target", "spokenConfirmation")
    )
}

data class HarnessTurnMessage(
    val role: String,
    val content: String
)

data class PrunedContextResult(
    val keptHistory: List<HarnessTurnMessage>,
    val prunedCount: Int,
    val estimatedPromptTokens: Int
)

object ContextWindowManager {
    fun estimateTokens(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return ceil(trimmed.length / 3.8).toInt() + 2
    }

    fun pruneHistory(
        history: List<HarnessTurnMessage>,
        systemPrompt: String,
        userInput: String,
        maxContextTokens: Int,
        reserveResponseTokens: Int = 512
    ): PrunedContextResult {
        val budget = maxOf(128, maxContextTokens - reserveResponseTokens)
        var usedTokens = estimateTokens(systemPrompt) + estimateTokens(userInput)

        val keptReversed = mutableListOf<HarnessTurnMessage>()
        for (msg in history.reversed()) {
            val cost = estimateTokens(msg.content)
            if (usedTokens + cost <= budget) {
                keptReversed.add(msg)
                usedTokens += cost
            } else {
                break
            }
        }

        val kept = keptReversed.reversed()
        return PrunedContextResult(
            keptHistory = kept,
            prunedCount = history.size - kept.size,
            estimatedPromptTokens = usedTokens
        )
    }
}

data class SchemaValidationResult(
    val valid: Boolean,
    val fields: Map<String, String>,
    val errors: List<String>
)

object SchemaValidator {
    fun validateJsonObject(rawText: String, requiredKeys: List<String>): SchemaValidationResult {
        val extracted = extractJsonBlock(rawText)
            ?: return SchemaValidationResult(false, emptyMap(), listOf("No JSON object found in response."))

        return try {
            val obj = JSONObject(extracted)
            val errors = mutableListOf<String>()
            for (key in requiredKeys) {
                if (!obj.has(key) || obj.isNull(key)) {
                    errors.add("Missing required key '$key'")
                }
            }
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.get(k).toString()
            }
            SchemaValidationResult(errors.isEmpty(), map, errors)
        } catch (ex: Exception) {
            SchemaValidationResult(false, emptyMap(), listOf(ex.message ?: "Malformed JSON"))
        }
    }

    private fun extractJsonBlock(rawText: String): String? {
        val trimmed = rawText.trim()
        val first = trimmed.indexOf('{')
        val last = trimmed.lastIndexOf('}')
        if (first == -1 || last <= first) return null
        return trimmed.substring(first, last + 1)
    }
}

data class RoutingDecision(
    val route: String,
    val reason: String,
    val confidence: Double,
    val offlineStrict: Boolean
)

object GuardrailsAndRouter {
    fun checkInput(input: String, maxChars: Int = 6000): Pair<Boolean, String?> {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false to "Empty input message."
        if (trimmed.length > maxChars) return false to "Input exceeds $maxChars character safety limit."
        return true to null
    }

    fun decideRoute(
        offlineStrict: Boolean,
        isOnline: Boolean,
        validationFailed: Boolean
    ): RoutingDecision {
        val confidence = if (validationFailed) 0.4 else 0.94
        if (offlineStrict || !validationFailed || !isOnline) {
            return RoutingDecision(
                route = "local",
                reason = if (offlineStrict) "Offline-strict mode keeps inference 100% on-device."
                else "Handled locally on-device.",
                confidence = confidence,
                offlineStrict = offlineStrict
            )
        }
        return RoutingDecision(
            route = "cloud_escalation",
            reason = "Local schema validation exhausted; eligible for hybrid Gemini cloud escalation.",
            confidence = confidence,
            offlineStrict = false
        )
    }
}

object ToolRegistry {
    fun dispatch(preset: HarnessPreset, fields: Map<String, String>): String? = when (preset) {
        HarnessPreset.SPATIAL_XR -> "dispatch_spatial_action(${fields["intent"] ?: "unknown"} -> ${fields["target"] ?: "panel"})"
        HarnessPreset.EXTRACTOR -> "extract_document_fields(${fields["identifier"] ?: "doc"})"
        HarnessPreset.ASSISTANT -> null
    }
}

data class TelemetrySnapshot(
    val backend: BackendKind,
    val preset: HarnessPreset,
    val latencyMs: Long,
    val promptTokens: Int,
    val prunedTurns: Int,
    val routing: RoutingDecision
)

class SessionSnapshotStore(private val file: File) {
    fun save(preset: HarnessPreset, kvCachePath: String?, messages: List<HarnessTurnMessage>) {
        val root = JSONObject().apply {
            put("version", 1)
            put("preset", preset.id)
            put("kvCachePath", kvCachePath ?: JSONObject.NULL)
            val arr = org.json.JSONArray()
            for (msg in messages) {
                arr.put(JSONObject().apply {
                    put("role", msg.role)
                    put("content", msg.content)
                })
            }
            put("messages", arr)
        }
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2))
    }

    fun load(): Triple<HarnessPreset, String?, List<HarnessTurnMessage>>? {
        if (!file.exists()) return null
        val root = JSONObject(file.readText())
        val presetId = root.optString("preset", HarnessPreset.ASSISTANT.id)
        val preset = HarnessPreset.entries.firstOrNull { it.id == presetId } ?: HarnessPreset.ASSISTANT
        val kvPath = if (root.isNull("kvCachePath")) null else root.optString("kvCachePath")
        val arr = root.optJSONArray("messages")
        val msgs = mutableListOf<HarnessTurnMessage>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                msgs.add(HarnessTurnMessage(obj.getString("role"), obj.getString("content")))
            }
        }
        return Triple(preset, kvPath, msgs)
    }
}

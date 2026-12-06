package com.accounthub.app.domain.export

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ExportTarget { WORKBUDDY, CODEBUDDY, OPENCODE, CLAUDE_CODE }

data class ExportedConfig(val filename: String, val text: String)

object ConfigExporter {
    private val json = Json { prettyPrint = true }

    fun export(target: ExportTarget, port: Int, models: Map<String, String>): ExportedConfig {
        require(port in 1..65535 && models.isNotEmpty() && models.keys.all(String::isNotBlank))
        val origin = "http://127.0.0.1:$port"
        return when (target) {
            ExportTarget.WORKBUDDY -> ExportedConfig(
                "models.json",
                json.encodeToString(JsonArray(models.map { (id, name) -> buddyModel(id, name, "$origin/v1/chat/completions") })) + "\n",
            )
            ExportTarget.CODEBUDDY -> ExportedConfig(
                "models.json",
                json.encodeToString(
                    buildJsonObject {
                        put("models", JsonArray(models.map { (id, name) -> buddyModel(id, name, "$origin/v1/chat/completions") }))
                    },
                ) + "\n",
            )
            ExportTarget.OPENCODE -> ExportedConfig(
                "opencode.jsonc",
                json.encodeToString(
                    buildJsonObject {
                        put("\$schema", "https://opencode.ai/config.json")
                        put(
                            "provider",
                            buildJsonObject {
                                put(
                                    "pocket-relay",
                                    buildJsonObject {
                                        put("npm", "@ai-sdk/openai-compatible")
                                        put("name", "Pocket Relay")
                                        put(
                                            "options",
                                            buildJsonObject {
                                                put("baseURL", "$origin/v1")
                                                put("apiKey", "{env:POCKET_RELAY_TOKEN}")
                                            },
                                        )
                                        put(
                                            "models",
                                            buildJsonObject {
                                                models.forEach { (id, name) -> put(id, buildJsonObject { put("name", name) }) }
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                ) + "\n",
            )
            ExportTarget.CLAUDE_CODE -> ExportedConfig(
                "pocket-relay.env.sh",
                "export ANTHROPIC_BASE_URL='$origin'\nexport ANTHROPIC_API_KEY=\"\${POCKET_RELAY_TOKEN:?Set POCKET_RELAY_TOKEN first}\"\n",
            )
        }
    }

    private fun buddyModel(id: String, name: String, url: String): JsonObject = buildJsonObject {
        put("id", id)
        put("name", name)
        put("vendor", "OpenAI")
        put("url", url)
        put("apiKey", "\${POCKET_RELAY_TOKEN}")
    }
}

package com.elogog.mobilecode.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiResult(
    val success: Boolean,
    val content: String,
    val error: String?
)

class AiProvider {
    fun chat(config: ProviderConfig, history: List<ChatMessage>, projectName: String?): AiResult {
        if (config.endpoint.isBlank()) {
            return AiResult(false, "", "Set a provider endpoint in Settings.")
        }
        if (config.model.isBlank()) {
            return AiResult(false, "", "Set a model in Settings.")
        }

        var connection: HttpURLConnection? = null
        return try {
            val messages = buildMessages(history, projectName)
            val body = when (config.provider) {
                "ollama" -> JSONObject()
                    .put("model", config.model)
                    .put("stream", false)
                    .put("messages", messages)
                    .put(
                        "options",
                        JSONObject()
                            .put("temperature", config.temperature.toDouble())
                            .put("num_predict", config.maxTokens)
                    )
                    .toString()
                else -> JSONObject()
                    .put("model", config.model)
                    .put("temperature", config.temperature.toDouble())
                    .put("max_tokens", config.maxTokens)
                    .put("messages", messages)
                    .toString()
            }

            val newConnection = URL(config.endpoint).openConnection() as HttpURLConnection
            connection = newConnection
            newConnection.connectTimeout = 15_000
            newConnection.readTimeout = 60_000
            newConnection.requestMethod = "POST"
            newConnection.doOutput = true
            newConnection.setRequestProperty("Content-Type", "application/json")
            newConnection.setRequestProperty("Accept", "application/json")
            if (config.apiKey.isNotBlank()) {
                newConnection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            }
            newConnection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }

            val status = newConnection.responseCode
            val responseStream = if (status in 200..299) {
                newConnection.inputStream
            } else {
                newConnection.errorStream
            }
            val responseText = responseStream?.bufferedReader()?.use { it.readText() } ?: ""
            if (status !in 200..299) {
                AiResult(false, "", "HTTP $status: ${errorMessage(responseText)}")
            } else {
                val content = parseContent(config.provider, responseText)
                if (content.isBlank()) {
                    AiResult(false, "", "The provider returned an empty response.")
                } else {
                    AiResult(true, content, null)
                }
            }
        } catch (error: Exception) {
            AiResult(false, "", error.message ?: error.javaClass.simpleName)
        } finally {
            connection?.disconnect()
        }
    }

    private fun buildMessages(
        history: List<ChatMessage>,
        projectName: String?
    ): JSONArray {
        val messages = JSONArray()
        val projectContext = projectName?.let { " Current project: $it." } ?: ""
        messages.put(
            JSONObject()
                .put("role", "system")
                .put(
                    "content",
                    "You are Mobile Code, a software development assistant.$projectContext " +
                        "You do not have direct access to the user's files. " +
                        "Ask for code or command output when needed and never claim an action ran " +
                        "unless the user confirms its result."
                )
        )
        history.takeLast(20).forEach { message ->
            messages.put(
                JSONObject()
                    .put("role", message.role)
                    .put("content", message.content)
            )
        }
        return messages
    }

    private fun parseContent(provider: String, responseText: String): String {
        val response = JSONObject(responseText)
        if (provider == "ollama") {
            return response.optJSONObject("message")?.optString("content", "") ?: ""
        }
        val choices = response.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        return choices.getJSONObject(0)
            .optJSONObject("message")
            ?.optString("content", "") ?: ""
    }

    private fun errorMessage(responseText: String): String {
        if (responseText.isBlank()) return "Request failed"
        return try {
            val response = JSONObject(responseText)
            response.opt("error")?.toString() ?: responseText
        } catch (_: Exception) {
            responseText
        }
    }
}

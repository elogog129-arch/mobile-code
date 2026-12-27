package com.elogog.mobilecode.data

data class Project(
    val id: String,
    val name: String,
    val rootUri: String,
    val memory: String = ""
)

data class ProjectFile(
    val uri: String,
    val name: String,
    val path: String,
    val isDirectory: Boolean
)

data class ChatMessage(
    val role: String,
    val content: String
)

data class EditorTab(
    val file: ProjectFile,
    val content: String
)

data class TerminalEntry(
    val id: Long,
    val command: String,
    val result: String,
    val timestamp: Long
)

data class ProviderConfig(
    val provider: String = "openai",
    val endpoint: String = "https://api.openai.com/v1/chat/completions",
    val model: String = "gpt-4o-mini",
    val apiKey: String = "",
    val temperature: Float = 0.2f,
    val maxTokens: Int = 1024
) {
    companion object {
        fun defaultEndpoint(provider: String): String = when (provider) {
            "ollama" -> "http://192.168.1.10:11434/api/chat"
            "llamacpp" -> "http://192.168.1.10:8080/v1/chat/completions"
            else -> "https://api.openai.com/v1/chat/completions"
        }

        fun defaultModel(provider: String): String = when (provider) {
            "ollama" -> "qwen2.5-coder:7b"
            "llamacpp" -> "qwen2.5-coder-7b"
            else -> "gpt-4o-mini"
        }
    }
}

enum class MainTab {
    PROJECTS,
    FILES,
    AGENT,
    TERMINAL,
    SETTINGS
}

enum class PendingActionType {
    SAVE_FILE,
    DELETE_FILE,
    EXECUTE_COMMAND
}

data class PendingAction(
    val type: PendingActionType,
    val title: String,
    val detail: String,
    val fileUri: String? = null,
    val fileName: String = "",
    val content: String? = null,
    val command: String? = null
)

package com.elogog.mobilecode

data class AgentSettings(
    val agentName: String = DEFAULT_AGENT_NAME,
    val instructions: String = DEFAULT_INSTRUCTIONS,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val modelPath: String = "",
    val modelName: String = "",
) {
    val systemPrompt: String
        get() {
            val name = agentName.trim().ifEmpty { DEFAULT_AGENT_NAME }
            val behavior = instructions.trim().ifEmpty { DEFAULT_INSTRUCTIONS }
            return "You are $name, an on-device coding assistant. $behavior\n" +
                "Be honest about uncertainty and ask for approval before destructive actions."
        }

    companion object {
        const val DEFAULT_AGENT_NAME = "Mobile Code"
        const val DEFAULT_INSTRUCTIONS =
            "Help with software development. Inspect before editing, explain changes clearly, and keep responses concise."
        const val DEFAULT_MAX_TOKENS = 512
        const val MIN_MAX_TOKENS = 64
        const val MAX_MAX_TOKENS = 2048

        fun validMaxTokens(value: Int): Boolean = value in MIN_MAX_TOKENS..MAX_MAX_TOKENS
    }
}

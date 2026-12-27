package com.elogog.mobilecode

import android.content.Context

class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    var settings: AgentSettings
        get() = AgentSettings(
            agentName = preferences.getString(KEY_AGENT_NAME, AgentSettings.DEFAULT_AGENT_NAME)
                ?: AgentSettings.DEFAULT_AGENT_NAME,
            instructions = preferences.getString(KEY_INSTRUCTIONS, AgentSettings.DEFAULT_INSTRUCTIONS)
                ?: AgentSettings.DEFAULT_INSTRUCTIONS,
            maxTokens = preferences.getInt(KEY_MAX_TOKENS, AgentSettings.DEFAULT_MAX_TOKENS)
                .let { if (AgentSettings.validMaxTokens(it)) it else AgentSettings.DEFAULT_MAX_TOKENS },
            modelPath = preferences.getString(KEY_MODEL_PATH, "") ?: "",
            modelName = preferences.getString(KEY_MODEL_NAME, "") ?: "",
        )
        set(value) {
            preferences.edit()
                .putString(KEY_AGENT_NAME, value.agentName)
                .putString(KEY_INSTRUCTIONS, value.instructions)
                .putInt(KEY_MAX_TOKENS, value.maxTokens)
                .putString(KEY_MODEL_PATH, value.modelPath)
                .putString(KEY_MODEL_NAME, value.modelName)
                .apply()
        }

    companion object {
        private const val PREFERENCES_NAME = "mobile_code_agent"
        private const val KEY_AGENT_NAME = "agent_name"
        private const val KEY_INSTRUCTIONS = "instructions"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_MODEL_PATH = "model_path"
        private const val KEY_MODEL_NAME = "model_name"
    }
}

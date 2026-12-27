package com.elogog.mobilecode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSettingsTest {
    @Test
    fun customAgentIsIncludedInSystemPrompt() {
        val settings = AgentSettings(
            agentName = "Pair Programmer",
            instructions = "Prefer small, tested changes.",
        )

        assertTrue(settings.systemPrompt.contains("Pair Programmer"))
        assertTrue(settings.systemPrompt.contains("Prefer small, tested changes."))
        assertTrue(settings.systemPrompt.contains("on-device"))
    }

    @Test
    fun blankAgentFieldsUseSafeDefaults() {
        val settings = AgentSettings(agentName = " ", instructions = " ")

        assertTrue(settings.systemPrompt.contains(AgentSettings.DEFAULT_AGENT_NAME))
        assertTrue(settings.systemPrompt.contains(AgentSettings.DEFAULT_INSTRUCTIONS))
    }

    @Test
    fun tokenLimitsAreValidated() {
        assertTrue(AgentSettings.validMaxTokens(AgentSettings.MIN_MAX_TOKENS))
        assertTrue(AgentSettings.validMaxTokens(AgentSettings.MAX_MAX_TOKENS))
        assertFalse(AgentSettings.validMaxTokens(AgentSettings.MIN_MAX_TOKENS - 1))
        assertFalse(AgentSettings.validMaxTokens(AgentSettings.MAX_MAX_TOKENS + 1))
        assertEquals(512, AgentSettings.DEFAULT_MAX_TOKENS)
    }
}

package com.elogog.mobilecode.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPolicyTest {
    @Test
    fun blankCommandIsRejected() {
        val result = CommandPolicy.validate("  ")

        assertFalse(result.allowed)
    }

    @Test
    fun normalCommandRequiresApproval() {
        val result = CommandPolicy.validate("git status")

        assertTrue(result.allowed)
        assertTrue(result.message.contains("Approval"))
    }

    @Test
    fun destructiveFilesystemCommandIsBlocked() {
        val result = CommandPolicy.validate("rm -rf /")

        assertFalse(result.allowed)
    }

    @Test
    fun oversizedCommandIsRejected() {
        val result = CommandPolicy.validate("x".repeat(4001))

        assertFalse(result.allowed)
    }
}

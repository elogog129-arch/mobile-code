package com.elogog.mobilecode.agent

data class CommandCheck(
    val allowed: Boolean,
    val message: String
)

object CommandPolicy {
    private val blockedPatterns = listOf(
        Regex("(^|\\s)rm\\s+-[a-z]*r[a-z]*f[a-z]*\\s+/(?:\\s|$)", RegexOption.IGNORE_CASE),
        Regex("(^|\\s)mkfs(\\.|$)", RegexOption.IGNORE_CASE),
        Regex("(^|\\s)dd\\s+.*of=/dev/", RegexOption.IGNORE_CASE),
        Regex(":\\(\\)\\{:\\|:&\\};:")
    )

    fun validate(command: String): CommandCheck {
        if (command.isBlank()) {
            return CommandCheck(false, "Enter a command.")
        }
        if (command.length > 4000) {
            return CommandCheck(false, "Commands are limited to 4000 characters.")
        }
        if (command.any { it == '\u0000' }) {
            return CommandCheck(false, "Commands cannot contain null characters.")
        }
        val blocked = blockedPatterns.firstOrNull { it.containsMatchIn(command) }
        if (blocked != null) {
            return CommandCheck(false, "This command matches a blocked destructive pattern.")
        }
        return CommandCheck(true, "Approval required")
    }
}

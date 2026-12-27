package com.elogog.mobilecode.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

data class TerminalResult(
    val success: Boolean,
    val message: String
)

class TerminalBridge(private val context: Context) {
    fun handoffToTermux(command: String): TerminalResult {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Mobile Code command", command))
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
        if (launchIntent == null) {
            return TerminalResult(
                false,
                "Termux is not installed. The command was copied to the clipboard."
            )
        }
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            TerminalResult(
                true,
                "Termux opened. Paste the copied command and review its output there."
            )
        } catch (error: Exception) {
            TerminalResult(
                false,
                error.message ?: "Termux could not be opened. The command was copied."
            )
        }
    }

    private companion object {
        const val TERMUX_PACKAGE = "com.termux"
    }
}

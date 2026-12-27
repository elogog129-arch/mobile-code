package com.elogog.mobilecode.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class HistoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("agent_history", Context.MODE_PRIVATE)

    fun loadChat(projectId: String): List<ChatMessage> {
        val raw = preferences.getString(chatKey(projectId), "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(ChatMessage(item.getString("role"), item.getString("content")))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveChat(projectId: String, messages: List<ChatMessage>) {
        val array = JSONArray()
        messages.forEach { message ->
            array.put(
                JSONObject()
                    .put("role", message.role)
                    .put("content", message.content)
            )
        }
        preferences.edit().putString(chatKey(projectId), array.toString()).apply()
    }

    fun clearChat(projectId: String) {
        preferences.edit().remove(chatKey(projectId)).apply()
    }

    fun loadTerminalEntries(): List<TerminalEntry> {
        val raw = preferences.getString(KEY_TERMINAL, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(
                        TerminalEntry(
                            id = item.getLong("id"),
                            command = item.getString("command"),
                            result = item.getString("result"),
                            timestamp = item.getLong("timestamp")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addTerminalEntry(entry: TerminalEntry) {
        val entries = (loadTerminalEntries() + entry).takeLast(100)
        val array = JSONArray()
        entries.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("command", item.command)
                    .put("result", item.result)
                    .put("timestamp", item.timestamp)
            )
        }
        preferences.edit().putString(KEY_TERMINAL, array.toString()).apply()
    }

    private fun chatKey(projectId: String): String = "chat_$projectId"

    private companion object {
        const val KEY_TERMINAL = "terminal_entries"
    }
}

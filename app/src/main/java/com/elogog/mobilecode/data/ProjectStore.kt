package com.elogog.mobilecode.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class ProjectStore(context: Context) {
    private val preferences = context.getSharedPreferences("projects", Context.MODE_PRIVATE)

    fun loadProjects(): List<Project> {
        val raw = preferences.getString(KEY_PROJECTS, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(
                        Project(
                            id = item.getString("id"),
                            name = item.getString("name"),
                            rootUri = item.getString("rootUri"),
                            memory = item.optString("memory", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addProject(name: String, rootUri: String): Project {
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Project" },
            rootUri = rootUri
        )
        val projects = loadProjects() + project
        saveProjects(projects)
        return project
    }

    fun updateMemory(projectId: String, memory: String) {
        val projects = loadProjects().map { project ->
            if (project.id == projectId) project.copy(memory = memory) else project
        }
        saveProjects(projects)
    }

    private fun saveProjects(projects: List<Project>) {
        val array = JSONArray()
        projects.forEach { project ->
            array.put(
                JSONObject()
                    .put("id", project.id)
                    .put("name", project.name)
                    .put("rootUri", project.rootUri)
                    .put("memory", project.memory)
            )
        }
        preferences.edit().putString(KEY_PROJECTS, array.toString()).apply()
    }

    private companion object {
        const val KEY_PROJECTS = "project_list"
    }
}

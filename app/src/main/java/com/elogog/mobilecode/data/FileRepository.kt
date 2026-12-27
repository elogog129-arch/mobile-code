package com.elogog.mobilecode.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

class FileRepository(private val context: Context) {
    fun listFiles(project: Project, maxItems: Int = 200): List<ProjectFile> {
        val root = rootFor(project) ?: return emptyList()
        val result = mutableListOf<ProjectFile>()

        fun visit(directory: DocumentFile, parentPath: String) {
            val children = try {
                directory.listFiles()
            } catch (_: Exception) {
                return
            }
            val sorted = children.sortedWith(
                compareBy<DocumentFile> { if (it.isDirectory) 0 else 1 }
                    .thenBy { it.name?.lowercase() ?: "" }
            )
            sorted.forEach { child ->
                if (result.size >= maxItems) return@forEach
                val name = child.name ?: return@forEach
                val path = if (parentPath.isEmpty()) name else "$parentPath/$name"
                result.add(
                    ProjectFile(
                        uri = child.uri.toString(),
                        name = name,
                        path = path,
                        isDirectory = child.isDirectory
                    )
                )
                if (child.isDirectory && result.size < maxItems) {
                    visit(child, path)
                }
            }
        }

        visit(root, "")
        return result
    }

    fun findFile(project: Project, uri: String): ProjectFile? {
        listFiles(project, maxItems = 1000).firstOrNull { it.uri == uri }?.let { return it }
        val document = DocumentFile.fromSingleUri(context, Uri.parse(uri)) ?: return null
        if (!document.exists()) return null
        val name = document.name ?: "file"
        return ProjectFile(uri, name, name, document.isDirectory)
    }

    fun readText(file: ProjectFile): String {
        val stream = context.contentResolver.openInputStream(Uri.parse(file.uri))
            ?: throw IllegalStateException("The file could not be opened.")
        return stream.bufferedReader().use { it.readText() }
    }

    fun writeText(file: ProjectFile, content: String): String? {
        val document = DocumentFile.fromSingleUri(context, Uri.parse(file.uri)) ?: return "File not found."
        if (createBackup(document) == null) {
            return "A backup could not be created. The file was not changed."
        }
        return try {
            val output = context.contentResolver.openOutputStream(document.uri, "w")
                ?: return "The file could not be opened for writing."
            output.bufferedWriter().use { it.write(content) }
            null
        } catch (error: Exception) {
            error.message ?: "The file could not be saved."
        }
    }

    fun createFile(project: Project, name: String): ProjectFile? {
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name == "." || name == "..") {
            return null
        }
        val root = rootFor(project) ?: return null
        val document = try {
            root.createFile("text/plain", name.trim())
        } catch (_: Exception) {
            null
        } ?: return null
        return ProjectFile(document.uri.toString(), document.name ?: name, name, false)
    }

    fun deleteFile(file: ProjectFile): String? {
        val document = DocumentFile.fromSingleUri(context, Uri.parse(file.uri)) ?: return "File not found."
        if (createBackup(document) == null) {
            return "A backup could not be created. The item was not deleted."
        }
        return if (document.delete()) null else "The item could not be deleted."
    }

    private fun rootFor(project: Project): DocumentFile? =
        DocumentFile.fromTreeUri(context, Uri.parse(project.rootUri))

    private fun createBackup(file: DocumentFile): DocumentFile? {
        val parent = file.parentFile ?: return null
        if (!parent.canWrite()) return null
        val backupName = "${file.name ?: "file"}.backup-${System.currentTimeMillis()}"
        val backup = try {
            parent.createFile("text/plain", backupName)
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val input = context.contentResolver.openInputStream(file.uri) ?: return null
            val output = context.contentResolver.openOutputStream(backup.uri, "w") ?: return null
            input.use { source ->
                output.use { target -> source.copyTo(target) }
            }
            backup
        } catch (_: Exception) {
            null
        }
    }
}

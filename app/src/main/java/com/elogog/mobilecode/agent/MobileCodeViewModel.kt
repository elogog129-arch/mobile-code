package com.elogog.mobilecode.agent

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elogog.mobilecode.data.AiProvider
import com.elogog.mobilecode.data.ChatMessage
import com.elogog.mobilecode.data.CredentialStore
import com.elogog.mobilecode.data.EditorTab
import com.elogog.mobilecode.data.FileRepository
import com.elogog.mobilecode.data.HistoryStore
import com.elogog.mobilecode.data.MainTab
import com.elogog.mobilecode.data.PendingAction
import com.elogog.mobilecode.data.PendingActionType
import com.elogog.mobilecode.data.Project
import com.elogog.mobilecode.data.ProjectFile
import com.elogog.mobilecode.data.ProjectStore
import com.elogog.mobilecode.data.ProviderConfig
import com.elogog.mobilecode.data.TerminalBridge
import com.elogog.mobilecode.data.TerminalEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppUiState(
    val projects: List<Project> = emptyList(),
    val selectedProjectId: String? = null,
    val files: List<ProjectFile> = emptyList(),
    val openTabs: List<EditorTab> = emptyList(),
    val activeFileUri: String? = null,
    val editorContent: String = "",
    val selectedTab: MainTab = MainTab.PROJECTS,
    val providerConfig: ProviderConfig = ProviderConfig(),
    val chatMessages: List<ChatMessage> = emptyList(),
    val chatInput: String = "",
    val chatSending: Boolean = false,
    val terminalInput: String = "",
    val terminalEntries: List<TerminalEntry> = emptyList(),
    val statusMessage: String = "",
    val showAddProjectDialog: Boolean = false,
    val projectNameInput: String = "",
    val showNewFileDialog: Boolean = false,
    val newFileName: String = "",
    val projectMemoryInput: String = "",
    val pendingAction: PendingAction? = null
)

class MobileCodeViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>().applicationContext
    private val projectStore = ProjectStore(context)
    private val credentialStore = CredentialStore(context)
    private val fileRepository = FileRepository(context)
    private val historyStore = HistoryStore(context)
    private val aiProvider = AiProvider()
    private val terminalBridge = TerminalBridge(context)

    var uiState by mutableStateOf(AppUiState())
        private set

    private var pendingProjectName = ""

    init {
        val projects = projectStore.loadProjects()
        uiState = uiState.copy(
            projects = projects,
            selectedProjectId = projects.firstOrNull()?.id,
            providerConfig = ProviderConfig(apiKey = credentialStore.apiKey),
            terminalEntries = historyStore.loadTerminalEntries()
        )
        projects.firstOrNull()?.let { selectProject(it.id, changeTab = false) }
    }

    fun selectProject(projectId: String, changeTab: Boolean = true) {
        val project = uiState.projects.firstOrNull { it.id == projectId } ?: return
        uiState = uiState.copy(
            selectedProjectId = project.id,
            files = emptyList(),
            openTabs = emptyList(),
            activeFileUri = null,
            editorContent = "",
            chatMessages = historyStore.loadChat(project.id),
            projectMemoryInput = project.memory,
            selectedTab = if (changeTab) MainTab.FILES else uiState.selectedTab
        )
        refreshFiles()
    }

    fun selectMainTab(tab: MainTab) {
        uiState = uiState.copy(selectedTab = tab)
    }

    fun showFileList() {
        uiState = uiState.copy(activeFileUri = null)
    }

    fun refreshFiles() {
        val project = selectedProject() ?: return
        try {
            uiState = uiState.copy(files = fileRepository.listFiles(project))
        } catch (error: Exception) {
            uiState = uiState.copy(
                statusMessage = error.message ?: "The project could not be read."
            )
        }
    }

    fun requestAddProject() {
        uiState = uiState.copy(showAddProjectDialog = true, projectNameInput = "")
    }

    fun updateProjectName(value: String) {
        uiState = uiState.copy(projectNameInput = value)
    }

    fun dismissAddProject() {
        uiState = uiState.copy(showAddProjectDialog = false, projectNameInput = "")
    }

    fun prepareProject(name: String) {
        pendingProjectName = name.trim()
        uiState = uiState.copy(showAddProjectDialog = false, projectNameInput = "")
    }

    fun addProject(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }
        val project = projectStore.addProject(
            pendingProjectName.ifBlank { "Project ${uiState.projects.size + 1}" },
            uri.toString()
        )
        pendingProjectName = ""
        uiState = uiState.copy(projects = projectStore.loadProjects())
        selectProject(project.id)
        uiState = uiState.copy(
            statusMessage = "Project added. Changes require your approval."
        )
    }

    fun requestNewFile() {
        uiState = uiState.copy(showNewFileDialog = true, newFileName = "")
    }

    fun updateNewFileName(value: String) {
        uiState = uiState.copy(newFileName = value)
    }

    fun dismissNewFile() {
        uiState = uiState.copy(showNewFileDialog = false, newFileName = "")
    }

    fun createNewFile() {
        val project = selectedProject() ?: return
        val file = fileRepository.createFile(project, uiState.newFileName)
        if (file == null) {
            uiState = uiState.copy(statusMessage = "Enter a valid file name in the project root.")
            return
        }
        uiState = uiState.copy(
            showNewFileDialog = false,
            newFileName = "",
            statusMessage = "Created ${file.name}."
        )
        refreshFiles()
        openFile(file)
    }

    fun openFile(file: ProjectFile) {
        if (file.isDirectory) return
        try {
            val content = fileRepository.readText(file)
            val tabs = uiState.openTabs.filterNot { it.file.uri == file.uri } + EditorTab(file, content)
            uiState = uiState.copy(
                openTabs = tabs,
                activeFileUri = file.uri,
                editorContent = content,
                selectedTab = MainTab.FILES
            )
        } catch (error: Exception) {
            uiState = uiState.copy(
                statusMessage = error.message ?: "The file could not be read."
            )
        }
    }

    fun selectEditorTab(fileUri: String) {
        val tab = uiState.openTabs.firstOrNull { it.file.uri == fileUri } ?: return
        uiState = uiState.copy(activeFileUri = fileUri, editorContent = tab.content)
    }

    fun closeEditorTab(fileUri: String) {
        val remaining = uiState.openTabs.filterNot { it.file.uri == fileUri }
        val activeUri = if (uiState.activeFileUri == fileUri) {
            remaining.lastOrNull()?.file?.uri
        } else {
            uiState.activeFileUri
        }
        val content = remaining.firstOrNull { it.file.uri == activeUri }?.content ?: ""
        uiState = uiState.copy(
            openTabs = remaining,
            activeFileUri = activeUri,
            editorContent = content
        )
    }

    fun updateEditorContent(value: String) {
        val tabs = uiState.openTabs.map { tab ->
            if (tab.file.uri == uiState.activeFileUri) tab.copy(content = value) else tab
        }
        uiState = uiState.copy(editorContent = value, openTabs = tabs)
    }

    fun requestSave() {
        val file = uiState.openTabs.firstOrNull { it.file.uri == uiState.activeFileUri }?.file ?: return
        uiState = uiState.copy(
            pendingAction = PendingAction(
                type = PendingActionType.SAVE_FILE,
                title = "Save changes?",
                detail = "Save edits to ${file.path}. A timestamped backup will be created first.",
                fileUri = file.uri,
                fileName = file.name,
                content = uiState.editorContent
            )
        )
    }

    fun requestDelete(file: ProjectFile) {
        uiState = uiState.copy(
            pendingAction = PendingAction(
                type = PendingActionType.DELETE_FILE,
                title = "Delete ${file.name}?",
                detail = "Delete ${file.path}? A backup will be created first when supported.",
                fileUri = file.uri,
                fileName = file.name
            )
        )
    }

    fun requestCommand(command: String) {
        val check = CommandPolicy.validate(command)
        if (!check.allowed) {
            uiState = uiState.copy(statusMessage = check.message)
            return
        }
        uiState = uiState.copy(
            terminalInput = command,
            pendingAction = PendingAction(
                type = PendingActionType.EXECUTE_COMMAND,
                title = "Approve command handoff?",
                detail = "Copy this command and open Termux?\n\n$command",
                command = command
            )
        )
    }

    fun cancelPendingAction() {
        uiState = uiState.copy(pendingAction = null)
    }

    fun confirmPendingAction() {
        val action = uiState.pendingAction ?: return
        when (action.type) {
            PendingActionType.SAVE_FILE -> saveApprovedFile(action)
            PendingActionType.DELETE_FILE -> deleteApprovedFile(action)
            PendingActionType.EXECUTE_COMMAND -> executeApprovedCommand(action)
        }
        uiState = uiState.copy(pendingAction = null)
    }

    fun updateChatInput(value: String) {
        uiState = uiState.copy(chatInput = value)
    }

    fun sendChat() {
        if (uiState.chatSending) return
        val input = uiState.chatInput.trim()
        if (input.isEmpty()) return
        val project = selectedProject()
        val history = uiState.chatMessages + ChatMessage("user", input)
        uiState = uiState.copy(
            chatMessages = history,
            chatInput = "",
            chatSending = true,
            statusMessage = "Waiting for the configured provider..."
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                aiProvider.chat(uiState.providerConfig, history, project?.name)
            }
            val response = if (result.success) {
                result.content
            } else {
                "Provider error: ${result.error}"
            }
            val messages = history + ChatMessage("assistant", response)
            historyStore.saveChat(project?.id ?: "global", messages)
            uiState = uiState.copy(
                chatMessages = messages,
                chatSending = false,
                statusMessage = if (result.success) "Response received." else result.error ?: "Request failed."
            )
        }
    }

    fun clearChat() {
        val projectId = selectedProject()?.id ?: "global"
        historyStore.clearChat(projectId)
        uiState = uiState.copy(chatMessages = emptyList(), statusMessage = "Conversation cleared.")
    }

    fun updateTerminalInput(value: String) {
        uiState = uiState.copy(terminalInput = value)
    }

    fun updateProviderConfig(config: ProviderConfig) {
        uiState = uiState.copy(providerConfig = config)
    }

    fun selectProvider(provider: String) {
        uiState = uiState.copy(
            providerConfig = uiState.providerConfig.copy(
                provider = provider,
                endpoint = ProviderConfig.defaultEndpoint(provider),
                model = ProviderConfig.defaultModel(provider)
            )
        )
    }

    fun saveProviderConfig() {
        credentialStore.apiKey = uiState.providerConfig.apiKey
        uiState = uiState.copy(statusMessage = "Provider settings saved.")
    }

    fun updateProjectMemory(value: String) {
        uiState = uiState.copy(projectMemoryInput = value)
    }

    fun saveProjectMemory() {
        val project = selectedProject() ?: return
        projectStore.updateMemory(project.id, uiState.projectMemoryInput)
        uiState = uiState.copy(
            projects = projectStore.loadProjects(),
            statusMessage = "Project memory saved."
        )
    }

    private fun selectedProject(): Project? =
        uiState.projects.firstOrNull { it.id == uiState.selectedProjectId }

    private fun saveApprovedFile(action: PendingAction) {
        val fileUri = action.fileUri ?: return
        val project = selectedProject()
        val file = project?.let { fileRepository.findFile(it, fileUri) }
            ?: ProjectFile(fileUri, action.fileName, action.fileName, false)
        val error = fileRepository.writeText(file, action.content.orEmpty())
        if (error != null) {
            uiState = uiState.copy(statusMessage = error)
            return
        }
        val tabs = uiState.openTabs.map { tab ->
            if (tab.file.uri == fileUri) tab.copy(content = action.content.orEmpty()) else tab
        }
        uiState = uiState.copy(
            openTabs = tabs,
            editorContent = if (uiState.activeFileUri == fileUri) action.content.orEmpty() else uiState.editorContent,
            statusMessage = "Saved ${action.fileName}."
        )
        refreshFiles()
    }

    private fun deleteApprovedFile(action: PendingAction) {
        val fileUri = action.fileUri ?: return
        val project = selectedProject()
        val file = project?.let { fileRepository.findFile(it, fileUri) }
            ?: ProjectFile(fileUri, action.fileName, action.fileName, false)
        val error = fileRepository.deleteFile(file)
        if (error != null) {
            uiState = uiState.copy(statusMessage = error)
            return
        }
        closeEditorTab(fileUri)
        refreshFiles()
        uiState = uiState.copy(statusMessage = "Deleted ${action.fileName}.")
    }

    private fun executeApprovedCommand(action: PendingAction) {
        val command = action.command ?: return
        val result = terminalBridge.handoffToTermux(command)
        val entry = TerminalEntry(
            id = System.currentTimeMillis(),
            command = command,
            result = result.message,
            timestamp = System.currentTimeMillis()
        )
        historyStore.addTerminalEntry(entry)
        uiState = uiState.copy(
            terminalEntries = historyStore.loadTerminalEntries(),
            terminalInput = "",
            statusMessage = result.message
        )
    }
}

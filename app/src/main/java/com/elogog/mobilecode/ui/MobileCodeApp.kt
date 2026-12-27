package com.elogog.mobilecode.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.elogog.mobilecode.agent.AppUiState
import com.elogog.mobilecode.agent.MobileCodeViewModel
import com.elogog.mobilecode.data.ChatMessage
import com.elogog.mobilecode.data.MainTab
import com.elogog.mobilecode.data.PendingAction
import com.elogog.mobilecode.data.Project
import com.elogog.mobilecode.data.ProjectFile
import com.elogog.mobilecode.data.ProviderConfig
import com.elogog.mobilecode.data.TerminalEntry

private data class NavItem(
    val tab: MainTab,
    val label: String,
    val marker: String
)

private val navItems = listOf(
    NavItem(MainTab.PROJECTS, "Projects", "P"),
    NavItem(MainTab.FILES, "Files", "F"),
    NavItem(MainTab.AGENT, "Agent", "A"),
    NavItem(MainTab.TERMINAL, "Terminal", "T"),
    NavItem(MainTab.SETTINGS, "Settings", "S")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileCodeApp(
    viewModel: MobileCodeViewModel,
    onPickProject: () -> Unit
) {
    val state = viewModel.uiState
    val selectedProject = state.projects.firstOrNull { it.id == state.selectedProjectId }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Mobile Code")
                        Text(
                            text = selectedProject?.name ?: "No project selected",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                navItems.forEach { item ->
                    NavigationBarItem(
                        selected = state.selectedTab == item.tab,
                        onClick = { viewModel.selectMainTab(item.tab) },
                        icon = { Text(item.marker) },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.statusMessage.isNotBlank()) {
                Text(
                    text = state.statusMessage,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            when (state.selectedTab) {
                MainTab.PROJECTS -> ProjectsScreen(state, viewModel)
                MainTab.FILES -> FilesScreen(state, viewModel)
                MainTab.AGENT -> AgentScreen(state, viewModel)
                MainTab.TERMINAL -> TerminalScreen(state, viewModel)
                MainTab.SETTINGS -> SettingsScreen(state, viewModel)
            }
        }
    }

    state.pendingAction?.let { action ->
        ApprovalDialog(
            action = action,
            onConfirm = viewModel::confirmPendingAction,
            onDismiss = viewModel::cancelPendingAction
        )
    }
    if (state.showAddProjectDialog) {
        AddProjectDialog(
            value = state.projectNameInput,
            onValueChange = viewModel::updateProjectName,
            onConfirm = {
                viewModel.prepareProject(state.projectNameInput)
                onPickProject()
            },
            onDismiss = viewModel::dismissAddProject
        )
    }
    if (state.showNewFileDialog) {
        NewFileDialog(
            value = state.newFileName,
            onValueChange = viewModel::updateNewFileName,
            onConfirm = viewModel::createNewFile,
            onDismiss = viewModel::dismissNewFile
        )
    }
}

@Composable
private fun ProjectsScreen(
    state: AppUiState,
    viewModel: MobileCodeViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Projects", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Choose a folder with Android's document picker. File access stays behind SAF permissions.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = viewModel::requestAddProject) {
                Text("Add project")
            }
        }
        if (state.projects.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No projects yet. Add a project to inspect files and start a conversation.",
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
        items(state.projects, key = { it.id }) { project ->
            ProjectCard(
                project = project,
                selected = project.id == state.selectedProjectId,
                onSelect = { viewModel.selectProject(project.id) }
            )
        }
        val selectedProject = state.projects.firstOrNull { it.id == state.selectedProjectId }
        if (selectedProject != null) {
            item {
                Text("Project memory", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.projectMemoryInput,
                    onValueChange = viewModel::updateProjectMemory,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    label = { Text("Architecture, commands, known issues") }
                )
                Button(onClick = viewModel::saveProjectMemory) {
                    Text("Save memory")
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: Project,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium)
            Text(
                if (selected) "Selected project" else "Tap select to inspect this project",
                style = MaterialTheme.typography.bodySmall
            )
            Button(onClick = onSelect) {
                Text(if (selected) "Open files" else "Select")
            }
        }
    }
}

@Composable
private fun FilesScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    if (state.activeFileUri == null) {
        FileBrowserScreen(state, viewModel)
    } else {
        EditorScreen(state, viewModel)
    }
}

@Composable
private fun FileBrowserScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text("Project files", style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::refreshFiles) {
                    Text("Refresh")
                }
                Button(onClick = viewModel::requestNewFile) {
                    Text("New file")
                }
            }
            Text(
                "Up to 200 entries are shown. New files are created in the project root.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(state.files, key = { it.uri }) { file ->
            FileCard(file = file, onOpen = { viewModel.openFile(file) }, onDelete = { viewModel.requestDelete(file) })
        }
        if (state.files.isEmpty()) {
            item {
                Text("No readable files found. Reopen the project folder if permissions changed.")
            }
        }
    }
}

@Composable
private fun FileCard(
    file: ProjectFile,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(file.path, style = MaterialTheme.typography.bodyMedium)
            Text(
                if (file.isDirectory) "Directory" else "Text file",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!file.isDirectory) {
                    Button(onClick = onOpen) {
                        Text("Open")
                    }
                }
                TextButton(onClick = onDelete) {
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
private fun EditorScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            state.openTabs.forEach { tab ->
                TextButton(onClick = { viewModel.selectEditorTab(tab.file.uri) }) {
                    Text(tab.file.name)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = viewModel::requestSave) {
                Text("Save")
            }
            TextButton(onClick = viewModel::showFileList) {
                Text("All files")
            }
            state.openTabs.firstOrNull { it.file.uri == state.activeFileUri }?.let { tab ->
                TextButton(onClick = { viewModel.closeEditorTab(tab.file.uri) }) {
                    Text("Close tab")
                }
            }
        }
        OutlinedTextField(
            value = state.editorContent,
            onValueChange = viewModel::updateEditorContent,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            minLines = 12,
            label = { Text("Code") }
        )
    }
}

@Composable
private fun AgentScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("AI agent", style = MaterialTheme.typography.headlineSmall)
        Text(
            "${state.providerConfig.provider} / ${state.providerConfig.model}",
            style = MaterialTheme.typography.bodySmall
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.chatMessages) { message ->
                ChatMessageCard(message)
            }
            if (state.chatMessages.isEmpty()) {
                item {
                    Text("Ask for help inspecting code, planning a change, or debugging output.")
                }
            }
            if (state.chatSending) {
                item {
                    Text("Waiting for response...")
                }
            }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.chatInput,
                onValueChange = viewModel::updateChatInput,
                modifier = Modifier.weight(1f),
                label = { Text("Message") },
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = viewModel::sendChat,
                enabled = state.chatInput.isNotBlank() && !state.chatSending
            ) {
                Text("Send")
            }
        }
        TextButton(onClick = viewModel::clearChat) {
            Text("Clear conversation")
        }
    }
}

@Composable
private fun ChatMessageCard(message: ChatMessage) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                if (message.role == "user") "You" else "Assistant",
                style = MaterialTheme.typography.labelMedium
            )
            Text(message.content, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun TerminalScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Terminal handoff", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Commands are copied to the clipboard and Termux is opened. Review and run them there.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("git status", "git diff", "./gradlew test", "./gradlew assembleDebug").forEach { command ->
                TextButton(onClick = { viewModel.requestCommand(command) }) {
                    Text(command)
                }
            }
        }
        OutlinedTextField(
            value = state.terminalInput,
            onValueChange = viewModel::updateTerminalInput,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Command") },
            singleLine = true
        )
        Button(onClick = { viewModel.requestCommand(state.terminalInput) }) {
            Text("Review and hand off")
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.terminalEntries.reversed(), key = { it.id }) { entry ->
                TerminalEntryCard(entry)
            }
        }
    }
}

@Composable
private fun TerminalEntryCard(entry: TerminalEntry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(entry.command, style = MaterialTheme.typography.bodyMedium)
            Text(entry.result, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsScreen(state: AppUiState, viewModel: MobileCodeViewModel) {
    val config = state.providerConfig
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("AI provider", style = MaterialTheme.typography.headlineSmall)
        ProviderSelector(
            selected = config.provider,
            onSelect = viewModel::selectProvider
        )
        OutlinedTextField(
            value = config.endpoint,
            onValueChange = { viewModel.updateProviderConfig(config.copy(endpoint = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Endpoint") },
            singleLine = true
        )
        OutlinedTextField(
            value = config.model,
            onValueChange = { viewModel.updateProviderConfig(config.copy(model = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Model") },
            singleLine = true
        )
        OutlinedTextField(
            value = config.apiKey,
            onValueChange = { viewModel.updateProviderConfig(config.copy(apiKey = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        Text("Temperature: %.2f".format(config.temperature))
        Slider(
            value = config.temperature,
            onValueChange = { viewModel.updateProviderConfig(config.copy(temperature = it)) },
            valueRange = 0f..1f
        )
        Text("Maximum response tokens: ${config.maxTokens}")
        Slider(
            value = config.maxTokens.toFloat(),
            onValueChange = { viewModel.updateProviderConfig(config.copy(maxTokens = it.toInt())) },
            valueRange = 256f..4096f
        )
        Button(onClick = viewModel::saveProviderConfig) {
            Text("Save settings")
        }
        Text(
            "API keys are stored in encrypted preferences. Project files are not sent to a provider automatically; only conversation text and the project name are included.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ProviderSelector(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button(onClick = { expanded = true }) {
            Text("Provider: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("openai", "ollama", "llamacpp").forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider) },
                    onClick = {
                        expanded = false
                        onSelect(provider)
                    }
                )
            }
        }
    }
}

@Composable
private fun ApprovalDialog(
    action: PendingAction,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title) },
        text = { Text(action.detail) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Approve")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun AddProjectDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add project") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text("Project name") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = value.isNotBlank()) {
                Text("Choose folder")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun NewFileDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New file") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text("File name") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = value.isNotBlank()) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

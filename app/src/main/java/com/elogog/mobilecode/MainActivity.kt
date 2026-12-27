package com.elogog.mobilecode

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var modelText: TextView
    private lateinit var chooseModelButton: Button
    private lateinit var loadModelButton: Button
    private lateinit var agentNameInput: EditText
    private lateinit var instructionsInput: EditText
    private lateinit var maxTokensInput: EditText
    private lateinit var saveSettingsButton: Button
    private lateinit var conversationText: TextView
    private lateinit var messageInput: EditText
    private lateinit var sendButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var settingsStore: SettingsStore
    private lateinit var modelRepository: ModelRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val conversation = mutableListOf<ConversationMessage>()
    private var engine: InferenceEngine? = null
    private var modelFile: File? = null
    private var modelLoaded = false
    private var busy = false
    private var workJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        settingsStore = SettingsStore(this)
        modelRepository = ModelRepository(this)

        val settings = settingsStore.settings
        agentNameInput.setText(settings.agentName)
        instructionsInput.setText(settings.instructions)
        maxTokensInput.setText(settings.maxTokens.toString())
        modelFile = modelRepository.savedModel(settings.modelPath)
        updateModelViews()
        renderConversation()

        chooseModelButton.setOnClickListener { openModelPicker() }
        loadModelButton.setOnClickListener { loadSavedModel() }
        saveSettingsButton.setOnClickListener { saveSettings() }
        sendButton.setOnClickListener { sendMessage() }
        scope.launch { initializeEngine() }
    }

    private fun bindViews() {
        statusText = findViewById(R.id.status_text)
        modelText = findViewById(R.id.model_text)
        chooseModelButton = findViewById(R.id.choose_model_button)
        loadModelButton = findViewById(R.id.load_model_button)
        agentNameInput = findViewById(R.id.agent_name_input)
        instructionsInput = findViewById(R.id.instructions_input)
        maxTokensInput = findViewById(R.id.max_tokens_input)
        saveSettingsButton = findViewById(R.id.save_settings_button)
        conversationText = findViewById(R.id.conversation_text)
        messageInput = findViewById(R.id.message_input)
        sendButton = findViewById(R.id.send_button)
        progressBar = findViewById(R.id.progress_bar)
    }

    private fun openModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQUEST_OPEN_MODEL)
        } catch (error: android.content.ActivityNotFoundException) {
            showMessage("No document picker is available")
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OPEN_MODEL && resultCode == RESULT_OK) {
            data?.data?.let(::importModel)
        }
    }

    private fun importModel(uri: Uri) {
        launchOperation("Importing GGUF model…") {
            val imported = modelRepository.importModel(uri)
            modelFile = imported.file
            val current = settingsStore.settings
            settingsStore.settings = current.copy(
                modelPath = imported.file.absolutePath,
                modelName = imported.name,
            )
            updateModelViews()
            loadModel(imported.file)
        }
    }

    private fun loadSavedModel() {
        val file = modelFile ?: modelRepository.savedModel(settingsStore.settings.modelPath) ?: run {
            showMessage("Choose a GGUF model first")
            return
        }
        modelFile = file
        updateModelViews()
        launchOperation("Loading GGUF model on-device…") { loadModel(file) }
    }

    private suspend fun initializeEngine() {
        try {
            requireEngine()
            val name = settingsStore.settings.modelName
            if (!modelLoaded && !busy) {
                statusText.text = if (modelFile != null) {
                    "Saved model: $name. Tap Load saved model to start."
                } else {
                    "On-device engine ready. Choose a GGUF model."
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            showError(error)
        }
    }

    private suspend fun requireEngine(): InferenceEngine {
        engine?.let { return it }
        val instance = withContext(Dispatchers.IO) {
            AiChat.getInferenceEngine(applicationContext)
        }
        engine = instance
        awaitEngine(instance)
        return instance
    }

    private suspend fun awaitEngine(instance: InferenceEngine) {
        val state = withTimeout(30_000) {
            instance.state.first { current ->
                current is InferenceEngine.State.Initialized ||
                    current is InferenceEngine.State.ModelReady ||
                    current is InferenceEngine.State.Error
            }
        }
        if (state is InferenceEngine.State.Error) throw state.exception
        if (state !is InferenceEngine.State.Initialized && state !is InferenceEngine.State.ModelReady) {
            throw IllegalStateException("The native engine did not initialize")
        }
    }

    private suspend fun loadModel(file: File) {
        val instance = requireEngine()
        val settings = settingsStore.settings
        modelLoaded = false
        withContext(Dispatchers.IO) {
            when (instance.state.value) {
                is InferenceEngine.State.ModelReady,
                is InferenceEngine.State.Error -> instance.cleanUp()
                is InferenceEngine.State.Initialized -> Unit
                else -> throw IllegalStateException("Wait for the native engine to finish")
            }
            instance.loadModel(file.absolutePath)
            instance.setSystemPrompt(settings.systemPrompt)
        }
        modelLoaded = true
        statusText.text = "Model ready on-device: ${settings.modelName.ifBlank { file.name }}"
    }

    private fun saveSettings() {
        val name = agentNameInput.text.toString().trim()
        val instructions = instructionsInput.text.toString().trim()
        val maxTokens = maxTokensInput.text.toString().toIntOrNull()
        if (name.isEmpty() || instructions.isEmpty()) {
            showMessage("Agent name and instructions cannot be empty")
            return
        }
        if (maxTokens == null || !AgentSettings.validMaxTokens(maxTokens)) {
            showMessage("Maximum tokens must be between 64 and 2048")
            return
        }
        settingsStore.settings = settingsStore.settings.copy(
            agentName = name,
            instructions = instructions,
            maxTokens = maxTokens,
        )
        statusText.text = if (modelLoaded) {
            "Settings saved. Reload the model to apply new instructions."
        } else {
            "Agent settings saved"
        }
    }

    private fun sendMessage() {
        if (busy) return
        val message = messageInput.text.toString().trim()
        if (message.isEmpty()) {
            showMessage("Enter a message first")
            return
        }
        val instance = engine
        if (!modelLoaded || instance == null) {
            showMessage("Choose and load a GGUF model first")
            return
        }
        val settings = settingsStore.settings
        messageInput.text.clear()
        conversation += ConversationMessage("You", message)
        conversation += ConversationMessage("Agent", "")
        renderConversation()
        var generated = ""
        launchOperation("Generating on-device…") {
            try {
                instance.sendUserPrompt(message, settings.maxTokens).collect { token ->
                    generated += token
                    withContext(Dispatchers.Main) {
                        updateLastMessage(generated)
                        renderConversation()
                    }
                }
                if (generated.isBlank()) {
                    withContext(Dispatchers.Main) {
                        updateLastMessage("The model returned no tokens.")
                        renderConversation()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                withContext(Dispatchers.Main) {
                    modelLoaded = false
                    updateLastMessage("Generation failed: ${error.message ?: error.javaClass.simpleName}")
                    renderConversation()
                }
                throw error
            }
        }
    }

    private fun launchOperation(message: String, operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        updateControls(message)
        workJob = scope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                statusText.text = "Operation cancelled"
            } catch (error: Throwable) {
                showError(error)
            } finally {
                busy = false
                updateControls()
            }
        }
    }

    private fun updateControls(message: String? = null) {
        if (message != null) statusText.text = message
        progressBar.visibility = if (busy) android.view.View.VISIBLE else android.view.View.GONE
        chooseModelButton.isEnabled = !busy
        loadModelButton.isEnabled = !busy && modelFile?.isFile == true
        saveSettingsButton.isEnabled = !busy
        sendButton.isEnabled = !busy
        messageInput.isEnabled = !busy
    }

    private fun updateModelViews() {
        val settings = settingsStore.settings
        modelText.text = modelFile?.let { file ->
            "Model: ${settings.modelName.ifBlank { file.name }}\nStored privately on this phone"
        } ?: "No model selected"
        loadModelButton.isEnabled = !busy && modelFile?.isFile == true
    }

    private fun updateLastMessage(content: String) {
        if (conversation.isNotEmpty()) {
            conversation[conversation.lastIndex] = conversation.last().copy(content = content)
        }
    }

    private fun renderConversation() {
        conversationText.text = if (conversation.isEmpty()) {
            "No messages yet. Prompts and responses stay on this phone."
        } else {
            conversation.joinToString("\n\n") { "${it.role}: ${it.content}" }
        }
    }

    private fun showMessage(message: String) {
        statusText.text = message
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun showError(error: Throwable) {
        val message = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        showMessage("Error: $message")
    }

    override fun onStop() {
        workJob?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        workJob?.cancel()
        if (isFinishing) {
            runCatching { engine?.destroy() }
        }
        scope.cancel()
        super.onDestroy()
    }

    private data class ConversationMessage(val role: String, val content: String)

    private companion object {
        const val REQUEST_OPEN_MODEL = 41
    }
}

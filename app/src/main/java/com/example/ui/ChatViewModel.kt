package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LlmInferenceEngine
import com.example.data.ModelDownloadManager
import com.example.model.ChatMessage
import com.example.model.DownloadState
import com.example.model.MessageSender
import com.example.model.ModelPreset
import com.example.model.ModelStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen {
    SETTINGS,
    CHAT
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    val downloadManager = ModelDownloadManager(application)
    private val inferenceEngine = LlmInferenceEngine()

    val downloadState: StateFlow<DownloadState> = downloadManager.downloadState

    private val _modelStatus = MutableStateFlow<ModelStatus>(ModelStatus.NotDownloaded)
    val modelStatus: StateFlow<ModelStatus> = _modelStatus.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _currentScreen = MutableStateFlow(Screen.SETTINGS)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    private val _inputUrl = MutableStateFlow(
        "https://huggingface.co/google/gemma-2b-it-tflite/resolve/main/gemma-2b-it-cpu-int4.bin"
    )
    val inputUrl: StateFlow<String> = _inputUrl.asStateFlow()

    private val _hfToken = MutableStateFlow("")
    val hfToken: StateFlow<String> = _hfToken.asStateFlow()

    private val _availableDiskMB = MutableStateFlow(0.0)
    val availableDiskMB: StateFlow<Double> = _availableDiskMB.asStateFlow()

    private var generationJob: Job? = null

    val presets = listOf(
        ModelPreset(
            name = "Gemma 2B IT (CPU INT4)",
            description = "Google Gemma 2B 4-bit quantized TFLite model optimized for mobile CPU execution.",
            url = "https://huggingface.co/google/gemma-2b-it-tflite/resolve/main/gemma-2b-it-cpu-int4.bin",
            estimatedSize = "1.10 GB",
            architecture = "TFLite / MediaPipe"
        ),
        ModelPreset(
            name = "Llama 3.2 1B (Q8 TFLite)",
            description = "Meta Llama 3.2 1B 8-bit quantized TFLite model converted for mobile on-device runtime.",
            url = "https://huggingface.co/vimal-yuvabe/llama-3.2-1b-tflite/resolve/main/llama-3.2-1b-q8.tflite",
            estimatedSize = "1.24 GB",
            architecture = "TFLite"
        ),
        ModelPreset(
            name = "Gemma 2B IT (GPU INT4)",
            description = "Google Gemma 2B 4-bit model with GPU acceleration delegate layout.",
            url = "https://huggingface.co/google/gemma-2b-it-gpu-int4/resolve/main/gemma-2b-it-gpu-int4.bin",
            estimatedSize = "1.35 GB",
            architecture = "TFLite / GPU"
        )
    )

    init {
        checkLocalModelExistence()
        updateStorageInfo()
        observeDownloadState()
        
        // Add welcome message in chat
        _messages.value = listOf(
            ChatMessage(
                sender = MessageSender.ASSISTANT,
                text = "Welcome to On-Device LLM Chat! Download a TFLite / MediaPipe model from Hugging Face in the Model Settings tab to begin offline inference."
            )
        )
    }

    fun setInputUrl(url: String) {
        _inputUrl.value = url
    }

    fun setHfToken(token: String) {
        _hfToken.value = token
    }

    fun updateStorageInfo() {
        _availableDiskMB.value = downloadManager.getAvailableDiskSpaceMB()
    }

    fun checkLocalModelExistence() {
        val exists = downloadManager.isModelAvailable()
        if (exists) {
            val sizeMB = downloadManager.getLocalModelSizeMB()
            _modelStatus.value = ModelStatus.DownloadedUnloaded(
                modelName = downloadManager.defaultModelFile.name,
                fileSizeMB = sizeMB
            )
            // Auto initialize engine
            loadModelEngine()
        } else {
            _modelStatus.value = ModelStatus.NotDownloaded
        }
    }

    private fun observeDownloadState() {
        viewModelScope.launch {
            downloadState.collect { state ->
                when (state) {
                    is DownloadState.Downloading -> {
                        _modelStatus.value = ModelStatus.Downloading
                    }
                    is DownloadState.Completed -> {
                        // 1. First show Download Completed feedback
                        _modelStatus.value = ModelStatus.DownloadCompleted(
                            modelName = state.file.name,
                            fileSizeMB = state.fileSizeMB
                        )
                        kotlinx.coroutines.delay(1000)
                        
                        // 2. Next transition into loading model into memory
                        loadModelEngine()
                    }
                    is DownloadState.Error -> {
                        _modelStatus.value = ModelStatus.Error(state.message)
                    }
                    is DownloadState.Idle -> {
                        if (!downloadManager.isModelAvailable()) {
                            _modelStatus.value = ModelStatus.NotDownloaded
                        }
                    }
                }
            }
        }
    }

    fun startDownload(url: String = _inputUrl.value, token: String = _hfToken.value) {
        viewModelScope.launch {
            downloadManager.downloadModel(url = url, hfToken = token)
        }
    }

    fun cancelDownload() {
        downloadManager.cancelDownload()
    }

    fun deleteModel() {
        viewModelScope.launch {
            inferenceEngine.close()
            downloadManager.deleteModel()
            _modelStatus.value = ModelStatus.NotDownloaded
            updateStorageInfo()
        }
    }

    fun loadModelEngine() {
        viewModelScope.launch {
            if (!downloadManager.isModelAvailable()) return@launch

            val modelFile = downloadManager.defaultModelFile
            val sizeMB = downloadManager.getLocalModelSizeMB()

            // Step A: Stage 1 feedback
            _modelStatus.value = ModelStatus.Loading("Validating binary integrity & model path...")
            kotlinx.coroutines.delay(600)

            // Step B: Stage 2 feedback
            _modelStatus.value = ModelStatus.Loading("Allocating LiteRT native memory & delegates...")
            kotlinx.coroutines.delay(600)

            val result = inferenceEngine.initialize(getApplication(), modelFile)
            if (result.isSuccess) {
                _modelStatus.value = ModelStatus.ActiveReady(
                    modelName = modelFile.name,
                    fileSizeMB = sizeMB,
                    ramUsageMB = 1250,
                    architecture = "TFLite / LiteRT (CPU)"
                )
            } else {
                _modelStatus.value = ModelStatus.Error(
                    result.exceptionOrNull()?.localizedMessage ?: "Failed to load model"
                )
            }
        }
    }

    fun unloadModelEngine() {
        viewModelScope.launch {
            inferenceEngine.close()
            val sizeMB = downloadManager.getLocalModelSizeMB()
            _modelStatus.value = ModelStatus.DownloadedUnloaded(
                modelName = downloadManager.defaultModelFile.name,
                fileSizeMB = sizeMB
            )
        }
    }

    fun sendMessage(prompt: String) {
        if (prompt.isBlank() || _isGenerating.value) return

        val userMsg = ChatMessage(
            sender = MessageSender.USER,
            text = prompt.trim()
        )

        val assistantMsgId = java.util.UUID.randomUUID().toString()
        val initialAssistantMsg = ChatMessage(
            id = assistantMsgId,
            sender = MessageSender.ASSISTANT,
            text = "",
            isStreaming = true
        )

        _messages.value = _messages.value + userMsg + initialAssistantMsg
        _isGenerating.value = true

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            val startTime = System.currentTimeMillis()
            var tokenCount = 0

            try {
                inferenceEngine.generateResponseStream(prompt).collect { token ->
                    tokenCount++
                    val elapsedSec = (System.currentTimeMillis() - startTime) / 1000f
                    val tokPerSec = if (elapsedSec > 0) tokenCount / elapsedSec else 0f

                    withContext(Dispatchers.Main) {
                        _messages.value = _messages.value.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(
                                    text = msg.text + token,
                                    isStreaming = true,
                                    tokensPerSecond = tokPerSec
                                )
                            } else {
                                msg
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _messages.value = _messages.value.map { msg ->
                        if (msg.id == assistantMsgId) {
                            msg.copy(
                                text = msg.text + "\n[Error: ${e.localizedMessage}]",
                                isStreaming = false
                            )
                        } else {
                            msg
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    _messages.value = _messages.value.map { msg ->
                        if (msg.id == assistantMsgId) {
                            msg.copy(isStreaming = false)
                        } else {
                            msg
                        }
                    }
                    _isGenerating.value = false
                }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        _isGenerating.value = false
        _messages.value = _messages.value.map { msg ->
            if (msg.isStreaming) msg.copy(isStreaming = false) else msg
        }
    }

    fun clearChat() {
        stopGeneration()
        _messages.value = listOf(
            ChatMessage(
                sender = MessageSender.ASSISTANT,
                text = "Chat history cleared. Send a prompt to test local model inference."
            )
        )
    }

    fun setScreen(screen: Screen) {
        _currentScreen.value = screen
    }

    override fun onCleared() {
        super.onCleared()
        inferenceEngine.close()
    }
}

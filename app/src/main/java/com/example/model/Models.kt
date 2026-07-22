package com.example.model

import java.io.File

/**
 * Represents the current download state of a model file.
 */
sealed class DownloadState {
    object Idle : DownloadState()
    
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val percentage: Int,
        val speedBytesPerSec: Long = 0L
    ) : DownloadState()
    
    data class Completed(
        val file: File,
        val fileSizeMB: Double
    ) : DownloadState()
    
    data class Error(
        val message: String,
        val canRetry: Boolean = true
    ) : DownloadState()
}

/**
 * Status of the local LLM inference engine.
 */
sealed class ModelStatus {
    object NotDownloaded : ModelStatus()
    object Downloading : ModelStatus()
    
    data class DownloadCompleted(
        val modelName: String,
        val fileSizeMB: Double
    ) : ModelStatus()

    data class Loading(
        val stage: String = "Initializing runtime engine..."
    ) : ModelStatus()

    data class DownloadedUnloaded(
        val modelName: String,
        val fileSizeMB: Double
    ) : ModelStatus()

    data class ActiveReady(
        val modelName: String,
        val fileSizeMB: Double,
        val ramUsageMB: Int = 1250,
        val architecture: String = "TFLite / LiteRT (CPU)"
    ) : ModelStatus()

    data class Error(
        val message: String,
        val canRetryLoad: Boolean = true
    ) : ModelStatus()
}

/**
 * Represents a single chat message in the conversation.
 */
data class ChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val sender: MessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    val tokensPerSecond: Float = 0f
)

enum class MessageSender {
    USER,
    ASSISTANT,
    SYSTEM
}

/**
 * Model URL presets for easy downloading.
 */
data class ModelPreset(
    val name: String,
    val description: String,
    val url: String,
    val estimatedSize: String,
    val architecture: String
)

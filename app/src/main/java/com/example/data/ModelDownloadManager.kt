package com.example.data

import android.content.Context
import android.os.StatFs
import com.example.model.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class ModelDownloadManager(private val context: Context) {

    private val okHttpClient = OkHttpClient.Builder().build()
    private var activeCall: Call? = null

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    val defaultModelFile: File
        get() = File(modelsDir, "local_llm_model.bin")

    fun getModelFile(filename: String = "local_llm_model.bin"): File {
        return File(modelsDir, filename)
    }

    /**
     * Checks if a model file exists locally and has non-zero size.
     */
    fun isModelAvailable(filename: String = "local_llm_model.bin"): Boolean {
        val file = getModelFile(filename)
        return file.exists() && file.length() > 0
    }

    /**
     * Gets size of existing local model in Megabytes.
     */
    fun getLocalModelSizeMB(filename: String = "local_llm_model.bin"): Double {
        val file = getModelFile(filename)
        return if (file.exists()) file.length() / (1024.0 * 1024.0) else 0.0
    }

    /**
     * Get available internal disk space in MB.
     */
    fun getAvailableDiskSpaceMB(): Double {
        val stat = StatFs(context.filesDir.path)
        val bytesAvailable = stat.availableBlocksLong * stat.blockSizeLong
        return bytesAvailable / (1024.0 * 1024.0)
    }

    /**
     * Downloads a model file from the specified URL streaming directly to local storage.
     * Supports Hugging Face User Access Tokens for gated repositories (e.g. Gemma).
     */
    suspend fun downloadModel(
        url: String,
        hfToken: String? = null,
        targetFilename: String = "local_llm_model.bin"
    ) = withContext(Dispatchers.IO) {
        if (url.isBlank()) {
            _downloadState.value = DownloadState.Error("Download URL cannot be empty.")
            return@withContext
        }

        val outputFile = getModelFile(targetFilename)
        val tempFile = File(modelsDir, "$targetFilename.tmp")

        try {
            _downloadState.value = DownloadState.Downloading(0L, 0L, 0, 0L)

            val requestBuilder = Request.Builder()
                .url(url)
                .addHeader("User-Agent", "Android-LocalLLM-App")

            if (!hfToken.isNullOrBlank()) {
                requestBuilder.addHeader("Authorization", "Bearer ${hfToken.trim()}")
            }

            val request = requestBuilder.build()

            var startTime = System.currentTimeMillis()
            var lastUpdateBytes = 0L

            val customProgressClient = okHttpClient.newBuilder()
                .addNetworkInterceptor { chain ->
                    val originalResponse = chain.proceed(chain.request())
                    originalResponse.newBuilder()
                        .body(DownloadProgressResponseBody(originalResponse.body!!) { bytesRead, contentLength, done ->
                            val now = System.currentTimeMillis()
                            val elapsedTime = (now - startTime) / 1000.0
                            val speed = if (elapsedTime > 0) ((bytesRead - lastUpdateBytes) / elapsedTime).toLong() else 0L

                            val percentage = if (contentLength > 0) {
                                ((bytesRead.toDouble() / contentLength.toDouble()) * 100).toInt()
                            } else {
                                0
                            }

                            _downloadState.value = DownloadState.Downloading(
                                bytesDownloaded = bytesRead,
                                totalBytes = contentLength,
                                percentage = percentage,
                                speedBytesPerSec = speed
                            )
                        })
                        .build()
                }
                .build()

            val call = customProgressClient.newCall(request)
            activeCall = call

            val response = call.execute()

            if (!response.isSuccessful) {
                val errorMsg = when (response.code) {
                    401 -> "HTTP Error 401 Unauthorized: This model (e.g. Gemma) is gated on Hugging Face. Please accept the license at huggingface.co/google/gemma-2b-it-tflite and enter your HF Access Token (hf_...) below."
                    403 -> "HTTP Error 403 Forbidden: Access denied. Make sure your Hugging Face Access Token has read permissions."
                    404 -> "HTTP Error 404 Not Found: The model URL path is invalid or the file does not exist on Hugging Face."
                    else -> "HTTP Error ${response.code}: ${response.message}"
                }
                _downloadState.value = DownloadState.Error(errorMsg)
                response.close()
                return@withContext
            }

            val body = response.body
            if (body == null) {
                _downloadState.value = DownloadState.Error("Empty response body received from server.")
                return@withContext
            }

            // Write to temp file
            val inputStream = body.byteStream()
            val outputStream = FileOutputStream(tempFile)
            val buffer = ByteArray(8192)
            var bytesRead: Int

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                outputStream.write(buffer, 0, bytesRead)
            }

            outputStream.flush()
            outputStream.close()
            inputStream.close()
            response.close()

            // Rename temp file to destination file
            if (tempFile.exists()) {
                if (outputFile.exists()) {
                    outputFile.delete()
                }
                tempFile.renameTo(outputFile)
            }

            val finalSizeMB = outputFile.length() / (1024.0 * 1024.0)
            _downloadState.value = DownloadState.Completed(outputFile, finalSizeMB)

        } catch (e: Exception) {
            if (e is CancellationException || activeCall?.isCanceled() == true) {
                _downloadState.value = DownloadState.Idle
            } else {
                _downloadState.value = DownloadState.Error(
                    e.localizedMessage ?: "Failed to download model file."
                )
            }
            if (tempFile.exists()) {
                tempFile.delete()
            }
        } finally {
            activeCall = null
        }
    }

    /**
     * Cancels any active download operation.
     */
    fun cancelDownload() {
        activeCall?.cancel()
        activeCall = null
        _downloadState.value = DownloadState.Idle
    }

    /**
     * Removes saved model file from local disk.
     */
    fun deleteModel(filename: String = "local_llm_model.bin"): Boolean {
        cancelDownload()
        val file = getModelFile(filename)
        val deleted = if (file.exists()) file.delete() else true
        _downloadState.value = DownloadState.Idle
        return deleted
    }
}

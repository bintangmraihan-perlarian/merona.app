package app.merona.photo.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DownloadStatus { RUNNING, PAUSED, VERIFYING, FAILED }

data class DownloadState(
    val status: DownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String = "",
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

data class ModelUiState(
    val installed: Set<String> = emptySet(),
    val defaultId: String? = null,
    val downloads: Map<String, DownloadState> = emptyMap(),
    val storageBytes: Long = 0L,
    val loading: Boolean = true,
)

/**
 * Owns the downloaded weights, the default model choice, and the system
 * download jobs. It is a process-wide singleton so a download keeps running
 * when the user leaves the model screen.
 */
object ModelRepository {
    private const val PREFS = "merona_models"
    private const val KEY_DEFAULT = "default_model"
    private const val KEY_WIFI = "wifi_only"
    private const val KEY_DOWNLOAD_PREFIX = "download_"

    private lateinit var appContext: Context
    private lateinit var prefs: android.content.SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ModelUiState())
    val state: StateFlow<ModelUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private val verifying = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        scope.launch {
            refreshInstalled()
            refreshDownloads()
            if (hasActiveDownload()) startPolling()
        }
    }

    fun models(): List<InpaintModel> = ModelCatalog.models

    fun model(id: String?): InpaintModel? = ModelCatalog.byId(id)

    /** Absolute path of the installed ONNX graph, or null if the files are gone. */
    fun modelPath(id: String): File? {
        if (!::appContext.isInitialized) return null
        val model = ModelCatalog.byId(id) ?: return null
        val file = File(modelDir(id), model.modelFile)
        return if (file.isFile) file else null
    }

    fun installedModels(): List<InpaintModel> {
        val current = _state.value
        return ModelCatalog.models.filter { it.id in current.installed }
    }

    fun defaultModel(): InpaintModel? {
        val id = _state.value.defaultId ?: return null
        if (id !in _state.value.installed) return null
        return ModelCatalog.byId(id)
    }

    fun setDefault(id: String?) {
        if (id != null && id !in _state.value.installed) return
        prefs.edit().apply {
            if (id == null) remove(KEY_DEFAULT) else putString(KEY_DEFAULT, id)
        }.apply()
        _state.update { it.copy(defaultId = id) }
    }

    fun wifiOnly(): Boolean = if (::prefs.isInitialized) prefs.getBoolean(KEY_WIFI, true) else true

    fun setWifiOnly(enabled: Boolean) {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean(KEY_WIFI, enabled).apply()
    }

    fun download(modelId: String) {
        if (!::appContext.isInitialized) return
        val model = ModelCatalog.byId(modelId) ?: return
        if (isInstalled(model) || _state.value.downloads[modelId] != null) return
        runCatching { downloadFile(model).delete() }

        val request = DownloadManager.Request(Uri.parse(model.downloadUrl))
            .setTitle("Merona model: ${model.name}")
            .setDescription("Downloading ${model.sizeLabel}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(!wifiOnly())
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                "merona-models/${model.downloadFileName}",
            )

        runCatching {
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(request)
            prefs.edit().putLong(KEY_DOWNLOAD_PREFIX + modelId, id).apply()
            _state.update {
                it.copy(
                    downloads = it.downloads + (modelId to DownloadState(DownloadStatus.RUNNING)),
                )
            }
            startPolling()
        }.onFailure { error ->
            _state.update {
                it.copy(
                    downloads = it.downloads + (
                        modelId to DownloadState(
                            DownloadStatus.FAILED,
                            message = error.message ?: "Could not start the download",
                        )
                        ),
                )
            }
        }
    }

    fun cancel(modelId: String) {
        if (!::appContext.isInitialized) return
        val id = prefs.getLong(KEY_DOWNLOAD_PREFIX + modelId, -1L)
        if (id >= 0L) {
            runCatching {
                val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.remove(id)
            }
        }
        prefs.edit().remove(KEY_DOWNLOAD_PREFIX + modelId).apply()
        ModelCatalog.byId(modelId)?.let { model ->
            runCatching { downloadFile(model).delete() }
        }
        _state.update { it.copy(downloads = it.downloads - modelId) }
    }

    fun delete(modelId: String) {
        if (!::appContext.isInitialized) return
        InpaintingEngine.close()
        modelDir(modelId).deleteRecursively()
        if (_state.value.defaultId == modelId) setDefault(null)
        scope.launch { refreshInstalled() }
    }

    fun retry(modelId: String) {
        cancel(modelId)
        download(modelId)
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            repeat(3600) {
                refreshDownloads()
                delay(500)
                if (!hasActiveDownload()) return@launch
            }
        }
    }

    private fun hasActiveDownload(): Boolean =
        prefs.all.keys.any { it.startsWith(KEY_DOWNLOAD_PREFIX) }

    private fun refreshDownloads() {
        if (!::appContext.isInitialized) return
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val pending = prefs.all
            .filterKeys { it.startsWith(KEY_DOWNLOAD_PREFIX) }
            .mapNotNull { (key, value) ->
                val modelId = key.removePrefix(KEY_DOWNLOAD_PREFIX)
                val id = value as? Long ?: return@mapNotNull null
                modelId to id
            }
        if (pending.isEmpty()) return

        val ids = pending.map { it.second }.toLongArray()
        val cursor = runCatching {
            dm.query(DownloadManager.Query().setFilterById(*ids))
        }.getOrNull() ?: return

        cursor.use {
            val statusCol = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedCol = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val reasonCol = it.getColumnIndex(DownloadManager.COLUMN_REASON)
            val uriCol = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val idCol = it.getColumnIndex(DownloadManager.COLUMN_ID)
            val byDownloadId = pending.associateBy({ it.second }, { it.first })

            while (it.moveToNext()) {
                val downloadId = it.getLong(idCol)
                val modelId = byDownloadId[downloadId] ?: continue
                val model = ModelCatalog.byId(modelId) ?: continue
                if (isInstalled(model)) {
                    prefs.edit().remove(KEY_DOWNLOAD_PREFIX + modelId).apply()
                    runCatching { downloadFile(model).delete() }
                    _state.update { it.copy(downloads = it.downloads - modelId) }
                    continue
                }
                val status = it.getInt(statusCol)
                val downloaded = if (downloadedCol >= 0) it.getLong(downloadedCol) else 0L
                val total = if (totalCol >= 0) it.getLong(totalCol) else 0L
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        if (!verifying.add(modelId)) continue
                        val localUri = if (uriCol >= 0) it.getString(uriCol) else null
                        _state.update {
                            it.copy(
                                downloads = it.downloads + (
                                    modelId to DownloadState(
                                        DownloadStatus.VERIFYING,
                                        downloadedBytes = total,
                                        totalBytes = total,
                                        message = "Checking the download",
                                    )
                                    ),
                            )
                        }
                        scope.launch {
                            verifyAndInstall(model, localUri)
                            verifying.remove(modelId)
                        }
                    }

                    DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED,
                    DownloadManager.STATUS_PENDING -> {
                        _state.update {
                            it.copy(
                                downloads = it.downloads + (
                                    modelId to DownloadState(
                                        status = if (status == DownloadManager.STATUS_PAUSED) {
                                            DownloadStatus.PAUSED
                                        } else {
                                            DownloadStatus.RUNNING
                                        },
                                        downloadedBytes = downloaded,
                                        totalBytes = total,
                                        message = if (status == DownloadManager.STATUS_PAUSED) {
                                            "Waiting for a network connection"
                                        } else {
                                            "Downloading"
                                        },
                                    )
                                    ),
                            )
                        }
                    }

                    DownloadManager.STATUS_FAILED -> {
                        val reason = if (reasonCol >= 0) it.getInt(reasonCol) else 0
                        prefs.edit().remove(KEY_DOWNLOAD_PREFIX + modelId).apply()
                        _state.update {
                            it.copy(
                                downloads = it.downloads + (
                                    modelId to DownloadState(
                                        DownloadStatus.FAILED,
                                        message = downloadReason(reason),
                                    )
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun verifyAndInstall(model: InpaintModel, localUri: String?) {
        val sourceFile = localUri
            ?.let { Uri.parse(it).path }
            ?.let(::File)
        if (sourceFile == null || !sourceFile.exists()) {
            failInstall(model, "The downloaded file is missing. Try again.")
            return
        }
        val digest = runCatching { sha256(sourceFile) }.getOrNull()
        if (digest != model.sha256) {
            sourceFile.delete()
            failInstall(model, "The download was damaged. Try again.")
            return
        }

        runCatching {
            val targetDir = modelDir(model.id)
            targetDir.deleteRecursively()
            targetDir.mkdirs()
            val target = File(targetDir, model.modelFile)
            target.parentFile?.mkdirs()
            sourceFile.copyTo(target, overwrite = true)
            sourceFile.delete()
            if (!isInstalled(model)) {
                targetDir.deleteRecursively()
                error("The model file was not installed")
            }
        }.onSuccess {
            prefs.edit().remove(KEY_DOWNLOAD_PREFIX + model.id).apply()
            scope.launch {
                refreshInstalled()
                _state.update { it.copy(downloads = it.downloads - model.id) }
            }
        }.onFailure { error ->
            failInstall(model, error.message ?: "Could not install the model")
        }
    }

    private fun failInstall(model: InpaintModel, message: String) {
        prefs.edit().remove(KEY_DOWNLOAD_PREFIX + model.id).apply()
        _state.update {
            it.copy(
                downloads = it.downloads + (
                    model.id to DownloadState(DownloadStatus.FAILED, message = message)
                    ),
            )
        }
    }

    private fun refreshInstalled() {
        if (!::appContext.isInitialized) return
        val known = (ModelCatalog.models.map { it.id } + AiPackCatalog.packs.map { it.id }).toSet()
        runCatching {
            modelsRoot().listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.name !in known) dir.deleteRecursively()
            }
        }
        ModelCatalog.models.forEach { model ->
            runCatching {
                modelDir(model.id).listFiles()?.forEach { file ->
                    if (file.name != model.modelFile) file.deleteRecursively()
                }
            }
        }
        val installed = ModelCatalog.models.filter { isInstalled(it) }.map { it.id }.toSet()
        var default = prefs.getString(KEY_DEFAULT, null)
        if (default != null && default !in installed) {
            prefs.edit().remove(KEY_DEFAULT).apply()
            default = null
        }
        val storage = installed.sumOf { id ->
            runCatching {
                modelDir(id).walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
        }
        _state.update {
            it.copy(
                installed = installed,
                defaultId = default,
                storageBytes = storage,
                loading = false,
            )
        }
    }

    private fun isInstalled(model: InpaintModel): Boolean =
        File(modelDir(model.id), model.modelFile).isFile

    private fun modelDir(id: String): File = File(modelsRoot(), id)

    private fun modelsRoot(): File =
        appContext.getExternalFilesDir("models") ?: File(appContext.filesDir, "models")

    private fun downloadFile(model: InpaintModel): File {
        val root = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        return File(File(root, "merona-models"), model.downloadFileName)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input: InputStream ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun downloadReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "The download could not resume"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage is not available"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "The file already exists"
        DownloadManager.ERROR_FILE_ERROR -> "Storage could not write the file"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "The connection dropped"
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free storage"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Too many redirects"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "The server refused the download"
        DownloadManager.ERROR_UNKNOWN -> "The download failed"
        else -> "The download failed ($reason)"
    }
}

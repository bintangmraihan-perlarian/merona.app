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

data class AiPackUiState(
    val installed: Set<String> = emptySet(),
    val downloads: Map<String, DownloadState> = emptyMap(),
    val storageBytes: Long = 0L,
    val loading: Boolean = true,
)

/**
 * Download and storage manager for the AI feature packs. Files are fetched through
 * Android's DownloadManager, verified with SHA-256, and installed under the same
 * external models directory as the object-removal models.
 */
object AiPackRepository {
    private const val PREFS = "merona_ai_packs"
    private const val DOWNLOAD_PREFIX = "download_"

    private lateinit var appContext: Context
    private lateinit var prefs: android.content.SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AiPackUiState())
    val state: StateFlow<AiPackUiState> = _state.asStateFlow()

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

    fun packs(): List<AiModelPack> = AiPackCatalog.packs

    fun pack(id: String?): AiModelPack? = AiPackCatalog.byId(id)

    fun isInstalled(id: String): Boolean = _state.value.installed.contains(id)

    fun file(packId: String, fileName: String): File? {
        if (!::appContext.isInitialized) return null
        val f = File(modelDir(packId), fileName)
        return if (f.isFile) f else null
    }

    fun download(packId: String) {
        if (!::appContext.isInitialized) return
        val pack = AiPackCatalog.byId(packId) ?: return
        if (_state.value.installed.contains(packId)) return
        if (_state.value.downloads[packId]?.status == DownloadStatus.RUNNING ||
            _state.value.downloads[packId]?.status == DownloadStatus.PAUSED ||
            _state.value.downloads[packId]?.status == DownloadStatus.VERIFYING
        ) return
        cancelPackJobs(packId)
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        runCatching {
            val wifiOnly = ModelRepository.wifiOnly()
            pack.files.forEachIndexed { index, file ->
                val dest = rawPath(pack, file)
                dest.parentFile?.mkdirs()
                if (dest.exists()) dest.delete()
                val request = DownloadManager.Request(Uri.parse(file.url))
                    .setTitle("Merona pack: ${pack.name}")
                    .setDescription("Downloading ${file.fileName}")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setAllowedOverMetered(!wifiOnly)
                    .setAllowedOverRoaming(false)
                    .setDestinationInExternalFilesDir(
                        appContext,
                        Environment.DIRECTORY_DOWNLOADS,
                        "merona-models/packs/${pack.id}/${file.fileName}",
                    )
                val id = dm.enqueue(request)
                prefs.edit().putLong(downloadKey(packId, index), id).apply()
            }
            _state.update {
                it.copy(
                    downloads = it.downloads + (
                        packId to DownloadState(
                            DownloadStatus.RUNNING,
                            downloadedBytes = 0L,
                            totalBytes = pack.downloadBytes,
                        )
                    ),
                )
            }
            startPolling()
        }.onFailure { error ->
            cancelPackJobs(packId)
            _state.update {
                it.copy(
                    downloads = it.downloads + (
                        packId to DownloadState(
                            DownloadStatus.FAILED,
                            message = error.message ?: "Could not start the download",
                        )
                    ),
                )
            }
        }
    }

    fun cancel(packId: String) {
        if (!::appContext.isInitialized) return
        cancelPackJobs(packId)
        _state.update { it.copy(downloads = it.downloads - packId) }
    }

    fun retry(packId: String) {
        cancel(packId)
        download(packId)
    }

    fun delete(packId: String) {
        if (!::appContext.isInitialized) return
        VisionEngine.close()
        cancelPackJobs(packId)
        modelDir(packId).deleteRecursively()
        _state.update { it.copy(downloads = it.downloads - packId) }
        scope.launch { refreshInstalled() }
    }

    private fun cancelPackJobs(packId: String) {
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val keys = prefs.all.keys.filter { it.startsWith(downloadKey(packId, 0).substringBeforeLast('_') + "_") }
        keys.forEach { key ->
            val id = prefs.getLong(key, -1L)
            if (id >= 0L) runCatching { dm.remove(id) }
            prefs.edit().remove(key).apply()
        }
        AiPackCatalog.byId(packId)?.files?.forEach { file ->
            runCatching { rawPath(AiPackCatalog.byId(packId)!!, file).delete() }
        }
    }

    private fun downloadKey(packId: String, index: Int) = "$DOWNLOAD_PREFIX${packId}_$index"

    private fun parseDownloadKey(key: String): Pair<String, Int>? {
        if (!key.startsWith(DOWNLOAD_PREFIX)) return null
        val body = key.removePrefix(DOWNLOAD_PREFIX)
        val cut = body.lastIndexOf('_')
        if (cut <= 0) return null
        val index = body.substring(cut + 1).toIntOrNull() ?: return null
        return body.substring(0, cut) to index
    }

    private fun hasActiveDownload(): Boolean =
        prefs.all.keys.any { it.startsWith(DOWNLOAD_PREFIX) }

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

    private fun refreshDownloads() {
        if (!::appContext.isInitialized) return
        val pending = prefs.all.mapNotNull { (key, value) ->
            val (packId, index) = parseDownloadKey(key) ?: return@mapNotNull null
            val id = value as? Long ?: return@mapNotNull null
            Triple(packId, index, id)
        }
        if (pending.isEmpty()) return
        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val ids = pending.map { it.third }.toLongArray()
        val cursor = runCatching { dm.query(DownloadManager.Query().setFilterById(*ids)) }.getOrNull()
            ?: return
        data class Row(val status: Int, val downloaded: Long, val total: Long, val reason: Int, val uri: String?)
        val rows = mutableMapOf<Long, Row>()
        cursor.use {
            val statusCol = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedCol = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val reasonCol = it.getColumnIndex(DownloadManager.COLUMN_REASON)
            val uriCol = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val idCol = it.getColumnIndex(DownloadManager.COLUMN_ID)
            while (it.moveToNext()) {
                val id = it.getLong(idCol)
                rows[id] = Row(
                    status = it.getInt(statusCol),
                    downloaded = if (downloadedCol >= 0) it.getLong(downloadedCol) else 0L,
                    total = if (totalCol >= 0) it.getLong(totalCol) else 0L,
                    reason = if (reasonCol >= 0) it.getInt(reasonCol) else 0,
                    uri = if (uriCol >= 0) it.getString(uriCol) else null,
                )
            }
        }
        val byPack = pending.groupBy { it.first }
        var refresh = false
        byPack.forEach { (packId, entries) ->
            val pack = AiPackCatalog.byId(packId) ?: return@forEach
            val targetInstalled = pack.files.all { File(modelDir(packId), it.fileName).isFile }
            if (targetInstalled) {
                entries.forEach { prefs.edit().remove(downloadKey(packId, it.second)).apply() }
                _state.update { it.copy(downloads = it.downloads - packId) }
                refresh = true
                return@forEach
            }
            var anyFailed = false
            var failedReason = 0
            var anySuccessful = false
            var verifyingNow = false
            var downloadedSum = 0L
            var paused = false
            entries.forEach { (_, index, id) ->
                val file = pack.files.getOrNull(index) ?: return@forEach
                val target = File(modelDir(packId), file.fileName)
                val row = rows[id]
                if (target.isFile) {
                    downloadedSum += file.bytes
                    return@forEach
                }
                if (row == null) return@forEach
                when (row.status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        anySuccessful = true
                        downloadedSum += file.bytes
                        val verifyKey = "$packId:$index"
                        if (verifying.add(verifyKey)) {
                            verifyingNow = true
                            scope.launch {
                                verifyAndInstallFile(pack, index, row.uri)
                                verifying.remove(verifyKey)
                            }
                        }
                    }
                    DownloadManager.STATUS_FAILED -> {
                        anyFailed = true
                        failedReason = row.reason
                    }
                    DownloadManager.STATUS_PAUSED -> {
                        paused = true
                        downloadedSum += row.downloaded.coerceAtLeast(0L)
                    }
                    else -> downloadedSum += row.downloaded.coerceAtLeast(0L)
                }
            }
            when {
                anyFailed -> {
                    cancelPackJobs(packId)
                    _state.update {
                        it.copy(
                            downloads = it.downloads + (
                                packId to DownloadState(
                                    DownloadStatus.FAILED,
                                    message = downloadReason(failedReason),
                                )
                            ),
                        )
                    }
                }
                anySuccessful || verifyingNow -> {
                    _state.update {
                        it.copy(
                            downloads = it.downloads + (
                                packId to DownloadState(
                                    DownloadStatus.VERIFYING,
                                    downloadedBytes = downloadedSum,
                                    totalBytes = pack.downloadBytes,
                                    message = "Checking downloads",
                                )
                            ),
                        )
                    }
                }
                else -> {
                    _state.update {
                        it.copy(
                            downloads = it.downloads + (
                                packId to DownloadState(
                                    if (paused) DownloadStatus.PAUSED else DownloadStatus.RUNNING,
                                    downloadedBytes = downloadedSum,
                                    totalBytes = pack.downloadBytes,
                                    message = if (paused) "Waiting for a network connection" else "Downloading",
                                )
                            ),
                        )
                    }
                }
            }
        }
        if (refresh) scope.launch { refreshInstalled() }
    }

    private fun verifyAndInstallFile(pack: AiModelPack, index: Int, localUri: String?) {
        val file = pack.files.getOrNull(index) ?: return
        val source = localUri?.let { Uri.parse(it).path }?.let(::File)
        if (source == null || !source.exists()) {
            failPack(pack, "A downloaded file is missing. Try again.")
            return
        }
        val digest = runCatching { sha256(source) }.getOrNull()
        if (digest != file.sha256) {
            source.delete()
            failPack(pack, "The download was damaged. Try again.")
            return
        }
        runCatching {
            val targetDir = modelDir(pack.id).apply { mkdirs() }
            val target = File(targetDir, file.fileName)
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
            source.delete()
            prefs.edit().remove(downloadKey(pack.id, index)).apply()
        }.onSuccess {
            refreshInstalled()
            val allInstalled = pack.files.all { File(modelDir(pack.id), it.fileName).isFile }
            if (allInstalled) {
                pack.files.indices.forEach { i ->
                    prefs.edit().remove(downloadKey(pack.id, i)).apply()
                }
                _state.update { it.copy(downloads = it.downloads - pack.id) }
            }
        }.onFailure { error ->
            failPack(pack, error.message ?: "Could not install the model")
        }
    }

    private fun failPack(pack: AiModelPack, message: String) {
        cancelPackJobs(pack.id)
        _state.update {
            it.copy(downloads = it.downloads + (pack.id to DownloadState(DownloadStatus.FAILED, message = message)))
        }
    }

    private fun refreshInstalled() {
        if (!::appContext.isInitialized) return
        AiPackCatalog.packs.forEach { pack ->
            runCatching {
                val names = pack.files.map { it.fileName }.toSet()
                modelDir(pack.id).listFiles()?.forEach { child ->
                    if (child.name !in names) child.deleteRecursively()
                }
            }
        }
        val installed = AiPackCatalog.packs.filter { pack ->
            pack.files.all { File(modelDir(pack.id), it.fileName).isFile }
        }.map { it.id }.toSet()
        val storage = AiPackCatalog.packs.sumOf { pack ->
            runCatching {
                modelDir(pack.id).walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
        }
        _state.update {
            it.copy(installed = installed, storageBytes = storage, loading = false)
        }
    }

    private fun modelDir(id: String): File = File(modelsRoot(), id)

    private fun modelsRoot(): File =
        appContext.getExternalFilesDir("models") ?: File(appContext.filesDir, "models")

    private fun rawPath(pack: AiModelPack, file: AiPackFile): File {
        val root = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        return File(root, "merona-models/packs/${pack.id}/${file.fileName}")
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

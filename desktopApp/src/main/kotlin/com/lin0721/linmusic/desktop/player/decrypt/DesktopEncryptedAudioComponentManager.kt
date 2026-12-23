package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.component.ComponentCatalogResult
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_REQUIREMENT
import com.lin0721.linmusic.core.component.desktopComponentPlatformKey
import com.lin0721.linmusic.core.component.isValidHttpsUrl
import com.lin0721.linmusic.core.component.parseComponentCatalog
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.plugin.DEFAULT_PLUGIN_CATALOG_URL
import com.lin0721.linmusic.core.plugin.PluginHostInfo
import com.lin0721.linmusic.core.plugin.PluginPackage
import com.lin0721.linmusic.core.plugin.comparePluginVersions
import com.lin0721.linmusic.core.source.SourceHttpClient
import com.lin0721.linmusic.desktop.app.DesktopPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "EncryptedAudioComponent"
private const val VERSION_FILE_NAME = "version.txt"
private const val TEMP_VERSION_FILE_NAME = "version.txt.tmp"
private const val ACTIVE_FILE_NAME = "active.txt"
private const val TEMP_ACTIVE_FILE_NAME = "active.txt.tmp"
private const val PENDING_DELETE_FILE_NAME = "pending_delete.txt"
private const val MAX_CATALOG_BYTES = 1024L * 1024L
private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
private val UNSAFE_FILE_CHARS = Regex("[^A-Za-z0-9._-]")

sealed interface EncryptedAudioComponentState {
    data object NotInstalled : EncryptedAudioComponentState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : EncryptedAudioComponentState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    }
    data class Installed(val version: String, val sizeBytes: Long) : EncryptedAudioComponentState
    data object PendingDelete : EncryptedAudioComponentState
    data class Failed(val reason: String) : EncryptedAudioComponentState
}

data class EncryptedAudioCatalogInfo(
    val remoteVersion: String? = null,
    val remoteSizeBytes: Long? = null,
    val checking: Boolean = false,
    val error: String? = null
)

// 管理桌面端加密音频解码组件的目录拉取、校验下载、版本化落盘、JNA 加载与清理
class DesktopEncryptedAudioComponentManager(
    private val componentDir: File = defaultComponentDir(),
    private val catalogUrl: String = DEFAULT_PLUGIN_CATALOG_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val platformKey: String? = desktopComponentPlatformKey(
        System.getProperty("os.name").orEmpty(),
        System.getProperty("os.arch").orEmpty()
    ),
    private val appVersionProvider: () -> String? = { PluginHostInfo.appVersion },
    private val libraryLoader: (File) -> EncryptedAudioLibrary = JnaEncryptedAudioLibrary::load,
    private val fileDeleter: (File) -> Boolean = File::delete,
    val decryptor: DesktopEncryptedAudioDecryptor = DesktopEncryptedAudioDecryptor()
) {
    companion object {
        fun defaultComponentDir(): File =
            File(DesktopPaths.dataDir, "components/$ENCRYPTED_AUDIO_COMPONENT_ID")

        internal fun sanitizeVersionForFileName(version: String): String =
            version.trim()
                .replace(UNSAFE_FILE_CHARS, "_")
                .trim('_', '.')
                .ifEmpty { "unknown" }

        internal fun libraryFileNameFor(platformKey: String): String = when {
            platformKey.startsWith("windows-") -> "mdc-$platformKey.dll"
            platformKey.startsWith("macos-") -> "libmdc-$platformKey.dylib"
            else -> "libmdc-$platformKey.so"
        }

        internal fun versionedLibraryFileNameFor(platformKey: String, version: String): String {
            val safeVersion = sanitizeVersionForFileName(version)
            return when {
                platformKey.startsWith("windows-") -> "mdc-$platformKey-$safeVersion.dll"
                platformKey.startsWith("macos-") -> "libmdc-$platformKey-$safeVersion.dylib"
                else -> "libmdc-$platformKey-$safeVersion.so"
            }
        }

        private fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
    }

    private val legacyLibFileName: String = platformKey?.let(::libraryFileNameFor) ?: "libmdc-unknown.so"
    private val versionFile = File(componentDir, VERSION_FILE_NAME)
    private val tempVersionFile = File(componentDir, TEMP_VERSION_FILE_NAME)
    private val activeFile = File(componentDir, ACTIVE_FILE_NAME)
    private val tempActiveFile = File(componentDir, TEMP_ACTIVE_FILE_NAME)
    private val pendingDeleteFile = File(componentDir, PENDING_DELETE_FILE_NAME)
    private val operationMutex = Mutex()

    @Volatile
    private var activeLibFile: File? = null

    private val _state = MutableStateFlow<EncryptedAudioComponentState>(EncryptedAudioComponentState.NotInstalled)
    val state: StateFlow<EncryptedAudioComponentState> = _state.asStateFlow()

    private val _catalogInfo = MutableStateFlow(EncryptedAudioCatalogInfo())
    val catalogInfo: StateFlow<EncryptedAudioCatalogInfo> = _catalogInfo.asStateFlow()

    val isAvailable: Boolean
        get() = decryptor.isAvailable

    val isPlatformSupported: Boolean
        get() = platformKey != null

    init {
        cleanupPendingAndStaleFiles()
        loadInstalledIfPresent()
        cleanupUnusedLibraryFiles(keepName = activeLibFile?.name)
    }

    fun hasUpdate(
        currentState: EncryptedAudioComponentState = _state.value,
        catalog: EncryptedAudioCatalogInfo = _catalogInfo.value
    ): Boolean {
        val installed = currentState as? EncryptedAudioComponentState.Installed ?: return false
        val remote = catalog.remoteVersion ?: return false
        return comparePluginVersions(remote, installed.version) > 0
    }

    suspend fun refreshCatalog(): EncryptedAudioCatalogInfo = withContext(Dispatchers.IO) {
        _catalogInfo.value = _catalogInfo.value.copy(checking = true, error = null)
        when (val result = fetchAndResolveManifest()) {
            is ComponentCatalogResult.Success -> {
                val info = EncryptedAudioCatalogInfo(
                    remoteVersion = result.manifest.version,
                    remoteSizeBytes = result.manifest.file.sizeBytes,
                    checking = false,
                    error = null
                )
                _catalogInfo.value = info
                info
            }
            is ComponentCatalogResult.Failure -> {
                val info = _catalogInfo.value.copy(checking = false, error = result.reason)
                _catalogInfo.value = info
                info
            }
        }
    }

    suspend fun installOrUpdate(): Boolean = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            val strings = AppI18n.current.desktop
            val key = platformKey ?: run {
                _state.value = EncryptedAudioComponentState.Failed(strings.encryptedAudioUnsupportedPlatform)
                return@withContext false
            }

            val knownSize = _catalogInfo.value.remoteSizeBytes ?: 0L
            _state.value = EncryptedAudioComponentState.Downloading(0L, knownSize)

            val manifest = when (val resolved = fetchAndResolveManifest()) {
                is ComponentCatalogResult.Success -> resolved.manifest
                is ComponentCatalogResult.Failure -> {
                    _state.value = EncryptedAudioComponentState.Failed(resolved.reason)
                    return@withContext false
                }
            }

            _catalogInfo.value = EncryptedAudioCatalogInfo(
                remoteVersion = manifest.version,
                remoteSizeBytes = manifest.file.sizeBytes,
                checking = false,
                error = null
            )

            if (!componentDir.exists() && !componentDir.mkdirs()) {
                _state.value = EncryptedAudioComponentState.Failed(strings.encryptedAudioCreateDirFailed)
                return@withContext false
            }

            val targetFile = chooseTargetFile(key, manifest.version)
            val tempFile = File(componentDir, "${targetFile.name}.${System.nanoTime()}.tmp")
            tempVersionFile.delete()
            tempActiveFile.delete()
            _state.value = EncryptedAudioComponentState.Downloading(0L, manifest.file.sizeBytes)

            try {
                downloadToTemp(manifest.file.url, manifest.file.sizeBytes, tempFile) { downloaded ->
                    _state.value = EncryptedAudioComponentState.Downloading(downloaded, manifest.file.sizeBytes)
                }
                val actualSize = tempFile.length()
                if (actualSize != manifest.file.sizeBytes) {
                    deleteOrIgnore(tempFile)
                    _state.value = EncryptedAudioComponentState.Failed(
                        strings.encryptedAudioSizeMismatch(manifest.file.sizeBytes, actualSize)
                    )
                    return@withContext false
                }
                val actualSha256 = PluginPackage.sha256(tempFile)
                if (actualSha256 != manifest.file.sha256) {
                    deleteOrIgnore(tempFile)
                    _state.value = EncryptedAudioComponentState.Failed(strings.encryptedAudioChecksumFailed)
                    return@withContext false
                }

                // 探测后释放临时库句柄，避免 Windows 锁住文件无法移动或删除
                val probeError = probeLibrary(tempFile)
                if (probeError != null) {
                    deleteOrQueue(tempFile)
                    _state.value = EncryptedAudioComponentState.Failed(probeError)
                    return@withContext false
                }

                moveAtomically(tempFile, targetFile)

                val previousFile = activeLibFile
                val loadError = loadFromFile(targetFile)
                if (loadError != null) {
                    deleteOrQueue(targetFile)
                    _state.value = EncryptedAudioComponentState.Failed(loadError)
                    return@withContext false
                }

                tempVersionFile.writeText(manifest.version)
                tempActiveFile.writeText(targetFile.name)
                moveAtomically(tempVersionFile, versionFile)
                moveAtomically(tempActiveFile, activeFile)
                removeFromPendingDelete(targetFile.name)
                activeLibFile = targetFile

                if (previousFile != null && previousFile.name != targetFile.name) {
                    deleteOrQueue(previousFile)
                }

                val installed = EncryptedAudioComponentState.Installed(
                    version = manifest.version,
                    sizeBytes = targetFile.length()
                )
                _state.value = installed
                AppLogger.i(TAG, "加密音频组件安装完成 version=${manifest.version} platform=$key file=${targetFile.name} size=${installed.sizeBytes}")
                true
            } catch (e: CancellationException) {
                deleteOrIgnore(tempFile)
                deleteOrIgnore(tempVersionFile)
                deleteOrIgnore(tempActiveFile)
                _state.value = readLocalState()
                throw e
            } catch (e: IOException) {
                deleteOrIgnore(tempFile)
                deleteOrIgnore(tempVersionFile)
                deleteOrIgnore(tempActiveFile)
                val msg = e.message ?: strings.encryptedAudioNetworkError
                AppLogger.w(TAG, "加密音频组件下载失败: $msg", e)
                _state.value = EncryptedAudioComponentState.Failed(strings.encryptedAudioDownloadFailed(msg))
                false
            } catch (e: Exception) {
                deleteOrIgnore(tempFile)
                deleteOrIgnore(tempVersionFile)
                deleteOrIgnore(tempActiveFile)
                val msg = e.message ?: strings.encryptedAudioWriteFileFailed
                AppLogger.e(TAG, "加密音频组件安装异常: $msg", e)
                _state.value = EncryptedAudioComponentState.Failed(strings.encryptedAudioInstallFailed(msg))
                false
            }
        }
    }

    suspend fun deleteComponent() = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            decryptor.unload()
            val filesToDelete = collectDeletableFiles()
            activeLibFile = null
            // 先清除元数据，即使 DLL 被 Windows 占用也保证重启后不再加载
            deleteOrIgnore(tempVersionFile)
            deleteOrIgnore(tempActiveFile)
            deleteOrIgnore(versionFile)
            deleteOrIgnore(activeFile)

            val remaining = mutableListOf<String>()
            filesToDelete.forEach { file ->
                if (file.exists() && !safeDelete(file)) {
                    remaining += file.name
                }
            }
            if (remaining.isEmpty()) {
                deleteOrIgnore(pendingDeleteFile)
                _state.value = EncryptedAudioComponentState.NotInstalled
                AppLogger.i(TAG, "加密音频组件已删除")
            } else {
                writePendingDelete(readPendingDelete() + remaining)
                _state.value = EncryptedAudioComponentState.PendingDelete
                AppLogger.w(TAG, "加密音频组件文件被占用，已登记重启后清理: ${remaining.joinToString()}")
            }
        }
    }

    private fun chooseTargetFile(platformKey: String, version: String): File {
        val baseName = versionedLibraryFileNameFor(platformKey, version)
        val candidate = File(componentDir, baseName)
        // 同版本重装时不覆盖当前已加载的 DLL，避免 Windows AccessDeniedException
        if (candidate.exists() && activeLibFile?.absolutePath == candidate.absolutePath) {
            val dot = baseName.lastIndexOf('.')
            val unique = if (dot > 0) {
                "${baseName.substring(0, dot)}-${System.currentTimeMillis()}${baseName.substring(dot)}"
            } else {
                "$baseName-${System.currentTimeMillis()}"
            }
            return File(componentDir, unique)
        }
        return candidate
    }

    private fun loadInstalledIfPresent() {
        val file = resolveActiveLibraryFile()
        if (file == null) {
            decryptor.unload()
            activeLibFile = null
            _state.value = if (hasRemainingLibraryFilesInPendingDelete()) {
                EncryptedAudioComponentState.PendingDelete
            } else {
                EncryptedAudioComponentState.NotInstalled
            }
            return
        }
        val error = loadFromFile(file)
        if (error != null) {
            activeLibFile = null
            AppLogger.w(TAG, "加密音频组件加载失败，按不可用处理: $error")
            _state.value = EncryptedAudioComponentState.Failed(error)
        } else {
            activeLibFile = file
            _state.value = readLocalState()
        }
    }

    private fun resolveActiveLibraryFile(): File? {
        val pending = readPendingDelete()
        val recordedName = runCatching { activeFile.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && '/' !in it && '\\' !in it }
        if (recordedName != null && recordedName !in pending) {
            val recordedFile = File(componentDir, recordedName)
            if (recordedFile.isFile && recordedFile.length() > 0L) return recordedFile
        }
        // 兼容旧版本未记录 active.txt 的安装目录
        if (legacyLibFileName !in pending) {
            val legacyFile = File(componentDir, legacyLibFileName)
            if (legacyFile.isFile && legacyFile.length() > 0L) return legacyFile
        }
        return null
    }

    private fun hasRemainingLibraryFilesInPendingDelete(): Boolean =
        readPendingDelete().any { name -> File(componentDir, name).exists() }

    private fun probeLibrary(file: File): String? {
        val strings = AppI18n.current.desktop
        val candidate = try {
            libraryLoader(file)
        } catch (e: LinkageError) {
            return strings.encryptedAudioLoadFailed(e.message ?: e.javaClass.simpleName)
        } catch (e: Exception) {
            return strings.encryptedAudioLoadException(e.message ?: e.javaClass.simpleName)
        }
        return try {
            val abi = try {
                candidate.abiVersion()
            } catch (e: LinkageError) {
                return strings.encryptedAudioAbiReadFailed(e.message ?: e.javaClass.simpleName)
            } catch (e: Exception) {
                return strings.encryptedAudioAbiReadException(e.message ?: e.javaClass.simpleName)
            }
            if (abi != ENCRYPTED_AUDIO_REQUIREMENT.abiVersion) {
                strings.encryptedAudioAbiMismatch(ENCRYPTED_AUDIO_REQUIREMENT.abiVersion, abi)
            } else {
                null
            }
        } finally {
            runCatching { candidate.dispose() }
        }
    }

    private fun loadFromFile(file: File): String? {
        val strings = AppI18n.current.desktop
        val library = try {
            libraryLoader(file)
        } catch (e: LinkageError) {
            val reason = strings.encryptedAudioLoadFailed(e.message ?: e.javaClass.simpleName)
            decryptor.unload(reason)
            return reason
        } catch (e: Exception) {
            val reason = strings.encryptedAudioLoadException(e.message ?: e.javaClass.simpleName)
            decryptor.unload(reason)
            return reason
        }
        return decryptor.attach(library)
    }

    private fun readLocalState(): EncryptedAudioComponentState {
        val file = activeLibFile ?: return EncryptedAudioComponentState.NotInstalled
        if (!file.isFile || file.length() <= 0L) return EncryptedAudioComponentState.NotInstalled
        val strings = AppI18n.current.desktop
        if (!decryptor.isAvailable) {
            return EncryptedAudioComponentState.Failed(decryptor.lastLoadError ?: strings.encryptedAudioUnavailable)
        }
        val version = runCatching { versionFile.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: strings.encryptedAudioInstalledFallback
        return EncryptedAudioComponentState.Installed(version = version, sizeBytes = file.length())
    }

    private fun cleanupPendingAndStaleFiles() {
        if (!componentDir.isDirectory) return
        val pending = readPendingDelete()
        val stillPending = LinkedHashSet<String>()
        pending.forEach { name ->
            val file = File(componentDir, name)
            if (file.exists() && !safeDelete(file)) {
                stillPending += name
            }
        }
        if (stillPending.isEmpty()) {
            deleteOrIgnore(pendingDeleteFile)
        } else {
            writePendingDelete(stillPending)
        }
        componentDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                deleteOrIgnore(file)
            }
        }
    }

    private fun cleanupUnusedLibraryFiles(keepName: String?) {
        if (!componentDir.isDirectory) return
        componentDir.listFiles()?.forEach { file ->
            if (file.isFile && isLibraryFileName(file.name) && file.name != keepName) {
                deleteOrIgnore(file)
            }
        }
    }

    private fun collectDeletableFiles(): List<File> {
        val result = LinkedHashMap<String, File>()
        activeLibFile?.let { result[it.name] = it }
        componentDir.listFiles()?.forEach { file ->
            if (file.isFile && (isLibraryFileName(file.name) || file.name.endsWith(".tmp"))) {
                result[file.name] = file
            }
        }
        return result.values.toList()
    }

    private fun isLibraryFileName(name: String): Boolean {
        val isMdc = name.startsWith("mdc-") || name.startsWith("libmdc-")
        return isMdc && (name.endsWith(".dll") || name.endsWith(".so") || name.endsWith(".dylib"))
    }

    private fun readPendingDelete(): Set<String> =
        runCatching {
            pendingDeleteFile.takeIf { it.isFile }
                ?.readLines()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && '/' !in it && '\\' !in it }
                ?.toSet()
        }.getOrNull().orEmpty()

    private fun writePendingDelete(names: Set<String>) {
        if (names.isEmpty()) {
            deleteOrIgnore(pendingDeleteFile)
            return
        }
        runCatching {
            if (!componentDir.exists()) componentDir.mkdirs()
            pendingDeleteFile.writeText(names.joinToString("\n"))
        }
    }

    private fun removeFromPendingDelete(name: String) {
        val current = readPendingDelete()
        if (name in current) {
            writePendingDelete(current - name)
        }
    }

    private fun deleteOrQueue(file: File) {
        if (file.exists() && !safeDelete(file)) {
            writePendingDelete(readPendingDelete() + file.name)
        }
    }

    private fun deleteOrIgnore(file: File) {
        if (file.exists()) safeDelete(file)
    }

    private fun safeDelete(file: File): Boolean =
        runCatching { fileDeleter(file) }.getOrDefault(false)

    private fun fetchAndResolveManifest(): ComponentCatalogResult {
        val strings = AppI18n.current.desktop
        val key = platformKey ?: return ComponentCatalogResult.Failure(strings.encryptedAudioUnsupportedPlatform)
        if (!isValidHttpsUrl(catalogUrl)) {
            return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogHttpsRequired)
        }
        val text = try {
            val request = Request.Builder().url(catalogUrl).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogHttpFailed(response.code))
                }
                if (!response.request.url.isHttps) {
                    return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogRedirectNotHttps)
                }
                val body = response.body ?: return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogEmpty)
                val declared = body.contentLength()
                if (declared > MAX_CATALOG_BYTES) {
                    return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogTooLarge)
                }
                val peeked = response.peekBody(MAX_CATALOG_BYTES + 1)
                if (peeked.contentLength() > MAX_CATALOG_BYTES) {
                    return ComponentCatalogResult.Failure(strings.encryptedAudioCatalogTooLarge)
                }
                peeked.string()
            }
        } catch (e: IOException) {
            AppLogger.w(TAG, "拉取组件目录失败: $catalogUrl", e)
            return ComponentCatalogResult.Failure(
                strings.encryptedAudioCatalogFetchFailed(e.message ?: strings.encryptedAudioNetworkError)
            )
        }
        return parseComponentCatalog(
            jsonText = text,
            requirement = ENCRYPTED_AUDIO_REQUIREMENT,
            platformKeys = listOf(key),
            appVersion = appVersionProvider()
        )
    }

    private suspend fun downloadToTemp(
        url: String,
        expectedBytes: Long,
        tempFile: File,
        onProgress: (Long) -> Unit
    ) {
        val strings = AppI18n.current.desktop
        if (!isValidHttpsUrl(url)) throw IOException(strings.encryptedAudioDownloadHttpsRequired)
        val request = try {
            Request.Builder().url(url).get().build()
        } catch (e: IllegalArgumentException) {
            throw IOException(strings.encryptedAudioDownloadUrlInvalid, e)
        }
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException(strings.encryptedAudioDownloadHttpFailed(response.code))
            if (!response.request.url.isHttps) throw IOException(strings.encryptedAudioDownloadRedirectNotHttps)
            val body = response.body ?: throw IOException(strings.encryptedAudioDownloadBodyEmpty)
            val declaredLength = body.contentLength()
            if (declaredLength > ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES ||
                (declaredLength > 0 && declaredLength != expectedBytes)
            ) {
                throw IOException(strings.encryptedAudioDownloadSizeInconsistent)
            }
            val input = body.byteStream()
            tempFile.outputStream().use { output ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > expectedBytes || total > ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES) {
                        throw IOException(strings.encryptedAudioDownloadExceededSize)
                    }
                    output.write(buffer, 0, read)
                    onProgress(total)
                }
            }
        }
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

fun formatEncryptedComponentSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

package com.lin0721.linmusic.core.player.component

import com.lin0721.linmusic.core.component.ComponentCatalogResult
import com.lin0721.linmusic.core.component.ComponentManifest
import com.lin0721.linmusic.core.component.ComponentRequirement
import com.lin0721.linmusic.core.component.isValidHttpsUrl
import com.lin0721.linmusic.core.component.parseComponentCatalog
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.plugin.PluginPackage
import com.lin0721.linmusic.core.plugin.comparePluginVersions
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

private const val VERSION_FILE_NAME = "version.txt"
private const val TEMP_VERSION_FILE_NAME = "version.txt.tmp"
private const val TEMP_ACTIVE_FILE_NAME = "active.txt.tmp"
private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
private const val DEFAULT_MAX_CATALOG_BYTES = 4L * 1024 * 1024

sealed interface NativeComponentState {
    data object NotInstalled : NativeComponentState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : NativeComponentState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    }
    data class Installed(val version: String, val sizeBytes: Long) : NativeComponentState
    data class RestartRequired(val version: String, val sizeBytes: Long) : NativeComponentState
    data class Failed(val reason: String) : NativeComponentState
}

data class NativeComponentCatalogInfo(
    val remoteVersion: String? = null,
    val remoteSizeBytes: Long? = null,
    val checking: Boolean = false,
    val error: String? = null
)

// 管理原生 .so 组件的目录拉取、校验下载、原子替换、只读标记、版本记录与删除
class NativeComponentInstaller(
    private val logTag: String,
    private val componentDir: File,
    private val libFileName: String,
    private val requirement: ComponentRequirement,
    private val catalogUrl: String,
    private val httpClient: OkHttpClient,
    private val supportedAbisProvider: () -> List<String>,
    private val appVersionProvider: () -> String?,
    private val maxCatalogBytes: Long = DEFAULT_MAX_CATALOG_BYTES,
    private val fileNameForVersion: (String) -> String = { libFileName },
    private val activeFileName: String? = null,
    private val isRestartRequired: () -> Boolean = { false },
    private val onInstalled: (File, ComponentManifest) -> Boolean = { _, _ -> false },
    private val onDeleted: () -> Unit = {}
) {
    private val activePointerFile: File? = activeFileName?.let { File(componentDir, it) }
    private val tempActivePointerFile = File(componentDir, TEMP_ACTIVE_FILE_NAME)
    private val versionFile = File(componentDir, VERSION_FILE_NAME)
    private val tempVersionFile = File(componentDir, TEMP_VERSION_FILE_NAME)
    private val operationMutex = Mutex()

    val soFile: File
        get() = resolveActiveSoFile()

    private val _state = MutableStateFlow(readInstalledState())
    val state: StateFlow<NativeComponentState> = _state.asStateFlow()

    private val _catalogInfo = MutableStateFlow(NativeComponentCatalogInfo())
    val catalogInfo: StateFlow<NativeComponentCatalogInfo> = _catalogInfo.asStateFlow()

    val isInstalled: Boolean
        get() = resolveActiveSoFile().let { it.isFile && it.length() > 0L }

    // 系统对加载可写 so 已告警，后续版本会直接拒绝加载
    fun markReadOnly() {
        val file = resolveActiveSoFile()
        if (file.isFile && file.canWrite() && !file.setReadOnly()) {
            AppLogger.w(logTag, "组件文件设为只读失败: ${file.absolutePath}")
        }
    }

    fun hasUpdate(
        currentState: NativeComponentState = _state.value,
        catalog: NativeComponentCatalogInfo = _catalogInfo.value
    ): Boolean {
        val installedVersion = when (currentState) {
            is NativeComponentState.Installed -> currentState.version
            is NativeComponentState.RestartRequired -> currentState.version
            else -> return false
        }
        val remote = catalog.remoteVersion ?: return false
        return comparePluginVersions(remote, installedVersion) > 0
    }

    fun restoreLocalStateIfIdle() {
        if (_state.value is NativeComponentState.Downloading) return
        _state.value = readInstalledState()
    }

    suspend fun refreshCatalog(): NativeComponentCatalogInfo = withContext(Dispatchers.IO) {
        _catalogInfo.value = _catalogInfo.value.copy(checking = true, error = null)
        when (val result = fetchAndResolveManifest()) {
            is ComponentCatalogResult.Success -> {
                val info = NativeComponentCatalogInfo(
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

    // 拉取目录、按 ABI 下载并校验 sha256 与大小，通过后原子落盘；失败保留已有组件并写明原因
    suspend fun installOrUpdate(): Boolean = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            val knownSize = _catalogInfo.value.remoteSizeBytes ?: 0L
            _state.value = NativeComponentState.Downloading(0L, knownSize)

            val manifest = when (val resolved = fetchAndResolveManifest()) {
                is ComponentCatalogResult.Success -> resolved.manifest
                is ComponentCatalogResult.Failure -> {
                    _state.value = NativeComponentState.Failed(resolved.reason)
                    return@withContext false
                }
            }

            _catalogInfo.value = NativeComponentCatalogInfo(
                remoteVersion = manifest.version,
                remoteSizeBytes = manifest.file.sizeBytes,
                checking = false,
                error = null
            )

            val playerCore = AppI18n.current.player.core
            if (!componentDir.exists() && !componentDir.mkdirs()) {
                _state.value = NativeComponentState.Failed(playerCore.ffmpegCreateDirFailed)
                return@withContext false
            }

            val targetFileName = fileNameForVersion(manifest.version)
            val targetSoFile = File(componentDir, targetFileName)
            val tempFile = File(componentDir, "$targetFileName.tmp")
            tempFile.delete()
            tempVersionFile.delete()
            tempActivePointerFile.delete()
            _state.value = NativeComponentState.Downloading(0L, manifest.file.sizeBytes)

            try {
                downloadToTemp(tempFile, manifest.file.url, manifest.file.sizeBytes) { downloaded ->
                    _state.value = NativeComponentState.Downloading(downloaded, manifest.file.sizeBytes)
                }
                val actualSize = tempFile.length()
                if (actualSize != manifest.file.sizeBytes) {
                    tempFile.delete()
                    _state.value = NativeComponentState.Failed(
                        playerCore.ffmpegSizeMismatch(manifest.file.sizeBytes, actualSize)
                    )
                    return@withContext false
                }
                val actualSha256 = PluginPackage.sha256(tempFile)
                if (actualSha256 != manifest.file.sha256) {
                    tempFile.delete()
                    _state.value = NativeComponentState.Failed(playerCore.ffmpegChecksumFailed)
                    return@withContext false
                }

                tempVersionFile.writeText(manifest.version)
                moveAtomically(tempFile, targetSoFile)
                if (targetSoFile.isFile && targetSoFile.canWrite() && !targetSoFile.setReadOnly()) {
                    AppLogger.w(logTag, "组件文件设为只读失败: ${targetSoFile.absolutePath}")
                }
                moveAtomically(tempVersionFile, versionFile)
                activePointerFile?.let { pointer ->
                    tempActivePointerFile.writeText(targetFileName)
                    moveAtomically(tempActivePointerFile, pointer)
                }
                val needsRestart = onInstalled(targetSoFile, manifest)
                val sizeBytes = targetSoFile.length()
                _state.value = if (needsRestart) {
                    NativeComponentState.RestartRequired(version = manifest.version, sizeBytes = sizeBytes)
                } else {
                    NativeComponentState.Installed(version = manifest.version, sizeBytes = sizeBytes)
                }
                AppLogger.i(
                    logTag,
                    "组件安装完成 id=${requirement.id} version=${manifest.version} abi=${manifest.file.abi} size=$sizeBytes restartRequired=$needsRestart"
                )
                true
            } catch (e: CancellationException) {
                tempFile.delete()
                tempVersionFile.delete()
                tempActivePointerFile.delete()
                _state.value = readInstalledState()
                throw e
            } catch (e: IOException) {
                tempFile.delete()
                tempVersionFile.delete()
                tempActivePointerFile.delete()
                val msg = e.message ?: playerCore.ffmpegNetworkError
                AppLogger.w(logTag, "组件下载失败 id=${requirement.id}: $msg", e)
                _state.value = NativeComponentState.Failed(playerCore.ffmpegDownloadFailed(msg))
                false
            } catch (e: Exception) {
                tempFile.delete()
                tempVersionFile.delete()
                tempActivePointerFile.delete()
                val msg = e.message ?: playerCore.ffmpegWriteFileFailed
                AppLogger.e(logTag, "组件安装异常 id=${requirement.id}: $msg", e)
                _state.value = NativeComponentState.Failed(playerCore.ffmpegInstallFailed(msg))
                false
            }
        }
    }

    suspend fun deleteComponent() = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            tempVersionFile.delete()
            tempActivePointerFile.delete()
            File(componentDir, "$libFileName.tmp").delete()
            resolveActiveSoFile().delete()
            File(componentDir, libFileName).delete()
            versionFile.delete()
            activePointerFile?.delete()
            cleanupStaleFiles(emptySet())
            onDeleted()
            _state.value = NativeComponentState.NotInstalled
            AppLogger.i(logTag, "组件已删除 id=${requirement.id}")
        }
    }

    // 清理不再使用的旧版本 .so 与临时文件
    fun cleanupStaleFiles(keepFileNames: Set<String>) {
        if (!componentDir.isDirectory) return
        val basePrefix = libFileName.removeSuffix(".so")
        componentDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            val isManagedLib = name == libFileName ||
                (name.startsWith("$basePrefix-") && (name.endsWith(".so") || name.endsWith(".so.tmp"))) ||
                name == "$libFileName.tmp"
            if (isManagedLib && name !in keepFileNames) {
                if (!file.delete()) {
                    AppLogger.w(logTag, "清理旧组件文件失败: ${file.absolutePath}")
                }
            }
        }
    }

    private fun resolveActiveSoFile(): File {
        val pointerName = runCatching { activePointerFile?.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && !it.contains('/') && !it.contains('\\') }
        if (pointerName != null) {
            return File(componentDir, pointerName)
        }
        return File(componentDir, libFileName)
    }

    private fun readInstalledState(): NativeComponentState {
        val file = resolveActiveSoFile()
        if (!file.isFile || file.length() <= 0L) return NativeComponentState.NotInstalled
        val version = runCatching { versionFile.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: AppI18n.current.player.core.ffmpegInstalledFallback
        return if (isRestartRequired()) {
            NativeComponentState.RestartRequired(version = version, sizeBytes = file.length())
        } else {
            NativeComponentState.Installed(version = version, sizeBytes = file.length())
        }
    }

    private fun fetchAndResolveManifest(): ComponentCatalogResult {
        if (!isValidHttpsUrl(catalogUrl)) {
            return ComponentCatalogResult.Failure("组件目录地址必须使用 https")
        }
        val text = try {
            val request = Request.Builder().url(catalogUrl).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return ComponentCatalogResult.Failure("拉取组件目录失败：HTTP ${response.code}")
                }
                if (!response.request.url.isHttps) {
                    return ComponentCatalogResult.Failure("组件目录被重定向到非 https 地址")
                }
                val body = response.body ?: return ComponentCatalogResult.Failure("组件目录响应为空")
                val declared = body.contentLength()
                if (declared > maxCatalogBytes) {
                    return ComponentCatalogResult.Failure("组件目录大小超出限制")
                }
                val peeked = response.peekBody(maxCatalogBytes + 1)
                if (peeked.contentLength() > maxCatalogBytes) {
                    return ComponentCatalogResult.Failure("组件目录大小超出限制")
                }
                peeked.string()
            }
        } catch (e: IOException) {
            AppLogger.w(logTag, "拉取组件目录失败: $catalogUrl", e)
            return ComponentCatalogResult.Failure("拉取组件目录失败：${e.message ?: "网络错误"}")
        }
        return parseComponentCatalog(
            jsonText = text,
            requirement = requirement,
            platformKeys = supportedAbisProvider(),
            appVersion = appVersionProvider()
        )
    }

    private suspend fun downloadToTemp(
        tempFile: File,
        url: String,
        expectedBytes: Long,
        onProgress: (Long) -> Unit
    ) {
        val request = try {
            Request.Builder().url(url).get().build()
        } catch (e: IllegalArgumentException) {
            throw IOException("组件下载地址无效", e)
        }
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("服务器返回 HTTP ${response.code}")
            if (!response.request.url.isHttps) throw IOException("下载地址被重定向到非 https")
            val body = response.body ?: throw IOException("响应体为空")
            val declaredLength = body.contentLength()
            if (declaredLength > requirement.maxBytes || (declaredLength > 0 && declaredLength != expectedBytes)) {
                throw IOException("响应大小与目录声明不一致")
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
                    if (total > expectedBytes || total > requirement.maxBytes) {
                        throw IOException("下载内容超过目录声明的大小")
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

fun formatComponentSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

package com.lin0721.linmusic.core.player.decrypt

import android.content.Context
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_REQUIREMENT
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.player.component.NativeComponentCatalogInfo
import com.lin0721.linmusic.core.player.component.NativeComponentInstaller
import com.lin0721.linmusic.core.player.component.NativeComponentState
import com.lin0721.linmusic.core.player.component.nativeComponentRoot
import com.lin0721.linmusic.core.player.component.processSupportedAbis
import com.lin0721.linmusic.core.plugin.DEFAULT_PLUGIN_CATALOG_URL
import com.lin0721.linmusic.core.plugin.PluginHostInfo
import com.lin0721.linmusic.core.source.SourceHttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "DecryptComponentManager"
private const val LIB_FILE_NAME = "libmdc.so"
private const val ACTIVE_FILE_NAME = "active.txt"
private val UNSAFE_VERSION_CHARS = Regex("[^A-Za-z0-9._-]")

typealias DecryptComponentState = NativeComponentState
typealias DecryptCatalogInfo = NativeComponentCatalogInfo

internal fun versionedDecryptLibraryName(version: String): String {
    val safe = version.trim().replace(UNSAFE_VERSION_CHARS, "_").trim('.').ifEmpty { "unknown" }
    return "libmdc-$safe.so"
}

// 管理加密音频解密组件（libmdc-<version>.so）的目录拉取、校验下载、动态加载与旧版本清理
class DecryptComponentManager(
    context: Context,
    componentDir: File = defaultComponentDir(context),
    catalogUrl: String = DEFAULT_PLUGIN_CATALOG_URL,
    httpClient: OkHttpClient = defaultHttpClient(),
    supportedAbisProvider: () -> List<String> = ::processSupportedAbis,
    appVersionProvider: () -> String? = { PluginHostInfo.appVersion },
    private val libraryLoader: (String) -> Boolean = NativeDecryptBridge::loadLibrary,
    private val loadErrorProvider: () -> String? = { NativeDecryptBridge.loadError },
    private val loadedPathProvider: () -> String? = { NativeDecryptBridge.loadedPath }
) {
    companion object {
        fun defaultComponentDir(context: Context): File =
            File(nativeComponentRoot(context), ENCRYPTED_AUDIO_COMPONENT_ID)

        private fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
    }

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _restartRequired = MutableStateFlow(false)
    val restartRequired: StateFlow<Boolean> = _restartRequired.asStateFlow()

    private val _loadFailureReason = MutableStateFlow<String?>(null)
    val loadFailureReason: StateFlow<String?> = _loadFailureReason.asStateFlow()

    private val installer = NativeComponentInstaller(
        logTag = TAG,
        componentDir = componentDir,
        libFileName = LIB_FILE_NAME,
        requirement = ENCRYPTED_AUDIO_REQUIREMENT,
        catalogUrl = catalogUrl,
        httpClient = httpClient,
        supportedAbisProvider = supportedAbisProvider,
        appVersionProvider = appVersionProvider,
        fileNameForVersion = ::versionedDecryptLibraryName,
        activeFileName = ACTIVE_FILE_NAME,
        isRestartRequired = { _restartRequired.value },
        onInstalled = { file, _ -> handleInstalled(file) },
        onDeleted = {
            _isLoaded.value = false
            _restartRequired.value = false
            _loadFailureReason.value = null
        }
    )

    val state: StateFlow<DecryptComponentState> = installer.state
    val catalogInfo: StateFlow<DecryptCatalogInfo> = installer.catalogInfo

    val isInstalled: Boolean
        get() = installer.isInstalled

    val isUsable: Boolean
        get() = isInstalled && _isLoaded.value

    init {
        val activeFile = installer.soFile
        val keepNames = buildSet {
            if (activeFile.isFile) add(activeFile.name)
            loadedPathProvider()?.let { add(File(it).name) }
        }
        installer.cleanupStaleFiles(keepNames)
        installer.markReadOnly()
        if (isInstalled) {
            tryLoadLibrary(activeFile)
        }
    }

    private fun handleInstalled(file: File): Boolean {
        val existingLoadedPath = loadedPathProvider()
        // 同进程内已有其他 .so 绑定到 NativeDecryptBridge，需重启后加载新文件
        if (existingLoadedPath != null && existingLoadedPath != file.absolutePath) {
            _restartRequired.value = true
            _loadFailureReason.value = null
            AppLogger.i(TAG, "已安装新版本组件 ${file.name}，重启应用后生效")
            return true
        }
        _restartRequired.value = false
        tryLoadLibrary(file)
        return false
    }

    private fun tryLoadLibrary(file: File): Boolean {
        val loaded = libraryLoader(file.absolutePath)
        _isLoaded.value = loaded
        if (loaded) {
            _loadFailureReason.value = null
        } else {
            val reason = loadErrorProvider() ?: "组件加载失败"
            _loadFailureReason.value = reason
            AppLogger.w(TAG, "加密音频解密组件不可用: $reason")
        }
        return loaded
    }

    fun hasUpdate(
        currentState: DecryptComponentState = state.value,
        catalog: DecryptCatalogInfo = catalogInfo.value
    ): Boolean = installer.hasUpdate(currentState, catalog)

    fun restoreLocalStateIfIdle() = installer.restoreLocalStateIfIdle()

    suspend fun refreshCatalog(): DecryptCatalogInfo = installer.refreshCatalog()

    suspend fun installOrUpdate(): Boolean = installer.installOrUpdate()

    suspend fun deleteComponent() = installer.deleteComponent()
}

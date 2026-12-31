package com.lin0721.linmusic.core.player.ffmpeg

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import com.lin0721.linmusic.core.player.component.NativeComponentCatalogInfo
import com.lin0721.linmusic.core.player.component.NativeComponentInstaller
import com.lin0721.linmusic.core.player.component.NativeComponentState
import com.lin0721.linmusic.core.player.component.nativeComponentRoot
import com.lin0721.linmusic.core.player.component.processSupportedAbis
import com.lin0721.linmusic.core.plugin.DEFAULT_PLUGIN_CATALOG_URL
import com.lin0721.linmusic.core.plugin.PluginHostInfo
import com.lin0721.linmusic.core.source.SourceHttpClient
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "FfmpegComponentManager"
private const val LIB_FILE_NAME = "libffmpegJNI.so"

typealias FfmpegComponentState = NativeComponentState
typealias FfmpegCatalogInfo = NativeComponentCatalogInfo

// 管理 ffmpeg 解码组件（libffmpegJNI.so）的目录拉取、校验下载、版本记录与本地清理
@OptIn(UnstableApi::class)
class FfmpegComponentManager(
    context: Context,
    componentDir: File = defaultComponentDir(context),
    catalogUrl: String = DEFAULT_PLUGIN_CATALOG_URL,
    httpClient: OkHttpClient = defaultHttpClient(),
    supportedAbisProvider: () -> List<String> = ::processSupportedAbis,
    appVersionProvider: () -> String? = { PluginHostInfo.appVersion }
) {
    companion object {
        fun defaultComponentDir(context: Context): File =
            File(nativeComponentRoot(context), "ffmpeg")

        fun defaultLibraryFile(context: Context): File =
            File(defaultComponentDir(context), LIB_FILE_NAME)

        internal fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
    }

    private val installer = NativeComponentInstaller(
        logTag = TAG,
        componentDir = componentDir,
        libFileName = LIB_FILE_NAME,
        requirement = FFMPEG_REQUIREMENT,
        catalogUrl = catalogUrl,
        httpClient = httpClient,
        supportedAbisProvider = supportedAbisProvider,
        appVersionProvider = appVersionProvider,
        maxCatalogBytes = FFMPEG_MAX_CATALOG_BYTES,
        onInstalled = { file, _ ->
            FfmpegLibrary.setLibraryPath(file.absolutePath)
            false
        }
    )

    val state: StateFlow<FfmpegComponentState> = installer.state
    val catalogInfo: StateFlow<FfmpegCatalogInfo> = installer.catalogInfo

    val isInstalled: Boolean
        get() = installer.isInstalled

    init {
        installer.markReadOnly()
        FfmpegLibrary.setLibraryPath(installer.soFile.absolutePath)
    }

    fun hasUpdate(
        currentState: FfmpegComponentState = state.value,
        catalog: FfmpegCatalogInfo = catalogInfo.value
    ): Boolean = installer.hasUpdate(currentState, catalog)

    fun restoreLocalStateIfIdle() = installer.restoreLocalStateIfIdle()

    suspend fun refreshCatalog(): FfmpegCatalogInfo = installer.refreshCatalog()

    suspend fun installOrUpdate(): Boolean = installer.installOrUpdate()

    suspend fun deleteComponent() = installer.deleteComponent()
}

fun formatComponentSize(bytes: Long): String =
    com.lin0721.linmusic.core.player.component.formatComponentSize(bytes)

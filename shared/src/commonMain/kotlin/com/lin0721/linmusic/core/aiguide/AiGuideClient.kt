package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

@Serializable
private data class ChatCompletionsRequest(
    val model: String,
    val messages: List<AiGuideMessage>,
    val stream: Boolean,
    val tools: JsonArray? = null,
    val thinking: JsonObject? = null,
    @SerialName("enable_search")
    val enableSearch: Boolean? = null,
    @SerialName("search_options")
    val searchOptions: JsonObject? = null
)

@Serializable
private data class SearchProRequest(
    @SerialName("text_query")
    val textQuery: String,
    val limit: Int,
    @SerialName("timeout_seconds")
    val timeoutSeconds: Int
)

@Serializable
private data class SearchProResponse(
    @SerialName("search_results")
    val searchResults: List<SearchProResult>? = null
)

@Serializable
private data class SearchProResult(
    val title: String? = null,
    val snippet: String? = null,
    val chunks: List<SearchProChunk>? = null
)

@Serializable
private data class SearchProChunk(
    val text: String? = null
)

@Serializable
private data class ModelsResponse(
    // 不设默认值：缺少 data 说明不是模型列表，需按解析失败尝试备选地址
    val data: List<ModelItem>
)

@Serializable
private data class ModelItem(
    val id: String = ""
)

data class AiGuideModelList(
    val models: List<String>,
    val baseUrl: String
)

private sealed interface ModelsFetchOutcome {
    data class Success(val models: List<String>) : ModelsFetchOutcome
    data class Failure(val error: AiGuideError, val retryable: Boolean) : ModelsFetchOutcome
}

@Serializable
private data class ChatCompletionChunk(
    val choices: List<ChunkChoice> = emptyList(),
    val error: JsonElement? = null
)

@Serializable
private data class ChunkChoice(
    val delta: ChunkDelta? = null
)

@Serializable
private data class ChunkDelta(
    val content: String? = null
)

internal sealed interface SseEvent {
    data class Content(val delta: String) : SseEvent
    data object Done : SseEvent
    data object Failure : SseEvent
}

class AiGuideClient(
    baseClient: OkHttpClient = OkHttpClient()
) {
    // 独立客户端并清空所有拦截器，确保 Authorization 头与 API Key 绝不进入任何日志
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .apply {
            interceptors().clear()
            networkInterceptors().clear()
        }
        .build()

    // 联网回答首字慢
    private val webSearchClient: OkHttpClient = client.newBuilder()
        .readTimeout(WEB_SEARCH_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    // 错误须在切线程前转为普通值，否则会先取消下游作用域，收集端的 catch 可能拦不住
    fun stream(config: AiGuideConfig, messages: List<AiGuideMessage>): Flow<Result<String>> = flow {
        if (!config.isConfigured) throw AiGuideError.NotConfigured
        val endpoint = config.endpointUrl() ?: throw AiGuideError.NotFound
        val webSearch = config.isWebSearchActive
        val plain = ChatCompletionsRequest(model = config.model.trim(), messages = messages, stream = true)
        val payload = if (webSearch) plain.withWebSearch(config.provider) else plain
        val request = buildRequest(endpoint, config.apiKey.trim(), json.encodeToString(payload), acceptSse = true)
        try {
            val httpClient = if (webSearch) webSearchClient else client
            httpClient.newCall(request).executeCancellable { response ->
                if (!response.isSuccessful) {
                    // 不带联网参数重发会重复计费
                    if (response.code == 400 && payload != plain) throw AiGuideError.WebSearchUnsupported
                    throw mapHttpError(response.code)
                }
                val source = response.body?.source() ?: throw AiGuideError.Parse
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    when (val event = parseSseLine(line)) {
                        is SseEvent.Done -> break
                        is SseEvent.Content -> emit(event.delta)
                        is SseEvent.Failure -> throw AiGuideError.Incomplete
                        null -> Unit
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiGuideError) {
            throw e
        } catch (e: Exception) {
            throw AiGuideError.Network(e)
        }
    }.map { Result.success(it) }
        .catch { emit(Result.failure(it)) }
        .flowOn(Dispatchers.IO)

    // Kimi 没有内置联网参数，先单独搜索；失败返回空列表，由调用方退回不联网生成
    suspend fun searchKimi(config: AiGuideConfig, query: String): List<String> = withContext(Dispatchers.IO) {
        val endpoint = resolveAiGuideEndpoint(config.baseUrl, "/tools/search_pro") ?: return@withContext emptyList()
        val body = json.encodeToString(
            SearchProRequest(textQuery = query, limit = SEARCH_LIMIT, timeoutSeconds = SEARCH_TIMEOUT_SECONDS)
        )
        val request = buildRequest(endpoint, config.apiKey.trim(), body, acceptSse = false)
        val searchClient = webSearchClient.newBuilder()
            .callTimeout(SEARCH_TIMEOUT_SECONDS + 10L, TimeUnit.SECONDS)
            .build()
        try {
            searchClient.newCall(request).executeCancellable { response ->
                val raw = response.body?.string()
                if (!response.isSuccessful || raw == null) {
                    AppLogger.w(TAG, "联网搜索失败 code=${response.code}")
                    emptyList()
                } else {
                    json.decodeFromString<SearchProResponse>(raw).searchResults.orEmpty().mapNotNull { it.summary() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ensureActive()
            AppLogger.w(TAG, "联网搜索失败", e)
            emptyList()
        }
    }

    private fun SearchProResult.summary(): String? {
        val content = chunks.orEmpty().mapNotNull { it.text?.takeIf(String::isNotBlank) }
            .joinToString(" ")
            .ifBlank { snippet.orEmpty() }
        if (content.isBlank()) return null
        return listOfNotNull(title?.takeIf { it.isNotBlank() }, content).joinToString("：")
    }

    private fun ChatCompletionsRequest.withWebSearch(provider: AiGuideProvider): ChatCompletionsRequest =
        when (provider) {
            AiGuideProvider.DEEPSEEK -> copy(
                tools = buildJsonArray { add(buildJsonObject { put("type", "deepseek_web_search") }) },
                // 默认开启的思考会把联网变成多步深度搜索
                thinking = buildJsonObject { put("type", "disabled") }
            )
            AiGuideProvider.QWEN -> copy(
                enableSearch = true,
                searchOptions = buildJsonObject {
                    put("search_strategy", "turbo")
                    put("forced_search", true)
                }
            )
            AiGuideProvider.ZHIPU -> copy(
                tools = buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "web_search")
                            putJsonObject("web_search") {
                                put("enable", true)
                                put("search_engine", "search_std")
                                put("search_result", false)
                                put("count", SEARCH_LIMIT)
                                put("content_size", "medium")
                            }
                        }
                    )
                }
            )
            else -> this
        }

    // 新版 OpenAI 模型会拒绝 max_tokens；改用 stream=true，收到 2xx 响应头即视为连通并立即取消
    suspend fun testConnection(config: AiGuideConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext Result.failure(AiGuideError.NotConfigured)
        val endpoint = config.endpointUrl() ?: return@withContext Result.failure(AiGuideError.NotFound)
        val body = json.encodeToString(
            ChatCompletionsRequest(
                model = config.model.trim(),
                messages = listOf(AiGuideMessage(role = "user", content = "hi")),
                stream = true
            )
        )
        val request = buildRequest(endpoint, config.apiKey.trim(), body, acceptSse = true)
        val call = client.newCall(request)
        try {
            call.executeCancellable { response ->
                if (!response.isSuccessful) {
                    Result.failure(mapHttpError(response.code))
                } else {
                    call.cancel()
                    Result.success(Unit)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(AiGuideError.Network(e))
        }
    }

    suspend fun listModels(baseUrl: String, apiKey: String): Result<AiGuideModelList> = withContext(Dispatchers.IO) {
        val primaryBase = normalizeAiGuideBaseUrl(baseUrl)
        if (resolveAiGuideEndpoint(primaryBase, "/models") == null) {
            return@withContext Result.failure(AiGuideError.NotFound)
        }
        val trimmedKey = apiKey.trim()
        when (val first = fetchModelsOnce(primaryBase, trimmedKey)) {
            is ModelsFetchOutcome.Success -> Result.success(AiGuideModelList(first.models, primaryBase))
            is ModelsFetchOutcome.Failure -> {
                if (!first.retryable) return@withContext Result.failure(first.error)
                val fallbackBase = alternateModelsBaseUrl(primaryBase)
                    ?: return@withContext Result.failure(first.error)
                when (val second = fetchModelsOnce(fallbackBase, trimmedKey)) {
                    is ModelsFetchOutcome.Success -> Result.success(AiGuideModelList(second.models, fallbackBase))
                    is ModelsFetchOutcome.Failure -> Result.failure(first.error)
                }
            }
        }
    }

    private suspend fun fetchModelsOnce(baseUrl: String, apiKey: String): ModelsFetchOutcome {
        val endpoint = resolveAiGuideEndpoint(baseUrl, "/models")
            ?: return ModelsFetchOutcome.Failure(AiGuideError.NotFound, retryable = false)
        val request = Request.Builder()
            .url(endpoint)
            .bearerAuth(apiKey)
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            client.newCall(request).executeCancellable { response ->
                if (!response.isSuccessful) {
                    val error = mapHttpError(response.code)
                    return@executeCancellable ModelsFetchOutcome.Failure(
                        error = error,
                        retryable = response.code == 404
                    )
                }
                val raw = response.body?.string()
                    ?: return@executeCancellable ModelsFetchOutcome.Failure(AiGuideError.Parse, retryable = true)
                val parsed = try {
                    json.decodeFromString<ModelsResponse>(raw)
                } catch (_: Exception) {
                    return@executeCancellable ModelsFetchOutcome.Failure(AiGuideError.Parse, retryable = true)
                }
                val models = parsed.data
                    .map { it.id.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                if (models.isEmpty()) {
                    // 合法 JSON 但为空列表不触发备选地址重试
                    ModelsFetchOutcome.Failure(AiGuideError.Parse, retryable = false)
                } else {
                    ModelsFetchOutcome.Success(filterChatModels(models))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ModelsFetchOutcome.Failure(AiGuideError.Network(e), retryable = false)
        }
    }

    // 阻塞读期间协程被取消时立即 cancel Call，否则卡住的流要等读超时才释放
    private suspend inline fun <T> Call.executeCancellable(
        crossinline block: suspend (Response) -> T
    ): T = coroutineScope {
        val call = this@executeCancellable
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { block(it) }
        } finally {
            canceller.cancel()
        }
    }

    private fun Request.Builder.bearerAuth(apiKey: String): Request.Builder =
        if (apiKey.isEmpty()) this else header("Authorization", "Bearer $apiKey")

    private fun buildRequest(
        endpoint: String,
        apiKey: String,
        body: String,
        acceptSse: Boolean
    ): Request = Request.Builder()
        .url(endpoint)
        .bearerAuth(apiKey)
        .header("Accept", if (acceptSse) "text/event-stream" else "application/json")
        .post(body.toRequestBody(JSON_MEDIA_TYPE))
        .build()

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val TAG = "AiGuideClient"
        private const val WEB_SEARCH_READ_TIMEOUT_SECONDS = 180L
        private const val SEARCH_TIMEOUT_SECONDS = 30
        private const val SEARCH_LIMIT = 5
        private val NON_CHAT_MODEL_REGEX = Regex(
            "(?:^|[/_.-])(?:stable-diffusion|text-to-image|text-to-video|image|video|embeddings?|rerank(?:er)?|tts|asr|whisper|sdxl|flux)(?:$|[/_.-])",
            RegexOption.IGNORE_CASE
        )

        internal fun filterChatModels(models: List<String>): List<String> {
            val filtered = models.filterNot { NON_CHAT_MODEL_REGEX.containsMatchIn(it) }
            return filtered.ifEmpty { models }
        }

        // 在去掉/追加 /v1 之间切换，仅改动路径且保证与原地址同源
        internal fun alternateModelsBaseUrl(primaryBase: String): String? {
            val primaryUrl = primaryBase.toHttpUrlOrNull() ?: return null
            val candidate = if (primaryBase.endsWith("/v1", ignoreCase = true)) {
                primaryBase.dropLast(3).trimEnd('/')
            } else {
                "$primaryBase/v1"
            }
            if (candidate.isEmpty()) return null
            val candidateUrl = candidate.toHttpUrlOrNull() ?: return null
            val sameOrigin = candidateUrl.scheme == primaryUrl.scheme &&
                candidateUrl.host == primaryUrl.host &&
                candidateUrl.port == primaryUrl.port
            return candidate.takeIf { sameOrigin }
        }

        internal fun mapHttpError(code: Int): AiGuideError = when (code) {
            401, 403 -> AiGuideError.InvalidKey
            404 -> AiGuideError.NotFound
            429 -> AiGuideError.RateLimited
            else -> AiGuideError.Server(code)
        }

        internal fun parseSseLine(line: String): SseEvent? {
            if (!line.startsWith("data:")) return null
            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty()) return null
            if (payload == "[DONE]") return SseEvent.Done
            val chunk = try {
                json.decodeFromString<ChatCompletionChunk>(payload)
            } catch (_: Exception) {
                return null
            }
            if (chunk.error != null && chunk.error !is JsonNull) return SseEvent.Failure
            val content = chunk.choices.firstOrNull()?.delta?.content
            return if (!content.isNullOrEmpty()) SseEvent.Content(content) else null
        }
    }
}

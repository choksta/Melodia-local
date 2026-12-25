package com.lin0721.linmusic.core.aiguide

enum class AiGuideProvider(val id: String, val baseUrl: String) {
    DEEPSEEK("deepseek", "https://api.deepseek.com"),
    QWEN("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
    KIMI("kimi", "https://api.moonshot.cn/v1"),
    ZHIPU("zhipu", "https://open.bigmodel.cn/api/paas/v4"),
    SILICONFLOW("siliconflow", "https://api.siliconflow.cn/v1"),
    OPENAI("openai", "https://api.openai.com/v1"),
    CUSTOM("custom", "");

    // Ollama 等本地服务没有 Key
    val requiresApiKey: Boolean
        get() = this != CUSTOM

    companion object {
        fun fromId(id: String?): AiGuideProvider? =
            entries.firstOrNull { it.id == id }

        fun fromBaseUrl(url: String): AiGuideProvider {
            val normalized = normalizeAiGuideBaseUrl(url)
            if (normalized.isEmpty()) return CUSTOM
            if (normalized.equals("https://api.deepseek.com/v1", ignoreCase = true)) {
                return DEEPSEEK
            }
            return entries.firstOrNull {
                it != CUSTOM && it.baseUrl.equals(normalized, ignoreCase = true)
            } ?: CUSTOM
        }
    }
}

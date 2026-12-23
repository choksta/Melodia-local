package com.lin0721.linmusic.core.aiguide

const val DEEPSEEK_WEB_SEARCH_MODEL = "deepseek-flash"

enum class AiGuideWebSearchSupport {
    SUPPORTED,
    UNSUPPORTED_PROVIDER,
    UNSUPPORTED_MODEL
}

fun aiGuideWebSearchSupport(provider: AiGuideProvider, model: String): AiGuideWebSearchSupport = when (provider) {
    AiGuideProvider.DEEPSEEK -> if (model.trim() == DEEPSEEK_WEB_SEARCH_MODEL) {
        AiGuideWebSearchSupport.SUPPORTED
    } else {
        AiGuideWebSearchSupport.UNSUPPORTED_MODEL
    }
    AiGuideProvider.QWEN, AiGuideProvider.ZHIPU, AiGuideProvider.KIMI -> AiGuideWebSearchSupport.SUPPORTED
    AiGuideProvider.SILICONFLOW, AiGuideProvider.OPENAI, AiGuideProvider.CUSTOM ->
        AiGuideWebSearchSupport.UNSUPPORTED_PROVIDER
}

// 开关值原样保留，是否联网按当前服务商与模型判断
val AiGuideConfig.isWebSearchActive: Boolean
    get() = webSearch && aiGuideWebSearchSupport(provider, model) == AiGuideWebSearchSupport.SUPPORTED

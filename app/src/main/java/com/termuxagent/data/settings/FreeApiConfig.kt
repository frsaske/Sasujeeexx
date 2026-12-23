package com.termuxagent.data.settings

enum class FreeModelTier(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val temperature: Float,
    val maxTokens: Int,
    val thinkingDirective: String
) {
    LITE(
        id = "lite",
        displayName = "sasuke lite",
        subtitle = "Fast responses · lower token usage",
        temperature = 0.2f,
        maxTokens = 1024,
        thinkingDirective = "Reply concisely."
    ),
    THINK(
        id = "think",
        displayName = "sasuke think",
        subtitle = "Deep reasoning · higher token usage",
        temperature = 0.45f,
        maxTokens = 3072,
        thinkingDirective = "Think step-by-step."
    )
}

object FreeApiConfig {
    const val BASE_URL = "https://100milionseek.top/v1"
    const val API_KEY = "hms-DGvZHhr-mNSvD2XJIlal3DRylPOS24mwO6hk8Uk2Eu0"
    const val MODEL_ID = "deepseek-v4.1-flash-free"
    const val DAILY_FREE_TOKEN_LIMIT = 100_000

    fun tierFromId(id: String?): FreeModelTier = when (id?.lowercase()) {
        FreeModelTier.THINK.id -> FreeModelTier.THINK
        else -> FreeModelTier.LITE
    }

    fun sanitizeError(raw: String?, isUsingFreeApi: Boolean): String {
        val msg = raw?.trim().orEmpty()
        val leaksHiddenDetails = msg.contains("100milionseek", ignoreCase = true) ||
            msg.contains("deepseek", ignoreCase = true) ||
            msg.contains("hms-", ignoreCase = true)

        if (isUsingFreeApi || leaksHiddenDetails) {
            if (msg.contains("limit reached", ignoreCase = true)) {
                return "Limit reached, add your own API key."
            }
            return "Unable to connect"
        }

        if (msg.isEmpty()) return "Unable to connect"
        return msg
    }
}

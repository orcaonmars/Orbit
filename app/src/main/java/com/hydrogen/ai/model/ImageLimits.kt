package com.hydrogen.ai.model

/**
 * How many images one request may carry. Each provider documents its own cap, and going over it fails the whole
 * request, so Pagoda sends at most this many and combines any extra photos into numbered grid images.
 */
object ImageLimits {

    /** The saved setting for "use the provider's own limit". */
    const val AUTOMATIC = 0

    /** The highest number the setting accepts. */
    const val MAX_SETTING = 100

    /**
     * The documented (or a safe) image count for the current service and model.
     *
     * Large providers document far more than 20 (Anthropic 100 or 600, OpenAI 1,500, Gemini 3,600), but every photo
     * also costs about 1,500 to 2,500 tokens and up to 2 MB of request once encoded, so the count that is actually
     * safe follows the chat's context budget: 20 at the default 120,000 tokens, more for long-context models, and
     * never more than the request-size limit allows. Gemini stays at 20 because inline images share one 20 MB
     * request. Sources, checked December 2026: platform.claude.com/docs/en/build-with-claude/vision,
     * developers.openai.com/api/docs/guides/images-vision, ai.google.dev/gemini-api/docs/image-understanding,
     * docs.mistral.ai/inference/conversations/vision, console.groq.com/docs/vision.
     */
    fun providerCap(config: RelayConfig): Int {
        if (config.route == ProviderRoute.LOCAL_OFFLINE || config.route == ProviderRoute.PC_MODEL) return 0
        if (config.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) return LARGE
        val host = hostOf(config.effectiveBaseUrl)
        if (config.route == ProviderRoute.ANTHROPIC_MESSAGES) {
            return if (host.isEmpty() || host == "anthropic.com" || host.endsWith(".anthropic.com")) {
                scaled(config, ANTHROPIC_SAFE_MAX)
            } else {
                HydrogenDefaults.DEFAULT_MAX_IMAGES_PER_REQUEST
            }
        }
        return when {
            host.isOn("openai.com") -> scaled(config, OPENAI_SAFE_MAX)
            host.isOn("anthropic.com") -> scaled(config, ANTHROPIC_SAFE_MAX)
            host.isOn("googleapis.com") -> LARGE
            // Mistral documents 8 images per request for its vision models.
            host.isOn("mistral.ai") -> 8
            host.isOn("groq.com") -> groqCap(config.modelId.trim().lowercase())
            host.isOn("openrouter.ai") -> openRouterCap(config.modelId.trim().lowercase())
            else -> HydrogenDefaults.DEFAULT_MAX_IMAGES_PER_REQUEST
        }
    }

    /**
     * Groq documents a cap per vision model: 5 for its Llama 4 and Muse Spark models, 3 for Qwen. An unknown model
     * gets the smaller number, because going over fails the whole request.
     */
    private fun groqCap(model: String): Int = when {
        model.contains("llama-4") || model.contains("muse-spark") -> 5
        else -> 3
    }

    /** About half the context budget for photos, at roughly 3,000 tokens each, between 20 and [ceiling]. */
    private fun scaled(config: RelayConfig, ceiling: Int): Int =
        (config.maxContextTokensBudget / TOKENS_BUDGET_PER_IMAGE).coerceIn(LARGE, ceiling)

    /**
     * About how many input tokens one sent photo costs on this service. Pagoda sends every photo, and every grid, at
     * no more than [ImageSheetPlanner.MAX_EDGE_PX] on its longest side, so the figures are for a 4:3 photo of that
     * size (1568 by 1176), from each provider's documented formula, checked December 2026:
     * - Anthropic: one token per 28 by 28 pixel patch, 2,352 on Claude 4.7 and later (older models stop at 1,568).
     * - OpenAI: 32 by 32 pixel patches times the model's multiplier, about 2,200 on current models.
     * - Gemini: 258 tokens per 768 by 768 tile, 4 tiles, about 1,030.
     * - Mistral: width times height over 784 after scaling to 1540 pixels, about 2,270.
     * Anything else is counted like Anthropic, since most open vision models also use 28 pixel patches.
     */
    fun tokensPerPhoto(config: RelayConfig): Int {
        if (config.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) return GEMINI_TOKENS_PER_PHOTO
        if (config.route == ProviderRoute.ANTHROPIC_MESSAGES) return PATCH_TOKENS_PER_PHOTO
        val host = hostOf(config.effectiveBaseUrl)
        val model = config.modelId.trim().lowercase()
        return when {
            host.isOn("openai.com") -> OPENAI_TOKENS_PER_PHOTO
            host.isOn("googleapis.com") -> GEMINI_TOKENS_PER_PHOTO
            host.isOn("mistral.ai") -> MISTRAL_TOKENS_PER_PHOTO
            host.isOn("openrouter.ai") && model.startsWith("openai/") -> OPENAI_TOKENS_PER_PHOTO
            host.isOn("openrouter.ai") && model.startsWith("google/") -> GEMINI_TOKENS_PER_PHOTO
            host.isOn("openrouter.ai") && model.startsWith("mistralai/") -> MISTRAL_TOKENS_PER_PHOTO
            else -> PATCH_TOKENS_PER_PHOTO
        }
    }

    private const val PATCH_TOKENS_PER_PHOTO = 2_400
    private const val OPENAI_TOKENS_PER_PHOTO = 2_200
    private const val GEMINI_TOKENS_PER_PHOTO = 1_100
    private const val MISTRAL_TOKENS_PER_PHOTO = 2_300

    /**
     * Anthropic refuses a request with more than 20 images if any image is over 3,000 pixels on either side
     * (platform.claude.com/docs/en/build-with-claude/vision). Pagoda's sending edge must stay at or under this.
     */
    const val MANY_IMAGES_MAX_EDGE_PX = 3_000

    /** The configured ceiling: the owner's own number when they set one, otherwise the provider's. */
    fun effectiveCap(config: RelayConfig): Int =
        if (config.maxImagesPerRequest > 0) config.maxImagesPerRequest.coerceAtMost(MAX_SETTING)
        else providerCap(config)

    /**
     * Limit the live request, not the number of originals a person may attach. A 1.5 MB image
     * becomes 2 MB in Base64. Reserve space for simultaneous strings, JSON and wire bytes,
     * leaving 64 MiB for the screen, history and one decode. Use the heap ceiling, not free
     * memory, so the tray, context check, dispatch and retry all plan the same parts.
     */
    internal fun batchCap(config: RelayConfig, heapBytes: Long = Runtime.getRuntime().maxMemory()): Int {
        val availableMiB = heapBytes / (1024L * 1024) - 64
        val slots = (availableMiB / 16).coerceIn(1L, MAX_SETTING.toLong()).toInt()
        return minOf(effectiveCap(config), slots)
    }

    /** OpenRouter passes images to the model's own provider, so its cap follows the model family. */
    private fun openRouterCap(model: String): Int = when {
        model.startsWith("anthropic/") || model.startsWith("google/") || model.startsWith("openai/") -> LARGE
        model.startsWith("mistralai/") -> 8
        else -> HydrogenDefaults.DEFAULT_MAX_IMAGES_PER_REQUEST
    }

    private const val LARGE = 20

    /** Context budget set aside per photo when scaling the count: half the budget at about 3,000 tokens a photo. */
    private const val TOKENS_BUDGET_PER_IMAGE = 6_000

    /**
     * Anthropic: 100 per request for 200k-context models (600 for others), 10 MB per image and 128 MB per request.
     * Photos go at up to 2 MB once encoded, so 60 keeps a full request under the size limit.
     */
    private const val ANTHROPIC_SAFE_MAX = 60

    /** OpenAI: 1,500 images and 512 MB per request; the setting's own maximum is the practical ceiling. */
    private const val OPENAI_SAFE_MAX = MAX_SETTING

    /** The domain itself or a subdomain of it, so "notopenai.com" doesn't count as OpenAI. */
    private fun String.isOn(domain: String): Boolean = this == domain || endsWith(".$domain")

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url.trim()).host }.getOrNull().orEmpty().lowercase()
}

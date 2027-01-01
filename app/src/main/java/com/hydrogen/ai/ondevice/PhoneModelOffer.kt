package com.hydrogen.ai.ondevice

/** Exact public file metadata. Keep the repository revision and content digest together. */
internal data class PhoneModelOffer(
    val title: String,
    val repo: String,
    val revision: String,
    val file: String,
    val sha256: String,
    val bytes: Long,
    val parameters: Long,
    val licence: String = "Apache-2.0",
    val quant: String = "Q4_K_M",
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$file"
}

internal data class PhoneHardware(val arm64: Boolean, val ramBytes: Long, val advertisedRamBytes: Long = 0) {
    // Retail RAM selects an offer; it is never the available-memory budget for loading a model.
    private val tierBytes: Long get() = advertisedRamBytes.takeIf { it > 0 } ?: ramBytes

    fun recommendation(): PhoneModelOffer? = when {
        !arm64 || ramBytes <= 0 || tierBytes < 6_000_000_000L -> null
        tierBytes >= 12_000_000_000L -> PhoneOffers.FOUR
        else -> PhoneOffers.TWO
    }
}

internal object PhoneOffers {
    val ALL: List<PhoneModelOffer> get() = listOf(TWO, FOUR)

    // Sources: the two Hugging Face model APIs (?blobs=true), at these revisions.
    val TWO = PhoneModelOffer(
        "Qwen3.5 2B", "bartowski/Qwen_Qwen3.5-2B-GGUF", "7d26695454df6de5fbcce2e58681e62dae06ce43",
        "Qwen_Qwen3.5-2B-Q4_K_M.gguf", "57a1085840f497d764a7fc5d346922dbde961efb54cc792ea81d694fd846a1d8",
        1_396_198_496L, 2_000_000_000L,
    )
    val FOUR = PhoneModelOffer(
        "Qwen3.5 4B", "ggml-org/Qwen3.5-4B-GGUF", "8d43d974efc48399cb58957ad49c8b26bf5a109c",
        "Qwen3.5-4B-Q4_K_M.gguf", "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14",
        3_032_091_584L, 4_000_000_000L,
    )
}

/** Created only after an explicit download confirmation. The downloader must enforce this network policy. */
internal data class PhoneModelRequest(val model: PhoneModelOffer, val wifiOnly: Boolean = true)

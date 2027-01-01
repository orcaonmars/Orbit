package com.hydrogen.ai.ondevice

import kotlinx.coroutines.flow.Flow

/** Text-only, foreground first answer. The caller owns the lifecycle and cancels its jobs at ON_STOP. */
internal interface PhoneModel : AutoCloseable {
    suspend fun status(): PhoneModelStatus
    fun download(): Flow<PhoneDownload>
    suspend fun answer(prompt: String): PhoneAnswer

    /** Models that can time generation report its elapsed nanoseconds on a completed answer only. */
    suspend fun answerWithTiming(prompt: String, onGenerated: (Long) -> Unit): PhoneAnswer = answer(prompt)
}

internal enum class PhoneModelStatus { AVAILABLE, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE }

internal sealed interface PhoneDownload {
    /** Total is unknown until reported by the device. Never estimate the user's download. */
    data class Progress(val downloadedBytes: Long, val totalBytes: Long?) : PhoneDownload
    data object Ready : PhoneDownload
    data object Failed : PhoneDownload
}

internal sealed interface PhoneAnswer {
    data class Text(val value: String) : PhoneAnswer
    data object Busy : PhoneAnswer
    data object BatteryQuota : PhoneAnswer
    data object Unavailable : PhoneAnswer
    data object Failed : PhoneAnswer
}

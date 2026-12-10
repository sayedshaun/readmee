package com.readmee.app.tts

import com.readmee.app.data.model.TtsVoice

/** Contract for on-device text-to-speech. */
interface TextToSpeechEngine {

    /** True once the model is loaded and can synthesize. */
    val isInitialized: Boolean

    /** Loads the model into memory. Returns true on success. */
    suspend fun initialize(): Boolean

    /** Synthesizes [text]; returns mono float PCM in -1..1, or null on failure. */
    suspend fun synthesize(
        text: String,
        voice: TtsVoice,
        speed: Float = 1f,
        language: String = "en",
    ): SynthesizedAudio?

    /** Frees native resources. */
    fun release()
}

class SynthesizedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

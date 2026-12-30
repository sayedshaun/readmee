package com.readmee.app.tts

import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.readmee.app.data.model.TtsVoice
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Sherpa-onnx backed [TextToSpeechEngine] running Supertonic 3 (int8) on the CPU. */
class SherpaOnnxTextToSpeechEngine(private val modelFiles: ModelFiles) : TextToSpeechEngine {

    companion object {
        private const val TAG = "SherpaTts"
    }

    /** The native engine is not thread-safe: one call at a time. */
    private val lock = Mutex()

    @Volatile
    private var tts: OfflineTts? = null

    override val isInitialized: Boolean get() = tts != null

    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (tts != null) return@withContext true
            if (!modelFiles.isComplete()) {
                Log.w(TAG, "initialize() called but model files are missing")
                return@withContext false
            }
            try {
                fun path(name: String) = File(modelFiles.dir, name).absolutePath
                val cores = Runtime.getRuntime().availableProcessors()
                tts = OfflineTts(
                    config = OfflineTtsConfig(
                        model = OfflineTtsModelConfig(
                            supertonic = OfflineTtsSupertonicModelConfig(
                                durationPredictor = path("duration_predictor.int8.onnx"),
                                textEncoder = path("text_encoder.int8.onnx"),
                                vectorEstimator = path("vector_estimator.int8.onnx"),
                                vocoder = path("vocoder.int8.onnx"),
                                ttsJson = path("tts.json"),
                                unicodeIndexer = path("unicode_indexer.bin"),
                                voiceStyle = path("voice.bin"),
                            ),
                            numThreads = (cores - 2).coerceIn(2, 4),
                            provider = "cpu",
                        ),
                    ),
                )
                Log.d(TAG, "TTS engine initialized")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to initialize TTS engine", e)
                tts = null
                false
            }
        }
    }

    override suspend fun synthesize(text: String, voice: TtsVoice, speed: Float, language: String): SynthesizedAudio? =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val engine = tts ?: return@withContext null
                try {
                    val audio = engine.generateWithConfig(
                        text,
                        GenerationConfig(
                            sid = voice.id,
                            speed = speed,
                            numSteps = 5,
                            extra = mapOf("lang" to language),
                        ),
                    )
                    SynthesizedAudio(audio.samples, audio.sampleRate)
                } catch (e: Throwable) {
                    Log.e(TAG, "Synthesis failed for: ${text.take(50)}", e)
                    null
                }
            }
        }

    override fun release() {
        tts?.release()
        tts = null
    }
}

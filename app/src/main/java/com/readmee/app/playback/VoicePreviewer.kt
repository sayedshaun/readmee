package com.readmee.app.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.tts.TextToSpeechEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Plays a short sample of a voice (used by the voice picker while paused). */
class VoicePreviewer(private val tts: TextToSpeechEngine) {

    private var track: AudioTrack? = null

    suspend fun preview(text: String, voice: TtsVoice, language: String, speed: Float) {
        stop()
        if (!tts.isInitialized && !tts.initialize()) return
        val audio = tts.synthesize(text, voice, 1f, language) ?: return
        withContext(Dispatchers.Main) {
            stop()
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(audio.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .build(),
                )
                .setBufferSizeInBytes(audio.samples.size * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(audio.samples, 0, audio.samples.size, AudioTrack.WRITE_BLOCKING)
            runCatching { t.playbackParams = t.playbackParams.setSpeed(speed).setPitch(1f) }
            t.play()
            track = t
        }
    }

    fun stop() {
        track?.let {
            runCatching {
                it.stop()
                it.release()
            }
        }
        track = null
    }
}

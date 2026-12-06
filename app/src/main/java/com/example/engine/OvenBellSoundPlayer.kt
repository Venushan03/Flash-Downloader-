package com.example.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes a crisp, warm metallic oven/microwave completion "DING!" chime
 * using pure PCM additive synthesis so it plays reliably offline with zero audio asset bloat.
 */
object OvenBellSoundPlayer {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private const val SAMPLE_RATE = 44100

    fun playBell() {
        scope.launch {
            runCatching {
                val durationSec = 1.15
                val numSamples = (SAMPLE_RATE * durationSec).toInt()
                val pcm = ShortArray(numSamples)

                // Classic oven / microwave mechanical bell harmonics (C7 ~2093 Hz + metallic partials)
                val f1 = 2093.0
                val f2 = 4186.0
                val f3 = 5274.0
                val f4 = 6279.0

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / SAMPLE_RATE
                    // Crisp striker transient + smooth warm bell ring decay
                    val attack = (t / 0.004).coerceAtMost(1.0)
                    val env1 = exp(-3.4 * t)
                    val env2 = exp(-6.2 * t)
                    val env3 = exp(-10.5 * t)

                    val sample = attack * (
                        0.62 * env1 * sin(2.0 * PI * f1 * t) +
                            0.24 * env2 * sin(2.0 * PI * f2 * t) +
                            0.10 * env3 * sin(2.0 * PI * f3 * t) +
                            0.06 * env3 * sin(2.0 * PI * f4 * t)
                        )

                    pcm[i] = (sample * 0.85 * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }

                val bufferBytes = pcm.size * 2
                val audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                audioTrack.write(pcm, 0, pcm.size)
                audioTrack.play()
                Thread.sleep((durationSec * 1000).toLong() + 120L)
                audioTrack.stop()
                audioTrack.release()
            }
        }
    }
}

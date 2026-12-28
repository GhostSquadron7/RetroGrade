package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Offline procedural audio and haptic feedback engine for Snapora.
 * Synthesizes mechanical shutter clicks, instant camera roller ejection,
 * gentle developing shimmer, and soft UI switch taps without external media files.
 */
class SoundAndHapticsEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sampleRate = 22050

    @Volatile
    var soundEnabled: Boolean = true

    @Volatile
    var hapticsEnabled: Boolean = true

    private val pcmLock = Any()
    @Volatile private var shutterPcmCache: ShortArray? = null
    @Volatile private var ejectPcmCache: ShortArray? = null
    @Volatile private var developTickPcmCache: ShortArray? = null
    @Volatile private var buttonTapPcmCache: ShortArray? = null
    private val activeAudioTracks = java.util.concurrent.atomic.AtomicInteger(0)

    private fun getShutterPcm(): ShortArray =
        shutterPcmCache ?: synchronized(pcmLock) {
            shutterPcmCache ?: synthesizeShutterClick().also { shutterPcmCache = it }
        }

    private fun getEjectPcm(): ShortArray =
        ejectPcmCache ?: synchronized(pcmLock) {
            ejectPcmCache ?: synthesizePolaroidEject().also { ejectPcmCache = it }
        }

    private fun getDevelopTickPcm(): ShortArray =
        developTickPcmCache ?: synchronized(pcmLock) {
            developTickPcmCache ?: synthesizeDevelopShimmer().also { developTickPcmCache = it }
        }

    private fun getButtonTapPcm(): ShortArray =
        buttonTapPcmCache ?: synchronized(pcmLock) {
            buttonTapPcmCache ?: synthesizeButtonClick().also { buttonTapPcmCache = it }
        }

    val activeAudioTrackCount: Int get() = activeAudioTracks.get()

    /**
     * Cancels any in-flight procedural audio playback coroutines immediately when backgrounded
     * so AudioTrack handles and CPU timers are released with zero lingering audio session draw.
     */
    fun suspendForBackground() {
        scope.coroutineContext.cancelChildren()
    }

    /**
     * Releases synthesized PCM buffers under aggressive OS memory trim; buffers re-synthesize lazily on demand.
     */
    fun trimCaches() {
        synchronized(pcmLock) {
            shutterPcmCache = null
            ejectPcmCache = null
            developTickPcmCache = null
            buttonTapPcmCache = null
        }
    }

    private fun getVibrator(): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    fun playShutter() {
        if (soundEnabled) playPcmAsync(getShutterPcm())
        if (hapticsEnabled) vibrateOneShot(32L, 210)
    }

    fun playPolaroidEject() {
        if (soundEnabled) playPcmAsync(getEjectPcm())
        if (hapticsEnabled) {
            vibrateWaveform(
                timings = longArrayOf(0, 55, 35, 70, 35, 85, 40, 60, 40, 90),
                amplitudes = intArrayOf(0, 75, 0, 95, 0, 110, 0, 85, 0, 60)
            )
        }
    }

    fun playDevelopShimmer() {
        if (soundEnabled) playPcmAsync(getDevelopTickPcm())
    }

    fun playShakeFeedback() {
        if (hapticsEnabled) vibrateOneShot(18L, 120)
        if (soundEnabled) playPcmAsync(getDevelopTickPcm())
    }

    fun playButtonTap() {
        if (soundEnabled) playPcmAsync(getButtonTapPcm())
        if (hapticsEnabled) vibrateOneShot(10L, 70)
    }

    fun playDevelopComplete() {
        if (hapticsEnabled) {
            vibrateWaveform(
                timings = longArrayOf(0, 22, 45, 35),
                amplitudes = intArrayOf(0, 110, 0, 175)
            )
        }
    }

    private fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
        val vibrator = getVibrator() ?: return
        try {
            if (!vibrator.hasVibrator()) return
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            vibrator.vibrate(effect)
        } catch (_: Exception) {
            // Gracefully ignore vibration failures on constrained hardware
        }
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        val vibrator = getVibrator() ?: return
        try {
            if (vibrator.hasVibrator()) {
                val resolvedAmplitude = if (vibrator.hasAmplitudeControl()) {
                    amplitude.coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, resolvedAmplitude))
            }
        } catch (_: Exception) {
            // Gracefully ignore vibration failures
        }
    }

    private fun playPcmAsync(pcm: ShortArray) {
        // Cap simultaneous audio tracks to 3 so rapid taps never leak AudioFlinger handles or spike CPU.
        if (activeAudioTracks.incrementAndGet() > 3) {
            activeAudioTracks.decrementAndGet()
            return
        }
        scope.launch {
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferBytes = maxOf(minBuf, pcm.size * 2)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = (pcm.size * 1000L / sampleRate) + 40L
                kotlinx.coroutines.delay(durationMs)
            } catch (_: Exception) {
                // AudioTrack may fail in headless test environments; fail silently
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                    // Ignore
                }
                activeAudioTracks.decrementAndGet()
            }
        }
    }

    private fun synthesizeShutterClick(): ShortArray {
        val length = (sampleRate * 0.14).toInt()
        val data = ShortArray(length)
        val rng = Random(42)
        for (i in 0 until length) {
            val t = i.toDouble() / sampleRate
            // Mechanical leaf shutter opening snap
            val env1 = exp(-t * 95.0)
            val snap1 = (rng.nextDouble() * 2.0 - 1.0) * env1 * 0.72 +
                sin(2.0 * PI * 185.0 * t) * env1 * 0.45

            // Secondary mirror/curtain settle click at 45ms
            val t2 = t - 0.045
            val snap2 = if (t2 > 0) {
                val env2 = exp(-t2 * 110.0)
                (rng.nextDouble() * 2.0 - 1.0) * env2 * 0.50 +
                    sin(2.0 * PI * 320.0 * t2) * env2 * 0.30
            } else 0.0

            val sample = (snap1 + snap2).coerceIn(-0.98, 0.98)
            data[i] = (sample * Short.MAX_VALUE * 0.8).toInt().toShort()
        }
        return data
    }

    private fun synthesizePolaroidEject(): ShortArray {
        val duration = 0.78
        val length = (sampleRate * duration).toInt()
        val data = ShortArray(length)
        val rng = Random(108)
        for (i in 0 until length) {
            val t = i.toDouble() / sampleRate
            val fadeIn = (t / 0.05).coerceIn(0.0, 1.0)
            val fadeOut = ((duration - t) / 0.09).coerceIn(0.0, 1.0)
            val envelope = fadeIn * fadeOut

            // Vintage instant camera roller motor whir with subtle gear modulation
            val freq = 148.0 + 18.0 * sin(2.0 * PI * 9.0 * t)
            val motor = sin(2.0 * PI * freq * t) * 0.28 +
                sin(2.0 * PI * (freq * 2.01) * t) * 0.14 +
                sin(2.0 * PI * (freq * 3.03) * t) * 0.06
            val paperSlide = (rng.nextDouble() * 2.0 - 1.0) * 0.16 * (0.65 + 0.35 * sin(2.0 * PI * 18.0 * t))

            // Gentle stop click near end
            val tEnd = t - (duration - 0.06)
            val endClick = if (tEnd > 0) {
                exp(-tEnd * 130.0) * (rng.nextDouble() * 2.0 - 1.0) * 0.35
            } else 0.0

            val sample = ((motor + paperSlide) * envelope + endClick).coerceIn(-0.95, 0.95)
            data[i] = (sample * Short.MAX_VALUE * 0.55).toInt().toShort()
        }
        return data
    }

    private fun synthesizeDevelopShimmer(): ShortArray {
        val duration = 0.16
        val length = (sampleRate * duration).toInt()
        val data = ShortArray(length)
        for (i in 0 until length) {
            val t = i.toDouble() / sampleRate
            val env = sin(PI * (t / duration)) * exp(-t * 8.0)
            val tone = sin(2.0 * PI * 520.0 * t) * 0.4 + sin(2.0 * PI * 780.0 * t) * 0.25
            val sample = (tone * env).coerceIn(-0.9, 0.9)
            data[i] = (sample * Short.MAX_VALUE * 0.22).toInt().toShort()
        }
        return data
    }

    private fun synthesizeButtonClick(): ShortArray {
        val length = (sampleRate * 0.025).toInt()
        val data = ShortArray(length)
        val rng = Random(7)
        for (i in 0 until length) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 240.0)
            val tone = sin(2.0 * PI * 980.0 * t) * 0.45 + (rng.nextDouble() * 2.0 - 1.0) * 0.25
            val sample = (tone * env).coerceIn(-0.9, 0.9)
            data[i] = (sample * Short.MAX_VALUE * 0.35).toInt().toShort()
        }
        return data
    }
}

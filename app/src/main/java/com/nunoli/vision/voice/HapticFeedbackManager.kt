package com.nunoli.vision.voice

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Tactile feedback patterns for eyes-free / noisy-environment confirmation.
 */
class HapticFeedbackManager(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun pulseWakeDetected() {
        vibratePattern(longArrayOf(0, 60, 50, 60), intArrayOf(0, 180, 0, 220))
    }

    fun pulseSuccess() {
        vibrateOneShot(90, 180)
    }

    fun pulseEntranceCentered() {
        vibratePattern(longArrayOf(0, 140, 60, 200), intArrayOf(0, 220, 0, 255))
    }

    fun pulseEntranceOffCenter() {
        vibrateOneShot(45, 110)
    }

    fun pulseSosAlert() {
        vibratePattern(longArrayOf(0, 180, 100, 180, 100, 280), intArrayOf(0, 255, 0, 255, 0, 255))
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        }
    }

    private fun vibratePattern(timings: LongArray, amplitudes: IntArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        }
    }
}

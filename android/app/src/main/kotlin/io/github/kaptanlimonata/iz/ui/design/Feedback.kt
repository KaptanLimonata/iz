package io.github.kaptanlimonata.iz.ui.design

/**
 * The app's own sound level (0-1, with the phone's media volume), touch sounds and vibration (Settings › Ses ve
 * titreşim). Defaults are the preview's (design/iz2/common/core.js: volume 0.7, taps and haptics on).
 */
data class FeedbackSettings(val soundLevel: Float = 0.7f, val touchSounds: Boolean = true, val vibration: Boolean = true)

fun interface SoundOut { fun play(key: String, volume: Float) }
fun interface HapticOut { fun vibrate(pattern: Haptic) }

/** One moment of the design (tokens "sounds" and "haptics"): its sound and its vibration, as the settings allow. */
class Feedback(private val sound: SoundOut, private val haptic: HapticOut, private val settings: () -> FeedbackSettings) {
    fun moment(key: String) {
        val s = settings()
        IzSounds.touchSound[key]?.let { touch -> if (s.soundLevel > 0f && (!touch || s.touchSounds)) sound.play(key, s.soundLevel) }
        if (s.vibration) IzHaptics.all[key]?.let { haptic.vibrate(it) }
    }
}

/** A duration under Android's animator scale; with animations removed it falls to a short transition. */
fun motionMs(baseMs: Int, animatorScale: Float): Int =
    if (animatorScale == 0f) minOf(baseMs, REDUCED_MS) else (baseMs * animatorScale).toInt()

/** The short transition motion falls to when Android's animations are removed (handoff/README.md "Hareket"). */
const val REDUCED_MS = 150

/** Press and hold on a star (tokens motion.holdToAct): acts once when held long enough; a release before does nothing. */
class HoldToAct(private val holdMs: Long) {
    private var pressedAt: Long? = null
    private var acted = false

    fun press(nowMs: Long) { pressedAt = nowMs; acted = false }
    fun release(nowMs: Long) { pressedAt = null }
    /** True exactly once per press, when the hold reaches [holdMs]. */
    fun tick(nowMs: Long): Boolean {
        val p = pressedAt ?: return false
        if (acted || nowMs - p < holdMs) return false
        acted = true
        return true
    }
    fun progress(nowMs: Long): Float = pressedAt?.let { ((nowMs - it).toFloat() / holdMs).coerceIn(0f, 1f) } ?: 0f
}

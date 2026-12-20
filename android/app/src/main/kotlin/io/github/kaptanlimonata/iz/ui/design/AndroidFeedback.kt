package io.github.kaptanlimonata.iz.ui.design

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import io.github.kaptanlimonata.iz.R

/** The UI settings (Settings › Ses ve titreşim): their own preferences file; no schema change. */
class UiPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val defaults = FeedbackSettings()

    var settings: FeedbackSettings
        get() = FeedbackSettings(
            soundLevel = prefs.getFloat("soundLevel", defaults.soundLevel).coerceIn(0f, 1f),
            touchSounds = prefs.getBoolean("touchSounds", defaults.touchSounds),
            vibration = prefs.getBoolean("vibration", defaults.vibration),
        )
        set(v) {
            prefs.edit().putFloat("soundLevel", v.soundLevel.coerceIn(0f, 1f)).putBoolean("touchSounds", v.touchSounds)
                .putBoolean("vibration", v.vibration).apply()
        }
}

/**
 * SoundPool with USAGE_MEDIA: the level heard is file × İz's level × the phone's media volume (handoff/README.md).
 * One per process, built by [io.github.kaptanlimonata.iz.AppContainer.sound].
 */
class AndroidSound(context: Context) : SoundOut {
    private val pool = SoundPool.Builder().setMaxStreams(4)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val ids: Map<String, Int> = mapOf(
        "back" to R.raw.iz_back, "delete" to R.raw.iz_delete, "done" to R.raw.iz_done, "end" to R.raw.iz_end,
        "mood" to R.raw.iz_mood, "notify" to R.raw.iz_notify, "open" to R.raw.iz_open, "reject" to R.raw.iz_reject,
        "save" to R.raw.iz_save, "start" to R.raw.iz_start, "tap" to R.raw.iz_tap, "tick" to R.raw.iz_tick,
    ).mapValues { (_, res) -> pool.load(context.applicationContext, res, 1) }

    override fun play(key: String, volume: Float) {
        val id = ids[key] ?: return
        pool.play(id, volume, volume, 1, 0, 1f)
    }
}

/** VibrationEffect waveforms (tokens haptics). Without amplitude control the amplitudes are dropped, the timings stay. */
class AndroidHaptics(context: Context) : HapticOut {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    override fun vibrate(pattern: Haptic) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            v.vibrate(
                if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(pattern.timings, pattern.amplitudes, -1)
                else VibrationEffect.createWaveform(pattern.timings, -1),
            )
        } catch (e: SecurityException) {
            Log.w("IzHaptics", "VIBRATE permission missing")
        }
    }
}

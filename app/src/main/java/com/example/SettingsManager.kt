package com.example

import android.content.Context
import android.view.KeyEvent

/**
 * Mengelola seluruh preferensi offline: offset audio, kecepatan note, volume SFX,
 * tingkat kesulitan terakhir, dan mapping tombol controller Bluetooth/USB.
 */
class SettingsManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var audioOffsetMs: Int
        get() = prefs.getInt(KEY_AUDIO_OFFSET, 0).coerceIn(-350, 350)
        set(value) = prefs.edit().putInt(KEY_AUDIO_OFFSET, value.coerceIn(-350, 350)).apply()

    var noteSpeed: Float
        get() = prefs.getFloat(KEY_NOTE_SPEED, 1.15f).coerceIn(0.7f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_NOTE_SPEED, value.coerceIn(0.7f, 2.0f)).apply()

    var sfxVolume: Float
        get() = prefs.getFloat(KEY_SFX_VOLUME, 0.55f).coerceIn(0f, 1f)
        set(value) = prefs.edit().putFloat(KEY_SFX_VOLUME, value.coerceIn(0f, 1f)).apply()

    var selectedDifficulty: Difficulty
        get() = Difficulty.fromName(prefs.getString(KEY_DIFFICULTY, Difficulty.NORMAL.name))
        set(value) = prefs.edit().putString(KEY_DIFFICULTY, value.name).apply()

    var lastTrackId: String?
        get() = prefs.getString(KEY_LAST_TRACK, null)
        set(value) = prefs.edit().putString(KEY_LAST_TRACK, value).apply()

    /**
     * Mapping tombol keyboard/controller kustom untuk 5 jalur (0..4).
     */
    fun getLaneKeyCode(lane: Int): Int {
        val default = DEFAULT_KEY_CODES.getOrElse(lane) { KeyEvent.KEYCODE_UNKNOWN }
        return prefs.getInt("${KEY_LANE_BIND_PREFIX}$lane", default)
    }

    fun setLaneKeyCode(lane: Int, keyCode: Int) {
        if (lane !in 0 until NoteChart.LANE_COUNT) return
        prefs.edit().putInt("${KEY_LANE_BIND_PREFIX}$lane", keyCode).apply()
    }

    fun getAllLaneKeyCodes(): IntArray =
        IntArray(NoteChart.LANE_COUNT) { lane -> getLaneKeyCode(lane) }

    fun resetKeyBindings() {
        val editor = prefs.edit()
        for (lane in 0 until NoteChart.LANE_COUNT) {
            editor.remove("${KEY_LANE_BIND_PREFIX}$lane")
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "beat_mp3_settings"
        private const val KEY_AUDIO_OFFSET = "audio_offset_ms"
        private const val KEY_NOTE_SPEED = "note_speed"
        private const val KEY_SFX_VOLUME = "sfx_volume"
        private const val KEY_DIFFICULTY = "selected_difficulty"
        private const val KEY_LAST_TRACK = "last_track_id"
        private const val KEY_LANE_BIND_PREFIX = "lane_key_"

        val DEFAULT_KEY_CODES = intArrayOf(
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_S,
            KeyEvent.KEYCODE_J,
            KeyEvent.KEYCODE_K,
            KeyEvent.KEYCODE_L,
        )

        fun formatKeyLabel(keyCode: Int): String {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> "←"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
                KeyEvent.KEYCODE_DPAD_UP -> "↑"
                KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
                KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
                KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
                KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
                KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
                KeyEvent.KEYCODE_BUTTON_A -> "A"
                KeyEvent.KEYCODE_BUTTON_B -> "B"
                KeyEvent.KEYCODE_BUTTON_X -> "X"
                KeyEvent.KEYCODE_BUTTON_Y -> "Y"
                KeyEvent.KEYCODE_SPACE -> "SPACE"
                else -> KeyEvent.keyCodeToString(keyCode)
                    .removePrefix("KEYCODE_")
                    .removePrefix("BUTTON_")
                    .take(6)
            }
        }
    }
}

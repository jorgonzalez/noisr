package io.github.jorgonzalez.noisr

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * What the user picked and what is playing. The UI reads [state]; commands that need the
 * audio go to [NoiseService] as intents. Settings are kept in the SharedPreferences file
 * "settings".
 *
 * @property sleepMinutes the chosen sleep timer, 0 = off. Each time playback starts, it
 *   stops after that many minutes.
 * @property sleepAt when the running timer ends ([SystemClock.elapsedRealtime]), or null.
 */
data class PlayerState(
    val soundId: String = Sounds.all[1].id,
    val playing: Boolean = false,
    val volume: Float = 1f,
    val fadeIn: Boolean = true,
    val sleepMinutes: Int = 0,
    val sleepAt: Long? = null,
)

object Player {
    val SLEEP_CHOICES = listOf(0, 15, 30, 60, 90)

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    /** The engine of the running service, so volume changes apply at once. */
    @Volatile var engine: NoiseEngine? = null

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        _state.value = PlayerState(
            soundId = Sounds.byId(p.getString("sound", null)).id,
            volume = p.getFloat("volume", 1f).coerceIn(0f, 1f),
            fadeIn = p.getBoolean("fadeIn", true),
            sleepMinutes = p.getInt("sleepMinutes", 0).takeIf { it in SLEEP_CHOICES } ?: 0,
        )
    }

    /** Tapping a sound: plays it, or pauses it if it is the one playing. */
    fun tapSound(context: Context, id: String) {
        val s = _state.value
        if (s.playing && s.soundId == id) {
            send(context, NoiseService.ACTION_PAUSE)
            return
        }
        _state.update { it.copy(soundId = id) }
        prefs(context).edit().putString("sound", id).apply()
        send(context, NoiseService.ACTION_PLAY)
    }

    fun togglePlay(context: Context) =
        send(context, if (_state.value.playing) NoiseService.ACTION_PAUSE else NoiseService.ACTION_PLAY)

    fun setVolume(context: Context, volume: Float) {
        _state.update { it.copy(volume = volume) }
        engine?.volume = volume.toDouble()
        prefs(context).edit().putFloat("volume", volume).apply()
    }

    fun setFadeIn(context: Context, on: Boolean) {
        _state.update { it.copy(fadeIn = on) }
        prefs(context).edit().putBoolean("fadeIn", on).apply()
    }

    /** Choosing a timer while playing (re)starts it from now. */
    fun setSleep(context: Context, minutes: Int) {
        _state.update {
            it.copy(sleepMinutes = minutes, sleepAt = if (it.playing) sleepEnd(minutes) else null)
        }
        prefs(context).edit().putInt("sleepMinutes", minutes).apply()
        if (_state.value.playing) send(context, NoiseService.ACTION_SLEEP_CHANGED)
    }

    // Called by NoiseService.

    internal fun started() = _state.update {
        it.copy(playing = true, sleepAt = it.sleepAt ?: sleepEnd(it.sleepMinutes))
    }

    internal fun stopped() = _state.update { it.copy(playing = false, sleepAt = null) }

    private fun sleepEnd(minutes: Int): Long? =
        if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else null

    private fun send(context: Context, action: String) {
        val intent = Intent(context, NoiseService::class.java).setAction(action)
        ContextCompat.startForegroundService(context, intent)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}

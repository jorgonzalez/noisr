package io.github.jorgonzalez.noisr

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

/**
 * Plays the noise in the background: a foreground service with a media notification,
 * lock-screen and headset controls, audio focus, pause when headphones are unplugged,
 * fade in/out, and the sleep timer.
 *
 * The sound is made by [NoiseEngine] on [AudioThread] and written to an [AudioTrack].
 */
class NoiseService : Service() {

    private lateinit var audioManager: AudioManager
    private lateinit var session: MediaSessionCompat
    private lateinit var wakeLock: PowerManager.WakeLock
    private val handler = Handler(Looper.getMainLooper())
    private var audio: AudioThread? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    private var sleepFading = false

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    override fun onCreate() {
        super.onCreate()
        Player.load(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "noisr:playback")
            .apply { setReferenceCounted(false) }
        session = MediaSessionCompat(this, "noisr").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onStop() = stop()
            })
            setSessionActivity(openAppIntent())
        }
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel_playback), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started with startForegroundService: always promote first, whatever the action.
        goForeground()
        when (intent?.action) {
            ACTION_PLAY -> play()
            ACTION_PAUSE -> pause()
            ACTION_STOP -> stop()
            ACTION_SLEEP_CHANGED -> {
                sleepFading = false
                if (Player.state.value.playing) audio?.engine?.fadeTo(1.0, 1.0)
                updateNotification()
            }
            else -> if (!Player.state.value.playing) pause()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        audio?.release()
        audio = null
        Player.engine = null
        Player.stopped()
        abandonFocus()
        unregisterNoisy()
        if (wakeLock.isHeld) wakeLock.release()
        session.release()
        super.onDestroy()
    }

    private fun play() {
        val state = Player.state.value
        if (!requestFocus()) return
        val thread = audio ?: AudioThread(attributes).also {
            audio = it
            Player.engine = it.engine
        }
        thread.engine.volume = state.volume.toDouble()
        thread.engine.setSound(Sounds.byId(state.soundId))
        if (!state.playing || thread.engine.fadeLevel < 1.0) {
            val seconds = if (state.playing || !state.fadeIn) SHORT_FADE else FADE_IN
            thread.engine.fadeTo(1.0, seconds)
        }
        thread.play()
        sleepFading = false
        Player.started()
        wakeLock.acquire()
        registerNoisy()
        session.isActive = true
        updateSession()
        goForeground()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun pause(fadeSeconds: Double = PAUSE_FADE) {
        audio?.pause(fadeSeconds)
        Player.stopped()
        sleepFading = false
        handler.removeCallbacks(tick)
        unregisterNoisy()
        if (!resumeOnFocusGain) abandonFocus()
        if (wakeLock.isHeld) wakeLock.release()
        updateSession()
        updateNotification()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
    }

    private fun stop() {
        resumeOnFocusGain = false
        audio?.pause(PAUSE_FADE)
        Player.stopped()
        handler.removeCallbacks(tick)
        session.isActive = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Let the fade-out finish before the audio is released in onDestroy.
        handler.postDelayed({ stopSelf() }, (PAUSE_FADE * 1000).toLong() + 100)
    }

    /** Once a second while playing: the sleep timer. */
    private val tick = object : Runnable {
        override fun run() {
            val state = Player.state.value
            if (!state.playing) return
            val sleepAt = state.sleepAt
            if (sleepAt != null) {
                val left = sleepAt - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    pause(0.05)
                    return
                }
                if (left <= SLEEP_FADE_MS && !sleepFading) {
                    sleepFading = true
                    audio?.engine?.fadeTo(0.0, left / 1000.0)
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    // Audio focus and headphones.

    private fun requestFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, handler)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (Player.state.value.playing) {
                resumeOnFocusGain = true
                pause()
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) {
                resumeOnFocusGain = false
                play()
            }
            // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the system lowers the volume for us.
        }
    }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        unregisterReceiver(noisy)
        noisyRegistered = false
    }

    // Session and notification.

    private fun updateSession() {
        val playing = Player.state.value.playing
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP,
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f,
                )
                .build(),
        )
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, Sounds.byId(Player.state.value.soundId).name)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, getString(R.string.app_name))
                .build(),
        )
    }

    private fun buildNotification(): Notification {
        val state = Player.state.value
        val sound = Sounds.byId(state.soundId)
        val playPause = if (state.playing) {
            NotificationCompat.Action(R.drawable.ic_pause, getString(R.string.pause), serviceIntent(ACTION_PAUSE))
        } else {
            NotificationCompat.Action(R.drawable.ic_play, getString(R.string.play), serviceIntent(ACTION_PLAY))
        }
        val text = state.sleepAt?.let {
            val at = System.currentTimeMillis() + (it - SystemClock.elapsedRealtime())
            getString(R.string.stops_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at)))
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(sound.name)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setDeleteIntent(serviceIntent(ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(playPause)
            .addAction(NotificationCompat.Action(R.drawable.ic_close, getString(R.string.stop), serviceIntent(ACTION_STOP)))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1),
            )
            .build()
    }

    @SuppressLint("MissingPermission") // Media notifications don't need POST_NOTIFICATIONS.
    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        } catch (e: SecurityException) {
            Log.w(TAG, "notification", e)
        }
    }

    private fun goForeground() {
        updateSession()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (e: Exception) {
            // Android 12+ refuses some starts from the background (e.g. a headset button
            // after a long pause). The sound still plays; only the notification is missing.
            Log.w(TAG, "startForeground", e)
        }
    }

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getForegroundService(
        this, action.hashCode(), Intent(this, NoiseService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Renders and writes the sound while playing; sleeps when paused. */
    private class AudioThread(attributes: AudioAttributes) : Thread("noisr-audio") {
        private val rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        val engine = NoiseEngine(rate)
        private val lock = Object()
        @Volatile private var wanted = false
        @Volatile private var released = false
        private val track: AudioTrack

        init {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(min * 2, rate / 5 * 8)) // at least 200 ms
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            priority = MAX_PRIORITY
            start()
        }

        fun play() = synchronized(lock) {
            wanted = true
            lock.notifyAll()
        }

        /** Fades out, then the loop pauses the track. */
        fun pause(fadeSeconds: Double) {
            engine.fadeTo(0.0, fadeSeconds)
            wanted = false
        }

        fun release() {
            released = true
            synchronized(lock) { lock.notifyAll() }
            join(1000)
            track.release()
        }

        override fun run() {
            val frames = 1024
            val buffer = FloatArray(frames * 2)
            while (!released) {
                if (!wanted && engine.fadeLevel <= 0.0) {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                        track.flush()
                    }
                    synchronized(lock) {
                        while (!wanted && !released) lock.wait()
                    }
                    continue
                }
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                engine.render(buffer, frames)
                track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
            }
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        }
    }

    companion object {
        const val ACTION_PLAY = "io.github.jorgonzalez.noisr.PLAY"
        const val ACTION_PAUSE = "io.github.jorgonzalez.noisr.PAUSE"
        const val ACTION_STOP = "io.github.jorgonzalez.noisr.STOP"
        const val ACTION_SLEEP_CHANGED = "io.github.jorgonzalez.noisr.SLEEP_CHANGED"

        private const val TAG = "NoiseService"
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 1
        private const val FADE_IN = 3.0
        private const val SHORT_FADE = 0.05
        private const val PAUSE_FADE = 0.4
        private const val SLEEP_FADE_MS = 30_000L
    }
}

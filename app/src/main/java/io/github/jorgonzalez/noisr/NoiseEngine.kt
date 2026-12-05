package io.github.jorgonzalez.noisr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Makes the sound, block by block, as interleaved stereo floats. [render] runs on the audio
 * thread; [setSound], [volume] and [fadeTo] may be called from any thread.
 *
 * Signal path per channel: noise → binaural tone mix → moving low-pass → equalizer →
 * volume and fade → limiter.
 */
class NoiseEngine(private val rate: Int, private val seed: Long = System.nanoTime()) {

    @Volatile private var pendingSound: Sound? = null
    @Volatile var volume: Double = 1.0
    @Volatile private var fadeTarget = 0.0
    @Volatile private var fadeSeconds = 0.05

    /** Current fade level, 0 (silent) to 1. Read by the service to know when a fade is done. */
    @Volatile var fadeLevel = 0.0
        private set

    private var current: Chain? = null
    private var previous: Chain? = null
    private var crossfade = 1.0 // 0 = only previous, 1 = only current
    private var smoothVolume = volume
    private val limiter = Limiter(rate)
    private var chains = 0L

    fun setSound(sound: Sound) {
        pendingSound = sound
    }

    /** Moves the fade level to [target] (0..1) over [seconds], counted from full range. */
    fun fadeTo(target: Double, seconds: Double) {
        fadeSeconds = max(seconds, 0.001)
        fadeTarget = target.coerceIn(0.0, 1.0)
    }

    fun render(out: FloatArray, frames: Int) {
        pendingSound?.let { sound ->
            pendingSound = null
            if (current == null) {
                current = Chain(sound)
                crossfade = 1.0
            } else if (current!!.sound != sound) {
                previous = current
                current = Chain(sound)
                crossfade = 0.0
            }
        }
        val chain = current
        if (chain == null) {
            out.fill(0f, 0, frames * 2)
            return
        }
        val fadeStep = 1.0 / (fadeSeconds * rate)
        val target = fadeTarget
        val crossStep = 1.0 / (CROSSFADE_SECONDS * rate)
        val volumeTarget = volume
        var level = fadeLevel
        for (i in 0 until frames) {
            chain.next()
            var l = chain.left
            var r = chain.right
            val old = previous
            if (old != null) {
                old.next()
                // Equal-power crossfade between the old and the new sound.
                val g = sin(crossfade * PI / 2)
                val h = sin((1 - crossfade) * PI / 2)
                l = l * g + old.left * h
                r = r * g + old.right * h
                crossfade += crossStep
                if (crossfade >= 1) {
                    crossfade = 1.0
                    previous = null
                }
            }
            level = if (level < target) min(target, level + fadeStep) else max(target, level - fadeStep)
            smoothVolume += (volumeTarget - smoothVolume) * 0.001
            // The fade is squared, so that it sounds even to the ear.
            val gain = OUTPUT_GAIN * smoothVolume * level * level
            l *= gain
            r *= gain
            val g = limiter.gain(max(abs(l), abs(r)))
            out[2 * i] = Limiter.clip(l * g).toFloat()
            out[2 * i + 1] = Limiter.clip(r * g).toFloat()
        }
        fadeLevel = level
    }

    /** All the state of one sound, both channels. */
    private inner class Chain(val sound: Sound) {
        var left = 0.0
        var right = 0.0

        private val noiseL = NoiseSource(sound.noise, Rng(seed + 2 * chains + 1))
        private val noiseR = NoiseSource(sound.noise, Rng(seed + 2 * chains + 2).also { chains++ })
        private val filter = sound.filter
        private val lowL = Biquad()
        private val lowR = Biquad()
        private val bands = sound.eq.mapIndexedNotNull { i, gain ->
            if (gain == 0.0) null else Pair(gain, i)
        }.map { (gain, i) ->
            val f = EQ_BANDS[i]
            listOf(Biquad(), Biquad()).onEach {
                when (i) {
                    0 -> it.lowShelf(f, gain, rate)
                    EQ_BANDS.lastIndex -> it.highShelf(f, gain, rate)
                    else -> it.peaking(f, 1.0, gain, rate)
                }
            }
        }
        private val bin = sound.binaural
        private val toneL = Oscillator(bin.wave)
        private val toneR = Oscillator(bin.wave)
        private var t = 0L

        fun next() {
            var l = noiseL.next()
            var r = noiseR.next()
            val time = t.toDouble() / rate
            if (bin.mix > 0) {
                val drift = sin(2 * PI * bin.lfoRate * time) * bin.lfoGain * bin.carrier
                l = l * (1 - bin.mix) + toneL.next(bin.carrier + drift, rate) * bin.mix
                r = r * (1 - bin.mix) + toneR.next(bin.carrier + bin.beat + drift, rate) * bin.mix
            }
            if (filter.mix > 0) {
                if (t % FILTER_UPDATE == 0L) {
                    val f = filter.frequency * (1 +
                        filter.lfo0Gain * sin(2 * PI * filter.lfo0Rate * time) +
                        filter.lfo1Gain * sin(2 * PI * filter.lfo1Rate * time))
                    lowL.lowpass(f, filter.q, rate)
                    lowR.lowpass(f, filter.q, rate)
                }
                l = l * (1 - filter.mix) + lowL.process(l) * filter.mix
                r = r * (1 - filter.mix) + lowR.process(r) * filter.mix
            }
            for (band in bands) {
                l = band[0].process(l)
                r = band[1].process(r)
            }
            left = l * sound.volume
            right = r * sound.volume
            t++
        }
    }

    companion object {
        private const val OUTPUT_GAIN = 1.0
        private const val CROSSFADE_SECONDS = 0.5
        private const val FILTER_UPDATE = 32L
    }
}

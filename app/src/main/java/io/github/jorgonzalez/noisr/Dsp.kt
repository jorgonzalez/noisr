package io.github.jorgonzalez.noisr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Small, fast random numbers (xorshift64*), one generator per channel. */
class Rng(seed: Long) {
    private var s = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    fun nextLong(): Long {
        s = s xor (s ushr 12)
        s = s xor (s shl 25)
        s = s xor (s ushr 27)
        return s * 0x2545F4914F6CDD1DL
    }

    /** Uniform in [0, 1). */
    fun next(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))

    /** Uniform in [-1, 1). */
    fun bipolar(): Double = next() * 2 - 1
}

/**
 * One channel of noise. Levels match the reference generator: white has an RMS of about
 * 0.1, and pink, brown and velvet are scaled to sound about as loud.
 */
class NoiseSource(private val type: Noise, private val rng: Rng) {
    // Pink: Paul Kellet's filter.
    private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0
    private var b3 = 0.0; private var b4 = 0.0; private var b5 = 0.0; private var b6 = 0.0

    // Brown: a leaky integrator of white noise.
    private var brown = rng.bipolar()

    // Velvet: in every block of 8 samples, one pulse of random start, length and sign.
    private var velvetPos = 8
    private var pulseStart = 0
    private var pulseEnd = 0
    private var pulseValue = 0.0

    init {
        if (type == Noise.PINK) repeat(100_000) { next() } // let the filter settle
    }

    fun next(): Double = when (type) {
        Noise.WHITE -> rng.bipolar() * 0.1732
        Noise.PINK -> {
            val w = rng.bipolar()
            b0 = 0.99886 * b0 + w * 0.0555179
            b1 = 0.99332 * b1 + w * 0.0750759
            b2 = 0.969 * b2 + w * 0.153852
            b3 = 0.8665 * b3 + w * 0.3104856
            b4 = 0.55 * b4 + w * 0.5329522
            b5 = -0.7616 * b5 - w * 0.016898
            val out = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362) * 0.056624129344526535
            b6 = w * 0.115926
            out
        }
        Noise.BROWN -> {
            brown = brown * 0.997 + rng.bipolar() * 0.05
            brown * 0.2652
        }
        Noise.VELVET -> {
            if (velvetPos >= 8) {
                velvetPos = 0
                pulseStart = (rng.next() * 8).toInt()
                pulseEnd = pulseStart + (rng.next() * 8).toInt()
                pulseValue = if (rng.next() > 0.5) VELVET_LEVEL else -VELVET_LEVEL
            }
            val out = if (velvetPos in pulseStart..pulseEnd) pulseValue else 0.0
            velvetPos++
            out
        }
    }

    private companion object {
        val VELVET_LEVEL = 0.1732 * sqrt(8.0) / 8 * 2
    }
}

/** Biquad filter with the Web Audio (Audio EQ Cookbook) formulas, transposed direct form II. */
class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0
    private var a1 = 0.0; private var a2 = 0.0
    private var z1 = 0.0; private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    private fun set(nb0: Double, nb1: Double, nb2: Double, a0: Double, na1: Double, na2: Double) {
        b0 = nb0 / a0; b1 = nb1 / a0; b2 = nb2 / a0; a1 = na1 / a0; a2 = na2 / a0
    }

    /** [qDb] is the resonance in dB, as in Web Audio's lowpass. */
    fun lowpass(f: Double, qDb: Double, rate: Int) {
        val w0 = 2 * PI * clampFreq(f, rate) / rate
        val alpha = sin(w0) / (2 * 10.0.pow(qDb / 20))
        val c = cos(w0)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }

    fun peaking(f: Double, q: Double, gainDb: Double, rate: Int) {
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * clampFreq(f, rate) / rate
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    fun lowShelf(f: Double, gainDb: Double, rate: Int) {
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * clampFreq(f, rate) / rate
        val c = cos(w0)
        val k = 2 * sqrt(a) * sin(w0) / 2 * sqrt(2.0) // 2·√A·α with shelf slope S = 1
        set(
            a * ((a + 1) - (a - 1) * c + k),
            2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - k),
            (a + 1) + (a - 1) * c + k,
            -2 * ((a - 1) + (a + 1) * c),
            (a + 1) + (a - 1) * c - k,
        )
    }

    fun highShelf(f: Double, gainDb: Double, rate: Int) {
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * clampFreq(f, rate) / rate
        val c = cos(w0)
        val k = 2 * sqrt(a) * sin(w0) / 2 * sqrt(2.0)
        set(
            a * ((a + 1) + (a - 1) * c + k),
            -2 * a * ((a - 1) + (a + 1) * c),
            a * ((a + 1) + (a - 1) * c - k),
            (a + 1) - (a - 1) * c + k,
            2 * ((a - 1) - (a + 1) * c),
            (a + 1) - (a - 1) * c - k,
        )
    }

    private fun clampFreq(f: Double, rate: Int) = min(max(f, 10.0), rate * 0.49)
}

/** Phase-accumulator oscillator, phase in [0, 1). */
class Oscillator(private val wave: Wave) {
    private var phase = 0.0

    fun next(freq: Double, rate: Int): Double {
        val p = phase
        phase += freq / rate
        phase -= kotlin.math.floor(phase)
        return when (wave) {
            Wave.SINE -> sin(2 * PI * p)
            Wave.SQUARE -> if (p < 0.5) 1.0 else -1.0
            Wave.SAWTOOTH -> 2 * p - 1
            Wave.TRIANGLE -> 1 - 4 * abs(p - 0.5)
        }
    }
}

/**
 * Stereo-linked compressor/limiter like the reference's Web Audio DynamicsCompressor:
 * threshold -4 dB, ratio 20, hard knee, attack 0.1 s, release 1 s, with its automatic
 * make-up gain. A final hard clip keeps the output in [-1, 1].
 */
class Limiter(rate: Int) {
    private val attack = 1 - kotlin.math.exp(-1.0 / (0.1 * rate))
    private val release = 1 - kotlin.math.exp(-1.0 / (1.0 * rate))
    private var env = 0.0

    /** Gain to apply to a frame whose louder channel has absolute value [peak]. */
    fun gain(peak: Double): Double {
        env += (peak - env) * (if (peak > env) attack else release)
        val reduction = if (env > THRESHOLD) {
            val over = 20 * kotlin.math.log10(env / THRESHOLD)
            10.0.pow(-(over - over / RATIO) / 20)
        } else 1.0
        return reduction * MAKEUP
    }

    companion object {
        private const val RATIO = 20.0
        private val THRESHOLD = 10.0.pow(-4.0 / 20)
        // Web Audio: (1 / gain at 0 dBFS)^0.6, with 0 dBFS compressed to -4 + 4/20 dB.
        private val MAKEUP = 10.0.pow(0.6 * (4 - 4 / RATIO) / 20)

        fun clip(x: Double) = min(1.0, max(-1.0, x))
    }
}

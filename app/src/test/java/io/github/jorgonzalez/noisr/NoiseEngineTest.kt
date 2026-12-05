package io.github.jorgonzalez.noisr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class NoiseEngineTest {

    private fun samples(type: Noise, n: Int = 200_000): DoubleArray {
        val src = NoiseSource(type, Rng(42))
        return DoubleArray(n) { src.next() }
    }

    private fun rms(x: DoubleArray) = sqrt(x.sumOf { it * it } / x.size)

    /** Lag-1 autocorrelation: about 0 for white noise, near 1 for brown noise. */
    private fun lag1(x: DoubleArray): Double {
        val m = x.average()
        var num = 0.0
        var den = 0.0
        for (i in x.indices) {
            den += (x[i] - m) * (x[i] - m)
            if (i > 0) num += (x[i] - m) * (x[i - 1] - m)
        }
        return num / den
    }

    @Test
    fun noisesHaveSimilarLevels() {
        for (type in Noise.entries) {
            val level = rms(samples(type))
            assertTrue("$type rms $level", level in 0.04..0.2)
        }
    }

    @Test
    fun noisesHaveTheirColour() {
        val white = lag1(samples(Noise.WHITE))
        val pink = lag1(samples(Noise.PINK))
        val brown = lag1(samples(Noise.BROWN))
        assertTrue("white $white", abs(white) < 0.02)
        assertTrue("pink $pink", pink > 0.5 && pink < brown)
        assertTrue("brown $brown", brown > 0.95)
    }

    @Test
    fun velvetHasOnePulsePerBlockOfEight() {
        val x = samples(Noise.VELVET, 8_000)
        for (block in 0 until x.size / 8) {
            val values = (0 until 8).map { x[block * 8 + it] }
            val nonZero = values.withIndex().filter { it.value != 0.0 }
            assertTrue("block $block is empty", nonZero.isNotEmpty())
            assertEquals("one sign per pulse", 1, nonZero.map { it.value }.distinct().size)
            assertEquals("pulse is contiguous", nonZero.size, nonZero.last().index - nonZero.first().index + 1)
        }
    }

    @Test
    fun lowpassPassesLowAndCutsHigh() {
        val rate = 48_000
        fun gainAt(freq: Double): Double {
            val f = Biquad().apply { lowpass(1000.0, 0.0, rate) }
            var peak = 0.0
            for (i in 0 until rate) {
                val y = f.process(kotlin.math.sin(2 * Math.PI * freq * i / rate))
                if (i > rate / 2) peak = maxOf(peak, abs(y))
            }
            return peak
        }
        assertEquals(1.0, gainAt(50.0), 0.02)
        assertTrue(gainAt(10_000.0) < 0.02)
    }

    @Test
    fun peakingWithNoGainChangesNothing() {
        val f = Biquad().apply { peaking(1000.0, 1.0, 0.0, 48_000) }
        val src = NoiseSource(Noise.WHITE, Rng(1))
        repeat(1000) {
            val x = src.next()
            assertEquals(x, f.process(x), 1e-12)
        }
    }

    @Test
    fun everySoundRendersSafely() {
        for (sound in Sounds.all) {
            val engine = NoiseEngine(48_000, seed = 7)
            engine.setSound(sound)
            engine.fadeTo(1.0, 0.01)
            val out = FloatArray(4096 * 2)
            var sum = 0.0
            repeat(50) {
                engine.render(out, 4096)
                for (v in out) {
                    assertTrue("${sound.id}: $v", v.isFinite() && v in -1f..1f)
                    sum += v * v
                }
            }
            assertTrue("${sound.id} is silent", sum > 0)
        }
    }

    @Test
    fun fadesInAndOut() {
        val engine = NoiseEngine(48_000, seed = 3)
        engine.setSound(Sounds.byId("pink"))
        val out = FloatArray(4800 * 2)
        engine.render(out, 4800)
        assertTrue("silent before playing", out.all { it == 0f })

        engine.fadeTo(1.0, 0.5)
        engine.render(out, 4800) // 0.1 s
        assertEquals(0.2, engine.fadeLevel, 0.001)
        repeat(5) { engine.render(out, 4800) }
        assertEquals(1.0, engine.fadeLevel, 0.0)

        engine.fadeTo(0.0, 0.1)
        engine.render(out, 4800)
        assertEquals(0.0, engine.fadeLevel, 0.0)
    }

    @Test
    fun soundsAreWellFormed() {
        assertEquals(Sounds.all.size, Sounds.all.map { it.id }.toSet().size)
        assertTrue(Sounds.all.all { it.eq.size == EQ_BANDS.size })
        assertEquals(Noise.entries.toSet(), Sounds.all.map { it.noise }.toSet())
        assertEquals("pink", Sounds.byId("nope").id)
    }
}

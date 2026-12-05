package io.github.jorgonzalez.noisr

/** The four source noises. */
enum class Noise { WHITE, PINK, BROWN, VELVET }

enum class Wave { SINE, TRIANGLE, SAWTOOTH, SQUARE }

/**
 * Low-pass filter whose cut-off moves with two slow sine LFOs, like wind or waves.
 * [q] is the resonance in dB (as in Web Audio). Each LFO moves the cut-off by
 * `gain * frequency` at its rate. [mix] 0 = filter off, 1 = only the filtered sound.
 */
data class Filter(
    val frequency: Double = 2000.0,
    val q: Double = 2.0,
    val lfo0Rate: Double = 1.0 / 17,
    val lfo0Gain: Double = 0.4,
    val lfo1Rate: Double = 1.0 / 7,
    val lfo1Gain: Double = 0.3,
    val mix: Double = 0.0,
)

/**
 * Binaural beat: a tone at [carrier] Hz in the left ear and [carrier] + [beat] Hz in the
 * right. Both drift by `lfoGain * carrier` Hz at [lfoRate]. [mix] is the tone's share of
 * the output (the noise gets 1 - mix).
 */
data class Binaural(
    val beat: Double = 4.0,
    val carrier: Double = 50.0,
    val lfoRate: Double = 0.05,
    val lfoGain: Double = 0.05,
    val wave: Wave = Wave.SAWTOOTH,
    val mix: Double = 0.0,
)

/**
 * One choice on the main screen: a noise plus fixed settings. The settings are not shown
 * to the user; they are what makes a preset sound the way it does.
 * [eq] is the gain in dB of the ten bands in [EQ_BANDS].
 */
data class Sound(
    val id: String,
    val name: String,
    val description: String,
    val noise: Noise,
    val volume: Double = 1.0,
    val eq: List<Double> = FLAT,
    val filter: Filter = Filter(),
    val binaural: Binaural = Binaural(),
    val headphones: Boolean = false,
)

/** Equalizer band centres in Hz: a low shelf, eight peaks and a high shelf. */
val EQ_BANDS = listOf(60.0, 170.0, 310.0, 600.0, 1000.0, 3000.0, 6000.0, 12000.0, 14000.0, 16000.0)

private val FLAT = List(10) { 0.0 }

object Sounds {
    /** The settings of the presets follow https://29a.ch/noise-generator/ (its presets list). */
    val all: List<Sound> = listOf(
        Sound("white", "White", "Bright, even hiss across all frequencies", Noise.WHITE),
        Sound("pink", "Pink", "Softer and balanced, like steady rain", Noise.PINK),
        Sound("brown", "Brown", "Deep rumble, like a waterfall far away", Noise.BROWN),
        Sound("velvet", "Velvet", "Dark velvet noise: a soft, grainy hiss", Noise.VELVET),
        Sound(
            "solar_wind", "Solar Wind", "Brown noise that slowly swells and fades",
            Noise.BROWN,
            eq = listOf(-10.0, 0.0, 0.0, 4.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            filter = Filter(mix = 1.0, frequency = 3000.0),
        ),
        Sound(
            "under_water", "Under Water", "Muffled pink noise with a gentle sway",
            Noise.PINK,
            volume = 0.5,
            eq = listOf(4.0, 16.0, 8.0, 4.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            filter = Filter(mix = 1.0, q = 0.5, frequency = 2000.0, lfo0Gain = 0.1, lfo1Gain = 0.1),
        ),
        Sound(
            "focus", "Focus", "Pink noise with a faint 40 Hz binaural beat",
            Noise.PINK,
            volume = 0.5,
            eq = listOf(0.0, 5.0, 3.0, 4.0, 0.0, 0.0, 0.0, -4.0, 0.0, 0.0),
            filter = Filter(mix = 1.0, q = 0.5, frequency = 2000.0, lfo0Gain = 0.1, lfo1Gain = 0.1),
            binaural = Binaural(mix = 0.25, beat = 40.0, carrier = 100.0, wave = Wave.TRIANGLE),
            headphones = true,
        ),
        Sound(
            "brain_massage", "Brain Massage", "White noise with a slow 4 Hz binaural beat",
            Noise.WHITE,
            volume = 1.0,
            eq = listOf(0.0, 0.0, -1.0, 6.0, 0.0, 1.0, 3.0, 6.0, 0.0, 0.0),
            filter = Filter(mix = 0.99, q = 2.5, frequency = 2000.0, lfo0Gain = 0.1, lfo1Gain = 0.1),
            binaural = Binaural(mix = 0.69, beat = 4.0, carrier = 75.0, wave = Wave.SINE),
            headphones = true,
        ),
    )

    fun byId(id: String?): Sound = all.firstOrNull { it.id == id } ?: all[1]
}

package garden.goalgardens

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Sound and touch. Every sound is a soft music-box note made on the spot, so there are no files. */
class Feel(context: Context) {
    var sound = true
    var haptics = true

    @Suppress("DEPRECATION")
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    // Major pentatonic: any two notes sound nice together, however fast someone taps.
    private val scale = intArrayOf(0, 2, 4, 7, 9)
    private fun hz(step: Int) = 392.0 * 2.0.pow((scale[step % 5] + 12 * (step / 5)) / 12.0)


    /** A drop landing. The note climbs as the bottle fills. */
    fun drop(fill: Float) {
        val step = (fill.coerceIn(0f, 1f) * 9).toInt()
        play(Note(hz(step), 0.0, .35, .3, slide = .35))
        buzz(12, 90)
    }

    fun tick() { play(Note(hz(6), 0.0, .16, .16)); buzz(10, 70) }
    fun undo() { play(Note(hz(3), 0.0, .2, .2, slide = -.3)); buzz(8, 50) }

    fun dayDone() {
        play(*intArrayOf(2, 4, 5, 7).mapIndexed { i, s -> Note(hz(s), i * .09, .8, .26) }.toTypedArray())
        pattern(longArrayOf(0, 25, 70, 25, 70, 60), intArrayOf(0, 110, 0, 150, 0, 210))
    }

    fun weekDone() {
        val run = intArrayOf(0, 2, 4, 5, 7, 9, 10).mapIndexed { i, s -> Note(hz(s), i * .08, 1.0, .2) }
        val chord = intArrayOf(5, 7, 9, 12).map { Note(hz(it), .66, 2.0, .17) }
        play(*(run + chord).toTypedArray())
        pattern(longArrayOf(0, 20, 60, 25, 60, 30, 60, 40, 90, 180), intArrayOf(0, 80, 0, 110, 0, 150, 0, 190, 0, 255))
    }

    fun sprinkle() = play(*(0..4).map { Note(hz(9 - it), it * .07, .3, .09, slide = .2) }.toTypedArray())

    fun buzz(ms: Long, strength: Int) {
        if (haptics) runCatching<Unit?> { vibrator?.vibrate(VibrationEffect.createOneShot(ms, strength)) }
    }

    private fun pattern(times: LongArray, strengths: IntArray) {
        if (haptics) runCatching<Unit?> { vibrator?.vibrate(VibrationEffect.createWaveform(times, strengths, -1)) }
    }

    private fun play(vararg notes: Note) {
        if (!sound) return
        thread(name = "chime") {
            runCatching {
                val pcm = render(notes.toList())
                val track = AudioTrack.Builder()
                    // Game sounds follow the media volume. System sounds would go quiet whenever the ringer does.
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                try {
                    val written = track.write(pcm, 0, pcm.size)
                    check(written == pcm.size) { "wrote $written of ${pcm.size}" }
                    track.play()
                    // Leave time for the speaker (or slow Bluetooth) to catch up before letting go.
                    Thread.sleep(pcm.size * 1000L / RATE + 500)
                } finally {
                    track.release()
                }
            }.onFailure { Log.w("GoalGardens", "Couldn't play a sound", it) }
        }
    }
}

internal const val RATE = 44_100
internal class Note(val hz: Double, val at: Double, val len: Double = .5, val gain: Double = .3, val slide: Double = 0.0)

/** Mixes music-box notes into 16-bit sound. */
internal fun render(notes: List<Note>): ShortArray {
    val mix = FloatArray((notes.maxOf { it.at + it.len } * RATE).toInt())
    for (n in notes) {
        val from = (n.at * RATE).toInt()
        var phase = 0.0
        for (i in 0 until min((n.len * RATE).toInt(), mix.size - from)) {
            val t = i / RATE.toDouble()
            phase += 2 * PI * n.hz * (1 + n.slide * exp(-t * 45)) / RATE
            val env = min(1.0, t * 250) * exp(-t * 5.5 / n.len) * min(1.0, (n.len - t) * 60)
            mix[from + i] += (n.gain * env * (sin(phase) + .35 * sin(2 * phase) * exp(-t * 14) + .12 * sin(4 * phase) * exp(-t * 30))).toFloat()
        }
    }
    return ShortArray(mix.size) { (mix[it].coerceIn(-1f, 1f) * 32_000).toInt().toShort() }
}

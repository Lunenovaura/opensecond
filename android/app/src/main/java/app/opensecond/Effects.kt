package app.opensecond

import android.graphics.Matrix
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Volume de la musique au fil du film : fondu d'entrée, fondu de fin, et baisse (en douceur)
 * pendant les secondes au son mis en avant.
 * offsetUs : position de ce morceau de musique dans le film.
 */
@UnstableApi
class MusicEnvelope(
    private val offsetUs: Long,
    private val totalUs: Long,
    private val volume: Float,
    private val fadeInUs: Long,
    private val fadeOutUs: Long,
    private val duck: List<LongRange>,
    private val duckGain: Float,
) : BaseAudioProcessor() {
    private var frames = 0L
    private val rampUs = 300_000L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    fun gain(t: Long): Float {
        var g = volume
        if (fadeInUs > 0 && t < fadeInUs) g *= t.toFloat() / fadeInUs
        if (fadeOutUs > 0 && t > totalUs - fadeOutUs) g *= max(0f, (totalUs - t).toFloat() / fadeOutUs)
        if (duck.isNotEmpty()) {
            var d = Long.MAX_VALUE
            for (r in duck) {
                d = if (t in r) 0L else min(d, min(kotlin.math.abs(t - r.first), kotlin.math.abs(t - r.last)))
                if (d == 0L) break
            }
            if (d < rampUs) g *= duckGain + (1f - duckGain) * (d.toFloat() / rampUs)
        }
        return g.coerceIn(0f, 1f)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val fmt = inputAudioFormat
        val bytes = if (fmt.encoding == C.ENCODING_PCM_16BIT) 2 else 4
        val frameBytes = bytes * fmt.channelCount
        val n = inputBuffer.remaining() / frameBytes
        val out = replaceOutputBuffer(inputBuffer.remaining())
        var g = gain(offsetUs + frames * 1_000_000L / fmt.sampleRate)
        for (i in 0 until n) {
            if (i % 64 == 0) g = gain(offsetUs + (frames + i) * 1_000_000L / fmt.sampleRate)
            for (ch in 0 until fmt.channelCount) {
                if (bytes == 2) out.putShort((inputBuffer.getShort() * g).toInt().coerceIn(-32768, 32767).toShort())
                else out.putFloat(inputBuffer.getFloat() * g)
            }
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        frames += n
        out.flip()
    }

    override fun onFlush() { frames = 0 }
    override fun onReset() { frames = 0 }
}

/**
 * Petit mouvement sur une photo pour lui donner vie : zoom lent ou défilement gauche-droite.
 * Le temps est compté depuis la première image de cette photo.
 */
@UnstableApi
class PhotoMotion(private val kind: String, private val durationUs: Long) : MatrixTransformation {
    private var startUs = -1L

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        if (startUs < 0 || presentationTimeUs < startUs) startUs = presentationTimeUs
        val p = ((presentationTimeUs - startUs).toFloat() / max(1L, durationUs)).coerceIn(0f, 1f)
        val e = p * p * (3 - 2 * p)   // départ et arrivée en douceur
        return Matrix().apply {
            when (kind) {
                "defilement" -> { postScale(1.15f, 1.15f); postTranslate(-0.13f + 0.26f * e, 0f) }
                else -> { val s = 1f + 0.12f * e; postScale(s, s) }
            }
        }
    }
}

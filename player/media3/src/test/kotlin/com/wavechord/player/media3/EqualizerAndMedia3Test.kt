package com.wavechord.player.media3

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.wavechord.core.model.EqualizerPreset
import com.wavechord.core.model.EqualizerState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class EqualizerAndMedia3Test {

    @Test
    fun `WaveChordEqualizerProcessor configures 16-bit PCM and processes audio buffers safely`() {
        val processor = WaveChordEqualizerProcessor()
        val format = processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(44100, format.sampleRate)
        assertEquals(2, format.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, format.encoding)

        processor.flush()
        processor.updateState(
            EqualizerState(
                enabled = true,
                preset = EqualizerPreset.BASS_BOOST,
                bandLevelsDb = EqualizerPreset.BASS_BOOST.bandLevelsDb,
                preampDb = 0f,
            ),
        )

        val frames = 128
        val input = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val sample = (kotlin.math.sin(i * 0.1) * 16000).toInt().toShort()
            input.putShort(sample)
            input.putShort(sample)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertTrue(out.remaining() > 0)
        assertEquals(frames * 2 * 2, out.remaining())
    }
}

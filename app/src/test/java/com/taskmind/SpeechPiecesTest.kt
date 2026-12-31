package com.taskmind

import com.taskmind.core.SpeechPieces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SpeechPiecesTest {

    private fun speech(seconds: Double) = ShortArray((16_000 * seconds).toInt()) { (sin(it * 0.2) * 8000).toInt().toShort() }
    private fun silence(seconds: Double) = ShortArray((16_000 * seconds).toInt())

    private fun covers(pcm: ShortArray, pieces: List<IntRange>) {
        assertEquals(0, pieces.first().first)
        assertEquals(pcm.size - 1, pieces.last().last)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
    }

    @Test
    fun `a pause splits two stretches of speech`() {
        val pcm = speech(3.0) + silence(0.6) + speech(3.0)
        val pieces = SpeechPieces.cut(pcm)
        covers(pcm, pieces)
        assertEquals(2, pieces.size)
        assertTrue(pieces[1].first in 48_000..57_600)
    }

    @Test
    fun `a short breath does not split, and nothing gets too small`() {
        assertEquals(1, SpeechPieces.cut(speech(3.0) + silence(0.15) + speech(3.0)).size)
        assertEquals(1, SpeechPieces.cut(speech(0.5) + silence(0.6) + speech(3.0)).size)
    }

    @Test
    fun `empty and silent audio are safe`() {
        assertEquals(emptyList<IntRange>(), SpeechPieces.cut(ShortArray(0)))
        val quiet = silence(2.0)
        covers(quiet, SpeechPieces.cut(quiet))
    }

    @Test
    fun `a faint piece is turned up, a loud one is left alone`() {
        val faint = ShortArray(100) { if (it % 2 == 0) 400 else -400 }
        assertEquals(400 / 32768f * 30f, SpeechPieces.samples(faint, 0 until 100)[0], 0.0001f)
        val loud = ShortArray(100) { 30_000 }
        assertEquals(30_000 / 32768f, SpeechPieces.samples(loud, 0 until 100)[0], 0.0001f)
    }
}

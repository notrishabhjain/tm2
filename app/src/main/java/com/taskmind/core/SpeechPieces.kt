package com.taskmind.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Cuts speech at its pauses, so that offline transcription can pick a language
 * for each piece. It reads one language at a time: given a whole call that
 * moves from Hindi to English, it silently drops the English.
 */
object SpeechPieces {

    private const val FRAME = 480 // 30 ms at 16 kHz
    private const val PAUSE_FRAMES = 10 // 0.3 s
    private const val MIN_PIECE = 24_000 // 1.5 s

    /**
     * The piece as the recogniser wants it. A faint voice (the far side of a
     * call) is turned up first: it makes far fewer mistakes that way.
     */
    fun samples(pcm: ShortArray, piece: IntRange): FloatArray {
        val out = FloatArray(piece.last - piece.first + 1) { pcm[piece.first + it] / 32768f }
        var peak = 0f
        for (v in out) peak = max(peak, abs(v))
        val gain = if (peak > 0f) minOf(0.5f / peak, 30f) else 1f
        if (gain > 1f) for (i in out.indices) out[i] *= gain
        return out
    }

    /** Ranges covering the whole of [pcm] (16 kHz mono), cut in the middle of pauses. */
    fun cut(pcm: ShortArray): List<IntRange> {
        if (pcm.isEmpty()) return emptyList()
        val energy = DoubleArray((pcm.size + FRAME - 1) / FRAME) { frame ->
            var sum = 0.0
            for (i in frame * FRAME until minOf((frame + 1) * FRAME, pcm.size)) {
                val v = pcm[i] / 32768.0
                sum += v * v
            }
            sqrt(sum / FRAME)
        }
        val sorted = energy.sortedArray()
        val loud = sorted[(sorted.size * 0.9).toInt()]
        val floor = sorted[(sorted.size * 0.1).toInt()]
        // Quiet is judged against this recording: phone lines differ.
        // Capped: with hardly any pauses, the "floor" is itself speech.
        val threshold = minOf(max(floor * 2.0, loud * 0.08), loud * 0.25)

        val cuts = mutableListOf(0)
        var quiet = 0
        energy.forEachIndexed { i, e ->
            if (e < threshold) {
                quiet++
            } else {
                if (quiet >= PAUSE_FRAMES) {
                    val at = (i - quiet / 2) * FRAME
                    if (at - cuts.last() >= MIN_PIECE && pcm.size - at >= MIN_PIECE) cuts.add(at)
                }
                quiet = 0
            }
        }
        cuts.add(pcm.size)
        return cuts.zipWithNext { from, to -> from until to }
    }
}

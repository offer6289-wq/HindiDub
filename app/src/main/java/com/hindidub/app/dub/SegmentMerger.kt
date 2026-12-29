package com.hindidub.app.dub

import com.hindidub.app.asr.TranscriptSegmentBuilder
import com.hindidub.app.model.TranscriptSegment

/**
 * Merges tiny fragmented ASR pieces into smooth, natural sentence-level segments
 * while strictly preserving timeline windows (`first.startMs .. last.endMs`) so
 * neural TTS produces flowing Hindi instead of choppy stop-start bursts.
 */
object SegmentMerger {

    fun mergeShortSegments(
        segments: List<TranscriptSegment>,
        minDurationMs: Long = 1_100L,
        maxGapMs: Long = 450L,
        maxMergedDurationMs: Long = 14_000L,
        maxWordCount: Int = 26
    ): List<TranscriptSegment> {
        if (segments.size <= 1) return segments

        val sorted = segments.sortedBy { it.startMs }
        val result = ArrayList<TranscriptSegment>(sorted.size)
        var current = sorted.first()

        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val gapMs = (next.startMs - current.endMs).coerceAtLeast(0L)
            val combinedDuration = next.endMs - current.startMs
            val combinedWords = current.words.size + next.words.size

            val isCurrentShort = current.durationMs < minDurationMs || current.words.size <= 3
            val isNextShort = next.durationMs < minDurationMs || next.words.size <= 2
            val currentEndsHard = endsSentenceStrong(current.text)

            val shouldMerge = gapMs <= maxGapMs &&
                combinedDuration <= maxMergedDurationMs &&
                combinedWords <= maxWordCount &&
                ((isCurrentShort && !currentEndsHard) || (isNextShort && gapMs <= 300L))

            current = if (shouldMerge) {
                val mergedWords = current.words + next.words
                val mergedText = if (mergedWords.isNotEmpty()) {
                    TranscriptSegmentBuilder.joinWords(mergedWords).trim()
                } else {
                    "${current.text.trim()} ${next.text.trim()}".trim()
                }
                val mergedHindi = listOfNotNull(current.translatedText, next.translatedText)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .ifEmpty { null }

                current.copy(
                    endMs = maxOf(current.endMs, next.endMs),
                    text = mergedText,
                    words = mergedWords,
                    translatedText = mergedHindi
                )
            } else {
                result.add(current)
                next
            }
        }
        result.add(current)

        return result.mapIndexed { idx, seg -> seg.copy(index = idx + 1) }
    }

    private fun endsSentenceStrong(text: String): Boolean {
        val t = text.trimEnd('"', '\'', ')', ']', '”', '’')
        return t.endsWith("?") || t.endsWith("!") || t.endsWith("।") || t.endsWith("。")
    }
}

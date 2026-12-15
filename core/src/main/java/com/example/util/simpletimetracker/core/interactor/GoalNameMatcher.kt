package com.example.util.simpletimetracker.core.interactor

import java.util.Locale
import javax.inject.Inject
import kotlin.math.max

/**
 * Fuzzy match of goal names, used to suggest archived goals while typing a new one.
 * Matches the same name (case / punctuation ignored), one name inside the other,
 * shared meaningful words (also word forms: "read" ~ "reading") and small typos.
 */
class GoalNameMatcher @Inject constructor() {

    data class Match<T>(val item: T, val score: Double)

    fun <T> findClosest(
        query: String,
        candidates: List<T>,
        name: (T) -> String,
        max: Int = MAX_RESULTS,
    ): List<Match<T>> {
        if (normalize(query).length < MIN_QUERY_LENGTH) return emptyList()
        return candidates
            .map { Match(it, similarity(query, name(it))) }
            .filter { it.score >= THRESHOLD }
            .sortedByDescending { it.score }
            .take(max)
    }

    /** 0.0 - not similar, 1.0 - same name. */
    fun similarity(a: String, b: String): Double {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return 0.0
        if (na == nb) return 1.0

        val (shorter, longer) = if (na.length <= nb.length) na to nb else nb to na
        val containment = if (shorter.length >= MIN_QUERY_LENGTH && longer.contains(shorter)) 0.85 else 0.0

        val typo = 1.0 - levenshtein(na, nb).toDouble() / max(na.length, nb.length)

        val ta = tokens(na)
        val tb = tokens(nb)
        val shared = ta.count { x -> tb.any { y -> tokensMatch(x, y) } }
        val words = if (shared > 0 && ta.isNotEmpty() && tb.isNotEmpty()) {
            // One shared word is a match, more shared words rank higher.
            0.65 + 0.3 * shared / minOf(ta.size, tb.size)
        } else {
            0.0
        }

        return maxOf(containment, typo, words).coerceAtMost(0.99)
    }

    private fun tokensMatch(a: String, b: String): Boolean {
        if (a == b) return true
        val (shorter, longer) = if (a.length <= b.length) a to b else b to a
        // Word forms: "read" ~ "reading", "walk" ~ "walking".
        if (shorter.length >= 4 && longer.startsWith(shorter)) return true
        // Typos in longer words: "spanish" ~ "spansih".
        return shorter.length >= 5 && levenshtein(a, b) <= 1
    }

    private fun normalize(text: String): String {
        return text.lowercase(Locale.getDefault())
            .replace(NON_LETTERS, " ")
            .trim()
            .replace(SPACES, " ")
    }

    private fun tokens(normalized: String): List<String> {
        return normalized.split(' ')
            .filter { it.length >= MIN_TOKEN_LENGTH && it !in STOP_WORDS }
            .distinct()
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    companion object {
        const val MAX_RESULTS = 3
        const val MIN_QUERY_LENGTH = 3
        private const val THRESHOLD = 0.6
        private const val MIN_TOKEN_LENGTH = 3
        private val NON_LETTERS = Regex("[^\\p{L}\\p{N}]+")
        private val SPACES = Regex("\\s+")
        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "from", "into", "about", "some", "more", "less",
            "daily", "day", "every", "each", "minutes", "minute", "mins", "min", "hour", "hours", "time",
        )
    }
}

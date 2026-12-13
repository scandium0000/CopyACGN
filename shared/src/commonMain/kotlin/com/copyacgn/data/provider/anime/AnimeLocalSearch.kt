// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.data.provider.anime

import com.copyacgn.domain.model.ContentType
import com.copyacgn.domain.model.WorkSummary
import kotlin.math.abs

/**
 * Bounded, deterministic fuzzy matching over anime summaries already loaded from the
 * currently selected provider's public catalog. This never performs network requests.
 */
internal object AnimeLocalSearch {
    fun match(query: String, candidates: List<WorkSummary>, limit: Int): List<WorkSummary> {
        if (limit <= 0) return emptyList()
        val normalizedQuery = normalize(query)
        if (normalizedQuery.isBlank()) return emptyList()
        val tokens = query.split(Regex("[\\s,，、/|:：;；!?！？()（）【】\\[\\]{}]+"))
            .map(::normalize)
            .filter { it.length >= 2 }
            .distinct()
            .ifEmpty { listOf(normalizedQuery) }

        return candidates.asSequence()
            .filter { it.type == ContentType.ANIME }
            .mapIndexedNotNull { index, work ->
                val title = normalize(work.title)
                val authors = work.authors.map(::normalize).filter(String::isNotBlank)
                val searchable = listOf(title) + authors
                val score = score(normalizedQuery, tokens, title, searchable)
                if (score <= 0) null else ScoredWork(work, score, index)
            }
            .sortedWith(compareByDescending<ScoredWork> { it.score }.thenBy { it.index })
            .distinctBy { it.work.id }
            .take(limit)
            .map { it.work }
            .toList()
    }

    private fun score(query: String, tokens: List<String>, title: String, searchable: List<String>): Int {
        if (title.isBlank()) return 0
        if (title == query) return 1_000
        if (title.startsWith(query)) return 950 - (title.length - query.length).coerceAtMost(100)
        if (title.contains(query)) return 900 - (title.length - query.length).coerceAtMost(100)

        if (tokens.size > 1 && tokens.all(title::contains)) return 860
        if (tokens.all { token -> searchable.any { it.contains(token) } }) return 760

        val allowedDistance = when {
            query.length >= 8 -> 2
            query.length >= 3 -> 1
            else -> 0
        }
        if (allowedDistance > 0) {
            val distance = editDistanceAtMost(query, title, allowedDistance)
            if (distance != null) return 620 - distance * 120

            // Multi-word queries may contain a small typo in each token. Keep the
            // threshold strict so short or unrelated titles are not pulled in.
            if (tokens.size > 1) {
                val allTokensClose = tokens.all { token ->
                    searchable.any { field ->
                        field.split(Regex("[^a-z0-9\\u3040-\\u30ff\\u3400-\\u9fff]+"))
                            .filter(String::isNotBlank)
                            .any { word -> editDistanceAtMost(token, word, 1) != null }
                    }
                }
                if (allTokensClose) return 500
            }
        }

        if (query.length >= 4 && title.length <= query.length * 3 && isSubsequence(query, title)) return 220
        return 0
    }

    private fun normalize(value: String): String = buildString(value.length) {
        value.lowercase().forEach { original ->
            val character = when (original) {
                in '\uFF01'..'\uFF5E' -> original - 0xFEE0
                '\u3000' -> ' '
                else -> original
            }
            if (character.isLetterOrDigit()) append(character)
        }
    }

    private fun editDistanceAtMost(left: String, right: String, maximum: Int): Int? {
        if (abs(left.length - right.length) > maximum || left.length > 96 || right.length > 96) return null
        if (left == right) return 0
        if (left.isEmpty() || right.isEmpty()) return maxOf(left.length, right.length).takeIf { it <= maximum }

        var previous = IntArray(right.length + 1) { it }
        var current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            var rowMinimum = current[0]
            for (j in right.indices) {
                val substitution = previous[j] + if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, substitution)
                rowMinimum = minOf(rowMinimum, current[j + 1])
            }
            if (rowMinimum > maximum) return null
            val swap = previous
            previous = current
            current = swap
        }
        return previous[right.length].takeIf { it <= maximum }
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var index = 0
        for (character in haystack) {
            if (character == needle[index]) {
                index++
                if (index == needle.length) return true
            }
        }
        return false
    }

    private data class ScoredWork(val work: WorkSummary, val score: Int, val index: Int)
}

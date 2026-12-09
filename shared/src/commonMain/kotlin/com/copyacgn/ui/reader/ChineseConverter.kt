package com.copyacgn.ui.reader

/**
 * OpenCC T2S conversion, using the pinned standard dictionary chain:
 * compatibility normalization, phrases, extended characters, then base characters.
 * No network access is used at runtime.
 */
object ChineseConverter {
    private data class Dictionary(val values: Map<String, String>, val lengths: List<Int>)

    private fun parse(raw: String): Dictionary {
        val map = LinkedHashMap<String, String>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val separator = line.indexOf('\t')
            if (separator <= 0 || separator == line.lastIndex) return@forEach
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1).trim().substringBefore(' ').trim()
            if (key.isNotEmpty() && value.isNotEmpty() && !map.containsKey(key)) {
                map[key] = value
            }
        }
        return Dictionary(map, map.keys.map { it.length }.distinct().sortedDescending())
    }

    private val normalization by lazy { parse(OpenCcT2sData.NORMALIZATION) }
    private val phrases by lazy { parse(OpenCcT2sData.PHRASES) }
    private val characterMap by lazy {
        val merged = LinkedHashMap<String, String>()
        // T2S config uses short-circuit order: extended characters precede base characters.
        parse(OpenCcT2sData.CHARACTERS).values.forEach { (key, value) -> merged[key] = value }
        parse(OpenCcT2sData.EXTENDED).values.forEach { (key, value) -> merged[key] = value }
        Dictionary(merged, merged.keys.map { it.length }.distinct().sortedDescending())
    }

    /**
     * @param preserveUtf16Length keeps offsets used by Novel progress/pagination stable. Mappings
     * that would change the source UTF-16 length are skipped; single-character fallbacks remain.
     */
    fun toSimplified(
        input: String,
        enabled: Boolean = true,
        preserveUtf16Length: Boolean = false,
    ): String {
        if (!enabled || input.isEmpty()) return input
        val normalized = replaceLongest(input, normalization, preserveUtf16Length)
        val output = StringBuilder(normalized.length)
        var index = 0
        while (index < normalized.length) {
            val phrase = matchAt(normalized, index, phrases, preserveUtf16Length)
            if (phrase != null) {
                output.append(phrase.second)
                index += phrase.first.length
                continue
            }
            val character = matchAt(normalized, index, characterMap, preserveUtf16Length)
            if (character != null) {
                output.append(character.second)
                index += character.first.length
            } else {
                // UTF-16 code units are copied unchanged; valid surrogate pairs remain intact.
                output.append(normalized[index])
                index++
            }
        }
        return output.toString()
    }

    private fun replaceLongest(input: String, dictionary: Dictionary, preserveLength: Boolean): String {
        if (dictionary.values.isEmpty()) return input
        val output = StringBuilder(input.length)
        var index = 0
        while (index < input.length) {
            val match = matchAt(input, index, dictionary, preserveLength)
            if (match == null) {
                output.append(input[index])
                index++
            } else {
                output.append(match.second)
                index += match.first.length
            }
        }
        return output.toString()
    }

    private fun matchAt(
        input: String,
        index: Int,
        dictionary: Dictionary,
        preserveLength: Boolean,
    ): Pair<String, String>? {
        for (length in dictionary.lengths) {
            val end = index + length
            if (end > input.length) continue
            val key = input.substring(index, end)
            val replacement = dictionary.values[key] ?: continue
            if (preserveLength && replacement.length != key.length) continue
            return key to replacement
        }
        return null
    }
}

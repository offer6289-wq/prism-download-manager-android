package com.prism.downloadmanager.engine

import com.prism.downloadmanager.util.Formatters

/**
 * Expands batch URL patterns like `https://example.com/file[001-010].zip` or `part_[a-d].rar`
 * and parses .txt link lists (Prism v1.4.5 feature #510 / #549).
 */
object BatchExpander {

    private val numRangeRegex = Regex("""\[(\d+)-(\d+)(?::(\d+))?]""")
    private val charRangeRegex = Regex("""\[([a-zA-Z])-([a-zA-Z])]""")

    fun expandPattern(template: String, maxCount: Int = 500): List<String> {
        val trimmed = template.trim()
        if (trimmed.isEmpty()) return emptyList()

        numRangeRegex.find(trimmed)?.let { match ->
            val startStr = match.groupValues[1]
            val endStr = match.groupValues[2]
            val step = match.groupValues[3].toIntOrNull()?.coerceAtLeast(1) ?: 1
            val start = startStr.toIntOrNull() ?: return listOf(trimmed)
            val end = endStr.toIntOrNull() ?: return listOf(trimmed)
            val padWidth = if (startStr.startsWith("0")) startStr.length else 0

            val results = mutableListOf<String>()
            var cur = start
            while (cur <= end && results.size < maxCount) {
                val formatted = if (padWidth > 0) cur.toString().padStart(padWidth, '0') else cur.toString()
                results.add(trimmed.replaceRange(match.range, formatted))
                cur += step
            }
            return results
        }

        charRangeRegex.find(trimmed)?.let { match ->
            val startChar = match.groupValues[1].first()
            val endChar = match.groupValues[2].first()
            val results = mutableListOf<String>()
            var c = startChar
            while (c <= endChar && results.size < maxCount) {
                results.add(trimmed.replaceRange(match.range, c.toString()))
                c++
            }
            return results
        }

        return if (Formatters.isValidHttpUrl(trimmed)) listOf(trimmed) else emptyList()
    }

    /**
     * Parses a .txt file (one link per line, ignores blank lines & `#` comments).
     */
    fun parseTextLinkList(content: String): List<String> {
        val urls = mutableListOf<String>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
            if (Formatters.isValidHttpUrl(line)) {
                urls.add(line)
            } else {
                urls.addAll(Formatters.extractUrlsFromText(line))
            }
        }
        return urls.distinct()
    }
}

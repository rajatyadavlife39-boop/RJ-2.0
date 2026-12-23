package com.example.voice

data class WakeMatchResult(
    val matched: Boolean,
    val trailingCommand: String
)

object WakeWordMatcher {

    val PRESET_PHRASES = listOf("Hey RJ", "Suno RJ", "Hello RJ", "RJ")

    private val RJ_VARIANTS = listOf(
        "rj", "r j", "r.j", "r.j.", "aar jay", "aarjay", "ar jay", "arjay",
        "aar j", "are jay", "are j", "our jay", "aaj", "rj ji", "rj bhai",
        "आरजे", "आर जे", "आर्जे", "आरजी"
    )

    private val PREFIX_VARIANTS = listOf(
        "hey", "he", "hi", "hay", "hai", "suno", "sunno", "sun", "hello", "halo", "hullo", "ok", "okay", "oye",
        "हे", "है", "हाय", "सुनो", "सुन", "हेलो", "हैलो", "ओके", "ओए"
    )

    fun match(
        heardRaw: String,
        targetPhrase: String,
        flexibleMatch: Boolean
    ): WakeMatchResult {
        val cleanedHeard = normalize(heardRaw)
        if (cleanedHeard.isBlank()) return WakeMatchResult(false, "")

        val cleanedTarget = normalize(targetPhrase).ifBlank { "hey rj" }

        // 1. Direct target phrase match
        findAndExtractAfter(heardRaw, cleanedTarget)?.let { return it }

        if (!flexibleMatch) {
            return WakeMatchResult(false, "")
        }

        // 2. Smart phonetic match when target contains "rj" / "आरजे" or custom words
        val targetTargetsRj = RJ_VARIANTS.any { cleanedTarget.contains(it) } ||
            cleanedTarget == "rj" || cleanedTarget.endsWith(" rj")

        if (targetTargetsRj) {
            // Try prefix + rj variant first so trailing command is cleanly extracted
            for (prefix in PREFIX_VARIANTS) {
                for (rj in RJ_VARIANTS) {
                    val combo = "$prefix $rj"
                    findAndExtractAfter(heardRaw, combo)?.let { return it }
                }
            }
            // Also accept standalone RJ variant if target is just "rj" or flexible match is on
            for (rj in RJ_VARIANTS) {
                findAndExtractAfter(heardRaw, rj)?.let { return it }
            }
        } else {
            // Custom phrase flexible match: strip filler spaces/punctuation & match word tokens
            val targetTokens = cleanedTarget.split(" ").filter { it.isNotBlank() }
            val heardTokens = cleanedHeard.split(" ").filter { it.isNotBlank() }
            if (targetTokens.isNotEmpty() && heardTokens.size >= targetTokens.size) {
                for (i in 0..(heardTokens.size - targetTokens.size)) {
                    val window = heardTokens.subList(i, i + targetTokens.size)
                    val similarity = window.zip(targetTokens).count { (a, b) ->
                        a == b || levenshtein(a, b) <= 1
                    }
                    if (similarity == targetTokens.size) {
                        val trailing = heardTokens.drop(i + targetTokens.size).joinToString(" ").trim()
                        return WakeMatchResult(true, trailing)
                    }
                }
            }
        }

        return WakeMatchResult(false, "")
    }

    private fun findAndExtractAfter(raw: String, normalizedNeedle: String): WakeMatchResult? {
        val normRaw = normalize(raw)
        val idx = normRaw.indexOf(normalizedNeedle)
        if (idx < 0) return null

        // Enforce word boundary around needle so random substrings don't trigger
        val beforeOk = idx == 0 || normRaw[idx - 1] == ' '
        val endIdx = idx + normalizedNeedle.length
        val afterOk = endIdx >= normRaw.length || normRaw[endIdx] == ' '
        if (!beforeOk || !afterOk) return null

        val trailing = normRaw.substring(endIdx).trim().trim(',', '.', '!', '?')
        return WakeMatchResult(true, trailing)
    }

    private fun normalize(input: String): String {
        return input
            .lowercase()
            .replace(Regex("[,.;:!?\"'()\\[\\]{}\\-_/]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = i - 1
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}

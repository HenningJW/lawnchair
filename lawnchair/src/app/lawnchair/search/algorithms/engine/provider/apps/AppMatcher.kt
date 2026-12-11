package app.lawnchair.search.algorithms.engine.provider.apps

import java.util.Locale
import me.xdrop.fuzzywuzzy.FuzzySearch

data class MatchResult(val score: Float, val type: MatchType)

enum class MatchType(val priority: Int) {
    EXACT_MATCH(0),
    DIRECT_PREFIX(1),
    INITIALS(2),
    TOKEN_PREFIX_ORDERED(3),
    WORD_PREFIXES(4),
    SUBSTRING(5),
    ALL_TOKENS_PRESENT(6),
    SUBSEQUENCE(7),
    FUZZY(8),
    NO_MATCH(9),
}

/**
 * A utility object for matching a search query against an application's name. It is also used
 * for app action labels (see `AppActionSearchProvider`); any short text works.
 *
 * This object provides a prioritized, rule-based matching algorithm to determine how well a
 * given query string matches an app's name. The matching process is executed in a specific
 * order of rules, from the most to the least specific. The first rule that successfully
 * matches returns a [MatchResult] containing a relevance score and the type of match found.
 *
 * App names are split into words at punctuation and case changes ("F-Droid", "FairEmail").
 * The query is expected to be lowercase already.
 *
 * The matching rules are as follows, in order of priority:
 * 1. **Exact Match:** The query is identical to the app name.
 * 2. **Direct Prefix:** The app name starts with the query.
 * 3. **Initials:** The query matches the beginning of the sequence of initials from the app name's words (e.g., "G" or "GM" for "Google Maps", "FD" for "F-Droid").
 * 4. **Token Prefix (Ordered):** Each word in the query is a prefix of the corresponding word in the app name (e.g., "goo map" for "Google Maps").
 * 5. **Word Prefixes:** The query, without spaces and punctuation, splits into pieces that are prefixes of the app name's words, in order (e.g., "gmaps" for "Google Maps", "fdroid" for "F-Droid"). When the first piece isn't in the first word, this needs at least [MIN_MID_NAME_QUERY_LENGTH] letters.
 * 6. **Substring:** The query appears as a substring within the app name.
 * 7. **All Tokens Present:** All words from the query are present as prefixes in the app name's words, regardless of order.
 * 8. **Subsequence:** The query's letters appear in order in the app name, starting at the beginning of a word (e.g., "whtsp" for "WhatsApp"). Needs at least [MIN_SUBSEQUENCE_QUERY_LENGTH] letters.
 * 9. **Fuzzy Match:** A fuzzy string matching algorithm finds a similarity score above a certain cutoff.
 *
 * If none of these rules produce a match, a result indicating no match is returned.
 */
internal object AppMatcher {
    private const val FUZZY_SCORE_CUTOFF = 65
    private const val MIN_SUBSEQUENCE_QUERY_LENGTH = 3
    private const val MIN_MID_NAME_QUERY_LENGTH = 3

    fun match(appName: String, query: String): MatchResult {
        val app = appName.lowercase(Locale.getDefault())

        // Rule 0: Exact Match
        if (app == query) return MatchResult(1.0f, MatchType.EXACT_MATCH)

        // Rule 1: Direct Prefix
        if (app.startsWith(query)) {
            val ratio = query.length.toFloat() / app.length
            val score = (0.9f + 0.05f * ratio).coerceAtMost(0.95f)
            return MatchResult(score, MatchType.DIRECT_PREFIX)
        }

        // Split once and reuse
        val tokens = splitWords(appName, atCaseAndDigitChanges = true)
        val qTokens = splitWords(query, atCaseAndDigitChanges = false)
        val compactQuery = qTokens.joinToString("")

        // Rule 2: Initials (for single-word queries)
        if (compactQuery.isNotEmpty() && query.none { it.isWhitespace() }) {
            val initials = tokens.joinToString("") { it.first().toString() }
            if (initials.startsWith(compactQuery)) {
                return MatchResult(0.88f, MatchType.INITIALS)
            }
        }

        // Rule 3: Token Prefix (Ordered)
        if (qTokens.isNotEmpty() && qTokens.size <= tokens.size) {
            if (qTokens.indices.all { i -> tokens[i].startsWith(qTokens[i]) }) {
                return MatchResult(0.82f, MatchType.TOKEN_PREFIX_ORDERED)
            }
        }

        // Rule 4: Word Prefixes
        val firstWord = wordPrefixesStart(compactQuery, tokens)
        if (firstWord == 0 || (firstWord > 0 && compactQuery.length >= MIN_MID_NAME_QUERY_LENGTH)) {
            val score = if (firstWord == 0) 0.78f else 0.75f
            return MatchResult(score, MatchType.WORD_PREFIXES)
        }

        // Rule 5: Substring
        if (app.contains(query)) return MatchResult(0.72f, MatchType.SUBSTRING)

        // Rule 6: All Tokens Present (Order-agnostic)
        if (qTokens.isNotEmpty() && qTokens.all { qTok -> tokens.any { it.startsWith(qTok) } }) {
            return MatchResult(0.68f, MatchType.ALL_TOKENS_PRESENT)
        }

        // Rule 7: Subsequence
        if (compactQuery.length >= MIN_SUBSEQUENCE_QUERY_LENGTH) {
            val span = shortestSubsequenceSpan(compactQuery, tokens)
            if (span > 0) {
                val score = 0.62f + 0.06f * compactQuery.length / span
                return MatchResult(score, MatchType.SUBSEQUENCE)
            }
        }

        // Rule 8: Fuzzy Search
        // Space-separated words: the finer ones above can be single letters ("Knots 3D").
        val spaceTokens = app.split(Regex("\\s+")).filter { it.isNotBlank() }
        val fuzzyWhole = FuzzySearch.ratio(app, query)
        // Avoid re-calculating max if no tokens exist
        val fuzzyToken = if (spaceTokens.isEmpty()) 0 else spaceTokens.maxOfOrNull { FuzzySearch.ratio(it, query) } ?: 0
        val fuzzyScore = maxOf(fuzzyWhole, fuzzyToken)

        if (fuzzyScore >= FUZZY_SCORE_CUTOFF) {
            val normalized = 0.5f + ((fuzzyScore - FUZZY_SCORE_CUTOFF) / (100f - FUZZY_SCORE_CUTOFF)) * 0.15f
            return MatchResult(normalized, MatchType.FUZZY)
        }

        return MatchResult(0f, MatchType.NO_MATCH)
    }

    /**
     * Splits [text] into lowercase words at non-alphanumerics and, with [atCaseAndDigitChanges],
     * at case and letter/digit changes ("HTTPServer" -> "http server", "1Password").
     */
    fun splitWords(text: String, atCaseAndDigitChanges: Boolean): List<String> {
        val words = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                words += current.toString().lowercase(Locale.getDefault())
                current.clear()
            }
        }
        for (i in text.indices) {
            val c = text[i]
            if (!c.isLetterOrDigit()) {
                flush()
                continue
            }
            if (atCaseAndDigitChanges && current.isNotEmpty() && startsNewWord(text, i)) flush()
            current.append(c)
        }
        flush()
        return words
    }

    /** Whether the letter or digit at [i] starts a new word; `text[i - 1]` is a letter or digit. */
    private fun startsNewWord(text: String, i: Int): Boolean {
        val prev = text[i - 1]
        val c = text[i]
        return when {
            prev.isLetter() != c.isLetter() -> true
            prev.isLowerCase() && c.isUpperCase() -> true
            prev.isUpperCase() && c.isUpperCase() -> text.getOrNull(i + 1)?.isLowerCase() == true
            else -> false
        }
    }

    /**
     * Returns the index of the first word in [words] at which [query] can be split into pieces
     * that are prefixes of words, in order (words may be skipped), or -1 if it can't.
     */
    private fun wordPrefixesStart(query: String, words: List<String>): Int {
        if (query.isEmpty()) return -1
        val memo = HashMap<Int, Boolean>()

        // Whether query[start..] matches with its first piece being a prefix of words[word].
        fun matchesFrom(start: Int, word: Int): Boolean {
            val key = start * words.size + word
            memo[key]?.let { return it }
            val text = words[word]
            var common = 0
            while (common < text.length && start + common < query.length && text[common] == query[start + common]) {
                common++
            }
            val result = (common downTo 1).any { length ->
                val next = start + length
                next == query.length || (word + 1 until words.size).any { matchesFrom(next, it) }
            }
            memo[key] = result
            return result
        }

        return words.indices.firstOrNull { matchesFrom(0, it) } ?: -1
    }

    /**
     * Returns the length of the shortest stretch of the joined [words] that contains [query]'s
     * characters in order and starts with the first character of a word, or -1 if there is none.
     */
    private fun shortestSubsequenceSpan(query: String, words: List<String>): Int {
        val joined = words.joinToString("")
        var best = -1
        var wordStart = 0
        for (word in words) {
            if (word.first() == query.first()) {
                var q = 1
                var pos = wordStart + 1
                while (q < query.length && pos < joined.length) {
                    if (joined[pos] == query[q]) q++
                    pos++
                }
                if (q == query.length) {
                    val span = pos - wordStart
                    if (best < 0 || span < best) best = span
                }
            }
            wordStart += word.length
        }
        return best
    }
}

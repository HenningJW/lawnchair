/*
 * Copyright 2026, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package app.lawnchair.search

import app.lawnchair.search.algorithms.engine.provider.apps.AppMatcher
import app.lawnchair.search.algorithms.engine.provider.apps.MatchType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppMatcherTest {

    private fun match(appName: String, query: String) = AppMatcher.match(appName, query).type

    @Test
    fun initials_includeWordsAfterPunctuation() {
        assertThat(match("F-Droid", "fd")).isEqualTo(MatchType.INITIALS)
        assertThat(match("K-9 Mail", "k9m")).isEqualTo(MatchType.INITIALS)
    }

    @Test
    fun initials_includeCamelCaseWords() {
        assertThat(match("FairEmail", "fe")).isEqualTo(MatchType.INITIALS)
        assertThat(match("YouTube", "yt")).isEqualTo(MatchType.INITIALS)
    }

    @Test
    fun prefixWithPunctuation_stillDirectPrefix() {
        assertThat(match("F-Droid", "f-")).isEqualTo(MatchType.DIRECT_PREFIX)
        assertThat(match("F-Droid", "f-dr")).isEqualTo(MatchType.DIRECT_PREFIX)
    }

    @Test
    fun queryWords_canBeSeparatedBySpaceOrPunctuation() {
        assertThat(match("F-Droid", "f droid")).isEqualTo(MatchType.TOKEN_PREFIX_ORDERED)
        assertThat(match("Google Maps", "goo map")).isEqualTo(MatchType.TOKEN_PREFIX_ORDERED)
    }

    @Test
    fun wordPrefixes_matchQueriesWithoutSeparators() {
        assertThat(match("F-Droid", "fdroid")).isEqualTo(MatchType.WORD_PREFIXES)
        assertThat(match("Google Maps", "gmaps")).isEqualTo(MatchType.WORD_PREFIXES)
        assertThat(match("FairEmail", "faem")).isEqualTo(MatchType.WORD_PREFIXES)
    }

    @Test
    fun wordPrefixes_canSkipWords() {
        assertThat(match("Unified Remote Full", "remf")).isEqualTo(MatchType.WORD_PREFIXES)
    }

    @Test
    fun wordPrefixes_fromALaterWord_needThreeLetters() {
        assertThat(match("Open FS Docs", "fd")).isEqualTo(MatchType.NO_MATCH)
        assertThat(match("Open FS Docs", "fsdo")).isEqualTo(MatchType.WORD_PREFIXES)
    }

    @Test
    fun wordPrefixes_rankFirstWordStartsHigher() {
        val fromFirstWord = AppMatcher.match("Google Maps", "gmaps").score
        val fromLaterWord = AppMatcher.match("Unified Remote Full", "remf").score
        assertThat(fromFirstWord).isGreaterThan(fromLaterWord)
    }

    @Test
    fun wordStart_beatsSubstring() {
        assertThat(match("F-Droid", "dro")).isEqualTo(MatchType.WORD_PREFIXES)
        assertThat(match("Android Auto", "dro")).isEqualTo(MatchType.SUBSTRING)
        assertThat(MatchType.WORD_PREFIXES.priority).isLessThan(MatchType.SUBSTRING.priority)
    }

    @Test
    fun subsequence_matchesLettersInOrderFromAWordStart() {
        assertThat(match("WhatsApp", "whtsp")).isEqualTo(MatchType.SUBSEQUENCE)
        assertThat(match("Telegram", "tlgrm")).isEqualTo(MatchType.SUBSEQUENCE)
    }

    @Test
    fun subsequence_needsAWordStartAndThreeLetters() {
        assertThat(match("WhatsApp", "hts")).isNotEqualTo(MatchType.SUBSEQUENCE)
        assertThat(match("WhatsApp", "wp")).isEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun typos_stillFuzzyMatch() {
        assertThat(match("Telegram", "telegarm")).isEqualTo(MatchType.FUZZY)
    }

    @Test
    fun unrelatedQuery_doesNotMatch() {
        assertThat(match("F-Droid", "xyz")).isEqualTo(MatchType.NO_MATCH)
        assertThat(match("Feedly", "fd")).isEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun singleLetterWords_doNotFuzzyMatchShortQueries() {
        assertThat(match("Knots 3D", "fd")).isEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun splitWords_splitsAtPunctuationCaseAndDigits() {
        assertThat(AppMatcher.splitWords("F-Droid", atCaseAndDigitChanges = true))
            .containsExactly("f", "droid").inOrder()
        assertThat(AppMatcher.splitWords("HTTPServer", atCaseAndDigitChanges = true))
            .containsExactly("http", "server").inOrder()
        assertThat(AppMatcher.splitWords("GoneMAD", atCaseAndDigitChanges = true))
            .containsExactly("gone", "mad").inOrder()
        assertThat(AppMatcher.splitWords("1Password", atCaseAndDigitChanges = true))
            .containsExactly("1", "password").inOrder()
    }

    @Test
    fun splitWords_keepsQueryWordsWhole() {
        assertThat(AppMatcher.splitWords("mp3 player", atCaseAndDigitChanges = false))
            .containsExactly("mp3", "player").inOrder()
    }
}

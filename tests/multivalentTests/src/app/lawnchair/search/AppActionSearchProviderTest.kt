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

import app.lawnchair.search.algorithms.engine.provider.actions.AppActionSearchProvider
import app.lawnchair.search.algorithms.engine.provider.actions.AppActionSearchProvider.ActionLabels
import app.lawnchair.search.algorithms.engine.provider.apps.MatchType
import app.lawnchair.search.algorithms.engine.provider.apps.SearchText
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppActionSearchProviderTest {

    private val incognito = ActionLabels(
        shortLabel = "new incognito tab",
        longLabel = null,
        appTitle = "chrome",
    )

    private fun match(query: String, labels: ActionLabels = incognito, fuzzy: Boolean = true) =
        AppActionSearchProvider.bestMatch(SearchText.normalize(query), labels, fuzzy).type

    @Test
    fun labelPrefix_isDirectPrefix() {
        assertThat(match("new inc")).isEqualTo(MatchType.DIRECT_PREFIX)
    }

    @Test
    fun wordInsideLabel_matches() {
        assertThat(match("incognito")).isNotEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun appNamePlusLabel_matchesForMultiWordQueries() {
        assertThat(match("chr inc")).isNotEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun appNameAlone_doesNotMatchTheAction() {
        assertThat(match("chrome", fuzzy = false)).isEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun accentsAreIgnored() {
        val labels = ActionLabels(SearchText.normalize("Café öffnen"), null, "maps")
        assertThat(match("cafe off", labels)).isEqualTo(MatchType.DIRECT_PREFIX)
    }

    @Test
    fun fuzzyMatches_needFuzzySearchEnabled() {
        assertThat(match("incgnito", fuzzy = false)).isEqualTo(MatchType.NO_MATCH)
    }

    @Test
    fun strongAppMatch_keepsTheHighlight() {
        assertThat(AppActionSearchProvider.shouldHighlightAction(MatchType.DIRECT_PREFIX, MatchType.EXACT_MATCH)).isFalse()
    }

    @Test
    fun prefixActionMatch_beatsWeakAppMatch() {
        assertThat(AppActionSearchProvider.shouldHighlightAction(MatchType.FUZZY, MatchType.DIRECT_PREFIX)).isTrue()
        assertThat(AppActionSearchProvider.shouldHighlightAction(MatchType.FUZZY, MatchType.SUBSTRING)).isFalse()
    }

    @Test
    fun noAppResults_highlightsTheAction() {
        assertThat(AppActionSearchProvider.shouldHighlightAction(null, MatchType.SUBSTRING)).isTrue()
    }
}

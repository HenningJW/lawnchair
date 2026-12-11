package app.lawnchair.search.algorithms.engine.provider.actions

import android.content.Context
import android.os.UserHandle
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.engine.SearchResult
import app.lawnchair.search.algorithms.engine.provider.apps.AppMatcher
import app.lawnchair.search.algorithms.engine.provider.apps.MatchResult
import app.lawnchair.search.algorithms.engine.provider.apps.MatchType
import app.lawnchair.search.algorithms.engine.provider.apps.SearchText
import app.lawnchair.ui.preferences.components.HiddenAppsInSearch
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.ComponentKey

/** Finds app actions (app shortcuts) of all apps whose label matches the query. */
object AppActionSearchProvider {

    /** Shorter queries match too many actions to be useful. */
    private const val MIN_QUERY_LENGTH = 2

    /** Fuzzy matching on very short queries is mostly noise. */
    private const val MIN_FUZZY_QUERY_LENGTH = 3

    private val STRONG_APP_MATCHES = setOf(MatchType.EXACT_MATCH, MatchType.DIRECT_PREFIX, MatchType.INITIALS)
    private val STRONG_ACTION_MATCHES = setOf(MatchType.EXACT_MATCH, MatchType.DIRECT_PREFIX)

    /** Match types that count as fuzzy search; actions only use them when it is on. */
    private val APPROXIMATE_MATCHES = setOf(MatchType.SUBSEQUENCE, MatchType.FUZZY)

    /** [excludedApp]'s shortcuts are already shown, so its actions are skipped. */
    fun search(
        context: Context,
        query: String,
        apps: List<AppInfo>,
        appResults: List<AppInfo>,
        excludedApp: AppInfo?,
    ): List<SearchResult.AppAction> {
        val prefs = PreferenceManager.getInstance(context)
        if (!prefs.searchResultAppActions.get()) return emptyList()

        val normalizedQuery = SearchText.normalize(query).trim()
        if (normalizedQuery.length < MIN_QUERY_LENGTH) return emptyList()

        val entries = AppActionIndex.getEntries(context)
        if (entries.isEmpty()) return emptyList()

        val prefs2 = PreferenceManager2.getInstance(context)
        val maxResults = prefs2.maxAppActionResultCount.firstCached()
        val allowFuzzy = prefs2.enableFuzzySearch.firstCached()
        val hiddenApps = prefs2.hiddenApps.firstCached()
        val hiddenAppsInSearch = prefs2.hiddenAppsInSearch.firstCached()

        val appsByActivity = HashMap<ComponentKey, AppInfo>()
        val appsByPackage = HashMap<Pair<String, UserHandle>, AppInfo>()
        apps.forEach { app ->
            val component = app.componentName ?: return@forEach
            appsByActivity[ComponentKey(component, app.user)] = app
            appsByPackage.putIfAbsent(component.packageName to app.user, app)
        }
        val excludedKey = excludedApp?.componentName?.let { it.packageName to excludedApp.user }

        val matches = entries.mapNotNull { entry ->
            val shortcut = entry.shortcut
            val packageKey = shortcut.`package` to shortcut.userHandle
            if (packageKey == excludedKey) return@mapNotNull null

            val app = shortcut.activity?.let { appsByActivity[ComponentKey(it, shortcut.userHandle)] }
                ?: appsByPackage[packageKey]
                ?: return@mapNotNull null
            if (hiddenAppsInSearch != HiddenAppsInSearch.ALWAYS &&
                app.toComponentKey().toString() in hiddenApps
            ) {
                return@mapNotNull null
            }

            val appTitle = app.title?.toString().orEmpty()
            val labels = ActionLabels(entry.shortNorm, entry.longNorm, SearchText.normalize(appTitle))
            val match = bestMatch(normalizedQuery, labels, allowFuzzy)
            if (match.type == MatchType.NO_MATCH) return@mapNotNull null
            Triple(entry, appTitle, match)
        }

        val ranked = matches
            .sortedWith(
                compareBy<Triple<AppActionEntry, String, MatchResult>>(
                    { it.third.type.priority },
                    { -it.third.score },
                    { it.first.shortLabel.length },
                    { it.second },
                ),
            )
            .take(maxResults)
        if (ranked.isEmpty()) return emptyList()

        val bestAppMatch = appResults
            .map { AppMatcher.match(SearchText.stripDiacritics(it.title?.toString().orEmpty()), normalizedQuery).type }
            .minByOrNull { it.priority }
        val highlightFirst = shouldHighlightAction(bestAppMatch, ranked.first().third.type)

        return ranked.mapIndexed { index, (entry, appTitle, match) ->
            SearchResult.AppAction(
                data = entry.shortcut,
                label = entry.shortLabel,
                appTitle = appTitle,
                matchType = match.type,
                isQuickLaunch = highlightFirst && index == 0,
            )
        }
    }

    /** The normalized texts an action can be found by. */
    internal data class ActionLabels(
        val shortLabel: String,
        val longLabel: String?,
        val appTitle: String,
    )

    /**
     * Matches the labels and, for several words, "app name + label" ("chr inc"). A single word
     * that only matches the app name doesn't count.
     */
    internal fun bestMatch(query: String, labels: ActionLabels, allowFuzzy: Boolean): MatchResult {
        val texts = buildList {
            add(labels.shortLabel)
            labels.longLabel?.let(::add)
            if (query.any { it.isWhitespace() } && labels.appTitle.isNotEmpty()) {
                add("${labels.appTitle} ${labels.shortLabel}")
            }
        }
        val fuzzyAllowed = allowFuzzy && query.length >= MIN_FUZZY_QUERY_LENGTH
        return texts
            .map { AppMatcher.match(it, query) }
            .map { if (it.type in APPROXIMATE_MATCHES && !fuzzyAllowed) NO_MATCH else it }
            .minWithOrNull(compareBy<MatchResult>({ it.type.priority }, { -it.score }))
            ?: NO_MATCH
    }

    /** Highlights the top action only over a weak app match, if its label starts with the query. */
    internal fun shouldHighlightAction(bestAppMatch: MatchType?, bestActionMatch: MatchType): Boolean {
        // NO_MATCH: found by rules AppMatcher doesn't know, so a weak match, not "no apps".
        if (bestAppMatch == null) return true
        if (bestAppMatch in STRONG_APP_MATCHES) return false
        return bestActionMatch in STRONG_ACTION_MATCHES
    }

    private val NO_MATCH = MatchResult(0f, MatchType.NO_MATCH)
}

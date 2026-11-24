package app.lawnchair.search.algorithms.engine.provider.apps

import java.text.Normalizer
import java.util.Locale

/** Text normalization shared by the search providers. */
object SearchText {

    private val DIACRITICS_REMOVE_PATTERN = "\\p{M}+".toRegex()

    /** Removes accents and other combining marks, e.g. "Café" -> "Cafe". */
    fun stripDiacritics(input: String): String {
        return Normalizer.normalize(input, Normalizer.Form.NFKD)
            .replace(DIACRITICS_REMOVE_PATTERN, "")
    }

    /** [stripDiacritics] plus lowercasing; the form every matcher works on. */
    fun normalize(input: String): String = stripDiacritics(input).lowercase(Locale.getDefault())
}

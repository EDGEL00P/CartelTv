package com.carteltv.tv.util

/**
 * Text patterns that are reused across title, channel and voice normalisation.
 * Kept here so each is compiled once instead of being rebuilt inside hot loops.
 */
object TextRegex {
    val WHITESPACE = Regex("""\s+""")
    val NON_ALNUM = Regex("[^a-z0-9]+")
    val NON_ALNUM_SPACE = Regex("[^a-z0-9 ]")
    val NON_ALNUM_SPACE_PERCENT = Regex("[^a-z0-9% ]")
    val MARKS = Regex("""\p{Mn}+""")
}

/** Collapses runs of whitespace to single spaces and trims both ends. */
fun collapseWhitespace(value: String): String = TextRegex.WHITESPACE.replace(value, " ").trim()

/** Lowercases [value], turns separators into spaces, then collapses whitespace. */
fun normalizeWords(
    value: String,
    keepPercent: Boolean = false,
): String {
    val separators = if (keepPercent) TextRegex.NON_ALNUM_SPACE_PERCENT else TextRegex.NON_ALNUM_SPACE
    return collapseWhitespace(separators.replace(value.lowercase(), " "))
}

/** Trims trailing slashes from a URL or path so a following segment joins cleanly. */
fun String.trimTrailingSlash(): String = trimEnd('/')

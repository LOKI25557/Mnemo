package com.mnemo.intelligence.matching

/**
 * Categorization of the match quality discovered by the fuzzy matching engine.
 */
enum class MatchKind {
    /** Target exactly equals the query verbatim. */
    EXACT,

    /** Target equals the query ignoring case differences. */
    EXACT_CASE_INSENSITIVE,

    /** Target starts with the query string. */
    PREFIX,

    /** An individual word/token in the target exactly matches the query. */
    TOKEN_EXACT,

    /** An individual word/token in the target starts with the query. */
    TOKEN_PREFIX,

    /** Target contains the query as an arbitrary substring. */
    SUBSTRING,

    /** Target or one of its tokens matches within an acceptable edit distance (typos / transpositions). */
    FUZZY_EDIT_DISTANCE,

    /** Partial token overlap or phonetic similarity. */
    PARTIAL,

    /** No significant similarity found. */
    NONE
}

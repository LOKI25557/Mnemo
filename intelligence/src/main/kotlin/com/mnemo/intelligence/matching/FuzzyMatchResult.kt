package com.mnemo.intelligence.matching

/**
 * Encapsulates a candidate item paired with explainable match metrics and confidence scoring.
 *
 * @param T The underlying data type being matched (e.g. MemoryItem, Contact, App).
 * @property item The candidate object.
 * @property score Normalized similarity score between 0.0f and 1.0f.
 * @property matchKind Classification of how the match was achieved.
 * @property explanation Human-readable justification of the match for debugging and UI.
 * @property matchedField Name or identifier of the field that yielded the best score.
 * @property matchedValue The exact substring or value that matched.
 */
data class FuzzyMatchResult<T>(
    val item: T,
    val score: Float,
    val matchKind: MatchKind,
    val explanation: String,
    val matchedField: String = "primary",
    val matchedValue: String = ""
) : Comparable<FuzzyMatchResult<T>> {

    override fun compareTo(other: FuzzyMatchResult<T>): Int {
        // Higher scores sort first
        return other.score.compareTo(this.score)
    }
}

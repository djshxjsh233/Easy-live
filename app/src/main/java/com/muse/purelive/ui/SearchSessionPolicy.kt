package com.muse.purelive.ui

/**
 * Pure decision logic for the search dialog's session invalidation,
 * JVM unit-testable.
 *
 * Editing the keyword must invalidate both shown results and a search
 * still in flight: bumping the generation only when results were
 * already shown let a slow search for the old keyword land after the
 * user had typed a new one, presenting rooms that no longer match
 * the input (and tapping one opened the wrong room).
 */
object SearchSessionPolicy {
    /** True when an edit must drop results / supersede the search. */
    fun invalidateOnEdit(searching: Boolean, hasResults: Boolean): Boolean =
        searching || hasResults
}

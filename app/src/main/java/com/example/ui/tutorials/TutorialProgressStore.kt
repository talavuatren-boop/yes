package com.example.ui.tutorials

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TutorialProgressSnapshot(
    val completedIds: Set<String> = emptySet(),
    val recentlyViewedIds: List<String> = emptyList(),
    val seenWalkthroughs: Set<String> = emptySet(),
    val disableAutoWalkthroughs: Boolean = false
)

/**
 * Local SharedPreferences store tracking completed tutorials, recently viewed history,
 * and per-module first-time walkthrough visibility.
 */
class TutorialProgressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<TutorialProgressSnapshot> = _state.asStateFlow()

    private fun load(): TutorialProgressSnapshot {
        val completed = prefs.getStringSet(KEY_COMPLETED, emptySet())?.toSet() ?: emptySet()
        val recentRaw = prefs.getString(KEY_RECENT, "").orEmpty()
        val recent = if (recentRaw.isBlank()) emptyList() else recentRaw.split(",").filter { it.isNotBlank() }
        val seen = prefs.getStringSet(KEY_WALKTHROUGHS_SEEN, emptySet())?.toSet() ?: emptySet()
        val disabled = prefs.getBoolean(KEY_DISABLE_WALKTHROUGHS, false)
        return TutorialProgressSnapshot(
            completedIds = completed,
            recentlyViewedIds = recent,
            seenWalkthroughs = seen,
            disableAutoWalkthroughs = disabled
        )
    }

    fun markViewed(tutorialId: String) {
        val cur = _state.value
        val nextRecent = (listOf(tutorialId) + cur.recentlyViewedIds.filterNot { it == tutorialId }).take(10)
        prefs.edit().putString(KEY_RECENT, nextRecent.joinToString(",")).apply()
        _state.value = cur.copy(recentlyViewedIds = nextRecent)
    }

    fun toggleCompleted(tutorialId: String) {
        val cur = _state.value
        val next = if (tutorialId in cur.completedIds) cur.completedIds - tutorialId else cur.completedIds + tutorialId
        prefs.edit().putStringSet(KEY_COMPLETED, next).apply()
        _state.value = cur.copy(completedIds = next)
    }

    fun setCompleted(tutorialId: String, done: Boolean) {
        val cur = _state.value
        val next = if (done) cur.completedIds + tutorialId else cur.completedIds - tutorialId
        prefs.edit().putStringSet(KEY_COMPLETED, next).apply()
        _state.value = cur.copy(completedIds = next)
    }

    fun shouldShowWalkthrough(context: TutorialModuleContext): Boolean {
        val cur = _state.value
        return !cur.disableAutoWalkthroughs && context.name !in cur.seenWalkthroughs
    }

    fun markWalkthroughSeen(context: TutorialModuleContext) {
        val cur = _state.value
        val next = cur.seenWalkthroughs + context.name
        prefs.edit().putStringSet(KEY_WALKTHROUGHS_SEEN, next).apply()
        _state.value = cur.copy(seenWalkthroughs = next)
    }

    fun setDisableAutoWalkthroughs(disabled: Boolean) {
        prefs.edit().putBoolean(KEY_DISABLE_WALKTHROUGHS, disabled).apply()
        _state.value = _state.value.copy(disableAutoWalkthroughs = disabled)
    }

    fun resetAllWalkthroughs() {
        prefs.edit()
            .remove(KEY_WALKTHROUGHS_SEEN)
            .putBoolean(KEY_DISABLE_WALKTHROUGHS, false)
            .apply()
        _state.value = _state.value.copy(seenWalkthroughs = emptySet(), disableAutoWalkthroughs = false)
    }

    companion object {
        private const val PREFS_NAME = "piano_studio_tutorials_prefs"
        private const val KEY_COMPLETED = "completed_ids"
        private const val KEY_RECENT = "recent_ids"
        private const val KEY_WALKTHROUGHS_SEEN = "walkthroughs_seen"
        private const val KEY_DISABLE_WALKTHROUGHS = "disable_auto_walkthroughs"
    }
}

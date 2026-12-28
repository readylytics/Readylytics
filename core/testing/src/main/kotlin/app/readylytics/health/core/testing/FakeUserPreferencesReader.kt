package app.readylytics.health.core.testing

import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Preferences held in memory. Change them with [update]; collectors see each new value. */
class FakeUserPreferencesReader(
    initial: UserPreferences = UserPreferences(),
) : UserPreferencesReader {
    private val state = MutableStateFlow(initial)
    override val userPreferences: StateFlow<UserPreferences> = state.asStateFlow()

    fun update(transform: (UserPreferences) -> UserPreferences) = state.update(transform)
}

package app.readylytics.health.core.model.domain.preferences

/**
 * Saves the user's settings to a file of their choice and reads them back. The file is plain JSON:
 * it holds no health records, but anyone who has it can read the profile and device names in it.
 */
interface SettingsFileService {
    /** @param location where to write, as the URI the file picker returned */
    suspend fun export(location: String): Result<Unit>

    /**
     * Replaces the current settings with those in the file. Scores are not recalculated.
     *
     * @return [InvalidSettingsFileException] when the file is not a settings file this version can read
     */
    suspend fun import(location: String): Result<Unit>
}

class InvalidSettingsFileException(
    cause: Throwable? = null,
) : Exception("Not a readable settings file", cause)

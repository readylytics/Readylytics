package app.readylytics.health.core.ui.common

const val SETTINGS_FILE_MIME_TYPE = "application/json"

/** What to offer in the file picker: not every storage app reports a .json file as JSON. */
val SettingsFileMimeTypes = arrayOf(SETTINGS_FILE_MIME_TYPE, "application/octet-stream", "text/*")

package app.readylytics.health.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps the app shell and the adapters on `core:model` ports instead of each other's concrete classes. */
class PortBoundaryTest {
    @Test
    fun `app domain does not import androidx or workers`() {
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.domain..") }
                .importsStartingWith("androidx.", "app.readylytics.health.workers.")

        assertEquals("app/domain must stay free of infrastructure", emptyList<String>(), violations)
    }

    @Test
    fun `concrete SettingsRepository is only used by its own package and Hilt`() {
        val concrete = "app.readylytics.health.data.preferences.SettingsRepository"
        // Restoring a backup writes the whole DataStore proto in one batchUpdate call. That is an
        // adapter-level operation with no port, so this file keeps the concrete type.
        val exempt = setOf("RestorePreferencesApplier.kt")
        val violations =
            mainFiles { file ->
                !file.hasPackage("app.readylytics.health.data.preferences..") &&
                    !file.hasPackage("app.readylytics.health.di..") &&
                    file.nameWithExtension !in exempt
            }.filter { concrete in it.text }.map { it.nameWithExtension }

        assertEquals("Inject a core:model preferences port instead", emptyList<String>(), violations)
    }

    @Test
    fun `app ui does not import the database module`() {
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.ui..") }
                .importsStartingWith("app.readylytics.health.core.database.")

        assertEquals("app/ui must go through core:model ports", emptyList<String>(), violations)
    }

    @Test
    fun `feature modules use the Health Connect SDK only for permissions and settings links`() {
        val allowed =
            setOf(
                "ActivityVolumeSection.kt",
                "DataSettings.kt",
                "OnboardingPermissionGateHelpers.kt",
                "OnboardingRoute.kt",
                "PermissionBullets.kt",
            )
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.feature..") && it.nameWithExtension !in allowed }
                .importsStartingWith("androidx.health.connect.")

        assertEquals("Read health data from Room, never from Health Connect", emptyList<String>(), violations)
    }

    @Test
    fun `feature use cases do not import the UI module`() {
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.feature..usecase..") }
                .importsStartingWith("app.readylytics.health.core.ui.")

        assertEquals("Return domain data and map it for display outside usecase", emptyList<String>(), violations)
    }

    @Test
    fun `Health Connect module does not use the database modules`() {
        val violations =
            Konsist
                .scopeFromProject()
                .files
                .filter { it.hasPackage("app.readylytics.health.core.healthconnect..") }
                .importsStartingWith(
                    "app.readylytics.health.core.database.",
                    "app.readylytics.health.core.databaseschema.",
                )

        assertEquals("Store synced data through a core:model port", emptyList<String>(), violations)
    }

    @Test
    fun `workers do not import the database modules`() {
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.workers..") }
                .importsStartingWith(
                    "app.readylytics.health.core.database.",
                    "app.readylytics.health.core.databaseschema.",
                )

        assertEquals("Workers only schedule and report; reach storage through ports", emptyList<String>(), violations)
    }

    @Test
    fun `app does not touch entities or the database class`() {
        assertEquals(
            "Reach storage through a core:model port",
            emptyList<String>(),
            appFiles().importsStartingWith(
                "app.readylytics.health.core.databaseschema.",
                "app.readylytics.health.core.database.data.local.HealthDatabase",
            ),
        )
    }

    @Test
    fun `only startup, wiring and migration use the database module`() {
        // The database key and schema are prepared here before any port can be served.
        val startup = setOf("MainActivity.kt", "HealthDashboardApplication.kt")
        val violations =
            appFiles()
                .filter { it.nameWithExtension !in startup }
                .filterNot { it.hasPackage("app.readylytics.health.di..") }
                .filterNot { it.hasPackage("app.readylytics.health.data.migration..") }
                .importsStartingWith("app.readylytics.health.core.database.")

        assertEquals("Reach storage through a core:model port", emptyList<String>(), violations)
    }

    @Test
    fun `only two database files use the scoring module`() {
        // The first checks sleep eligibility, the second validates stored recommendations.
        val exempt = setOf("ScoringHistoryRepositoryImpl.kt", "WorkoutRecommendationCodec.kt")
        val violations =
            mainFiles {
                it.hasPackage("app.readylytics.health.core.database..") && it.nameWithExtension !in exempt
            }.importsStartingWith("app.readylytics.health.core.scoring.")

        assertEquals("Storage must not depend on scoring", emptyList<String>(), violations)
    }

    @Test
    fun `use cases do not live in the database module`() {
        val violations =
            mainFiles { it.hasPackage("app.readylytics.health.core.database..") }
                .flatMap { file -> file.classes().map { it.name } }
                .filter { it.endsWith("UseCase") }

        assertEquals("Move use cases to core:scoring", emptyList<String>(), violations)
    }

    private fun appFiles(): List<KoFileDeclaration> =
        mainFiles { "/app/src/main/" in it.path.replace('\\', '/') }
            .also { assertTrue("No app files found", it.isNotEmpty()) }

    private fun mainFiles(predicate: (KoFileDeclaration) -> Boolean): List<KoFileDeclaration> =
        Konsist
            .scopeFromProject()
            .files
            .filter { "/src/main/" in it.path.replace('\\', '/') }
            .filter(predicate)

    private fun List<KoFileDeclaration>.importsStartingWith(vararg prefixes: String): List<String> =
        flatMap { file ->
            file.imports
                .filter { import -> prefixes.any { import.name.startsWith(it) } }
                .map { "${file.nameWithExtension}: ${it.name}" }
        }
}

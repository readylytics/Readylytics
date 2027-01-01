package app.readylytics.health.docs

import app.readylytics.health.core.database.data.local.HealthDatabase
import app.readylytics.health.core.model.data.preferences.PhysiologyProfile
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.domain.circadian.CircadianThresholdDefaults
import app.readylytics.health.core.model.domain.scoring.LoadCoverageConfidence
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.scoring.domain.scoring.ScoringConfigFactory
import app.readylytics.health.core.scoring.domain.scoring.components.Phase
import app.readylytics.health.core.scoring.domain.scoring.components.SleepArchitectureTargetFactory
import app.readylytics.health.core.scoring.domain.scoring.components.SleepArchitectureTargets
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Drift-detection between the scoring engine's numeric source of truth and the user-facing
 * documentation (ABOUT.md, in-app About strings, DATA_FLOW.md). Per `.claude/CLAUDE.md`'s
 * Documentation Synchronization Rule, a PR changing any of these constants must update the
 * corresponding documentation in the same PR — this test fails if they drift apart.
 */
class DocumentationDriftTest {
    private val aboutMd = readRepoFile("ABOUT.md")
    private val publicAboutMd = readRepoFile("docs/about.md")
    private val aboutStringsXml = readRepoFile("feature/about/src/main/res/values/strings.xml")
    private val aboutContributorsSource =
        readRepoFile("feature/about/src/main/kotlin/app/readylytics/health/feature/about/ContributorsSection.kt")
    private val aboutAppInfoSource =
        readRepoFile("feature/about/src/main/kotlin/app/readylytics/health/feature/about/AppInfoSection.kt")
    private val aboutScreenSource =
        readRepoFile("feature/about/src/main/kotlin/app/readylytics/health/feature/about/AboutScreen.kt")
    private val aboutStageLessResource =
        Regex(
            """<string\s+name="about_stage_less_reweight"[^>]*>(.*?)</string>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(aboutStringsXml)?.groupValues?.get(1)
            ?: error("Missing about_stage_less_reweight resource")
    private val stringsXml =
        listOf(
            "app/src/main/res/values/strings.xml",
            "core/ui/src/main/res/values/strings.xml",
            "feature/about/src/main/res/values/strings.xml",
            "feature/insights/src/main/res/values/strings.xml",
            "feature/sleep/src/main/res/values/strings.xml",
            "feature/workouts/src/main/res/values/strings.xml",
            "feature/vitals/src/main/res/values/strings.xml",
            "feature/dashboard/src/main/res/values/strings.xml",
            "feature/settings/src/main/res/values/strings.xml",
            "feature/onboarding/src/main/res/values/strings.xml",
        ).mapNotNull { path ->
            listOf(File(path), File("../$path"), File("../../$path")).firstOrNull { it.exists() }?.readText()
        }.joinToString("\n")
    private val customizationMd = readRepoFile("docs/customization.md")
    private val dataFlowMd = readRepoFile("internal-docs/DATA_FLOW.md")
    private val privacyMd = readRepoFile("docs/privacy.md")
    private val settingsStringsXml = readRepoFile("feature/settings/src/main/res/values/strings.xml")
    private val coreUiStringsXml = readRepoFile("core/ui/src/main/res/values/strings.xml")
    private val buildGradleKts = readRepoFile("app/build.gradle.kts")
    private val configFactory = ScoringConfigFactory()

    @Test
    fun `sleep score weights match ABOUT md`() {
        val profile = SleepScoreWeightProfile.BALANCED
        assertEquals(0.40f, profile.durationWeight)
        assertEquals(0.20f, profile.architectureWeight)
        assertEquals(0.25f, profile.restorationWeight)
        assertEquals(0.15f, profile.fragmentationWeight)

        assertTrue(aboutMd.contains("Duration (40%)"))
        assertTrue(aboutMd.contains("Architecture (20%)"))
        assertTrue(aboutMd.contains("Restoration (25%)"))
        assertTrue(aboutMd.contains("Fragmentation (15%)"))
    }

    @Test
    fun `fragmentation and regularity are documented`() {
        assertTrue(aboutMd.contains("Sleep Regularity"))
        assertTrue(aboutMd.contains("WASO"))
        assertTrue(stringsXml.contains("Fragmentation"))
    }

    @Test
    fun `stage-less sleep scoring is synchronized across About surfaces`() {
        val requiredStageLessPhrases =
            listOf(
                "raw session span",
                "renormalizes",
                "Duration and Restoration",
            )

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "about_stage_less_reweight" to aboutStageLessResource,
        )) {
            for (phrase in requiredStageLessPhrases) {
                assertTrue(text.contains(phrase), "$surface must contain '$phrase'")
            }
        }
    }

    @Test
    fun `stage-less About resource is rendered by the About screen`() {
        assertTrue(
            aboutContributorsSource.contains("stringResource(R.string.about_stage_less_reweight)"),
            "ContributorsSection must render about_stage_less_reweight",
        )
        assertTrue(
            aboutScreenSource.contains("item { ContributorsSection() }"),
            "AboutScreen must include ContributorsSection in its rendered content",
        )
    }

    @Test
    fun `readiness weights and emergency caps match ABOUT md and strings`() {
        assertEquals(0.4f, ScoringConstants.Readiness.WEIGHT_RESTORATION)
        assertEquals(0.3f, ScoringConstants.Readiness.WEIGHT_SLEEP)
        assertEquals(0.3f, ScoringConstants.Readiness.WEIGHT_LOAD)
        assertEquals(50f, ScoringConstants.Readiness.ILLNESS_MAX_SCORE)

        assertTrue(aboutMd.contains("0.4 × Restoration"))
        assertTrue(aboutMd.contains("0.3 × Sleep Score"))
        assertTrue(aboutMd.contains("0.3 × Load Score"))
        assertTrue(stringsXml.contains("0.4 × Restoration"))
        assertTrue(stringsXml.contains("0.3 × Sleep Score"))
        assertTrue(stringsXml.contains("0.3 × Load Score"))

        assertTrue(aboutMd.contains("caps it at 50"))
        assertTrue(stringsXml.contains("caps it at 50"))
        assertTrue(aboutMd.contains("Strong recovery signals do not cap Readiness"))
        assertTrue(stringsXml.contains("Strong recovery signals do not cap Readiness"))
    }

    @Test
    fun `training readiness formulas parameters and fallback match every About surface`() {
        assertEquals(100f, SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE)
        assertEquals(75f, SettingsDefaults.MIN_TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE)
        assertEquals(175f, SettingsDefaults.MAX_TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE)
        assertEquals(5f, SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE_STEP)
        assertEquals(0.90f, SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT)
        assertEquals(0.80f, SettingsDefaults.MIN_TRAINING_READINESS_LOAD_BALANCE_WEIGHT)
        assertEquals(1f, SettingsDefaults.MAX_TRAINING_READINESS_LOAD_BALANCE_WEIGHT)
        assertEquals(0.01f, SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT_STEP)

        val requiredCopy =
            listOf(
                "AcuteLoadRecovery = clamp(100 * exp(-ResidualFatigue / S), 0, 100)",
                "TrainingLoadReadiness = clamp(w * LoadScore + (1 - w) * AcuteLoadRecovery, 0, 100)",
                "TrainingReadiness = existingReadinessCalculator(Restoration, Sleep, " +
                    "TrainingLoadReadiness, recoveryFlags)",
                "S default = 100; range 75..175; UI step 5",
                "w default = 0.90; range 0.80..1.00; UI step 0.01 / 1%",
                "At w = 1, Training Load Readiness preserves the source-matched Load Score",
                "When Residual Fatigue is unavailable, Acute Load Recovery is unavailable, " +
                    "Training Load Readiness equals Load Score, and Training Readiness equals Readiness",
                "The AI Advisor still uses Readiness, not Training Readiness",
            )
        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "in-app About strings" to aboutStringsXml,
        )) {
            val normalized = normalizeWhitespace(text)
            for (copy in requiredCopy) {
                assertTrue(normalized.contains(copy), "$surface must contain '$copy'")
            }
            assertTrue(
                normalized.contains("Increasing S raises Acute Load Recovery"),
                "$surface must document the S parameter direction",
            )
            assertTrue(
                normalized.contains("Increasing w gives Load Score more influence"),
                "$surface must document the w parameter direction",
            )
            assertTrue(
                normalized.contains("uses the active Strain / Training Load source"),
                "$surface must document Training Readiness source selection",
            )
        }
    }

    @Test
    fun `training readiness About resources are rendered in the score table and detail section`() {
        assertTrue(
            aboutAppInfoSource.contains("stringResource(R.string.about_score_training_readiness)"),
            "AppInfoSection must render the Training Readiness score-table resource",
        )
        assertTrue(
            aboutContributorsSource.contains("stringResource(R.string.about_header_training_readiness)"),
            "ContributorsSection must render the Training Readiness detail section",
        )
        assertTrue(
            aboutContributorsSource.contains("stringResource(R.string.about_training_readiness_formula_acute)"),
            "ContributorsSection must render the Training Readiness formulas",
        )
    }

    @Test
    fun `circadian thresholds match per-profile defaults`() {
        assertEquals(20, CircadianThresholdDefaults.getProfileDefault(PhysiologyProfile.ATHLETE))
        assertEquals(30, CircadianThresholdDefaults.getProfileDefault(PhysiologyProfile.ACTIVE))
        assertEquals(45, CircadianThresholdDefaults.getProfileDefault(PhysiologyProfile.SEDENTARY))

        for (text in listOf(aboutMd, stringsXml)) {
            assertTrue(text.contains("±20"), "expected ±20 minutes (Athlete) in doc")
            assertTrue(text.contains("±30"), "expected ±30 minutes (Active) in doc")
            assertTrue(text.contains("±45"), "expected ±45 minutes (Sedentary) in doc")
        }
    }

    @Test
    fun `load curve sweet spot and decay constant match ABOUT md and strings`() {
        assertEquals(1.3f, ScoringConstants.Strain.SR_SWEET_SPOT_MAX)
        assertEquals(2.5f, ScoringConstants.Strain.QUADRATIC_PENALTY_K)

        assertTrue(aboutMd.contains("sr ≤ 1.3 → 100"))
        assertTrue(aboutMd.contains("100 × exp(−2.5 × (sr − 1.3)²)"))
        assertTrue(stringsXml.contains("sr ≤ 1.3 → 100"))
        assertTrue(stringsXml.contains("100 × exp(−2.5 × (sr − 1.3)²)"))
    }

    @Test
    fun `age-banded deep and REM sleep targets match ABOUT md table`() {
        assertAgeBandInAboutMd("18–29", SleepArchitectureTargetFactory.create(25))
        assertAgeBandInAboutMd("30–49", SleepArchitectureTargetFactory.create(40))
        assertAgeBandInAboutMd("50–59", SleepArchitectureTargetFactory.create(55))
        assertAgeBandInAboutMd("60+", SleepArchitectureTargetFactory.create(70))
    }

    private fun assertAgeBandInAboutMd(
        ageRangeLabel: String,
        targets: app.readylytics.health.core.scoring.domain.scoring.components.SleepArchitectureTargets,
    ) {
        val row = aboutMd.lineSequence().firstOrNull { it.contains("| $ageRangeLabel") }
        assertTrue(row != null, "expected a table row for age range $ageRangeLabel in ABOUT.md")
        val parts = row.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        val deepPercent = parts[1].removeSuffix("%").toFloat() / 100f
        val remPercent = parts[2].removeSuffix("%").toFloat() / 100f
        val tolerance =
            AGE_BAND_TOLERANCES[ageRangeLabel]
                ?: error("No tolerance defined for age band $ageRangeLabel")
        assertEquals(targets.deepPercentage, deepPercent, tolerance, "Deep target mismatch for $ageRangeLabel")
        assertEquals(targets.remPercentage, remPercent, tolerance, "REM target mismatch for $ageRangeLabel")
    }

    @Test
    fun `sleeping HR percentile default matches ABOUT md and strings`() {
        assertEquals(5, SettingsDefaults.RESTING_HR_PERCENTILE)
        assertTrue(aboutMd.contains("default 5%"))
        assertTrue(stringsXml.contains("default 5%"))
    }

    @Test
    fun `phase boundaries match ABOUT md and strings session-count model`() {
        assertEquals(6, Phase.CALIBRATION_MAX_SESSIONS)
        assertEquals(20, Phase.EARLY_BASELINE_MAX_SESSIONS)
        assertEquals(59, Phase.MATURING_MAX_SESSIONS)

        for (text in listOf(aboutMd, stringsXml)) {
            assertTrue(
                text.contains("0-6 valid nights") || text.contains("0–6 valid nights"),
                "expected Calibration 0-6 valid nights in doc",
            )
            assertTrue(text.contains("7-20 nights") || text.contains("7–20"), "expected Early Baseline 7-20 in doc")
            assertTrue(text.contains("21-59 nights") || text.contains("21–59"), "expected Maturing 21-59 in doc")
            assertTrue(text.contains("60+ nights") || text.contains("60+"), "expected Mature 60+ in doc")
        }
    }

    @Test
    fun `calibration docs say headline scores are hidden until seven valid nights`() {
        for (text in listOf(aboutMd, stringsXml)) {
            val normalized = normalizeWhitespace(text)
            assertTrue(normalized.contains("0-6 valid nights") || normalized.contains("0–6 valid nights"))
            assertTrue(normalized.contains("Sleep Score, Load Score, and Readiness stay hidden"))
            assertTrue(normalized.contains("at least 7 valid nights"))
        }
    }

    @Test
    fun `HRV sensitivity tiers match per-profile saturation Z and ABOUT md and strings`() {
        assertEquals(1.2f, configFactory.hrvSaturationZForProfile(PhysiologyProfile.ATHLETE))
        assertEquals(1.5f, configFactory.hrvSaturationZForProfile(PhysiologyProfile.ACTIVE))
        assertEquals(2.0f, configFactory.hrvSaturationZForProfile(PhysiologyProfile.SEDENTARY))

        for (text in listOf(aboutMd, stringsXml)) {
            assertTrue(text.contains("±1.2"), "expected ±1.2 (Athlete HRV sensitivity) in doc")
            assertTrue(text.contains("±1.5"), "expected ±1.5 (Active HRV sensitivity) in doc")
            assertTrue(text.contains("±2.0"), "expected ±2.0 (Sedentary HRV sensitivity) in doc")
        }
    }

    @Test
    fun `load source defaults match ABOUT md and strings`() {
        assertEquals(LoadSourceMode.WORKOUT_ONLY, SettingsDefaults.STRAIN_LOAD_SOURCE_MODE)
        assertEquals(LoadSourceMode.EVERYDAY_HEART_RATE, SettingsDefaults.RAS_SOURCE_MODE)

        for (text in listOf(aboutMd, stringsXml)) {
            val normalized = normalizeWhitespace(text)
            assertTrue(text.contains("Strain / Training Load source"), "expected strain source label in doc")
            assertTrue(normalized.contains("default: **Workout only**"), "expected strain default in doc")
            assertTrue(normalized.contains("default: **Everyday heart-rate load**"), "expected RAS default in doc")
            assertTrue(
                normalized.contains("Readiness always uses this source"),
                "expected Readiness-source link in doc",
            )
            assertTrue(text.contains("exactly once"), "expected workout-TRIMP-once rule in doc")
            assertTrue(
                text.contains("Existing users upgrading") || text.contains("existing-user"),
                "expected existing-user RAS bootstrap note in doc",
            )
        }
    }

    @Test
    fun `activity score docs keep RAS independent from readiness load`() {
        assertTrue(aboutMd.contains("PAI-style motivational activity metric"))
        assertTrue(aboutMd.contains("RAS never feeds Readiness"))

        for (text in listOf(aboutMd, stringsXml)) {
            val normalized = normalizeWhitespace(text)
            assertTrue(normalized.contains("RAS source never affects Readiness"))
            assertTrue(normalized.contains("daily and 7-day total RAS only"))
        }
    }

    @Test
    fun `everyday load coverage confidence thresholds match ABOUT md and strings`() {
        assertEquals(
            listOf(
                LoadCoverageConfidence.NONE,
                LoadCoverageConfidence.LOW,
                LoadCoverageConfidence.MEDIUM,
                LoadCoverageConfidence.HIGH,
            ),
            LoadCoverageConfidence.values().toList(),
        )

        for (text in listOf(aboutMd, stringsXml)) {
            assertTrue(text.contains("coverageMinutes"), "expected coverageMinutes terminology in doc")
            assertTrue(text.contains("validBucketCount"), "expected validBucketCount terminology in doc")
            assertTrue(text.contains("0 → **None**"), "expected None confidence boundary in doc")
            assertTrue(text.contains("1–179 → **Low**"), "expected Low confidence boundary in doc")
            assertTrue(text.contains("180–479 → **Medium**"), "expected Medium confidence boundary in doc")
            assertTrue(text.contains("480+ → **High**"), "expected High confidence boundary in doc")
            assertTrue(text.contains("at least 180 coverage minutes"), "expected 180-minute validity threshold in doc")
            assertTrue(text.contains("Zone 0"), "expected Zone 0 exclusion-from-TRIMP rule in doc")
        }
    }

    @Test
    fun `everyday HR load path documented in DATA_FLOW md`() {
        assertTrue(dataFlowMd.contains("EverydayHeartRateLoadCalculator"))
        assertTrue(dataFlowMd.contains("LoadSourceSelector"))
        assertTrue(dataFlowMd.contains("everydayCoverageMinutes"))
    }

    @Test
    fun `package root in DATA_FLOW md matches actual source root`() {
        assertTrue(dataFlowMd.contains("app/src/main/kotlin/app/readylytics/health/"))
        assertFalse(dataFlowMd.contains("com/gregor/lauritz/healthdashboard"))
    }

    @Test
    fun `no surface mentions retired Shift Worker or General population profiles`() {
        for (text in listOf(aboutMd, stringsXml, dataFlowMd)) {
            assertFalse(text.contains("Shift Worker", ignoreCase = true))
            assertFalse(text.contains("General population", ignoreCase = true))
        }
    }

    @Test
    fun `governance docs declare the same minSdk and targetSdk as app build gradle kts`() {
        val minSdk =
            Regex("""minSdk\s*=\s*(\d+)""").find(buildGradleKts)?.groupValues?.get(1)
                ?: error("could not find minSdk in app/build.gradle.kts")
        val targetSdk =
            Regex("""targetSdk\s*=\s*(\d+)""").find(buildGradleKts)?.groupValues?.get(1)
                ?: error("could not find targetSdk in app/build.gradle.kts")

        for (path in GOVERNANCE_DOC_PATHS) {
            val text = readRepoFile(path)
            assertTrue(
                text.contains("minSdk=$minSdk, targetSdk=$targetSdk"),
                "expected $path to declare minSdk=$minSdk, targetSdk=$targetSdk",
            )
        }
    }

    @Test
    fun `HealthDatabase version is reflected in DATA_FLOW md`() {
        val version = HealthDatabase.DATABASE_VERSION

        assertTrue(
            dataFlowMd.contains("version = $version"),
            "expected internal-docs/DATA_FLOW.md to mention Room schema version $version",
        )
        assertTrue(
            dataFlowMd.contains("Room migration chain ends at v6"),
            "expected internal-docs/DATA_FLOW.md to record that the pre-bridge Room migration " +
                "chain ends at v6",
        )
        // The external SQLCipher migration (V7DatabaseMigrator) only ever bridged v6->v7 — that
        // is a fixed historical fact, not something that grows with DATABASE_VERSION. Versions
        // beyond 7 (this one included, via MIGRATION_7_8) are owned by ordinary Room migrations,
        // so this assertion intentionally checks the fixed "v7", not the current $version.
        assertTrue(
            dataFlowMd.contains("external migration owns v7"),
            "expected internal-docs/DATA_FLOW.md to record that the external migration owns v7",
        )
        // Task 7 corrected a component-inventory row that had been left at "v17"/"17 entities"
        // since before schema v18/v19 shipped. Guard against that staleness recurring.
        assertFalse(
            dataFlowMd.contains("Room DB (v17)") || dataFlowMd.contains("17 entities"),
            "internal-docs/DATA_FLOW.md must not reference the stale pre-Task-7 schema version/entity count",
        )
        assertTrue(
            dataFlowMd.contains("Room DB (v$version)"),
            "expected internal-docs/DATA_FLOW.md's component-inventory row to name the current schema version",
        )
    }

    @Test
    fun `every profile name in ABOUT md exists in strings xml`() {
        for (profile in listOf("Athlete", "Active", "Sedentary")) {
            assertTrue(aboutMd.contains("**$profile**"), "ABOUT.md should describe profile $profile")
            assertTrue(stringsXml.contains(profile), "strings.xml should reference profile $profile")
        }
    }

    @Test
    fun `workout GPS and route details documentation is synchronized across About surfaces and DATA_FLOW md`() {
        val requiredRoutePhrases =
            listOf(
                "Douglas-Peucker",
                "Canvas",
                "workout_route_points",
            )

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "DATA_FLOW.md" to dataFlowMd,
        )) {
            for (phrase in requiredRoutePhrases) {
                assertTrue(text.contains(phrase), "$surface must contain '$phrase'")
            }
        }
    }

    /**
     * User-facing surfaces that document the Residual Fatigue parameters: the two About pages, the
     * public customization guide, and the in-app Advanced Settings copy.
     */
    private val residualFatigueSurfaces
        get() =
            listOf(
                "ABOUT.md" to aboutMd,
                "docs/about.md" to publicAboutMd,
                "docs/customization.md" to customizationMd,
                "strings.xml" to stringsXml,
            )

    @Test
    fun `residual fatigue defaults and bounds match documented numbers`() {
        assertEquals(24f, SettingsDefaults.RESIDUAL_FATIGUE_HALF_LIFE_HOURS)
        assertEquals(6f, SettingsDefaults.MIN_RESIDUAL_FATIGUE_HALF_LIFE_HOURS)
        assertEquals(96f, SettingsDefaults.MAX_RESIDUAL_FATIGUE_HALF_LIFE_HOURS)
        assertEquals(1.0f, SettingsDefaults.RESIDUAL_FATIGUE_GAIN)
        assertEquals(0.1f, SettingsDefaults.MIN_RESIDUAL_FATIGUE_GAIN)
        assertEquals(5.0f, SettingsDefaults.MAX_RESIDUAL_FATIGUE_GAIN)

        for ((surface, text) in residualFatigueSurfaces) {
            val normalized = normalizeWhitespace(text)
            assertTrue(normalized.contains("24 h"), "$surface must document the 24 h half-life default")
            assertTrue(normalized.contains("6–96 h"), "$surface must document the 6–96 h half-life bounds")
            assertTrue(normalized.contains("0.1–5.0"), "$surface must document the 0.1–5.0 gain bounds")
            assertTrue(normalized.contains("1.0 gain") || normalized.contains("default 1.0"))
        }
    }

    @Test
    fun `residual fatigue surfaces document its workout-only Training Readiness role`() {
        val surfaces =
            listOf(
                "ABOUT.md" to aboutMd,
                "docs/about.md" to publicAboutMd,
                "docs/customization.md" to customizationMd,
                "feature/settings strings.xml" to settingsStringsXml,
                "DATA_FLOW.md" to dataFlowMd,
            )
        for ((surface, text) in surfaces) {
            val normalized = normalizeWhitespace(text)
            assertTrue(
                normalized.contains("workout-only"),
                "$surface must state that Residual Fatigue is workout-only",
            )
            assertTrue(
                normalized.contains("feeds Training Readiness when available"),
                "$surface must state that Residual Fatigue feeds Training Readiness when available",
            )
            assertTrue(
                normalized.contains("does not modify legacy Readiness"),
                "$surface must state that Residual Fatigue does not modify legacy Readiness",
            )
        }
    }

    @Test
    fun `no public score copy calls residual fatigue shadow mode`() {
        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "docs/customization.md" to customizationMd,
            "in-app About strings" to aboutStringsXml,
            "Settings strings" to settingsStringsXml,
            "core UI strings" to coreUiStringsXml,
        )) {
            assertFalse(
                text.contains("shadow mode", ignoreCase = true),
                "$surface must not call the metric shadow mode",
            )
            assertFalse(
                text.contains("shadow-only", ignoreCase = true),
                "$surface must not call the metric shadow-only",
            )
        }
    }

    /**
     * The profile-independent multiplier claim. It is true rather than aspirational only because the
     * DataStore migration normalizes the legacy per-profile defaults (1.35 Active / 1.75 Sedentary) to
     * 1.0 for users onboarded before the change — see `TrimpMigrationHelper.migrateRasCalibration` and
     * DATA_FLOW.md "Banister multiplier normalization". Without that migration every onboarded user
     * would still be running the old profile default and the documented claim would be false.
     */
    @Test
    fun `banister multiplier is profile-independent and documented as such`() {
        for (profile in PhysiologyProfile.values()) {
            assertEquals(1.0f, profile.banisterMultiplier, "profile $profile must ship multiplier 1.0")
        }

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "docs/customization.md" to customizationMd,
            "DATA_FLOW.md" to dataFlowMd,
        )) {
            val normalized = normalizeWhitespace(text)
            assertTrue(
                normalized.contains("1.0 for every physiology profile") ||
                    normalized.contains("1.0 for every profile"),
                "$surface must document the profile-independent Banister multiplier",
            )
        }
    }

    @Test
    fun `TRIMP dead zone constant matches documented numbers across About surfaces and DATA_FLOW md`() {
        assertEquals(5f, ScoringConstants.Trimp.MIN_HR_ABOVE_RHR_BPM)

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "DATA_FLOW.md" to dataFlowMd,
        )) {
            val normalized = normalizeWhitespace(text)
            assertTrue(
                normalized.contains("TRIMP dead zone"),
                "$surface must mention the TRIMP dead zone",
            )
            assertTrue(
                normalized.contains("5bpm") || normalized.contains("5 bpm"),
                "$surface must document the 5bpm TRIMP dead zone",
            )
        }
    }

    @Test
    fun `iTRIMP fixed exponent matches documented numbers across About surfaces and DATA_FLOW md`() {
        assertEquals(2.1f, ScoringConstants.Trimp.ITRIMP_B)

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "DATA_FLOW.md" to dataFlowMd,
        )) {
            val normalized = normalizeWhitespace(text)
            assertTrue(
                normalized.contains("Manzi-inspired"),
                "$surface must describe iTRIMP as a Manzi-inspired fixed-exponent variant",
            )
            assertTrue(
                normalized.contains("2.1"),
                "$surface must document the iTRIMP fixed exponent 2.1",
            )
        }
    }

    @Test
    fun `Materko-adapted VO2max estimation caveats are documented across About surfaces`() {
        val requiredCaveatPhrases =
            listOf(
                "Materko-adapted method (experimental)",
                "not validated across the broad population",
            )

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
        )) {
            for (phrase in requiredCaveatPhrases) {
                assertTrue(text.contains(phrase), "$surface must contain '$phrase'")
            }
        }
    }

    @Test
    fun `warm-tier primitive reconstruction and zone determinism are documented in DATA_FLOW md`() {
        assertTrue(dataFlowMd.contains("reconstructSampleValues"))
        assertTrue(dataFlowMd.contains("TimestampedSamples"))
        assertTrue(dataFlowMd.contains("prefs.scoringZone()"))
        assertTrue(dataFlowMd.contains("ZoneId.systemDefault()"))
        assertTrue(dataFlowMd.contains("R2-CACHE-002"))
    }

    @Test
    fun `retention docs distinguish local cleanup from import horizon`() {
        assertTrue(privacyMd.contains("keeps existing local history without a time limit"))
        assertTrue(privacyMd.contains("10-year (3650-day) Health Connect import horizon"))
        assertFalse(privacyMd.contains("keeps history up to a 10-year (3650-day) ceiling"))
    }

    @Test
    fun `determinism docs distinguish within-tier replay from cross-tier approximation`() {
        listOf(aboutMd, publicAboutMd).forEach { text ->
            assertTrue(text.contains("repeatable within the same storage tier"))
            assertTrue(text.contains("raw-to-minute-summary recomputation can differ slightly"))
        }
    }

    @Test
    fun `HRV and RHR baseline statistical calibration constants match documentation`() {
        assertEquals(56, ScoringConstants.HRV_SIGMA_BLEND_MAX_N)
        assertEquals(56, ScoringConstants.HRV_SIGMA_WINDOW_DAYS)
        assertEquals(1.5f, ScoringConstants.Restoration.RHR_MIN_SIGMA_BPM)

        for ((surface, text) in listOf(
            "ABOUT.md" to aboutMd,
            "docs/about.md" to publicAboutMd,
            "in-app About strings" to aboutStringsXml,
            "DATA_FLOW.md" to dataFlowMd,
        )) {
            val normalized = normalizeWhitespace(text)
            assertTrue(
                normalized.contains("1.5 bpm") || normalized.contains("1.5f"),
                "$surface must document the 1.5 bpm RHR variability floor",
            )
            assertTrue(
                normalized.contains("56 nights") || normalized.contains("56-day") || normalized.contains("56"),
                "$surface must document the 56-night HRV sigma blend completion",
            )
        }
    }

    @Test
    fun `missing day handling and EWMA ramp-up documentation is synchronized`() {
        val requiredPhrases =
            listOf(
                "exponential moving averages",
                "zero TRIMP",
                "zero-initialized",
                "28 days",
                "84 days",
                "chronic load (CTL) reaches at least 5",
            )
        for (phrase in requiredPhrases) {
            assertTrue(aboutMd.contains(phrase), "ABOUT.md must contain '$phrase'")
            assertTrue(publicAboutMd.contains(phrase), "docs/about.md must contain '$phrase'")
        }
        assertTrue(dataFlowMd.contains("BuildLoadSeriesUseCase"))
        assertTrue(dataFlowMd.contains("MIN_HISTORY_DAYS_FOR_LOAD"))
    }
}

private val GOVERNANCE_DOC_PATHS =
    listOf(
        ".claude/CLAUDE.md",
        "GEMINI.md",
        "AGENTS.md",
    )

private val AGE_BAND_TOLERANCES =
    mapOf(
        "18–29" to 0.004f,
        "30–49" to 0.004f,
        "50–59" to 0.005f,
        "60+" to 0.011f,
    )

/** Collapses whitespace runs (including line wraps) to a single space for wrap-tolerant matching. */
internal fun normalizeWhitespace(text: String): String = text.replace(Regex("\\s+"), " ")

internal fun readRepoFile(pathFromRepoRoot: String): String {
    val candidates =
        listOf(
            File(pathFromRepoRoot),
            File("../$pathFromRepoRoot"),
            File("../../$pathFromRepoRoot"),
        )
    val file = candidates.firstOrNull { it.exists() }
    assertTrue(file != null, "could not locate $pathFromRepoRoot from working dir ${File(".").absolutePath}")
    return file.readText()
}

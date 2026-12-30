package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.NightCacheScope
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.util.HeartRateFormulas
import java.time.LocalDate
import javax.inject.Inject

class ResolveDailyBaselinesUseCase
    @Inject
    constructor(
        private val baselineComputer: BaselineComputer,
    ) {
        data class InitialBaselines(
            val hrMax: Float,
            val frozenHrMax: Float?,
            val frozenRasScalingFactor: Float?,
            /** Wake-up RHR for the load formulas; [ScoringConstants.DEFAULT_RHR_BPM] when unknown. */
            val rhrBaselineValue: Float,
            val frozenSnapshot: DailySummary?,
            /** [rhrBaselineValue] without the population default: null when the user has no baseline yet. */
            val personalRhrBaseline: Float?,
            val rhrSigma: Float?,
            /** Sleeping HR for recovery scoring; [ScoringConstants.DEFAULT_RHR_BPM] when unknown. */
            val sleepingHrBaselineValue: Float,
        )

        data class FinalBaselines(
            val hrvMuMssd: Float?,
            val hrvSigmaMssd: Float?,
            val rhrBpm: Float?,
            val rhrSigma: Float?,
            val sleepingHrBaselineBpm: Float?,
            val sleepingHrSigma: Float?,
        )

        suspend fun resolveInitialBaselines(
            dayMidnightMs: Long,
            nextDayMidnightMs: Long,
            prefs: UserPreferences,
            dailySummary: DailySummary?,
            sleepDayPolicy: SleepDayPolicy,
            prefetchedSessions: List<SleepSession>?,
            nightCache: NightCacheScope? = null,
        ): InitialBaselines {
            val frozenSnapshot = dailySummary?.takeIf { it.baselineCalculatedAtDate != null }
            val frozenHrMax = frozenSnapshot?.hrMax
            val frozenRasScalingFactor = frozenSnapshot?.rasScalingFactor
            val hrMax = frozenHrMax ?: HeartRateFormulas.resolveMaxHeartRate(prefs)

            // A frozen day keeps the values it was scored with, so nothing is computed for it.
            val live =
                if (frozenSnapshot == null) {
                    baselineComputer.computeHeartRateBaselinesBetween(
                        fromMs = dayMidnightMs,
                        toMs = nextDayMidnightMs,
                        percentile = prefs.restingHrPercentile,
                        restingHrWindow = prefs.restingHrWindow,
                        zoneId = sleepDayPolicy.scoringZoneId,
                        sleepDayPolicy = sleepDayPolicy,
                        prefetchedSessions = prefetchedSessions,
                        nightCache = nightCache,
                    )
                } else {
                    null
                }
            val personalRhrBaseline = frozenSnapshot?.rhrBpm ?: prefs.rhrBaselineOverride ?: live?.wakeRhr?.bpm
            val rhrBaselineValue = personalRhrBaseline ?: ScoringConstants.DEFAULT_RHR_BPM

            val sleepingHrBaselineValue =
                frozenSnapshot?.sleepingHrBaselineBpm
                    ?: live?.sleepingHrBpm
                    ?: ScoringConstants.DEFAULT_RHR_BPM

            check(hrMax > 0f) { "HR Max is missing or invalid" }
            check(rhrBaselineValue > 0f) { "RHR Baseline is missing or invalid" }
            check(sleepingHrBaselineValue > 0f) { "Sleeping HR Baseline is missing or invalid" }

            return InitialBaselines(
                hrMax = hrMax,
                frozenHrMax = frozenHrMax,
                frozenRasScalingFactor = frozenRasScalingFactor,
                rhrBaselineValue = rhrBaselineValue,
                frozenSnapshot = frozenSnapshot,
                personalRhrBaseline = personalRhrBaseline,
                rhrSigma = if (frozenSnapshot != null) frozenSnapshot.rhrSigma else live?.wakeRhr?.sigma,
                sleepingHrBaselineValue = sleepingHrBaselineValue,
            )
        }

        fun resolveFinalBaselines(
            initialBaselines: InitialBaselines,
            scoredSummary: DailySummary,
            nightWasScored: Boolean,
        ): FinalBaselines {
            val frozen = initialBaselines.frozenSnapshot
            // A scored night stores what it was really compared with (null = no prior nights). A day
            // without one stores the values its load was computed from.
            val liveRhr =
                if (nightWasScored) initialBaselines.personalRhrBaseline else initialBaselines.rhrBaselineValue
            val liveSleepingHr =
                if (nightWasScored) {
                    scoredSummary.sleepingHrBaselineBpm
                } else {
                    initialBaselines.sleepingHrBaselineValue
                }

            return FinalBaselines(
                hrvMuMssd = frozen?.hrvMuMssd ?: scoredSummary.hrvMuMssd,
                hrvSigmaMssd = frozen?.hrvSigmaMssd ?: scoredSummary.hrvSigmaMssd,
                rhrBpm = if (frozen != null) frozen.rhrBpm else liveRhr,
                rhrSigma = frozen?.rhrSigma ?: initialBaselines.rhrSigma,
                sleepingHrBaselineBpm = if (frozen != null) frozen.sleepingHrBaselineBpm else liveSleepingHr,
                sleepingHrSigma = frozen?.sleepingHrSigma ?: scoredSummary.sleepingHrSigma,
            )
        }
    }

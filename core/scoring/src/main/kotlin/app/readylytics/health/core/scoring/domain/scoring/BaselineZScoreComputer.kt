package app.readylytics.health.core.scoring.domain.scoring

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Computes HRV and RHR Z-scores against historical or frozen baselines. "RHR" here is the sleeping
 * HR; the user's RHR baseline override describes the wake-up resting HR and does not apply.
 */
@Singleton
class BaselineZScoreComputer
    @Inject
    constructor(
        private val scoringCalculator: ScoringCalculator,
    ) {
        data class ZScoreResults(
            val zHrv: Float?,
            val zRhr: Float?,
            val rhrDeltaBpm: Float?,
        )

        data class HrvZScoreParams(
            val sessionHrvSamples: List<Float>,
            val currentHrvMean: Float,
            val muHrvHistory: List<Float>,
            val effectiveSigmaHistory: List<Float>,
            val sigmaPrior: Float,
            val frozenHrvMu: Float? = null,
            val frozenHrvSigma: Float? = null,
            val hrvBaselineOverride: Float? = null,
        )

        data class RhrZScoreParams(
            val currentNocturnalRhr: Int?,
            val rhrValues: List<Int>,
            val frozenRhr: Float? = null,
            val effectiveRhrSigma: Float? = null,
            /** Rounded baseline, used only for the display delta (rhr - baseline). */
            val baselineSleepingHr: Int = 0,
            /**
             * Unrounded live baseline (nadir median). Mirrors the unrounded `frozenRhr` so a live
             * pass and a frozen replay of the same night use the identical mu. Only honored when
             * [rhrValues] has prior nights; with no prior nights the z-score stays null (calibrating).
             */
            val liveBaselineRhr: Float? = null,
        )

        fun computeHrvZScore(params: HrvZScoreParams): Float? {
            if (params.sessionHrvSamples.isNotEmpty()) {
                return scoringCalculator.computeHrvZScore(
                    params.currentHrvMean,
                    params.muHrvHistory,
                    params.effectiveSigmaHistory,
                    params.sigmaPrior,
                    baselineOverride = params.hrvBaselineOverride,
                    frozenLnMu = params.frozenHrvMu,
                    frozenLnSigma = params.frozenHrvSigma,
                )
            }
            return null
        }

        fun computeRhrZScore(params: RhrZScoreParams): Float? {
            val rhr = params.currentNocturnalRhr ?: return null
            val effectiveBaseline =
                params.frozenRhr
                    ?: params.liveBaselineRhr?.takeIf { params.rhrValues.isNotEmpty() }
            return scoringCalculator.computeRhrZScore(
                rhr.toFloat(),
                params.rhrValues,
                effectiveBaseline,
                params.effectiveRhrSigma,
            )
        }

        fun computeZScores(
            hrvParams: HrvZScoreParams,
            rhrParams: RhrZScoreParams,
        ): ZScoreResults {
            val zHrv = computeHrvZScore(hrvParams)
            val zRhr = computeRhrZScore(rhrParams)
            val rhrDeltaBpm =
                rhrParams.currentNocturnalRhr?.let {
                    it.toFloat() - rhrParams.baselineSleepingHr.toFloat()
                }
            return ZScoreResults(
                zHrv = zHrv,
                zRhr = zRhr,
                rhrDeltaBpm = rhrDeltaBpm,
            )
        }
    }

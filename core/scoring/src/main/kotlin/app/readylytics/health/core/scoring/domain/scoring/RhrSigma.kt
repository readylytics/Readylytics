package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.util.stdevOrNull

/**
 * Spread of a nightly heart-rate population, floored at the RHR minimum. Null below two nights.
 *
 * This is the only place the floor is applied: once, where a sigma is computed from a population
 * (live or backfill). Persisted/frozen sigmas are read back as stored, never re-floored, so a
 * frozen day reproduces the sigma it was scored against.
 */
internal fun List<Int>.flooredRhrSigma(): Float? =
    takeIf { it.size > 1 }
        ?.stdevOrNull()
        ?.coerceAtLeast(ScoringConstants.Restoration.RHR_MIN_SIGMA_BPM)

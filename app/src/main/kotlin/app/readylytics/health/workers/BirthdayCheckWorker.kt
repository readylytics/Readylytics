package app.readylytics.health.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.readylytics.health.core.model.domain.preferences.PhysiologySettings
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.util.ageInYears
import app.readylytics.health.core.model.domain.util.logE
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate

@HiltWorker
class BirthdayCheckWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val userPreferencesReader: UserPreferencesReader,
        private val physiologySettings: PhysiologySettings,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val prefs = userPreferencesReader.userPreferences.first()
            // Skip if birthday was never configured
            if (!prefs.isBirthdayConfigured || prefs.birthDate == null) {
                return Result.success()
            }

            return try {
                val birthDate = LocalDate.parse(prefs.birthDate)
                val newAge = ageInYears(birthDate, LocalDate.now(clock))
                if (newAge != prefs.age) {
                    physiologySettings.updateAge(newAge)
                }
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE("BirthdayCheckWorker", e) { "Birthday check failed" }
                Result.failure()
            }
        }
    }

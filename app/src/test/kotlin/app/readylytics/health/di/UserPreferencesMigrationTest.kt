package app.readylytics.health.di

import android.content.Context
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.data.preferences.UserPreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
class UserPreferencesMigrationTest {
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `an update forgets the retired backup folder and password and keeps the settings`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val before =
                UserPreferencesSerializer.defaultValue
                    .toBuilder()
                    .setBackupDirectoryUri("content://folder")
                    .setBackupPasswordHash("ciphertext")
                    .setStepGoal(7_777)
                    .build()
            val file = context.dataStoreFile("user_preferences.pb")
            file.parentFile?.mkdirs()
            file.writeBytes(before.toByteArray())

            val after = DataStoreModule.provideUserPreferencesDataStore(context, scope).data.first()

            assertFalse(after.hasBackupDirectoryUri())
            assertFalse(after.hasBackupPasswordHash())
            assertEquals(7_777, after.stepGoal)
        }
}

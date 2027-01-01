package app.readylytics.health.di

import android.content.Context
import app.readylytics.health.core.model.domain.crashreport.CrashReportStore
import app.readylytics.health.core.model.domain.crashreport.RecalcDiagnosticStore
import app.readylytics.health.core.model.domain.date.ScoringZoneClock
import app.readylytics.health.core.model.domain.logcat.LogcatCaptureStore
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.model.domain.util.ResourceProvider
import app.readylytics.health.data.crashreport.CrashReportStoreImpl
import app.readylytics.health.data.crashreport.RecalcDiagnosticStoreImpl
import app.readylytics.health.data.logcat.LogcatCaptureStoreImpl
import app.readylytics.health.data.preferences.settingsfile.SettingsFileServiceImpl
import app.readylytics.health.data.security.MasterKeyProvisioner
import app.readylytics.health.data.security.StrongBoxMasterKeyProvisioner
import app.readylytics.health.util.SecureFileLogSink
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ReleaseLogSink

@Module
@InstallIn(SingletonComponent::class)
abstract class UtilModule {
    @Binds
    @Singleton
    abstract fun bindResourceProvider(impl: AndroidResourceProvider): ResourceProvider

    @Binds
    @Singleton
    abstract fun bindSettingsFileService(impl: SettingsFileServiceImpl): SettingsFileService

    @Binds
    @Singleton
    abstract fun bindCrashReportStore(impl: CrashReportStoreImpl): CrashReportStore

    @Binds
    @Singleton
    abstract fun bindRecalcDiagnosticStore(impl: RecalcDiagnosticStoreImpl): RecalcDiagnosticStore

    @Binds
    @Singleton
    abstract fun bindLogcatCaptureStore(impl: LogcatCaptureStoreImpl): LogcatCaptureStore

    @Binds
    @Singleton
    abstract fun bindEncryptionManager(
        impl: app.readylytics.health.data.security.EncryptionManager,
    ): app.readylytics.health.core.model.domain.security.EncryptionManager

    @Binds
    @Singleton
    abstract fun bindMasterKeyProvisioner(impl: StrongBoxMasterKeyProvisioner): MasterKeyProvisioner

    companion object {
        @Provides
        @Singleton
        fun provideScoringZoneClock(): ScoringZoneClock = ScoringZoneClock(Clock.systemDefaultZone())

        @Provides
        fun provideClock(clock: ScoringZoneClock): Clock = clock

        @Provides
        @Singleton
        @ReleaseLogSink
        fun provideReleaseLogSink(
            @ApplicationContext context: Context,
            clock: Clock,
        ): SecureFileLogSink =
            SecureFileLogSink(
                context = context,
                maxFileSize = SecureFileLogSink.DEFAULT_MAX_FILE_SIZE_BYTES,
                maxBackups = SecureFileLogSink.DEFAULT_MAX_BACKUPS,
                clock = clock,
            )
    }
}

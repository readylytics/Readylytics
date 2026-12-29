package app.readylytics.health.di

import android.content.Context
import androidx.work.WorkManager
import app.readylytics.health.core.database.data.migration.DatabaseReadinessGate
import app.readylytics.health.core.model.domain.crashreport.RecalcDiagnosticRecorder
import app.readylytics.health.core.model.domain.migration.DatabaseReadinessInspector
import app.readylytics.health.core.model.workers.WorkerScheduler
import app.readylytics.health.domain.migration.DatabaseMigrationController
import app.readylytics.health.workers.DatabaseMigrationControllerImpl
import app.readylytics.health.workers.RecalcDiagnosticRecorderImpl
import app.readylytics.health.workers.WorkerSchedulerImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkerModule {
    @Binds
    @Singleton
    abstract fun bindWorkerScheduler(impl: WorkerSchedulerImpl): WorkerScheduler

    @Binds
    @Singleton
    abstract fun bindDatabaseMigrationController(impl: DatabaseMigrationControllerImpl): DatabaseMigrationController

    @Binds
    @Singleton
    abstract fun bindDatabaseReadinessInspector(impl: DatabaseReadinessGate): DatabaseReadinessInspector

    @Binds
    @Singleton
    abstract fun bindRecalcDiagnosticRecorder(impl: RecalcDiagnosticRecorderImpl): RecalcDiagnosticRecorder

    companion object {
        @Provides
        @Singleton
        fun provideWorkManager(
            @ApplicationContext context: Context,
        ): WorkManager = WorkManager.getInstance(context)
    }
}

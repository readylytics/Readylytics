package app.readylytics.health.core.model.domain.util

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogContext(
    val sessionId: String? = null,
    /** Bounded structured context; the only context a release sink emits (SEC-101). */
    val fields: DiagnosticFields? = null,
)

interface DomainLogSink {
    fun isLoggable(level: LogLevel, tag: String): Boolean = true

    fun log(
        level: LogLevel,
        tag: String,
        message: String,
        throwable: Throwable?,
        context: LogContext
    )
}

object DomainLogger {
    private object NoOpSink : DomainLogSink {
        override fun log(
            level: LogLevel,
            tag: String,
            message: String,
            throwable: Throwable?,
            context: LogContext
        ) = Unit
    }

    @Volatile
    @PublishedApi
    internal var sink: DomainLogSink = NoOpSink

    fun installSink(newSink: DomainLogSink) {
        sink = newSink
    }

    inline fun log(
        level: LogLevel,
        tag: String,
        throwable: Throwable? = null,
        context: LogContext = LogContext(),
        msg: () -> String
    ) {
        if (sink.isLoggable(level, tag)) {
            sink.log(level, tag, msg(), throwable, context)
        }
    }
}

class ScopedLogger(val tag: String, val context: LogContext) {
    inline fun info(msg: () -> String) =
        DomainLogger.log(LogLevel.INFO, tag, context = context, msg = msg)

    inline fun warn(throwable: Throwable? = null, msg: () -> String) =
        DomainLogger.log(LogLevel.WARN, tag, throwable, context, msg)

    inline fun error(throwable: Throwable? = null, msg: () -> String) =
        DomainLogger.log(LogLevel.ERROR, tag, throwable, context, msg)
}

inline fun DomainLogger.scoped(
    tag: String,
    correlationId: String?,
    block: ScopedLogger.() -> Unit
) {
    val logger = ScopedLogger(tag, LogContext(correlationId))
    logger.block()
}

inline fun logD(
    tag: String,
    msg: () -> String,
) {
    DomainLogger.log(LogLevel.DEBUG, tag, throwable = null, context = LogContext(), msg = msg)
}

inline fun logI(
    tag: String,
    fields: DiagnosticFields? = null,
    msg: () -> String,
) {
    DomainLogger.log(LogLevel.INFO, tag, throwable = null, context = LogContext(fields = fields), msg = msg)
}

inline fun logW(
    tag: String,
    throwable: Throwable? = null,
    fields: DiagnosticFields? = null,
    msg: () -> String,
) {
    DomainLogger.log(LogLevel.WARN, tag, throwable, LogContext(fields = fields), msg)
}

inline fun logE(
    tag: String,
    throwable: Throwable? = null,
    fields: DiagnosticFields? = null,
    msg: () -> String,
) {
    DomainLogger.log(LogLevel.ERROR, tag, throwable, LogContext(fields = fields), msg)
}

package io.github.archunitlens.performance.scenarios

import com.intellij.diagnostic.AbstractMessage
import com.intellij.diagnostic.MessagePool
import com.intellij.diagnostic.MessagePoolListener
import com.intellij.openapi.diagnostic.Logger
import java.util.concurrent.ConcurrentLinkedQueue

private const val PLUGIN_PACKAGE = "io.github.archunitlens"
private const val MARKER_MESSAGE =
    "ArchUnit Lens IDE scenario error check marker: this error is expected, it shows that all earlier errors reached the error pool"
private const val MARKER_TIMEOUT_SECONDS = 30L
private const val ERROR_POOL_CAPACITY = 100
private const val SHOWN_LINES = 12

/**
 * Reads the IDE's error pool, which collects every error that the IDE logs, and fails when an error names the plugin
 * in its message or stack trace. Other errors are only listed. The script runs it before the plugin unload and after
 * it; the unload clears the pool (`DynamicPlugins` calls `MessagePool.clearErrors`), so the errors logged from the check
 * before the unload until the unload returned are read by [ErrorPoolRecorder] in [PluginUnloadScenario.unload].
 *
 * Errors reach the pool asynchronously, through one queue in the order they were logged. The check therefore logs a
 * marker error first and reads the pool only after the marker arrived, so that every error logged before the check is
 * in the pool. The marker also proves that errors reach the pool at all, so the check cannot pass because the pool is
 * not fed. Its class references no plugin class: scripts run it with the class loader of the performance testing
 * plugin, also after the plugin is unloaded.
 */
class PluginErrorCheck {
    @Suppress("unused")
    fun check() {
        val marker = logMarker()
        val pool = MessagePool.getInstance()
        awaitState(
            "the error check marker in the error pool",
            MARKER_TIMEOUT_SECONDS,
            read = { pool.getFatalErrors(true, true).let { errors -> errors.size to errors.any { it.throwable === marker } } },
            done = { (size, markerArrived) ->
                check(markerArrived || size < ERROR_POOL_CAPACITY) {
                    "The error pool is full ($size errors), so the check cannot tell whether all errors reached it"
                }
                markerArrived
            },
        )

        // Leaves out this marker and the marker of an earlier check in the same IDE.
        val errors = pool.getFatalErrors(true, true).filter { it.throwable.message != MARKER_MESSAGE }.map { it.toLoggedError() }
        failOnPluginErrors("ArchUnit Lens IDE scenario errors", errors)
    }
}

/**
 * Keeps the text of every error in the error pool when it is created and of every error that reaches the pool until
 * it is closed, also when the pool is cleared in between. It keeps text only: an error that plugin code created holds
 * the classes of its stack trace, and with them the class loader of the plugin.
 */
internal class ErrorPoolRecorder :
    MessagePoolListener,
    AutoCloseable {
    private val pool = MessagePool.getInstance()
    private val recorded = ConcurrentLinkedQueue<LoggedError>()

    @Volatile
    private var marker: Throwable? = null

    @Volatile
    private var markerArrived = false

    @Volatile
    private var poolFull = false

    init {
        // Listens first: an error that arrives in between is recorded twice rather than not at all.
        pool.addListener(this)
        pool.getFatalErrors(true, true)
            .filter { it.throwable.message != MARKER_MESSAGE }
            .forEach { recorded.add(it.toLoggedError()) }
    }

    override fun beforeEntryAdded(message: AbstractMessage): Boolean {
        val throwable = message.throwable
        when {
            marker != null && throwable === marker -> markerArrived = true
            throwable.message == MARKER_MESSAGE -> Unit
            else -> {
                poolFull = poolFull || throwable.javaClass.name == TOO_MANY_ERRORS
                recorded.add(message.toLoggedError())
            }
        }
        return true
    }

    override fun newEntryAdded() = Unit

    /**
     * Logs a marker error, waits until it reached the pool, so that every error logged before is recorded, and returns
     * the recorded errors.
     */
    fun awaitRecorded(): List<LoggedError> {
        logMarker { marker = it }
        awaitState(
            "the error check marker in the recorded errors",
            MARKER_TIMEOUT_SECONDS,
            read = { markerArrived to pool.getFatalErrors(true, true).size },
            done = { (arrived, size) ->
                check(arrived || size < ERROR_POOL_CAPACITY) {
                    "The error pool is full ($size errors), so recorded errors may be missing"
                }
                arrived
            },
        )
        check(!poolFull) { "The error pool was full while recording, so recorded errors may be missing" }
        return recorded.toList()
    }

    override fun close() {
        pool.removeListener(this)
    }

    private companion object {
        const val TOO_MANY_ERRORS = "com.intellij.diagnostic.MessagePool\$TooManyErrorsException"
    }
}

/** The text of an error of the pool and whether it names the plugin, kept without the error itself. */
internal class LoggedError(
    val text: String,
    val namesPlugin: Boolean,
)

/** Logs each of [errors] and fails when one names the plugin; [label] starts the line that counts them. */
internal fun failOnPluginErrors(
    label: String,
    errors: List<LoggedError>,
) {
    val (pluginErrors, otherErrors) = errors.partition { it.namesPlugin }
    ideScenarioLog.info("$label: plugin=${pluginErrors.size} other=${otherErrors.size}")
    otherErrors.forEachIndexed { index, error -> ideScenarioLog.warn("Other error ${index + 1}: ${error.text}") }
    pluginErrors.forEachIndexed { index, error -> ideScenarioLog.warn("Plugin error ${index + 1}: ${error.text}") }
    check(pluginErrors.isEmpty()) {
        "$label: ${pluginErrors.size} error(s) name $PLUGIN_PACKAGE:\n" + pluginErrors.joinToString("\n---\n") { it.text }
    }
}

/** Logs a marker error and returns it; [beforeLogging] receives it before it is logged. */
private fun logMarker(beforeLogging: (Throwable) -> Unit = {}): Throwable {
    val marker = IllegalStateException(MARKER_MESSAGE)
    beforeLogging(marker)
    Logger.getInstance(PluginErrorCheck::class.java).error(MARKER_MESSAGE, marker)
    return marker
}

private fun AbstractMessage.toLoggedError(): LoggedError {
    val text = throwableText
    return LoggedError(
        text = listOfNotNull(message?.takeIf { it.isNotBlank() }, text)
            .joinToString("\n")
            .lineSequence()
            .take(SHOWN_LINES)
            .joinToString("\n"),
        namesPlugin = message.orEmpty().contains(PLUGIN_PACKAGE) || text.contains(PLUGIN_PACKAGE),
    )
}

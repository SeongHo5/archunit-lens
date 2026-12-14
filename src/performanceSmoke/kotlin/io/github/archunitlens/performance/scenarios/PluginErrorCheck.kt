package io.github.archunitlens.performance.scenarios

import com.intellij.diagnostic.AbstractMessage
import com.intellij.diagnostic.MessagePool
import com.intellij.openapi.diagnostic.Logger

private const val PLUGIN_PACKAGE = "io.github.archunitlens"
private const val MARKER_MESSAGE =
    "ArchUnit Lens IDE scenario error check marker: this error is expected, it shows that all earlier errors reached the error pool"
private const val MARKER_TIMEOUT_SECONDS = 30L
private const val ERROR_POOL_CAPACITY = 100
private const val SHOWN_LINES = 12

/**
 * Reads the IDE's error pool, which collects every error that the IDE logs, and fails when an error names the plugin
 * in its message or stack trace. Other errors are only listed. The script runs it before the plugin unload and after
 * it, because the unload clears the pool (`DynamicPlugins` calls `MessagePool.clearErrors`).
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
        val marker = IllegalStateException(MARKER_MESSAGE)
        Logger.getInstance(PluginErrorCheck::class.java).error(MARKER_MESSAGE, marker)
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
        val errors = pool.getFatalErrors(true, true).filter { it.throwable.message != MARKER_MESSAGE }
        val (pluginErrors, otherErrors) = errors.partition { it.namesPlugin() }
        ideScenarioLog.info("ArchUnit Lens IDE scenario errors: plugin=${pluginErrors.size} other=${otherErrors.size}")
        otherErrors.forEachIndexed { index, error -> ideScenarioLog.warn("Other error ${index + 1}: ${error.firstLines()}") }
        pluginErrors.forEachIndexed { index, error -> ideScenarioLog.warn("Plugin error ${index + 1}: ${error.firstLines()}") }
        check(pluginErrors.isEmpty()) {
            "${pluginErrors.size} error(s) name $PLUGIN_PACKAGE:\n" +
                pluginErrors.joinToString("\n---\n") { it.firstLines() }
        }
    }

    private fun AbstractMessage.namesPlugin(): Boolean = message.orEmpty().contains(PLUGIN_PACKAGE) || throwableText.contains(PLUGIN_PACKAGE)

    private fun AbstractMessage.firstLines(): String = listOfNotNull(message?.takeIf { it.isNotBlank() }, throwableText)
        .joinToString("\n")
        .lineSequence()
        .take(SHOWN_LINES)
        .joinToString("\n")
}

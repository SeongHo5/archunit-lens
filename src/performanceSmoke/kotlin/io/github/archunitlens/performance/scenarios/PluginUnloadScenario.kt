package io.github.archunitlens.performance.scenarios

import com.intellij.ide.plugins.DynamicPlugins
import com.intellij.ide.plugins.PluginMainDescriptor
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager

private const val PLUGIN_ID = "io.github.archunitlens"
private const val TOOL_WINDOW_ID = "ArchUnit Lens"
private const val VIOLATING_FILE = "src/main/java/com/example/service/Billing.java"
private const val MISSING_SUFFIX_WARNING = "Class name must end with Service"
private const val FIRST_WARNING_TIMEOUT_SECONDS = 180L

/** How long the platform waits for the class loader of the plugin to be collected after the unload. */
private const val CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS = 30_000

/** Covers the platform's unload, the memory snapshot, and its analysis when the class loader stays. */
private const val UNLOAD_TIMEOUT_SECONDS = 300L

/**
 * The unload scenario of the IDE scenarios: the plugin is used, then unloaded without restart, and its class loader
 * must be collected. The script runs this class with the class loader of the performance testing plugin, and the class
 * references no plugin class, so the scenario itself never holds the class loader that must be collected.
 */
class PluginUnloadScenario {
    /** Opens the violating class until the inspection warns in it, and shows the Rule Overview. */
    @Suppress("unused")
    fun prepare(project: Project) {
        val file = projectFile(project, VIOLATING_FILE)
        val editor = openEditor(project, file)
        awaitState(
            "the warning '$MISSING_SUFFIX_WARNING' in ${file.name}",
            FIRST_WARNING_TIMEOUT_SECONDS,
            read = { lensWarnings(project, editor.document) },
            done = { warnings -> warnings.any { MISSING_SUFFIX_WARNING in it.description } },
        )
        onEdt("show the $TOOL_WINDOW_ID tool window") {
            val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)
                ?: error("No tool window $TOOL_WINDOW_ID is registered")
            toolWindow.show()
        }
        awaitState(
            "the $TOOL_WINDOW_ID tool window showing its content",
            FIRST_WARNING_TIMEOUT_SECONDS,
            read = {
                onEdt("read the tool window content") {
                    ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)
                        ?.contentManager?.contents?.firstOrNull()?.component?.isShowing == true
                }
            },
            done = { it },
        )
    }

    /**
     * Fails when the platform names a reason why the plugin cannot be unloaded without restart, or when the class
     * loader of the plugin is not collected after the unload. In that case the platform writes a memory snapshot to the
     * `memory.snapshots.path` directory and logs the result of its analysis, the path of references that holds the
     * class loader, under `Snapshot analysis result` (the registry key `ide.plugins.analyze.snapshot` is on by default).
     */
    @Suppress("unused")
    fun unload() {
        val descriptor = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID)) as? PluginMainDescriptor
            ?: error("Plugin $PLUGIN_ID is not loaded")
        val reason = onEdt("check whether $PLUGIN_ID can be unloaded") {
            DynamicPlugins.checkCanUnloadWithoutRestart(descriptor)
        }
        ideScenarioLog.info("ArchUnit Lens unload check: ${reason ?: "no reason against unloading without restart"}")
        check(reason == null) { "The platform does not unload $PLUGIN_ID without restart: $reason" }

        val unloaded = onEdt("unload $PLUGIN_ID", UNLOAD_TIMEOUT_SECONDS) {
            DynamicPlugins.unloadPlugin(
                descriptor,
                DynamicPlugins.UnloadPluginOptions(
                    disable = true,
                    requireMemorySnapshot = true,
                    waitForClassloaderUnload = true,
                    unloadWaitTimeout = CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS,
                ),
            )
        }
        ideScenarioLog.info("ArchUnit Lens unload result: unloaded=$unloaded")
        check(unloaded) {
            "The class loader of $PLUGIN_ID was not collected after the unload; see 'Snapshot analysis result' in idea.log"
        }
    }
}

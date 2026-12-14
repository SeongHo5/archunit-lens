package io.github.archunitlens.performance.scenarios

import com.intellij.diagnostic.hprof.action.SystemTempFilenameSupplier
import com.intellij.diagnostic.hprof.analysis.AnalyzeClassloaderReferencesGraph
import com.intellij.diagnostic.hprof.analysis.HProfAnalysis
import com.intellij.ide.plugins.DynamicPlugins
import com.intellij.ide.plugins.PluginMainDescriptor
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.registry.Registry
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.util.MemoryDumpHelper
import com.intellij.util.SystemProperties
import com.intellij.util.ref.GCWatcher
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date

private const val PLUGIN_ID = "io.github.archunitlens"
private const val TOOL_WINDOW_ID = "ArchUnit Lens"
private const val VIOLATING_FILE = "src/main/java/com/example/service/Billing.java"
private const val MISSING_SUFFIX_WARNING = "Class name must end with Service"
private const val FIRST_WARNING_TIMEOUT_SECONDS = 180L

/** How long the scenario waits for the class loader of the plugin to be collected after the unload returned. */
private const val CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS = 30_000
private const val UNLOAD_TIMEOUT_SECONDS = 120L
private const val NANOS_PER_MILLISECOND = 1_000_000L

/** When on, the platform waits for the class loader inside the modal unload, see [PluginUnloadScenario.unload]. */
private const val SNAPSHOT_ON_UNLOAD_FAIL_KEY = "ide.plugins.snapshot.on.unload.fail"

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
     * Fails when the platform names a reason why the plugin cannot be unloaded without restart, when the unload fails,
     * or when the class loader of the plugin is not collected within 30 s after the unload returned.
     *
     * The platform's own wait for the class loader (`UnloadPluginOptions.waitForClassloaderUnload`) runs on the EDT
     * inside the modal unload, where nothing queued for the EDT can run; on IntelliJ IDEA 2025.3.6.3 a continuation of
     * the tool window waits there and holds the class loader (src/test/ide-scenarios/README.md). The scenario
     * therefore unloads without that wait, lets the EDT run, and then waits for the class loader with the collector of
     * the platform. When the class loader stays, it writes a memory snapshot to the `memory.snapshots.path` directory
     * and logs the path of references that holds the class loader, as the platform does after its own wait.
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
        check(!Registry.`is`(SNAPSHOT_ON_UNLOAD_FAIL_KEY)) {
            "The registry key $SNAPSHOT_ON_UNLOAD_FAIL_KEY makes the platform wait for the class loader inside the unload"
        }

        val classLoaderWatcher = trackClassLoader(descriptor)
        val unloaded = onEdt("unload $PLUGIN_ID", UNLOAD_TIMEOUT_SECONDS) {
            DynamicPlugins.unloadPlugin(descriptor, DynamicPlugins.UnloadPluginOptions(disable = true))
        }
        ideScenarioLog.info("ArchUnit Lens unload result: unloaded=$unloaded")
        check(unloaded) { "The platform did not unload $PLUGIN_ID; see idea.log" }

        onEdt("let the EDT run the events queued during the unload") { }
        val waitStartedAt = System.nanoTime()
        val collected = classLoaderWatcher.tryCollect(CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS)
        val waitedMillis = (System.nanoTime() - waitStartedAt) / NANOS_PER_MILLISECOND
        ideScenarioLog.info("ArchUnit Lens class loader collection: collected=$collected after $waitedMillis ms")
        if (!collected) {
            val snapshot = writeMemorySnapshot()
            ideScenarioLog.warn("ArchUnit Lens class loader references in $snapshot:\n${classLoaderReferences(snapshot)}")
            error("The class loader of $PLUGIN_ID was not collected after the unload; see idea.log and $snapshot")
        }
    }
}

/** Tracks the class loader of [descriptor] in a function of its own, so that no local variable of the caller holds it. */
private fun trackClassLoader(descriptor: PluginMainDescriptor): GCWatcher {
    val classLoader = descriptor.pluginClassLoader ?: error("Plugin $PLUGIN_ID has no class loader")
    return GCWatcher.tracking(classLoader)
}

/** Writes a memory snapshot as the platform does after a failed unload, and returns its path. */
private fun writeMemorySnapshot(): Path {
    val directory = Path.of(System.getProperty("memory.snapshots.path", SystemProperties.getUserHome()))
    val date = SimpleDateFormat("dd.MM.yyyy_HH.mm.ss").format(Date())
    val snapshot = directory.resolve("unload-$PLUGIN_ID-$date.hprof")
    MemoryDumpHelper.captureMemoryDump(snapshot.toString())
    return snapshot
}

/** The paths of strong references to the class loader of the plugin in [snapshot], as the platform analyzes them. */
private fun classLoaderReferences(snapshot: Path): String = FileChannel.open(snapshot, StandardOpenOption.READ).use { channel ->
    val analysis = HProfAnalysis(channel, SystemTempFilenameSupplier()) { context, lists, indicator ->
        AnalyzeClassloaderReferencesGraph(context, lists, PLUGIN_ID).analyze(indicator).mainReport.toString()
    }
    analysis.onlyStrongReferences = true
    analysis.includeClassesAsRoots = false
    analysis.setIncludeMetaInfo(false)
    analysis.analyze(EmptyProgressIndicator())
}

package io.github.archunitlens.performance.scenarios

import com.intellij.diagnostic.hprof.action.SystemTempFilenameSupplier
import com.intellij.diagnostic.hprof.analysis.AnalyzeClassloaderReferencesGraph
import com.intellij.diagnostic.hprof.analysis.HProfAnalysis
import com.intellij.ide.plugins.DynamicPlugins
import com.intellij.ide.plugins.PluginMainDescriptor
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.ide.plugins.cl.PluginAwareClassLoader
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.util.registry.Registry
import com.intellij.util.MemoryDumpHelper
import com.intellij.util.SystemProperties
import com.intellij.util.ref.GCWatcher
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.ProtectionDomain
import java.text.SimpleDateFormat
import java.util.Date

private const val PLUGIN_ID = "io.github.archunitlens"

/** How long the scenario waits for the class loader of the plugin to be collected after the unload returned. */
private const val CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS = 30_000
private const val UNLOAD_TIMEOUT_SECONDS = 120L
private const val NANOS_PER_MILLISECOND = 1_000_000L

/** When on, the platform waits for the class loader inside the modal unload, see [PluginUnloadScenario.unload]. */
private const val SNAPSHOT_ON_UNLOAD_FAIL_KEY = "ide.plugins.snapshot.on.unload.fail"

/**
 * The unload scenario of the IDE scenarios: after the other scenarios used the plugin in the same IDE, with the Rule
 * Overview shown, the plugin is unloaded without restart, and its class loader must be collected. The script runs this
 * class with the class loader of the performance testing plugin, and the class references no plugin class, so the
 * scenario itself never holds the class loader that must be collected.
 */
class PluginUnloadScenario {
    /**
     * Fails when the platform names a reason why the plugin cannot be unloaded without restart, when an error that
     * names the plugin is logged from the error check before the unload until the unload returned, when the unload
     * fails, or when, 30 s after the unload returned, the class loader of the plugin is kept by any path of references
     * other than the one allowed path of [isAllowedClassLoaderReport]: on IntelliJ IDEA 2025.3.6.3 a platform thread
     * started while plugin code was on the stack can keep the class loader through its inherited access control
     * context (src/test/ide-scenarios/README.md). Before the scenario relies on that matcher, it checks it against
     * [CLASS_LOADER_REPORT_SAMPLES].
     *
     * The unload clears the error pool of the IDE after it disposed the services, extensions, and tool windows of the
     * plugin, so the errors of the unload are read through [ErrorPoolRecorder], not by the error check after it.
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
        checkClassLoaderReportMatcher()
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
        // Records from here on, with what the pool holds already: the errors since the check before the unload.
        val (unloaded, unloadErrors) = ErrorPoolRecorder().use { recorder ->
            val unloaded = onEdt("unload $PLUGIN_ID", UNLOAD_TIMEOUT_SECONDS) {
                DynamicPlugins.unloadPlugin(descriptor, DynamicPlugins.UnloadPluginOptions(disable = true))
            }
            ideScenarioLog.info("ArchUnit Lens unload result: unloaded=$unloaded")
            unloaded to recorder.awaitRecorded()
        }
        failOnPluginErrors("ArchUnit Lens errors until the unload returned", unloadErrors)
        check(unloaded) { "The platform did not unload $PLUGIN_ID; see idea.log" }

        onEdt("let the EDT run the events queued during the unload") { }
        val waitStartedAt = System.nanoTime()
        val collected = classLoaderWatcher.tryCollect(CLASS_LOADER_COLLECTION_TIMEOUT_MILLIS)
        val waitedMillis = (System.nanoTime() - waitStartedAt) / NANOS_PER_MILLISECOND
        ideScenarioLog.info("ArchUnit Lens class loader collection: collected=$collected after $waitedMillis ms")
        if (!collected) {
            ideScenarioLog.warn("ArchUnit Lens threads that inherited the class loader: ${threadsInheritingClassLoader()}")
            val snapshot = writeMemorySnapshot()
            val references = classLoaderReferences(snapshot)
            ideScenarioLog.warn("ArchUnit Lens class loader references in $snapshot:\n$references")
            check(isAllowedClassLoaderReport(references)) {
                "A path other than the allowed thread path keeps the class loader of $PLUGIN_ID after the unload; " +
                    "see idea.log and $snapshot"
            }
            ideScenarioLog.warn("ArchUnit Lens class loader kept only by the allowed thread path; not a failure")
        }
    }
}

/** Fails unless [isAllowedClassLoaderReport] accepts and refuses each of [CLASS_LOADER_REPORT_SAMPLES] as expected. */
private fun checkClassLoaderReportMatcher() {
    val wrong = CLASS_LOADER_REPORT_SAMPLES.filter { sample ->
        val allowed = isAllowedClassLoaderReport(sample.report)
        ideScenarioLog.info("ArchUnit Lens class loader path matcher: ${sample.name}: allowed=$allowed, expected ${sample.allowed}")
        allowed != sample.allowed
    }
    check(wrong.isEmpty()) { "The class loader path matcher is wrong for: ${wrong.joinToString { it.name }}" }
}

/** Tracks the class loader of [descriptor] in a function of its own, so that no local variable of the caller holds it. */
private fun trackClassLoader(descriptor: PluginMainDescriptor): GCWatcher {
    val classLoader = descriptor.pluginClassLoader ?: error("Plugin $PLUGIN_ID has no class loader")
    return GCWatcher.tracking(classLoader)
}

/** The names of the live threads whose inherited access control context has a protection domain of the plugin. */
private fun threadsInheritingClassLoader(): String = try {
    val inherited = Thread::class.java.getDeclaredField("inheritedAccessControlContext").apply { isAccessible = true }
    val domains = Class.forName("java.security.AccessControlContext").getDeclaredField("context").apply { isAccessible = true }
    Thread.getAllStackTraces().keys
        .filter { thread ->
            val context = inherited.get(thread) ?: return@filter false
            (domains.get(context) as Array<*>?).orEmpty().any {
                ((it as ProtectionDomain?)?.classLoader as? PluginAwareClassLoader)?.pluginId?.idString == PLUGIN_ID
            }
        }.joinToString { "'${it.name}'" }
        .ifEmpty { "none" }
} catch (e: ReflectiveOperationException) {
    "cannot be read: $e"
} catch (e: RuntimeException) {
    "cannot be read: $e"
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

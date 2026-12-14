package io.github.archunitlens.performance.scenarios

private val ROOT_HEADER = Regex("Root \\d+:")

/**
 * The one path of references that may keep the class loader of the plugin after the unload without failing the
 * scenario, line by line as `AnalyzeClassloaderReferencesGraph` reports it: a thread whose inherited access control
 * context holds a protection domain of the plugin. Observed on CI with IntelliJ IDEA 2025.3.6.3 in runs 49195824606
 * and 49198003185 (src/test/ide-scenarios/README.md).
 */
private val ALLOWED_PATH = listOf(
    "  ROOT: Thread object",
    "  (root): java.lang.Thread",
    "  inheritedAccessControlContext: java.security.AccessControlContext",
    "  context: java.security.ProtectionDomain[]",
    "  []: java.security.ProtectionDomain",
    "* classloader: com.intellij.ide.plugins.cl.PluginClassLoader",
)

/**
 * Whether every path of [report], the main report of `AnalyzeClassloaderReferencesGraph`, is the allowed path. A
 * report without a path, or with a line outside its paths, is not allowed.
 */
internal fun isAllowedClassLoaderReport(report: String): Boolean {
    val paths = mutableListOf<MutableList<String>>()
    for (line in report.lines().map { it.trimEnd() }) {
        when {
            ROOT_HEADER.matches(line) -> paths.add(mutableListOf())
            line.isEmpty() -> Unit
            else -> paths.lastOrNull()?.add(line) ?: return false
        }
    }
    return paths.isNotEmpty() && paths.all { it == ALLOWED_PATH }
}

/** A report that [isAllowedClassLoaderReport] must accept or refuse, checked before the scenario relies on it. */
internal class ClassLoaderReportSample(
    val name: String,
    val report: String,
    val allowed: Boolean,
)

/** The path of [ALLOWED_PATH] as the report of run 49198003185 printed it. */
private const val OBSERVED_THREAD_PATH =
    "  ROOT: Thread object\n" +
        "  (root): java.lang.Thread\n" +
        "  inheritedAccessControlContext: java.security.AccessControlContext\n" +
        "  context: java.security.ProtectionDomain[]\n" +
        "  []: java.security.ProtectionDomain\n" +
        "* classloader: com.intellij.ide.plugins.cl.PluginClassLoader\n"

/**
 * The samples checked before the scenario relies on [isAllowedClassLoaderReport]. Besides the allowed path, they hold
 * reports that a looser matcher, such as one that looks for `inheritedAccessControlContext` or for the name of the
 * plugin, would answer wrongly.
 */
internal val CLASS_LOADER_REPORT_SAMPLES = listOf(
    ClassLoaderReportSample(
        name = "the thread path observed on CI",
        report = "Root 1:\n$OBSERVED_THREAD_PATH\n\n",
        allowed = true,
    ),
    ClassLoaderReportSample(
        name = "a path through Thread.contextClassLoader",
        report = "Root 1:\n" +
            "  ROOT: Thread object\n" +
            "  (root): java.lang.Thread\n" +
            "* contextClassLoader: com.intellij.ide.plugins.cl.PluginClassLoader\n" +
            "\n\n",
        allowed = false,
    ),
    ClassLoaderReportSample(
        name = "a path through a java.lang.Class",
        report = "Root 1:\n" +
            "  ROOT: Global JNI\n" +
            "  (root): com.intellij.util.lang.PathClassLoader\n" +
            "  classes: java.util.ArrayList\n" +
            "  elementData: java.lang.Object[]\n" +
            "  []: java.lang.Class\n" +
            "  cache: java.util.concurrent.ConcurrentHashMap\n" +
            "  table: java.util.concurrent.ConcurrentHashMap\$Node[]\n" +
            "  []: java.util.concurrent.ConcurrentHashMap\$Node\n" +
            "  key: java.lang.Class\n" +
            "* classLoader: com.intellij.ide.plugins.cl.PluginClassLoader\n" +
            "\n\n",
        allowed = false,
    ),
    ClassLoaderReportSample(
        name = "an empty report",
        report = "",
        allowed = false,
    ),
    ClassLoaderReportSample(
        name = "a thread path rooted in a plugin class",
        report = "Root 1:\n" +
            "  ROOT: Thread object\n" +
            "  (root): io.github.archunitlens.ui.RuleOverviewWorker\n" +
            "  inheritedAccessControlContext: java.security.AccessControlContext\n" +
            "  context: java.security.ProtectionDomain[]\n" +
            "  []: java.security.ProtectionDomain\n" +
            "* classloader: com.intellij.ide.plugins.cl.PluginClassLoader\n" +
            "\n\n",
        allowed = false,
    ),
    ClassLoaderReportSample(
        name = "allowed path plus a contextClassLoader path",
        report = "Root 1:\n$OBSERVED_THREAD_PATH\n\n" +
            "Root 2:\n" +
            "  ROOT: Thread object\n" +
            "  (root): java.lang.Thread\n" +
            "* contextClassLoader: com.intellij.ide.plugins.cl.PluginClassLoader\n" +
            "\n\n",
        allowed = false,
    ),
)

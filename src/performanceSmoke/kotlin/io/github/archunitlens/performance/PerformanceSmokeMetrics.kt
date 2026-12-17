package io.github.archunitlens.performance

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import java.lang.management.ManagementFactory

private const val SMOKE_METRIC_KEY = "ArchUnit Lens Performance Smoke | Total Time Execution"
private val performanceSmokeMetricsLog = Logger.getInstance(PerformanceSmokeMetrics::class.java)

/**
 * Emits the metric consumed by the IntelliJ Platform `testIdePerformance` Gradle task.
 *
 * The smoke script invokes this class through `%runClassInPlugin`, which loads it from the classes directory of the
 * `performanceSmoke` source set on top of the class loader of the installed plugin. The class is not part of the
 * plugin, so the metric stays local to performance-test runs while it still writes the TeamCity statistic line that
 * the Gradle task parses from `idea.log`.
 */
class PerformanceSmokeMetrics {
    /**
     * Reports elapsed IDE JVM time for the currently opened performance fixture project.
     *
     * `%runClassInPlugin` calls this on a pooled thread. Indexing can start again after `%waitForSmart`, so the scan
     * waits for smart mode instead of reading the indexes directly.
     */
    @Suppress("unused")
    fun report(project: Project) {
        val service = project.service<ArchRuleProjectService>()
        val metrics = ReadAction.nonBlocking<ArchRuleScanMetrics> {
            service.discoveries()
            service.scanMetrics()
        }
            .inSmartMode(project)
            .executeSynchronously()
        val elapsedMillis = (System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().startTime)
            .coerceAtLeast(0)
        val metricLine = buildTeamCityMetric(elapsedMillis)

        performanceSmokeMetricsLog.info(
            "Performance smoke scan metrics for ${project.name}: " +
                "indexedJavaCandidateFiles=${metrics.indexedJavaCandidateFiles}, " +
                "archRuleCandidateFiles=${metrics.archRuleCandidateFiles}, " +
                "parsedRuleCandidateFiles=${metrics.parsedRuleCandidateFiles}, " +
                "archRuleSources=${metrics.archRuleSources}, " +
                "packageLookupCacheEntries=${metrics.packageLookupCacheEntries}, " +
                "packageLookupCacheHits=${metrics.packageLookupCacheHits}, " +
                "packageLookupCacheMisses=${metrics.packageLookupCacheMisses}",
        )
        performanceSmokeMetricsLog.info("Performance smoke metric for ${project.name}: $elapsedMillis ms")
        performanceSmokeMetricsLog.info(metricLine)
        println(metricLine)
        System.out.flush()
    }

    private fun buildTeamCityMetric(elapsedMillis: Long): String = buildString {
        append("##teamcity[buildStatisticValue key='")
        append(SMOKE_METRIC_KEY)
        append("' value='")
        append(elapsedMillis)
        append("']")
    }
}

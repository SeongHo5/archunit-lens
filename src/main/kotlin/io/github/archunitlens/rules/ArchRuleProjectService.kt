package io.github.archunitlens.rules

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.psi.search.UsageSearchContext
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.settings.ArchUnitLensSettings
import java.util.concurrent.atomic.AtomicReference

/**
 * Project-level rule index backed by indexed candidate lookup and per-rule-file dependency tracking.
 *
 * The service keeps inspection visitors cheap by caching parsed ArchUnit rules
 * until project PSI changes, then using IntelliJ's text index to avoid resolving
 * ordinary Java files to PSI during rule discovery. Only likely `@ArchTest`
 * files are inspected further, and a rule file is parsed again only when its
 * content or an input recorded in [ArchRuleFileDependencies] changed.
 */
@Service(Service.Level.PROJECT)
class ArchRuleProjectService(private val project: Project) {
    private val cache = AtomicReference(ArchRuleCacheSnapshot())

    /**
     * Returns live rules that apply to [packageName]. The caller must hold an IntelliJ read action.
     */
    @RequiresReadLock
    fun rulesForPackage(packageName: String): List<LiveArchRule> = discoverySnapshot(packageName).discoveries.mapNotNull { it.liveRule }

    /**
     * Returns discovered rules that apply to [packageName]. The caller must hold an IntelliJ read action.
     */
    @RequiresReadLock
    fun discoveriesForPackage(packageName: String): List<DiscoveredArchRule> = discoverySnapshot(packageName).discoveries

    /**
     * Returns all discovered rules. The caller must hold an IntelliJ read action.
     */
    @RequiresReadLock
    fun discoveries(): List<DiscoveredArchRule> = discoverySnapshot().discoveries

    /**
     * Returns the most recently published immutable cache metrics without accessing PSI or indexes.
     */
    internal fun scanMetrics(): ArchRuleScanMetrics = cache.get().scanMetrics

    @RequiresReadLock
    internal fun discoverySnapshot(packageName: String? = null): ArchRuleDiscoverySnapshot {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        val snapshot = currentDiscoverySnapshot()
        return if (packageName == null) {
            snapshot.toDiscoverySnapshot()
        } else {
            packageDiscoverySnapshot(packageName)
        }
    }

    private fun currentDiscoverySnapshot(): ArchRuleCacheSnapshot {
        while (true) {
            val cachedSnapshot = cache.get()
            val psiModificationTracker = PsiModificationTracker.getInstance(project)
            val currentModificationCount = psiModificationTracker.modificationCount
            val currentProjectRootModificationCount = ProjectRootModificationTracker.getInstance(project).modificationCount
            val settingsFingerprint = discoverySettingsFingerprint()
            if (
                currentModificationCount == cachedSnapshot.modificationCount &&
                currentProjectRootModificationCount == cachedSnapshot.projectRootModificationCount &&
                settingsFingerprint == cachedSnapshot.discoverySettingsFingerprint
            ) {
                return cachedSnapshot
            }

            val nextSnapshot = if (DumbService.isDumb(project)) {
                val clearedSnapshot = cachedSnapshot.clearPackageLookupCache(currentModificationCount)
                clearedSnapshot.copy(
                    scanMetrics = clearedSnapshot.scanMetrics.withPackageLookupMetrics(
                        indexingStatus = ArchRuleIndexingStatus.INDEXING,
                        staleCacheFallback = cachedSnapshot.modificationCount >= 0,
                    ),
                ).also { snapshot ->
                    logMetrics {
                        "ArchUnit Lens scan deferred during indexing: " +
                            "staleCacheFallback=${snapshot.scanMetrics.staleCacheFallback}, " +
                            "cachedRules=${snapshot.discoveries.size}"
                    }
                }
            } else {
                val discoveryResult = collectDiscoveries(
                    cachedRuleFiles = cachedSnapshot.ruleFiles,
                    scanExclusions = ScanExclusions.parse(settingsFingerprint),
                )
                ArchRuleCacheSnapshot(
                    modificationCount = currentModificationCount,
                    projectRootModificationCount = currentProjectRootModificationCount,
                    discoverySettingsFingerprint = settingsFingerprint,
                    discoveries = discoveryResult.discoveries,
                    ruleFiles = discoveryResult.ruleFiles,
                    packageLookupModificationCount = currentModificationCount,
                    scanMetrics = discoveryResult.scanMetrics,
                )
            }
            if (cache.compareAndSet(cachedSnapshot, nextSnapshot)) {
                return nextSnapshot
            }
        }
    }

    private fun packageDiscoverySnapshot(packageName: String): ArchRuleDiscoverySnapshot {
        while (true) {
            val cachedSnapshot = cache.get()
            val currentModificationCount = PsiModificationTracker.getInstance(project).modificationCount
            val packageCacheSnapshot = if (
                currentModificationCount == cachedSnapshot.packageLookupModificationCount
            ) {
                cachedSnapshot
            } else {
                cachedSnapshot.clearPackageLookupCache(currentModificationCount)
            }
            val cachedDiscoveries = packageCacheSnapshot.packageDiscoveries[packageName]
            val nextSnapshot = if (cachedDiscoveries != null) {
                packageCacheSnapshot.copy(
                    packageLookupCacheHits = packageCacheSnapshot.packageLookupCacheHits + 1,
                ).withUpdatedPackageLookupMetrics()
            } else {
                val filteredDiscoveries = packageCacheSnapshot.discoveries
                    .filter { it.appliesToPackage(packageName) }
                packageCacheSnapshot.copy(
                    packageDiscoveries = packageCacheSnapshot.packageDiscoveries + (packageName to filteredDiscoveries),
                    packageLookupCacheMisses = packageCacheSnapshot.packageLookupCacheMisses + 1,
                ).withUpdatedPackageLookupMetrics()
            }
            if (cache.compareAndSet(cachedSnapshot, nextSnapshot)) {
                return nextSnapshot.toDiscoverySnapshot(packageName)
            }
        }
    }

    private fun collectDiscoveries(
        cachedRuleFiles: Map<String, CachedRuleFile>,
        scanExclusions: ScanExclusions,
    ): ArchRuleDiscoveryResult {
        val startedAt = System.nanoTime()
        val psiManager = PsiManager.getInstance(project)
        val projectFileIndex = ProjectFileIndex.getInstance(project)
        val environment = ArchRuleFileEnvironment.capture(project)
        var indexedJavaCandidateFileCount = 0
        var candidateFileCount = 0
        var parsedCandidateFileCount = 0
        var ruleSourceCount = 0
        val nextRuleFiles = mutableMapOf<String, CachedRuleFile>()
        val rules = mutableListOf<DiscoveredArchRule>()
        val candidates = indexedArchTestJavaFiles(projectFileIndex, scanExclusions)
        candidates.files.forEach { virtualFile ->
            val file = psiManager.findFile(virtualFile) as? PsiJavaFile ?: return@forEach
            indexedJavaCandidateFileCount++
            val cacheKey = virtualFile.path
            val contentStamp = file.viewProvider.modificationStamp
            val ruleFile = cachedRuleFiles[cacheKey]?.revalidated(contentStamp, psiManager, environment)
                ?: parseRuleFile(file, contentStamp, environment).also { if (it.isCandidate) parsedCandidateFileCount++ }
            nextRuleFiles[cacheKey] = ruleFile
            if (ruleFile.isCandidate) {
                candidateFileCount++
                ruleSourceCount += ruleFile.ruleSourceCount
                rules += ruleFile.discoveries
            }
        }
        val durationMs = (System.nanoTime() - startedAt) / NANOS_PER_MILLISECOND
        val scanMetrics = ArchRuleScanMetrics(
            indexedJavaCandidateFiles = indexedJavaCandidateFileCount,
            archRuleCandidateFiles = candidateFileCount,
            parsedRuleCandidateFiles = parsedCandidateFileCount,
            archRuleSources = ruleSourceCount,
            supportedRules = rules.count { it.liveRule != null },
            unsupportedRules = rules.count { it.liveRule == null },
            durationMs = durationMs,
            indexingStatus = ArchRuleIndexingStatus.SMART,
            staleCacheFallback = false,
            excludedGeneratedSourceFiles = candidates.excludedGeneratedSourceFiles,
            excludedDirectoryFiles = candidates.excludedDirectoryFiles,
            ignoredOutsideSourceRootFiles = candidates.ignoredOutsideSourceRootFiles,
        )
        logMetrics {
            "ArchUnit Lens scan completed: indexedJavaCandidateFiles=${scanMetrics.indexedJavaCandidateFiles}, " +
                "excludedCandidateFiles=${scanMetrics.excludedCandidateFiles}, " +
                "excludedGeneratedSourceFiles=${scanMetrics.excludedGeneratedSourceFiles}, " +
                "excludedDirectoryFiles=${scanMetrics.excludedDirectoryFiles}, " +
                "ignoredOutsideSourceRootFiles=${scanMetrics.ignoredOutsideSourceRootFiles}, " +
                "archRuleCandidateFiles=${scanMetrics.archRuleCandidateFiles}, " +
                "parsedRuleCandidateFiles=${scanMetrics.parsedRuleCandidateFiles}, " +
                "archRuleSources=${scanMetrics.archRuleSources}, " +
                "supportedRules=${scanMetrics.supportedRules}, " +
                "unsupportedRules=${scanMetrics.unsupportedRules}, " +
                "indexingStatus=${scanMetrics.indexingStatus}, " +
                "staleCacheFallback=${scanMetrics.staleCacheFallback}, " +
                "durationMs=${scanMetrics.durationMs}"
        }
        return ArchRuleDiscoveryResult(
            discoveries = rules.toList(),
            ruleFiles = nextRuleFiles.toMap(),
            scanMetrics = scanMetrics,
        )
    }

    private fun parseRuleFile(
        file: PsiJavaFile,
        contentStamp: Long,
        environment: ArchRuleFileEnvironment,
    ): CachedRuleFile {
        if (!ArchRuleSourceFinder.mayContainArchRuleSources(file)) {
            return CachedRuleFile(contentStamp = contentStamp, dependencies = null)
        }
        val sources = ArchRuleSourceFinder.findInFile(file)
        val discoveries = sources.mapNotNull(ArchRuleParser::discover)
        return CachedRuleFile(
            contentStamp = contentStamp,
            dependencies = ArchRuleFileDependencies.collect(file, sources, environment),
            ruleSourceCount = sources.size,
            discoveries = discoveries,
        )
    }

    private fun indexedArchTestJavaFiles(
        projectFileIndex: ProjectFileIndex,
        scanExclusions: ScanExclusions,
    ): IndexedRuleCandidates {
        val files = linkedSetOf<VirtualFile>()
        var excludedGeneratedSourceFiles = 0
        var excludedDirectoryFiles = 0
        var ignoredOutsideSourceRootFiles = 0
        PsiSearchHelper.getInstance(project).processCandidateFilesForText(
            GlobalSearchScope.projectScope(project),
            UsageSearchContext.IN_CODE,
            true,
            ARCH_TEST_WORD,
        ) { file ->
            if (file.fileType == JavaFileType.INSTANCE && !projectFileIndex.isInLibrary(file)) {
                if (!projectFileIndex.isInJavaSourceRoot(file)) {
                    ignoredOutsideSourceRootFiles++
                } else {
                    when (scanExclusions.exclusionReason(file, projectFileIndex)) {
                        null -> files += file
                        ScanExclusionReason.GENERATED_SOURCE_ROOT -> excludedGeneratedSourceFiles++
                        ScanExclusionReason.EXCLUDED_DIRECTORY -> excludedDirectoryFiles++
                    }
                }
            }
            true
        }
        return IndexedRuleCandidates(
            files,
            excludedGeneratedSourceFiles,
            excludedDirectoryFiles,
            ignoredOutsideSourceRootFiles,
        )
    }

    private fun discoverySettingsFingerprint(): String = service<ArchUnitLensSettings>()
        .state
        .excludedPathFragments

    private fun logMetrics(message: () -> String) {
        if (service<ArchUnitLensSettings>().state.metricsLoggingEnabled) {
            LOG.info(message())
        }
    }
}

private data class ArchRuleCacheSnapshot(
    val modificationCount: Long = -1,
    val projectRootModificationCount: Long = -1,
    val discoverySettingsFingerprint: String = "",
    val discoveries: List<DiscoveredArchRule> = emptyList(),
    val ruleFiles: Map<String, CachedRuleFile> = emptyMap(),
    val packageLookupModificationCount: Long = -1,
    val packageDiscoveries: Map<String, List<DiscoveredArchRule>> = emptyMap(),
    val packageLookupCacheHits: Int = 0,
    val packageLookupCacheMisses: Int = 0,
    val scanMetrics: ArchRuleScanMetrics = ArchRuleScanMetrics(),
)

private data class IndexedRuleCandidates(
    val files: Set<VirtualFile>,
    val excludedGeneratedSourceFiles: Int,
    val excludedDirectoryFiles: Int,
    val ignoredOutsideSourceRootFiles: Int,
)

private data class ArchRuleDiscoveryResult(
    val discoveries: List<DiscoveredArchRule>,
    val ruleFiles: Map<String, CachedRuleFile>,
    val scanMetrics: ArchRuleScanMetrics,
)

internal data class ArchRuleDiscoverySnapshot(
    val discoveries: List<DiscoveredArchRule>,
    val scanMetrics: ArchRuleScanMetrics,
)

private fun ArchRuleCacheSnapshot.clearPackageLookupCache(currentModificationCount: Long): ArchRuleCacheSnapshot = copy(
    packageLookupModificationCount = currentModificationCount,
    packageDiscoveries = emptyMap(),
    packageLookupCacheHits = 0,
    packageLookupCacheMisses = 0,
).withUpdatedPackageLookupMetrics()

private fun ArchRuleCacheSnapshot.withUpdatedPackageLookupMetrics(): ArchRuleCacheSnapshot = copy(
    scanMetrics = scanMetrics.withPackageLookupMetrics(
        packageLookupCacheEntries = packageDiscoveries.size,
        packageLookupCacheHits = packageLookupCacheHits,
        packageLookupCacheMisses = packageLookupCacheMisses,
    ),
)

private fun ArchRuleScanMetrics.withPackageLookupMetrics(
    packageLookupCacheEntries: Int = this.packageLookupCacheEntries,
    packageLookupCacheHits: Int = this.packageLookupCacheHits,
    packageLookupCacheMisses: Int = this.packageLookupCacheMisses,
    indexingStatus: ArchRuleIndexingStatus = this.indexingStatus,
    staleCacheFallback: Boolean = this.staleCacheFallback,
): ArchRuleScanMetrics = copy(
    packageLookupCacheEntries = packageLookupCacheEntries,
    packageLookupCacheHits = packageLookupCacheHits,
    packageLookupCacheMisses = packageLookupCacheMisses,
    indexingStatus = indexingStatus,
    staleCacheFallback = staleCacheFallback,
)

private fun ArchRuleCacheSnapshot.toDiscoverySnapshot(
    packageName: String? = null,
): ArchRuleDiscoverySnapshot = ArchRuleDiscoverySnapshot(
    discoveries = packageName?.let { packageDiscoveries.getValue(it) } ?: discoveries,
    scanMetrics = scanMetrics,
)

internal data class ArchRuleScanMetrics(
    val indexedJavaCandidateFiles: Int = 0,
    val archRuleCandidateFiles: Int = 0,
    val parsedRuleCandidateFiles: Int = 0,
    val archRuleSources: Int = 0,
    val supportedRules: Int = 0,
    val unsupportedRules: Int = 0,
    val durationMs: Long = 0,
    val packageLookupCacheEntries: Int = 0,
    val packageLookupCacheHits: Int = 0,
    val packageLookupCacheMisses: Int = 0,
    val indexingStatus: ArchRuleIndexingStatus = ArchRuleIndexingStatus.SMART,
    val staleCacheFallback: Boolean = false,
    val excludedGeneratedSourceFiles: Int = 0,
    val excludedDirectoryFiles: Int = 0,
    /** Indexed Java candidates that the last scan ignored because they lie outside every Java source root. */
    val ignoredOutsideSourceRootFiles: Int = 0,
) {
    /** Indexed Java candidates that the last scan skipped because of a scan exclusion. */
    val excludedCandidateFiles: Int
        get() = excludedGeneratedSourceFiles + excludedDirectoryFiles
}

internal enum class ArchRuleIndexingStatus {
    SMART,
    INDEXING,
}

/**
 * Discovery result of one indexed Java file, reusable while [contentStamp] and [dependencies] are current.
 * Files rejected by the text prefilter have no [dependencies] because only their content was read.
 */
private class CachedRuleFile(
    val contentStamp: Long,
    val dependencies: ArchRuleFileDependencies?,
    val ruleSourceCount: Int = 0,
    val discoveries: List<DiscoveredArchRule> = emptyList(),
) {
    val isCandidate: Boolean
        get() = dependencies != null

    /** Returns this entry, or a re-stamped copy, while it is valid; `null` when the file must be parsed again. */
    fun revalidated(
        currentContentStamp: Long,
        psiManager: PsiManager,
        environment: ArchRuleFileEnvironment,
    ): CachedRuleFile? {
        if (contentStamp != currentContentStamp) return null
        val current = dependencies ?: return this
        val revalidated = current.revalidate(psiManager, environment) ?: return null
        return if (revalidated === current) this else CachedRuleFile(contentStamp, revalidated, ruleSourceCount, discoveries)
    }
}

private val LOG = Logger.getInstance(ArchRuleProjectService::class.java)

private const val ARCH_TEST_WORD = "ArchTest"
private const val NANOS_PER_MILLISECOND = 1_000_000

private fun DiscoveredArchRule.appliesToPackage(packageName: String): Boolean = liveRule?.appliesToPackage(packageName)
    ?: descriptor.scope.includes(packageName)

private fun LiveArchRule.appliesToPackage(packageName: String): Boolean = analyzeScope.includes(packageName) &&
    when (this) {
        is PackageDependencyBanRule -> compiledSourcePackagePatterns.any { it.matches(packageName) }
        is ClassNameSuffixRule -> compiledSourcePackagePattern.matches(packageName)
        is ForbiddenAnnotationRule -> compiledSourcePackagePattern.matches(packageName)
        is AnnotationExclusivityRule,
        is ClassConventionRule,
        is InterfaceNamingRule,
        is ClassMetaAnnotationRule,
        is MethodMetaAnnotationRule,
        is NoClassesCodeAccessRule,
        is MemberConventionRule,
        -> true
    }

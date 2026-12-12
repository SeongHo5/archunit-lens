package io.github.archunitlens.rules

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiMember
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
 * content or an input recorded in [ArchRuleFileDependencies] changed, or when the
 * [ExecutionGraph] gives one of its rules another effective scope. The graph is
 * reused while the files it was read from are unchanged ([CachedExecutionGraph]).
 *
 * Discovery needs the indexes, so it must run in smart mode. Its callers, the inspection and the Rule Overview
 * refresh, are not dumb-aware, so the platform does not run them while the IDE indexes, and the inspection returns
 * an empty visitor at its entry when it is called during indexing anyway. A call during indexing returns the cached
 * snapshot while it is current and can throw `IndexNotReadyException` when it is stale.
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

    /**
     * Returns the rule that [member] declares as the current collection lists it, with the status and scope that the
     * inspection applies, or `null` when the collection does not list it. Like [discoveries], it collects when the
     * cached result is not current, so the rule-file gutter and the inspection share one collection per PSI state.
     */
    @RequiresReadLock
    internal fun discoveryOf(member: PsiMember): DiscoveredArchRule? {
        val file = member.containingFile?.virtualFile ?: return null
        ApplicationManager.getApplication().assertReadAccessAllowed()
        return currentDiscoverySnapshot().ruleFiles[file.path]?.discoveries?.firstOrNull { it.descriptor.sourcePointer.element == member }
    }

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

            val discoveryResult = collectDiscoveries(
                cachedRuleFiles = cachedSnapshot.ruleFiles,
                cachedExecutionGraph = cachedSnapshot.executionGraph,
                settingsFingerprint = settingsFingerprint,
            )
            val nextSnapshot = ArchRuleCacheSnapshot(
                modificationCount = currentModificationCount,
                projectRootModificationCount = currentProjectRootModificationCount,
                discoverySettingsFingerprint = settingsFingerprint,
                discoveries = discoveryResult.discoveries,
                ruleFiles = discoveryResult.ruleFiles,
                executionGraph = discoveryResult.executionGraph,
                packageLookupModificationCount = currentModificationCount,
                scanMetrics = discoveryResult.scanMetrics,
            )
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
        cachedExecutionGraph: CachedExecutionGraph?,
        settingsFingerprint: String,
    ): ArchRuleDiscoveryResult {
        val startedAt = System.nanoTime()
        val psiManager = PsiManager.getInstance(project)
        val projectFileIndex = ProjectFileIndex.getInstance(project)
        val scanExclusions = ScanExclusions.parse(settingsFingerprint)
        val environment = ArchRuleFileEnvironment.capture(project)
        val classLookups = ClassPresenceLookups(project)
        var indexedJavaCandidateFileCount = 0
        var candidateFileCount = 0
        var parsedCandidateFileCount = 0
        var ruleSourceCount = 0
        val candidates = indexedArchTestJavaFiles(projectFileIndex, scanExclusions)
        val pendingFiles = candidates.files.mapNotNull { virtualFile ->
            val file = psiManager.findFile(virtualFile) as? PsiJavaFile ?: return@mapNotNull null
            indexedJavaCandidateFileCount++
            val contentStamp = file.viewProvider.modificationStamp
            val cached = cachedRuleFiles[virtualFile.path]?.revalidated(contentStamp, psiManager, environment, classLookups)
            when {
                cached != null -> PendingRuleFile(virtualFile.path, virtualFile.url, file, cached, sources = null)
                !ArchRuleSourceFinder.mayContainArchRuleSources(file) ->
                    PendingRuleFile(virtualFile.path, virtualFile.url, file, CachedRuleFile(contentStamp, dependencies = null), sources = null)
                else -> PendingRuleFile(virtualFile.path, virtualFile.url, file, cached = null, sources = ArchRuleSourceFinder.findInFile(file))
            }
        }
        val executionGraph = CachedExecutionGraph.current(
            project = project,
            cached = cachedExecutionGraph,
            ruleClasses = pendingFiles.flatMap { it.declaringClasses() },
            environment = environment,
            classLookups = classLookups,
            searchSettings = settingsFingerprint,
            isDiscoverable = { file ->
                !projectFileIndex.isInLibrary(file) &&
                    projectFileIndex.isInJavaSourceRoot(file) &&
                    scanExclusions.exclusionReason(file, projectFileIndex) == null
            },
        )
        val graph = executionGraph.result
        val nextRuleFiles = mutableMapOf<String, CachedRuleFile>()
        val rules = mutableListOf<DiscoveredArchRule>()
        pendingFiles.forEach { pending ->
            val cached = pending.cached
            val ruleFile = when {
                pending.sources != null -> parseRuleFile(pending, pending.sources, graph, environment).also { parsedCandidateFileCount++ }
                cached == null || !cached.isCandidate -> cached
                cached.memberStatuses == cached.members.map { graph.statusOf(it) } -> cached.withExecutionPaths(graph)
                else -> parseRuleFile(pending, ArchRuleSourceFinder.findInFile(pending.file), graph, environment)
                    .also { parsedCandidateFileCount++ }
            } ?: return@forEach
            nextRuleFiles[pending.cacheKey] = ruleFile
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
            unsupportedRules = rules.count { it.liveRule == null && !it.executionPathUnconfirmed },
            unconfirmedRules = rules.count { it.executionPathUnconfirmed },
            durationMs = durationMs,
            executionGraphSearchMs = executionGraph.searchNanos / NANOS_PER_MILLISECOND,
            executionGraphBuildMs = executionGraph.buildNanos / NANOS_PER_MILLISECOND,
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
                "unconfirmedRules=${scanMetrics.unconfirmedRules}, " +
                "executionGraphSearchMs=${scanMetrics.executionGraphSearchMs}, " +
                "executionGraphBuildMs=${scanMetrics.executionGraphBuildMs}, " +
                "durationMs=${scanMetrics.durationMs}"
        }
        return ArchRuleDiscoveryResult(
            discoveries = rules.toList(),
            ruleFiles = nextRuleFiles.toMap(),
            executionGraph = executionGraph,
            scanMetrics = scanMetrics,
        )
    }

    /**
     * Parses [sources] of [pending] with the effective scope of each member, leaving out the members [graph] ignores.
     * A member without an execution path is parsed with the scope its own class declares, for its metadata only.
     */
    private fun parseRuleFile(
        pending: PendingRuleFile,
        sources: List<ArchTestSource>,
        graph: ExecutionGraphResult,
        environment: ArchRuleFileEnvironment,
    ): CachedRuleFile {
        val members = sources.map { RuleMemberIdentity(it, pending.fileUrl) }
        val statuses = members.map { graph.statusOf(it) }
        val discoveries = ArrayList<DiscoveredArchRule>()
        val discoveryMembers = ArrayList<Int>()
        sources.forEachIndexed { index, source ->
            val discovery = when (val status = statuses[index]) {
                MemberStatus.Ignored -> null
                MemberStatus.Unconfirmed -> ArchRuleParser.discover(source)?.copy(liveRule = null, executionPathUnconfirmed = true)
                is MemberStatus.Runs -> ArchRuleParser.discover(source.withAnalyzeScope(status.scope))
                    ?.copy(executionPaths = graph.pathsOf(members[index]))
            } ?: return@forEachIndexed
            discoveries += discovery
            discoveryMembers += index
        }
        return CachedRuleFile(
            contentStamp = pending.file.viewProvider.modificationStamp,
            dependencies = ArchRuleFileDependencies.collect(pending.file, sources, environment),
            members = members,
            memberStatuses = statuses,
            discoveries = discoveries,
            discoveryMembers = discoveryMembers,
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

    // Re-collection runs after PSI changes, so the line goes to idea.log only when debug is enabled for the
    // `#io.github.archunitlens.rules.ArchRuleProjectService` category.
    private fun logMetrics(message: () -> String) {
        if (LOG.isDebugEnabled) {
            LOG.debug(message())
        }
    }
}

private data class ArchRuleCacheSnapshot(
    val modificationCount: Long = -1,
    val projectRootModificationCount: Long = -1,
    val discoverySettingsFingerprint: String = "",
    val discoveries: List<DiscoveredArchRule> = emptyList(),
    val ruleFiles: Map<String, CachedRuleFile> = emptyMap(),
    val executionGraph: CachedExecutionGraph? = null,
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
    val executionGraph: CachedExecutionGraph,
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
): ArchRuleScanMetrics = copy(
    packageLookupCacheEntries = packageLookupCacheEntries,
    packageLookupCacheHits = packageLookupCacheHits,
    packageLookupCacheMisses = packageLookupCacheMisses,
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
    /** Rules that no test class the plugin can see runs, so they are not evaluated. */
    val unconfirmedRules: Int = 0,
    val durationMs: Long = 0,
    /** Part of [durationMs] spent searching the annotation index for test classes; 0 when the earlier search was reused. */
    val executionGraphSearchMs: Long = 0,
    /** Part of [durationMs] spent computing the execution graph; 0 when the earlier graph was reused. */
    val executionGraphBuildMs: Long = 0,
    val packageLookupCacheEntries: Int = 0,
    val packageLookupCacheHits: Int = 0,
    val packageLookupCacheMisses: Int = 0,
    val excludedGeneratedSourceFiles: Int = 0,
    val excludedDirectoryFiles: Int = 0,
    /** Indexed Java candidates that the last scan ignored because they lie outside every Java source root. */
    val ignoredOutsideSourceRootFiles: Int = 0,
) {
    /** Indexed Java candidates that the last scan skipped because of a scan exclusion. */
    val excludedCandidateFiles: Int
        get() = excludedGeneratedSourceFiles + excludedDirectoryFiles
}

/**
 * Discovery result of one indexed Java file, reusable while [contentStamp] and [dependencies] are current and the
 * execution graph gives its [members] the same [memberStatuses]. Files rejected by the text prefilter have no
 * [dependencies] because only their content was read.
 *
 * [memberStatuses] holds, per member, whether and with which scope its rule was parsed; [discoveryMembers] holds the
 * member index of each discovery.
 */
private class CachedRuleFile(
    val contentStamp: Long,
    val dependencies: ArchRuleFileDependencies?,
    val members: List<RuleMemberIdentity> = emptyList(),
    val memberStatuses: List<MemberStatus> = emptyList(),
    val discoveries: List<DiscoveredArchRule> = emptyList(),
    private val discoveryMembers: List<Int> = emptyList(),
) {
    val isCandidate: Boolean
        get() = dependencies != null

    /** Members whose rules discovery reports; a member that every execution path ignores is not counted. */
    val ruleSourceCount: Int
        get() = memberStatuses.count { it != MemberStatus.Ignored }

    /** Returns this entry, or a re-stamped copy, while it is valid; `null` when the file must be parsed again. */
    fun revalidated(
        currentContentStamp: Long,
        psiManager: PsiManager,
        environment: ArchRuleFileEnvironment,
        classLookups: ClassPresenceLookups,
    ): CachedRuleFile? {
        if (contentStamp != currentContentStamp) return null
        val current = dependencies ?: return this
        val revalidated = current.revalidate(psiManager, environment, classLookups) ?: return null
        return if (revalidated === current) this else copy(dependencies = revalidated)
    }

    /** This entry with the execution paths [graph] gives its discoveries, which do not change how a rule is parsed. */
    fun withExecutionPaths(graph: ExecutionGraphResult): CachedRuleFile {
        val updated = discoveries.mapIndexed { index, discovery ->
            val paths = graph.pathsOf(members[discoveryMembers[index]])
            if (paths == discovery.executionPaths) discovery else discovery.copy(executionPaths = paths)
        }
        return if (updated == discoveries) this else copy(discoveries = updated)
    }

    private fun copy(
        dependencies: ArchRuleFileDependencies? = this.dependencies,
        discoveries: List<DiscoveredArchRule> = this.discoveries,
    ) = CachedRuleFile(contentStamp, dependencies, members, memberStatuses, discoveries, discoveryMembers)
}

/** A candidate file of one collection: a reusable [cached] entry, or the [sources] found in it to be parsed. */
private class PendingRuleFile(
    val cacheKey: String,
    val fileUrl: String,
    val file: PsiJavaFile,
    val cached: CachedRuleFile?,
    val sources: List<ArchTestSource>?,
) {
    fun declaringClasses(): List<ClassRef> = sources?.mapNotNull { source -> source.id.declaringClass?.let { ClassRef(it, fileUrl) } }
        ?: cached?.members?.mapNotNull { member -> member.key.id.declaringClass?.let { ClassRef(it, fileUrl) } }.orEmpty()
}

/**
 * What the execution graph needs of one found `@ArchTest` member, without PSI. The [key] holds the file of the member,
 * so a declaration of the same binary name in another file has its own paths.
 */
private data class RuleMemberIdentity(
    val key: DeclaredRuleKey,
    val declaringClassIgnored: Boolean,
) {
    constructor(source: ArchTestSource, fileUrl: String) : this(
        key = DeclaredRuleKey(fileUrl, source.id),
        declaringClassIgnored = source.declaringClassIgnored,
    )
}

/** Whether discovery evaluates a member's rule, decided from the execution graph. */
private sealed interface MemberStatus {
    /** Test classes run the rule; [scope] is the [AnalyzeScope.union] of their scopes. */
    data class Runs(val scope: AnalyzeScope) : MemberStatus

    /** The plugin finds no test class that runs the rule; ArchUnit runs a rule only from such a class. It is not evaluated. */
    data object Unconfirmed : MemberStatus

    /** Every path ignores the rule, or it has none and its class is `@ArchIgnore`d; it is left out. */
    data object Ignored : MemberStatus
}

private fun ExecutionGraphResult.statusOf(member: RuleMemberIdentity): MemberStatus {
    val paths = pathsOf(member)
    if (paths.isNotEmpty()) return MemberStatus.Runs(AnalyzeScope.union(paths.map(ExecutionPath::scope)))
    val ignored = member.declaringClassIgnored || member.key in ignoredKeys
    return if (ignored) MemberStatus.Ignored else MemberStatus.Unconfirmed
}

private fun ExecutionGraphResult.pathsOf(member: RuleMemberIdentity): List<ExecutionPath> = paths[member.key].orEmpty()

private val LOG = Logger.getInstance(ArchRuleProjectService::class.java)

private const val ARCH_TEST_WORD = "ArchTest"
private const val NANOS_PER_MILLISECOND = 1_000_000

private fun DiscoveredArchRule.appliesToPackage(packageName: String): Boolean = !executionPathUnconfirmed &&
    (liveRule?.appliesToPackage(packageName) ?: descriptor.scope.includes(packageName))

private fun LiveArchRule.appliesToPackage(packageName: String): Boolean = analyzeScope.includes(packageName) &&
    when (this) {
        is PackageDependencyBanRule -> compiledSourcePackagePatterns.any { it.matches(packageName) }
        is ClassNameSuffixRule -> compiledSourcePackagePattern.matches(packageName)
        is ForbiddenAnnotationRule -> compiledSourcePackagePattern.matches(packageName)
        is ClassConventionRule -> predicate.mayMatchPackage(packageName)
        is AnnotationExclusivityRule,
        is InterfaceNamingRule,
        is ClassMetaAnnotationRule,
        is MethodMetaAnnotationRule,
        is NoClassesCodeAccessRule,
        is MemberConventionRule,
        -> true
    }

/**
 * Whether the selector can select a class of [packageName], judged only by what its package leaves prove: a
 * conjunction restricts by each conjunct, a disjunction only when both sides restrict, and every other leaf, including
 * `resideOutsideOfPackage(s)`, selects any package.
 */
private fun PredicateExpr.mayMatchPackage(packageName: String): Boolean = when (this) {
    is PredicateExpr.ResideInPackages -> compiledPatterns.any { it.matches(packageName) }
    is PredicateExpr.And -> left.mayMatchPackage(packageName) && right.mayMatchPackage(packageName)
    is PredicateExpr.Or -> left.mayMatchPackage(packageName) || right.mayMatchPackage(packageName)
    else -> true
}

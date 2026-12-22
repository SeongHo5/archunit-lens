package io.github.archunitlens.rules

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.util.ProgressIndicatorUtils
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.SimpleModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.psi.search.UsageSearchContext
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.rules.evaluator.LayerRuleEvaluator
import io.github.archunitlens.settings.archUnitLensSettingsFor
import org.jetbrains.annotations.TestOnly
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.LongAdder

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
 *
 * A snapshot stores the module of an execution path by name, so it is current only while the module set and the module
 * names are the ones it was collected with. [moduleStructureChanged] records a change of either, which
 * [ArchUnitLensModuleListener] reports, instead of relying on the platform to raise the PSI modification count for it.
 *
 * The inspection, the rule-file gutter, and the Rule Overview can find the snapshot stale at the same time, each in its
 * own read action. One of them collects; the others wait for that collection while it runs for the inputs they see
 * (see [currentDiscoverySnapshot]).
 */
@Service(Service.Level.PROJECT)
class ArchRuleProjectService(private val project: Project) {
    private val cache = AtomicReference(ArchRuleCacheSnapshot())
    private val collection = AtomicReference<SnapshotCollection?>()
    private val baselines = VerdictBaselines(project)
    private val moduleStructureTracker = SimpleModificationTracker()

    @Volatile
    private var observer: CollectionObserver? = null

    /**
     * Reports collections, the callers that wait for one, and package filter runs to [observer] until [disposable] is
     * disposed.
     */
    @TestOnly
    internal fun observeCollectionsUntilDisposed(
        observer: CollectionObserver,
        disposable: Disposable,
    ) {
        this.observer = observer
        Disposer.register(disposable) { this.observer = null }
    }

    /**
     * Returns live rules that apply to some file of [packageName]: an execution path includes the package, and the rule's
     * selector can select a class of it. Whether a path imports a given file of the package also depends on the file's
     * module, see [fileRules]. The caller must hold an IntelliJ read action.
     */
    @RequiresReadLock
    fun rulesForPackage(packageName: String): List<LiveArchRule> = discoverySnapshot(packageName).discoveries.mapNotNull { it.liveRule }

    /**
     * Returns discovered rules that apply to some file of [packageName], as [rulesForPackage] does. The caller must hold
     * an IntelliJ read action.
     */
    @RequiresReadLock
    fun discoveriesForPackage(packageName: String): List<DiscoveredArchRule> = discoverySnapshot(packageName).discoveries

    /**
     * The rules that apply to [file], whose package is [packageName], with what each imports besides it: a rule applies
     * when one of its execution paths imports the file, because the file's package is in the path's scope and the file
     * is on the test runtime classpath of the module the path's test class runs in. The package step is cached per package; the
     * file step reads the file's source root once and answers each module's classpath from a cache that lives until the
     * next collection. A dependency, access, or layer rule that only an older ArchUnit checks on the file is not
     * evaluated on it ([evaluatedOn]).
     */
    @RequiresReadLock
    internal fun fileRules(
        file: VirtualFile,
        packageName: String,
    ): FileRules {
        val snapshot = currentDiscoverySnapshot()
        val context = fileContextOf(project, file, packageName)
        val classpaths = snapshot.classpaths ?: ModuleClasspaths(project)
        return FileRules(
            project = project,
            file = context,
            discoveries = snapshot.discoveriesFor(packageName, observer).mapNotNull { discovery ->
                discovery.evaluatedOn(discovery.executionPaths.asSequence().filter { it.importsFile(context, classpaths) })
            },
            classpaths = classpaths,
            readScanMetrics = snapshot::scanMetrics,
        )
    }

    /**
     * Returns all discovered rules. The caller must hold an IntelliJ read action.
     */
    @RequiresReadLock
    fun discoveries(): List<DiscoveredArchRule> = discoverySnapshot().discoveries

    /**
     * Returns the metrics of the most recently published snapshot without accessing PSI or indexes. The same instance is
     * returned until a collection or a package lookup changes them.
     */
    internal fun scanMetrics(): ArchRuleScanMetrics = cache.get().scanMetrics()

    /**
     * Returns the rules that [file] declares as the current collection lists them, with the status and scope that the
     * inspection applies. Like [discoveries], it collects when the cached result is not current, so the rule-file gutter
     * and the inspection share one collection per PSI state.
     */
    @RequiresReadLock
    internal fun declaredRules(file: VirtualFile): DeclaredRules {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        return currentDiscoverySnapshot().ruleFiles[file.path]?.declaredRules ?: NO_DECLARED_RULES
    }

    @RequiresReadLock
    internal fun discoverySnapshot(packageName: String? = null): ArchRuleDiscoverySnapshot {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        val snapshot = currentDiscoverySnapshot()
        val discoveries = if (packageName == null) snapshot.discoveries else snapshot.discoveriesFor(packageName, observer)
        return ArchRuleDiscoverySnapshot(discoveries, snapshot.scanMetrics())
    }

    /** The discoveries that apply to [file], whose package is [packageName], with the current scan metrics. */
    @RequiresReadLock
    internal fun discoverySnapshot(
        file: VirtualFile,
        packageName: String,
    ): ArchRuleDiscoverySnapshot = fileRules(file, packageName).let { ArchRuleDiscoverySnapshot(it.discoveries, it.scanMetrics) }

    /**
     * Makes the cached snapshot stale because a module was added, removed, or renamed: the next lookup collects again,
     * whether or not the platform raised the PSI modification count for the change. Safe to call from any thread, and
     * it needs no read action.
     */
    internal fun moduleStructureChanged() {
        moduleStructureTracker.incModificationCount()
    }

    /**
     * Returns the snapshot of the current inputs, collecting it when the cached one is stale.
     *
     * One thread collects for a set of inputs. Another caller that sees the same inputs waits for that collection instead
     * of running its own, and checks for cancellation every few milliseconds while it waits
     * ([ProgressIndicatorUtils.awaitWithCheckCanceled]). It waits inside its own read action, so it keeps holding that
     * read lock as it would while collecting, and it takes no other lock; a read action that a pending write action
     * cancels leaves the wait with `ProcessCanceledException` as it would leave a collection. When the collecting thread
     * is cancelled or fails, the exception reaches that thread only; a waiting caller that is cancelled by then leaves
     * with `ProcessCanceledException` instead of starting a collection; the others look again, and one of them
     * collects. A caller that sees other inputs, such as changed scan exclusions, does not wait for a collection of the
     * old ones. A snapshot keeps the inputs read before its collection started, so a change during the collection leaves
     * it stale. A lookup made by the collecting thread itself during its collection collects on its own instead of
     * waiting for itself.
     */
    private fun currentDiscoverySnapshot(): ArchRuleCacheSnapshot {
        while (true) {
            val cachedSnapshot = cache.get()
            val inputs = currentInputs()
            if (cachedSnapshot.inputs == inputs) return cachedSnapshot
            val running = collection.get()
            if (running != null && running.inputs == inputs) {
                if (running.owner === Thread.currentThread()) return collectAndPublish(cachedSnapshot, inputs)
                observer?.waitingForCollection()
                running.await()?.let { return it }
                // The collecting thread was cancelled or failed. A caller whose own read action was cancelled meanwhile
                // must not start a full collection while the write action that cancelled it waits.
                ProgressManager.checkCanceled()
                continue
            }
            val own = SnapshotCollection(inputs, Thread.currentThread())
            if (!collection.compareAndSet(running, own)) continue
            var collected: ArchRuleCacheSnapshot? = null
            try {
                collected = collectAndPublish(cachedSnapshot, inputs)
                return collected
            } finally {
                collection.compareAndSet(own, null)
                own.complete(collected)
            }
        }
    }

    private fun collectAndPublish(
        cachedSnapshot: ArchRuleCacheSnapshot,
        inputs: SnapshotInputs,
    ): ArchRuleCacheSnapshot {
        observer?.collectionStarted()
        val discoveryResult = collectDiscoveries(
            cachedRuleFiles = cachedSnapshot.ruleFiles,
            cachedExecutionGraph = cachedSnapshot.executionGraph,
            settingsFingerprint = inputs.discoverySettingsFingerprint,
        )
        val collected = ArchRuleCacheSnapshot(
            inputs = inputs,
            discoveries = discoveryResult.discoveries,
            ruleFiles = discoveryResult.ruleFiles,
            executionGraph = discoveryResult.executionGraph,
            collectionMetrics = discoveryResult.scanMetrics,
            classpaths = ModuleClasspaths(project),
        )
        // A snapshot that another thread published for the inputs as they are now stays: this one may be stale already.
        val inputsNow = currentInputs()
        cache.updateAndGet { current -> if (current.inputs == inputsNow) current else collected }
        return collected
    }

    private fun currentInputs(): SnapshotInputs = SnapshotInputs(
        moduleStructureModificationCount = moduleStructureTracker.modificationCount,
        modificationCount = PsiModificationTracker.getInstance(project).modificationCount,
        projectRootModificationCount = ProjectRootModificationTracker.getInstance(project).modificationCount,
        discoverySettingsFingerprint = discoverySettingsFingerprint(),
    )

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
        var archIgnoredMemberCount = 0
        var unresolvedAnnotationMemberCount = 0
        val candidates = indexedArchTestJavaFiles(projectFileIndex, scanExclusions)
        val pendingFiles = candidates.files.mapNotNull { virtualFile ->
            val file = psiManager.findFile(virtualFile) as? PsiJavaFile ?: return@mapNotNull null
            indexedJavaCandidateFileCount++
            val contentStamp = file.viewProvider.modificationStamp
            val cached = cachedRuleFiles[virtualFile.path]?.revalidated(contentStamp, psiManager, environment, classLookups)
            when {
                cached != null -> PendingRuleFile(virtualFile.path, virtualFile.url, file, cached, scan = null)
                !ArchRuleSourceFinder.mayContainArchRuleSources(file) ->
                    PendingRuleFile(virtualFile.path, virtualFile.url, file, CachedRuleFile(contentStamp, dependencies = null), scan = null)
                else -> PendingRuleFile(virtualFile.path, virtualFile.url, file, cached = null, scan = ArchRuleSourceFinder.scanFile(file))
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
        val graph = ExecutionPathsWithModules(executionGraph.result, projectFileIndex, baselines)
        val nextRuleFiles = mutableMapOf<String, CachedRuleFile>()
        val rules = mutableListOf<DiscoveredArchRule>()
        pendingFiles.forEach { pending ->
            val cached = pending.cached
            val ruleFile = when {
                pending.scan != null -> parseRuleFile(pending, pending.scan, graph, environment).also { parsedCandidateFileCount++ }
                cached == null || !cached.isCandidate -> cached
                cached.memberStatuses == cached.members.map { graph.statusOf(it) } -> cached.withExecutionPaths(graph)
                else -> parseRuleFile(pending, ArchRuleSourceFinder.scanFile(pending.file), graph, environment)
                    .also { parsedCandidateFileCount++ }
            } ?: return@forEach
            nextRuleFiles[pending.cacheKey] = ruleFile
            if (ruleFile.isCandidate) {
                candidateFileCount++
                ruleSourceCount += ruleFile.ruleSourceCount
                archIgnoredMemberCount += ruleFile.archIgnoredMemberCount
                unresolvedAnnotationMemberCount += ruleFile.unresolvedAnnotationMembers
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
            archIgnoredMembers = archIgnoredMemberCount,
            unresolvedAnnotationMembers = unresolvedAnnotationMemberCount,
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
                "archIgnoredMembers=${scanMetrics.archIgnoredMembers}, " +
                "unresolvedAnnotationMembers=${scanMetrics.unresolvedAnnotationMembers}, " +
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
     * Parses the sources of [scan] of [pending] with the effective scope of each member, leaving out the members [graph]
     * ignores. A member without an execution path is parsed with the scope its own class declares, for its metadata only.
     * The members that [scan] left out are counted in the result, so a reused result reports them too.
     */
    private fun parseRuleFile(
        pending: PendingRuleFile,
        scan: ArchTestScan,
        graph: ExecutionPathsWithModules,
        environment: ArchRuleFileEnvironment,
    ): CachedRuleFile {
        val sources = scan.sources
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
            parsedDiscoveries = discoveries,
            discoveryMembers = discoveryMembers,
            archIgnoredSourceMembers = scan.archIgnoredMembers,
            unresolvedAnnotationMembers = scan.unresolvedAnnotationMembers,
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

    private fun discoverySettingsFingerprint(): String = archUnitLensSettingsFor(project).excludedPathFragments

    // Re-collection runs after PSI changes, so the line goes to idea.log only when debug is enabled for the
    // `#io.github.archunitlens.rules.ArchRuleProjectService` category.
    private fun logMetrics(message: () -> String) {
        if (LOG.isDebugEnabled) {
            LOG.debug(message())
        }
    }
}

/**
 * The result of one collection for [inputs], and the package lookups answered from it. The lookups belong to the
 * snapshot, so a lookup changes no published value but a concurrent map and two counters, and a collection for other
 * inputs starts with none.
 */
private class ArchRuleCacheSnapshot(
    /** What the snapshot was collected for; `null` for the empty snapshot before the first collection. */
    val inputs: SnapshotInputs? = null,
    val discoveries: List<DiscoveredArchRule> = emptyList(),
    val ruleFiles: Map<String, CachedRuleFile> = emptyMap(),
    val executionGraph: CachedExecutionGraph? = null,
    collectionMetrics: ArchRuleScanMetrics = ArchRuleScanMetrics(),
    /** Answers about module classpaths, valid for the project roots this snapshot was collected with. */
    val classpaths: ModuleClasspaths? = null,
) {
    private val packageDiscoveries = ConcurrentHashMap<String, List<DiscoveredArchRule>>()
    private val packageLookupHits = LongAdder()
    private val packageLookupMisses = LongAdder()
    private val metrics = AtomicReference(collectionMetrics)

    /**
     * The discoveries that apply to some file of [packageName]. Each package is filtered once, unless several threads
     * look it up for the first time together: they filter it each without waiting, and each counts a miss. All of them
     * return the list that was stored first. [observer] sees each filter run.
     */
    fun discoveriesFor(
        packageName: String,
        observer: CollectionObserver?,
    ): List<DiscoveredArchRule> {
        packageDiscoveries[packageName]?.let { cached ->
            packageLookupHits.increment()
            return cached
        }
        packageLookupMisses.increment()
        observer?.packageFilterStarted(packageName)
        val filtered = discoveries.filter { it.appliesToPackage(packageName) }
        return packageDiscoveries.putIfAbsent(packageName, filtered) ?: filtered
    }

    /**
     * The metrics of the collection with the package lookup figures as they are now. The figures are diagnostics and are
     * not read atomically with each other. The same instance is returned until a lookup changes them.
     */
    fun scanMetrics(): ArchRuleScanMetrics {
        val entries = packageDiscoveries.size
        val hits = packageLookupHits.sum().toInt()
        val misses = packageLookupMisses.sum().toInt()
        return metrics.updateAndGet { last ->
            if (last.packageLookupCacheEntries == entries && last.packageLookupCacheHits == hits && last.packageLookupCacheMisses == misses) {
                last
            } else {
                last.copy(packageLookupCacheEntries = entries, packageLookupCacheHits = hits, packageLookupCacheMisses = misses)
            }
        }
    }
}

/** What a snapshot depends on besides the PSI it reads: it is current while none of these changed. */
private data class SnapshotInputs(
    /** The count of [ArchRuleProjectService.moduleStructureChanged] calls. */
    val moduleStructureModificationCount: Long,
    val modificationCount: Long,
    val projectRootModificationCount: Long,
    val discoverySettingsFingerprint: String,
)

/**
 * A collection that [owner] runs for [inputs]. Callers that see the same inputs wait for its snapshot instead of
 * collecting too; `null` tells them that [owner] was cancelled or failed, so they look again.
 */
private class SnapshotCollection(
    val inputs: SnapshotInputs,
    val owner: Thread,
) {
    private val result = CompletableFuture<ArchRuleCacheSnapshot?>()

    fun complete(snapshot: ArchRuleCacheSnapshot?) {
        result.complete(snapshot)
    }

    /**
     * Waits for the snapshot and checks for cancellation every few milliseconds, so a cancelled caller leaves with
     * `ProcessCanceledException` while the collection goes on.
     */
    fun await(): ArchRuleCacheSnapshot? = ProgressIndicatorUtils.awaitWithCheckCanceled(result)
}

/**
 * The discoveries of one rule file, found by the member that declares them. [discoveryOf] compares the member with the
 * smart pointers of the discoveries whose member has the same name only, so a pass over the members of a file restores
 * about one pointer per member instead of one per pair of members. It holds no PSI besides those pointers.
 */
internal class DeclaredRules(discoveries: List<DiscoveredArchRule>) {
    private val byName: Map<String, List<DiscoveredArchRule>> = discoveries.groupBy { it.id.name }

    /** The discovery of the rule that [member] declares, or `null` when the collection lists none. */
    @RequiresReadLock
    fun discoveryOf(member: PsiMember): DiscoveredArchRule? {
        val candidates = byName[member.name ?: return null] ?: return null
        val kind = if (member is PsiMethod) RuleMemberKind.METHOD else RuleMemberKind.FIELD
        return candidates.firstOrNull { it.id.kind == kind && it.descriptor.sourcePointer.element == member }
    }
}

private val NO_DECLARED_RULES = DeclaredRules(emptyList())

/**
 * Sees, in tests, when [ArchRuleProjectService] starts a collection, when a caller waits for another caller's, and when
 * a package lookup filters the discoveries of a package.
 */
internal interface CollectionObserver {
    /** Runs on the collecting thread, in its read action, before the collection reads PSI. */
    fun collectionStarted() {}

    /** Runs on a caller that is about to wait for the collection another thread is running for the same inputs. */
    fun waitingForCollection() {}

    /** Runs on a caller that found no entry for [packageName] in the snapshot, before it filters the discoveries. */
    fun packageFilterStarted(packageName: String) {}
}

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

/**
 * The rules that apply to one inspected [file], in discovery order, and what each of them imports besides that file.
 * It holds PSI-free values only, but it is meant for one inspection pass.
 */
internal class FileRules(
    private val project: Project,
    val file: FileContext,
    val discoveries: List<DiscoveredArchRule>,
    private val classpaths: ModuleClasspaths,
    private val readScanMetrics: () -> ArchRuleScanMetrics,
) {
    /** The metrics of the snapshot these rules come from, read when asked for. */
    val scanMetrics: ArchRuleScanMetrics
        get() = readScanMetrics()

    /**
     * The classes that [rule] imports together with [file]: a class whose file is imported by one of the rule's paths
     * that import [file] too.
     */
    @RequiresReadLock
    fun importedClasses(rule: LiveArchRule): ImportedClasses {
        val paths = pathsImportingFile(rule)
        if (paths.isEmpty()) return ImportedClasses { false }
        return object : ImportedClasses {
            override fun includes(aClass: PsiClass): Boolean {
                val context = contextOf(aClass) ?: return false
                return paths.any { it.importsFile(context, classpaths) }
            }

            override fun excludes(aClass: PsiClass): Boolean {
                val context = contextOf(aClass) ?: return false
                return paths.all { it.leavesOutFile(context, classpaths) }
            }

            override fun includesAlone(
                aClass: PsiClass,
                namesakes: Collection<PsiClass>,
            ): Boolean {
                val context = contextOf(aClass) ?: return false
                // A namesake without a file cannot be placed on or off a classpath.
                val others = namesakes.filter { it != aClass }.map { contextOf(it) ?: return false }
                return paths.any { path ->
                    path.importsFile(context, classpaths) && others.none { path.holdsOnClasspath(it, classpaths) }
                }
            }
        }
    }

    @RequiresReadLock
    private fun contextOf(aClass: PsiClass): FileContext? {
        val javaFile = aClass.containingFile as? PsiJavaFile ?: return null
        val virtualFile = javaFile.virtualFile ?: return null
        return fileContextOf(project, virtualFile, javaFile.packageName)
    }

    /**
     * Whether the ArchUnit that checks [file] against [rule] has [behavior]: the ArchUnit of some test class that runs the
     * rule on the file is known to have it. Every such ArchUnit runs, so one is enough; an unknown one counts as not having it.
     */
    @RequiresReadLock
    fun archUnitHas(
        behavior: VersionBehaviorTable.ArchUnitBehavior,
        rule: LiveArchRule,
    ): Boolean = pathsImportingFile(rule).any { behavior.isPresentIn(it.baseline.archUnit) == true }

    /** Whether every ArchUnit that checks [file] against [rule] is known not to have [behavior]. */
    @RequiresReadLock
    fun archUnitLacks(
        behavior: VersionBehaviorTable.ArchUnitBehavior,
        rule: LiveArchRule,
    ): Boolean = pathsImportingFile(rule).let { paths -> paths.isNotEmpty() && paths.all { behavior.isPresentIn(it.baseline.archUnit) == false } }

    private fun pathsImportingFile(rule: LiveArchRule): List<ExecutionPath> = discoveries.firstOrNull { it.liveRule === rule }
        ?.executionPaths.orEmpty()
        .filter { it.evaluates(rule) && it.importsFile(file, classpaths) }
}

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
    /**
     * `@ArchTest` members left out because `@ArchIgnore` applies: the member carries it, or every class that would run
     * it ignores it. They are not part of [archRuleSources].
     */
    val archIgnoredMembers: Int = 0,
    /**
     * `@ArchTest` members in a form that is not evaluated, left out because the annotation does not resolve to ArchUnit's
     * `@ArchTest`, so they cannot be shown to be rules. They are not part of [archRuleSources].
     */
    val unresolvedAnnotationMembers: Int = 0,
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
 * member index of each discovery. [parsedDiscoveries] keeps the rules as they were parsed, so that a rule which
 * [discoveries] does not evaluate for the ArchUnit of its paths is evaluated again when only that ArchUnit changes. The
 * members that [ArchRuleSourceFinder] left out are not in [members], so their counts are kept here:
 * [archIgnoredSourceMembers] for those that carry `@ArchIgnore` themselves, [unresolvedAnnotationMembers] for those in a
 * form that is not evaluated under an annotation that does not resolve to ArchUnit's `@ArchTest`.
 */
private class CachedRuleFile(
    val contentStamp: Long,
    val dependencies: ArchRuleFileDependencies?,
    val members: List<RuleMemberIdentity> = emptyList(),
    val memberStatuses: List<MemberStatus> = emptyList(),
    private val parsedDiscoveries: List<DiscoveredArchRule> = emptyList(),
    private val discoveryMembers: List<Int> = emptyList(),
    private val archIgnoredSourceMembers: Int = 0,
    val unresolvedAnnotationMembers: Int = 0,
) {
    /** The rules of this file as the ArchUnit releases of their execution paths let them be evaluated ([evaluatedOn]). */
    val discoveries: List<DiscoveredArchRule> = parsedDiscoveries.map { it.evaluatedOn(it.executionPaths.asSequence()) ?: it }

    val isCandidate: Boolean
        get() = dependencies != null

    /** Members whose rules discovery reports; a member that every execution path ignores is not counted. */
    val ruleSourceCount: Int
        get() = memberStatuses.count { it != MemberStatus.Ignored }

    /** Members left out because `@ArchIgnore` applies: the ones the finder dropped and the ones [memberStatuses] ignores. */
    val archIgnoredMemberCount: Int
        get() = archIgnoredSourceMembers + memberStatuses.count { it == MemberStatus.Ignored }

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

    /** [discoveries] by the member that declares them, built on the first lookup of this entry. */
    val declaredRules: DeclaredRules by lazy(LazyThreadSafetyMode.PUBLICATION) { DeclaredRules(discoveries) }

    /** This entry with the execution paths [graph] gives its discoveries, which do not change how a rule is parsed. */
    fun withExecutionPaths(graph: ExecutionPathsWithModules): CachedRuleFile {
        val updated = parsedDiscoveries.mapIndexed { index, discovery ->
            val paths = graph.pathsOf(members[discoveryMembers[index]])
            if (paths == discovery.executionPaths) discovery else discovery.copy(executionPaths = paths)
        }
        return if (updated == parsedDiscoveries) this else copy(parsedDiscoveries = updated)
    }

    private fun copy(
        dependencies: ArchRuleFileDependencies? = this.dependencies,
        parsedDiscoveries: List<DiscoveredArchRule> = this.parsedDiscoveries,
    ) = CachedRuleFile(
        contentStamp = contentStamp,
        dependencies = dependencies,
        members = members,
        memberStatuses = memberStatuses,
        parsedDiscoveries = parsedDiscoveries,
        discoveryMembers = discoveryMembers,
        archIgnoredSourceMembers = archIgnoredSourceMembers,
        unresolvedAnnotationMembers = unresolvedAnnotationMembers,
    )
}

/** A candidate file of one collection: a reusable [cached] entry, or the [scan] of it to be parsed. */
private class PendingRuleFile(
    val cacheKey: String,
    val fileUrl: String,
    val file: PsiJavaFile,
    val cached: CachedRuleFile?,
    val scan: ArchTestScan?,
) {
    fun declaringClasses(): List<ClassRef> = scan?.sources?.mapNotNull { source -> source.id.declaringClass?.let { ClassRef(it, fileUrl) } }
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

/**
 * The paths of an [ExecutionGraphResult] with the module of each path's test class, looked up once per file in this
 * collection, and that module's [VerdictBaseline], looked up once per module in this collection. The graph itself holds
 * no module, so a root change that moves a file to another module, or that changes a module SDK or library, and a module
 * rename change only this step, which every collection repeats.
 */
private class ExecutionPathsWithModules(
    private val graph: ExecutionGraphResult,
    private val projectFileIndex: ProjectFileIndex,
    private val baselines: VerdictBaselines,
) {
    private val modules = HashMap<String, String?>()
    private val baselineByModule = HashMap<String?, VerdictBaseline>()
    private val resolved = HashMap<DeclaredRuleKey, List<ExecutionPath>>()

    fun pathsOf(member: RuleMemberIdentity): List<ExecutionPath> = resolved.getOrPut(member.key) {
        graph.paths[member.key].orEmpty().map { path ->
            val module = moduleOf(path.runnableFileUrl)
            path.copy(module = module, baseline = baselineByModule.getOrPut(module) { baselines.of(module) })
        }
    }

    fun statusOf(member: RuleMemberIdentity): MemberStatus {
        val paths = graph.paths[member.key].orEmpty()
        if (paths.isNotEmpty()) return MemberStatus.Runs(AnalyzeScope.union(paths.map(ExecutionPath::scope)))
        val ignored = member.declaringClassIgnored || member.key in graph.ignoredKeys
        return if (ignored) MemberStatus.Ignored else MemberStatus.Unconfirmed
    }

    private fun moduleOf(fileUrl: String): String? = modules.getOrPut(fileUrl) {
        VirtualFileManager.getInstance().findFileByUrl(fileUrl)?.let(projectFileIndex::getModuleForFile)?.name
    }
}

private val LOG = Logger.getInstance(ArchRuleProjectService::class.java)

private const val ARCH_TEST_WORD = "ArchTest"
private const val NANOS_PER_MILLISECOND = 1_000_000

/**
 * This discovery as [paths], some execution paths of the rule, let it be evaluated: not evaluated when the ArchUnit of
 * none of them [evaluates] its rule, and `null` when there is no path. Every path runs, so one that does is enough.
 */
private fun DiscoveredArchRule.evaluatedOn(paths: Sequence<ExecutionPath>): DiscoveredArchRule? {
    val rule = liveRule
    if (paths.any { rule == null || it.evaluates(rule) }) return this
    val newest = paths.mapNotNull { it.baseline.archUnit }.maxOrNull() ?: return null
    val reason = UnsupportedReason.DependenciesOfOlderArchUnit(newest)
    return copy(liveRule = null, descriptor = descriptor.copy(supportStatus = SupportStatus.Unsupported(reason)))
}

/** Whether the ArchUnit of this path reads the dependencies and accesses that [rule] is evaluated with; an unknown one is taken to do so. */
internal fun ExecutionPath.evaluates(rule: LiveArchRule): Boolean = VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED.isPresentIn(baseline.archUnit) != false ||
    !rule.readsDependencies

private fun DiscoveredArchRule.appliesToPackage(packageName: String): Boolean = !executionPathUnconfirmed &&
    (liveRule?.appliesToPackage(packageName) ?: descriptor.scope.includes(packageName))

/** Whether [this] rule may say something about a class of [packageName], judged by packages only. */
internal fun LiveArchRule.appliesToPackage(packageName: String): Boolean = analyzeScope.includes(packageName) &&
    when (this) {
        // A prefilter only: the inspection evaluates the selector on each class, so a dependency rule collects nothing
        // in a package that its package leaves exclude.
        is ClassConventionRule -> predicate.mayMatchPackage(packageName)
        is MemberConventionRule -> true
        // The packages of a dependency decide which constraints it violates, so where none concerns the origin, no
        // dependency is collected.
        is LayerConventionRule -> LayerRuleEvaluator.constraintsOn(layerRule, LayerRuleEvaluator.placeOf(layerRule, packageName)).isNotEmpty()
    }

/**
 * Whether the selector can select a class of [packageName], judged only by what its package leaves and the package of a
 * required full name, as `theClass(...)` has it, prove: a conjunction restricts by each conjunct, a disjunction only when
 * both sides restrict, and every other leaf, including `resideOutsideOfPackage(s)`, selects any package.
 */
internal fun PredicateExpr.mayMatchPackage(packageName: String): Boolean = when (this) {
    is PredicateExpr.ResideInPackages -> compiledPatterns.any { it.matches(packageName) }
    is PredicateExpr.HaveFullyQualifiedName -> !expected || name.substringBeforeLast('.', "") == packageName
    is PredicateExpr.And -> left.mayMatchPackage(packageName) && right.mayMatchPackage(packageName)
    is PredicateExpr.Or -> left.mayMatchPackage(packageName) || right.mayMatchPackage(packageName)
    else -> true
}

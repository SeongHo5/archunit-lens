package io.github.archunitlens.rules

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.AnnotatedElementsSearch
import com.intellij.psi.util.PsiUtil
import com.intellij.util.Processor
import com.intellij.util.concurrency.annotations.RequiresReadLock

/**
 * The execution graph of one discovery collection and what it was computed from, so that the next collection reuses
 * it while its inputs are unchanged. Holds class names, VFS stamps, and counters only, never PSI.
 *
 * [searchCandidates] are the project classes annotated with `@AnalyzeClasses` or with an annotation type that carries
 * it, transitively, found through the annotation index; [candidates] adds the classes that declare `@ArchTest`
 * members, which can be runnable through an `@Inherited` annotation of a superclass. [classes] holds the facts of every
 * class the graph looked up, each with the files they were read from, so a change reads again only the classes it
 * affects and then recomputes the graph from facts alone.
 *
 * [searchNanos] and [buildNanos] are the time the collection that returned this instance spent searching the index
 * and reading class facts to compute the graph; each is 0 when that collection reused the earlier result.
 */
internal class CachedExecutionGraph(
    private val searchSettings: String,
    private val searchedIn: ArchRuleFileEnvironment,
    private val searchCandidates: List<String>,
    private val candidates: List<String>,
    val result: ExecutionGraphResult,
    private val classes: Map<String, CachedClassFacts>,
    val searchNanos: Long = 0,
    val buildNanos: Long = 0,
) {
    companion object {
        /**
         * Returns [cached] while its inputs are unchanged, otherwise a newly computed graph for the classes that declare
         * `@ArchTest` members, [ruleClassNames], and the runnable classes the annotation index finds among the files
         * [isDiscoverable] accepts. The index is searched again only after a Java, VFS structure, root, or indexing
         * change, or a change of [searchSettings].
         */
        @RequiresReadLock
        fun current(
            project: Project,
            cached: CachedExecutionGraph?,
            ruleClassNames: Collection<String>,
            environment: ArchRuleFileEnvironment,
            classLookups: ClassPresenceLookups,
            searchSettings: String,
            isDiscoverable: (VirtualFile) -> Boolean,
        ): CachedExecutionGraph {
            val reusableSearch = cached?.takeIf {
                it.searchSettings == searchSettings &&
                    it.searchedIn.projectRootModificationCount == environment.projectRootModificationCount &&
                    it.searchedIn.dumbModeModificationCount == environment.dumbModeModificationCount &&
                    !it.searchedIn.javaDeclarationsMayDifferFrom(environment)
            }
            val searchStartedAt = System.nanoTime()
            val searchCandidates = reusableSearch?.searchCandidates ?: searchRunnableCandidates(project, isDiscoverable)
            val searchNanos = if (reusableSearch == null) System.nanoTime() - searchStartedAt else 0
            val searchedIn = reusableSearch?.searchedIn ?: environment
            val candidates = (searchCandidates + ruleClassNames).distinct().sorted()
            val previous = ClassFactsLookup(project, environment, cached?.classes.orEmpty(), classLookups)
            if (cached != null && cached.candidates == candidates) {
                val revalidated = HashMap<String, CachedClassFacts>()
                if (cached.classes.keys.all { name -> previous.revalidated(name)?.also { revalidated[name] = it } != null }) {
                    return CachedExecutionGraph(
                        searchSettings,
                        searchedIn,
                        searchCandidates,
                        candidates,
                        cached.result,
                        revalidated,
                        searchNanos = searchNanos,
                    )
                }
            }
            return build(searchSettings, searchedIn, searchCandidates, candidates, previous, searchNanos)
        }

        /**
         * Computes the graph from the facts of [candidates] and of every class it reaches from them, reusing the facts
         * [lookup] still holds for a class and reading the others.
         */
        internal fun build(
            searchSettings: String,
            searchedIn: ArchRuleFileEnvironment,
            searchCandidates: List<String>,
            candidates: List<String>,
            lookup: ClassFactsLookup,
            searchNanos: Long = 0,
        ): CachedExecutionGraph {
            val buildStartedAt = System.nanoTime()
            val used = HashMap<String, CachedClassFacts>()
            val result = ExecutionGraph { name -> used.getOrPut(name) { lookup.current(name) }.facts }.compute(candidates)
            return CachedExecutionGraph(
                searchSettings = searchSettings,
                searchedIn = searchedIn,
                searchCandidates = searchCandidates,
                candidates = candidates,
                result = result,
                classes = used,
                searchNanos = searchNanos,
                buildNanos = System.nanoTime() - buildStartedAt,
            )
        }

        /**
         * Follows the annotation types that carry `@AnalyzeClasses`, in libraries too, and collects the Java classes
         * they annotate. Without ArchUnit's `@AnalyzeClasses` on the classpath nothing is searched.
         */
        internal fun searchRunnableCandidates(
            project: Project,
            isDiscoverable: (VirtualFile) -> Boolean,
        ): List<String> {
            val scope = GlobalSearchScope.allScope(project)
            val analyzeClasses = JavaPsiFacade.getInstance(project).findClass(ANALYZE_CLASSES_FQN, scope) ?: return emptyList()
            val annotationTypes = ArrayDeque(listOf(analyzeClasses))
            val seen = hashSetOf<PsiClass>(analyzeClasses)
            val result = sortedSetOf<String>()
            while (annotationTypes.isNotEmpty()) {
                AnnotatedElementsSearch.searchPsiClasses(annotationTypes.removeFirst(), scope).forEach(
                    Processor { annotated ->
                        if (annotated.isAnnotationType) {
                            if (seen.add(annotated)) annotationTypes.addLast(annotated)
                        } else {
                            val file = annotated.containingFile?.virtualFile
                            if (file != null && file.fileType == JavaFileType.INSTANCE && isDiscoverable(file)) {
                                annotated.jvmBinaryName?.let(result::add)
                            }
                        }
                        true
                    },
                )
            }
            return result.toList()
        }
    }
}

/**
 * The facts of one class name as of [countedIn]: [facts] is `null` when [classCount], the number of classes in the
 * project and its libraries that declare the name's top-level class, is not 1. A name declared more than once, as in
 * two modules that each have their own `com.example.ArchitectureTest`, is left out of the graph, because the plugin
 * cannot tell which of them a test run loads; the rules of those classes keep the scope they declare. [dependencies]
 * are the files the facts were read from. A count other than 1 is taken again after any PSI change, a count of 1 only
 * after a Java, VFS structure, root, or indexing change.
 */
internal class CachedClassFacts(
    val facts: ClassFacts?,
    private val classCount: Int,
    private val dependencies: ArchRuleFileDependencies?,
    private val countedIn: ArchRuleFileEnvironment,
) {
    /** This entry, or a re-stamped copy, while it is valid; `null` when the class must be read again. */
    fun revalidated(
        binaryName: String,
        project: Project,
        environment: ArchRuleFileEnvironment,
        scope: GlobalSearchScope,
        classLookups: ClassPresenceLookups,
    ): CachedClassFacts? {
        val revalidatedDependencies = dependencies?.let { it.revalidate(PsiManager.getInstance(project), environment, classLookups) ?: return null }
        // A name found other than once can change its count through a declaration in another language as well.
        val recount = countedIn.javaDeclarationsMayDifferFrom(environment) ||
            countedIn.projectRootModificationCount != environment.projectRootModificationCount ||
            countedIn.dumbModeModificationCount != environment.dumbModeModificationCount ||
            (classCount != 1 && countedIn.psiModificationCount != environment.psiModificationCount)
        if (recount && classCount(project, findClassByBinaryName(project, binaryName, scope), scope) != classCount) return null
        return if (!recount && revalidatedDependencies === dependencies) this else CachedClassFacts(facts, classCount, revalidatedDependencies, environment)
    }

    companion object {
        fun read(
            binaryName: String,
            project: Project,
            environment: ArchRuleFileEnvironment,
            scope: GlobalSearchScope,
        ): CachedClassFacts {
            val found = findClassByBinaryName(project, binaryName, scope)
            val count = classCount(project, found, scope)
            if (found == null || count != 1) return CachedClassFacts(null, count, null, environment)
            val consulted = ArrayList<PsiElement>()
            val facts = ExecutionFactsReader(consulted).read(found)
            return CachedClassFacts(facts, count, ArchRuleFileDependencies.collectConsulted(consulted, environment), environment)
        }

        /** How many classes declare the top-level class of [found] under its qualified name; 0 when nothing was found. */
        private fun classCount(
            project: Project,
            found: PsiClass?,
            scope: GlobalSearchScope,
        ): Int {
            val topLevel = found?.let { PsiUtil.getTopLevelClass(it) ?: it } ?: return 0
            val qualifiedName = topLevel.qualifiedName ?: return 1
            return JavaPsiFacade.getInstance(project).findClasses(qualifiedName, scope).size
        }
    }
}

/** The class facts of one collection: the [previous] entries that are still valid, otherwise newly read ones. */
internal class ClassFactsLookup(
    private val project: Project,
    private val environment: ArchRuleFileEnvironment,
    private val previous: Map<String, CachedClassFacts>,
    private val classLookups: ClassPresenceLookups,
) {
    private val scope = GlobalSearchScope.allScope(project)
    private val revalidated = HashMap<String, CachedClassFacts?>()

    fun revalidated(binaryName: String): CachedClassFacts? {
        if (binaryName in revalidated) return revalidated[binaryName]
        return previous[binaryName]?.revalidated(binaryName, project, environment, scope, classLookups).also { revalidated[binaryName] = it }
    }

    fun current(binaryName: String): CachedClassFacts = revalidated(binaryName)
        ?: CachedClassFacts.read(binaryName, project, environment, scope)
}

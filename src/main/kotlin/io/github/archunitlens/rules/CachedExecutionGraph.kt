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
import com.intellij.util.Processor
import com.intellij.util.concurrency.annotations.RequiresReadLock

/**
 * The execution graph of one discovery collection and what it was computed from, so that the next collection reuses
 * it while its inputs are unchanged. Holds class names, VFS stamps, and counters only, never PSI.
 *
 * [searchCandidates] are the project classes annotated with `@AnalyzeClasses` or with an annotation type that carries
 * it, transitively, found through the annotation index; [candidates] adds the classes that declare `@ArchTest`
 * members, which can be runnable through an `@Inherited` annotation of a superclass. Classes are identified by
 * [ClassRef], binary name and file. [classes] holds the facts of every
 * class the graph looked up, each with the files they were read from, so a change reads again only the classes it
 * affects and then recomputes the graph from facts alone.
 *
 * [searchNanos] and [buildNanos] are the time the collection that returned this instance spent searching the index
 * and reading class facts to compute the graph; each is 0 when that collection reused the earlier result.
 */
internal class CachedExecutionGraph(
    private val searchSettings: String,
    private val searchedIn: ArchRuleFileEnvironment,
    private val searchCandidates: List<ClassRef>,
    private val candidates: List<ClassRef>,
    val result: ExecutionGraphResult,
    private val classes: Map<ClassRef, CachedClassFacts>,
    val searchNanos: Long = 0,
    val buildNanos: Long = 0,
) {
    companion object {
        /**
         * Returns [cached] while its inputs are unchanged, otherwise a newly computed graph for the classes that declare
         * `@ArchTest` members, [ruleClasses], and the runnable classes the annotation index finds among the files
         * [isDiscoverable] accepts. The index is searched again only after a Java, VFS structure, root, or indexing
         * change, or a change of [searchSettings].
         */
        @RequiresReadLock
        fun current(
            project: Project,
            cached: CachedExecutionGraph?,
            ruleClasses: Collection<ClassRef>,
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
            val candidates = (searchCandidates + ruleClasses).distinct().sorted()
            val previous = ClassFactsLookup(project, environment, cached?.classes.orEmpty(), classLookups)
            if (cached != null && cached.candidates == candidates) {
                val revalidated = HashMap<ClassRef, CachedClassFacts>()
                if (cached.classes.keys.all { ref -> previous.revalidated(ref)?.also { revalidated[ref] = it } != null }) {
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
            searchCandidates: List<ClassRef>,
            candidates: List<ClassRef>,
            lookup: ClassFactsLookup,
            searchNanos: Long = 0,
        ): CachedExecutionGraph {
            val buildStartedAt = System.nanoTime()
            val used = HashMap<ClassRef, CachedClassFacts>()
            val result = ExecutionGraph { ref -> used.getOrPut(ref) { lookup.current(ref) }.facts }.compute(candidates)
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
        ): List<ClassRef> {
            val scope = GlobalSearchScope.allScope(project)
            val analyzeClasses = JavaPsiFacade.getInstance(project).findClass(ANALYZE_CLASSES_FQN, scope) ?: return emptyList()
            val annotationTypes = ArrayDeque(listOf(analyzeClasses))
            val seen = hashSetOf<PsiClass>(analyzeClasses)
            val result = sortedSetOf<ClassRef>()
            while (annotationTypes.isNotEmpty()) {
                AnnotatedElementsSearch.searchPsiClasses(annotationTypes.removeFirst(), scope).forEach(
                    Processor { annotated ->
                        if (annotated.isAnnotationType) {
                            if (seen.add(annotated)) annotationTypes.addLast(annotated)
                        } else {
                            val file = annotated.containingFile?.virtualFile
                            if (file != null && file.fileType == JavaFileType.INSTANCE && isDiscoverable(file)) {
                                ClassRef.of(annotated)?.let(result::add)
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
 * The facts of one class as of [readIn]: [facts] is `null` when no class with the reference's binary name is declared
 * in its file. [dependencies] are the files the facts were read from; a class that was not found is looked up again
 * after any PSI change, because it can appear through a declaration in another language as well.
 */
internal class CachedClassFacts(
    val facts: ClassFacts?,
    private val dependencies: ArchRuleFileDependencies?,
    private val readIn: ArchRuleFileEnvironment,
) {
    /** This entry, or a re-stamped copy, while it is valid; `null` when the class must be read again. */
    fun revalidated(
        project: Project,
        environment: ArchRuleFileEnvironment,
        classLookups: ClassPresenceLookups,
    ): CachedClassFacts? {
        if (dependencies == null) {
            val mayHaveAppeared = readIn.javaDeclarationsMayDifferFrom(environment) ||
                readIn.projectRootModificationCount != environment.projectRootModificationCount ||
                readIn.dumbModeModificationCount != environment.dumbModeModificationCount ||
                readIn.psiModificationCount != environment.psiModificationCount
            return if (mayHaveAppeared) null else this
        }
        val revalidated = dependencies.revalidate(PsiManager.getInstance(project), environment, classLookups) ?: return null
        return if (revalidated === dependencies) this else CachedClassFacts(facts, revalidated, environment)
    }

    companion object {
        fun read(
            ref: ClassRef,
            project: Project,
            environment: ArchRuleFileEnvironment,
            scope: GlobalSearchScope,
        ): CachedClassFacts {
            val found = findClassByRef(project, ref, scope) ?: return CachedClassFacts(null, null, environment)
            val consulted = ArrayList<PsiElement>()
            val facts = ExecutionFactsReader(consulted).read(found)
            return CachedClassFacts(facts, ArchRuleFileDependencies.collectConsulted(consulted, environment), environment)
        }
    }
}

/** The class facts of one collection: the [previous] entries that are still valid, otherwise newly read ones. */
internal class ClassFactsLookup(
    private val project: Project,
    private val environment: ArchRuleFileEnvironment,
    private val previous: Map<ClassRef, CachedClassFacts>,
    private val classLookups: ClassPresenceLookups,
) {
    private val scope = GlobalSearchScope.allScope(project)
    private val revalidated = HashMap<ClassRef, CachedClassFacts?>()

    fun revalidated(ref: ClassRef): CachedClassFacts? {
        if (ref in revalidated) return revalidated[ref]
        return previous[ref]?.revalidated(project, environment, classLookups).also { revalidated[ref] = it }
    }

    fun current(ref: ClassRef): CachedClassFacts = revalidated(ref)
        ?: CachedClassFacts.read(ref, project, environment, scope)
}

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
 * members, which can be runnable through an `@Inherited` annotation of a superclass.
 *
 * A binary name that more than one class in the project and its libraries declares, as in two modules that each have
 * their own `com.example.ArchitectureTest`, is left out of the graph: the plugin cannot tell which of them a test run
 * loads, so the rules of those classes keep the scope they declare. [classCounts] holds how many classes declared each
 * name the graph looked up when they were last counted in [countedIn].
 */
internal class CachedExecutionGraph(
    private val searchSettings: String,
    private val searchedIn: ArchRuleFileEnvironment,
    private val searchCandidates: List<String>,
    private val candidates: List<String>,
    val result: ExecutionGraphResult,
    private val dependencies: ArchRuleFileDependencies,
    private val classCounts: Map<String, Int>,
    private val countedIn: ArchRuleFileEnvironment,
) {
    /** Whether every name the graph looked up is still declared by as many classes, counted again after a Java change. */
    private fun classCountsHold(
        project: Project,
        environment: ArchRuleFileEnvironment,
    ): Boolean {
        if (!countedIn.javaDeclarationsMayDifferFrom(environment)) return true
        val scope = GlobalSearchScope.allScope(project)
        return classCounts.all { (name, count) -> classCount(project, findClassByBinaryName(project, name, scope), scope) == count }
    }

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
            searchSettings: String,
            isDiscoverable: (VirtualFile) -> Boolean,
        ): CachedExecutionGraph {
            val reusableSearch = cached?.takeIf {
                it.searchSettings == searchSettings &&
                    it.searchedIn.projectRootModificationCount == environment.projectRootModificationCount &&
                    it.searchedIn.dumbModeModificationCount == environment.dumbModeModificationCount &&
                    !it.searchedIn.javaDeclarationsMayDifferFrom(environment)
            }
            val searchCandidates = reusableSearch?.searchCandidates ?: searchRunnableCandidates(project, isDiscoverable)
            val searchedIn = reusableSearch?.searchedIn ?: environment
            val candidates = (searchCandidates + ruleClassNames).distinct().sorted()
            if (cached != null && cached.candidates == candidates) {
                val dependencies = cached.dependencies.revalidate(PsiManager.getInstance(project), environment)
                if (dependencies != null && cached.classCountsHold(project, environment)) {
                    return CachedExecutionGraph(
                        searchSettings,
                        searchedIn,
                        searchCandidates,
                        candidates,
                        cached.result,
                        dependencies,
                        cached.classCounts,
                        environment,
                    )
                }
            }
            val consulted = ArrayList<PsiElement>()
            val reader = ExecutionFactsReader(consulted)
            val scope = GlobalSearchScope.allScope(project)
            val facts = HashMap<String, ClassFacts?>()
            val classCounts = HashMap<String, Int>()
            val result = ExecutionGraph { name ->
                if (name in facts) {
                    facts[name]
                } else {
                    val found = findClassByBinaryName(project, name, scope)
                    val count = classCount(project, found, scope).also { classCounts[name] = it }
                    found?.takeIf { count == 1 }?.let(reader::read).also { facts[name] = it }
                }
            }.compute(candidates)
            return CachedExecutionGraph(
                searchSettings = searchSettings,
                searchedIn = searchedIn,
                searchCandidates = searchCandidates,
                candidates = candidates,
                result = result,
                dependencies = ArchRuleFileDependencies.collectConsulted(consulted, environment),
                classCounts = classCounts,
                countedIn = environment,
            )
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

        /**
         * Follows the annotation types that carry `@AnalyzeClasses`, in libraries too, and collects the Java classes
         * they annotate. Without ArchUnit's `@AnalyzeClasses` on the classpath nothing is searched.
         */
        private fun searchRunnableCandidates(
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

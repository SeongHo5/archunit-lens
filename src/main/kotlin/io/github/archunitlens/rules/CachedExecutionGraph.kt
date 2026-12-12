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
 * members, which can be runnable through an `@Inherited` annotation of a superclass.
 */
internal class CachedExecutionGraph(
    private val searchSettings: String,
    private val searchedIn: ArchRuleFileEnvironment,
    private val searchCandidates: List<String>,
    private val candidates: List<String>,
    val result: ExecutionGraphResult,
    private val dependencies: ArchRuleFileDependencies,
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
                if (dependencies != null) {
                    return CachedExecutionGraph(searchSettings, searchedIn, searchCandidates, candidates, cached.result, dependencies)
                }
            }
            val consulted = ArrayList<PsiElement>()
            val reader = ExecutionFactsReader(consulted)
            val scope = GlobalSearchScope.allScope(project)
            val facts = HashMap<String, ClassFacts?>()
            val result = ExecutionGraph { name ->
                if (name in facts) facts[name] else findClassByBinaryName(project, name, scope)?.let(reader::read).also { facts[name] = it }
            }.compute(candidates)
            return CachedExecutionGraph(
                searchSettings = searchSettings,
                searchedIn = searchedIn,
                searchCandidates = searchCandidates,
                candidates = candidates,
                result = result,
                dependencies = ArchRuleFileDependencies.collectConsulted(consulted, environment),
            )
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

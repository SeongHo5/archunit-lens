package io.github.archunitlens.inspections

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiClass
import com.intellij.psi.search.ProjectScope
import com.intellij.psi.search.searches.DirectClassInheritorsSearch
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.util.Processor
import io.github.archunitlens.rules.jvmBinaryName
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

/**
 * Binary names of the named classes in the project libraries, the JDK included, that directly extend or implement a
 * JDK or library class.
 *
 * `DirectClassInheritorsSearch` computes every direct subclass of a class over its use scope, which is the whole
 * project and its libraries for a library class, and the platform drops that result on every PSI change. Library
 * classes change only with the project roots, so this cache keeps the names until the roots change and an edit in
 * a rule file does not repeat the search. It stores names, not PSI.
 */
internal object LibrarySubtypes {
    /**
     * Binary names of up to [MAX_NAMES] named direct subtypes of [owner] in the project libraries, in search order.
     * A rule file needs only one that its resolve scope contains, and the cap keeps the cache small for widely
     * implemented interfaces.
     */
    fun directSubtypeNames(owner: PsiClass): List<String> {
        val ownerName = owner.jvmBinaryName ?: return emptyList()
        val cache = cache(owner.project)
        cache[ownerName]?.let { return it }
        ProgressManager.checkCanceled()
        val names = ArrayList<String>()
        DirectClassInheritorsSearch.search(owner, ProjectScope.getLibrariesScope(owner.project), false).forEach(
            Processor { subtype ->
                subtype.jvmBinaryName?.let(names::add)
                names.size < MAX_NAMES
            },
        )
        return cache.putIfAbsent(ownerName, names) ?: names
    }

    private fun cache(project: Project): ConcurrentMap<String, List<String>> = CachedValuesManager.getManager(project).getCachedValue(
        project,
        LIBRARY_SUBTYPE_NAMES,
        {
            CachedValueProvider.Result.create(
                ConcurrentHashMap<String, List<String>>(),
                ProjectRootModificationTracker.getInstance(project),
            )
        },
        false,
    )

    private const val MAX_NAMES = 16

    private val LIBRARY_SUBTYPE_NAMES = Key.create<CachedValue<ConcurrentMap<String, List<String>>>>("archUnitLens.librarySubtypeNames")
}

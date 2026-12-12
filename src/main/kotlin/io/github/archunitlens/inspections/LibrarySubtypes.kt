package io.github.archunitlens.inspections

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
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
     * Binary names of up to [MAX_NAMES] named direct subtypes of [owner] in the project libraries. A rule file needs
     * only one that its resolve scope contains, and the cap keeps the cache small for widely implemented interfaces.
     *
     * Subtypes in the library or JDK root of the owner come first: every module that can name the owner has that root
     * in its resolve scope, so such an owner always finds a visible name. Subtypes from other roots, which the module
     * of a rule file may not see, only fill the remaining places.
     */
    fun directSubtypeNames(owner: PsiClass): List<String> {
        val ownerName = owner.jvmBinaryName ?: return emptyList()
        val project = owner.project
        val cache = cache(project)
        cache[ownerName]?.let { return it }
        ProgressManager.checkCanceled()
        val fileIndex = ProjectFileIndex.getInstance(project)
        val ownerRoot = owner.libraryRoot(fileIndex)
        val inOwnerRoot = ArrayList<String>()
        val inOtherRoots = ArrayList<String>()
        DirectClassInheritorsSearch.search(owner, ProjectScope.getLibrariesScope(project), false).forEach(
            Processor { subtype ->
                val name = subtype.jvmBinaryName ?: return@Processor true
                when {
                    ownerRoot != null && subtype.libraryRoot(fileIndex) == ownerRoot -> inOwnerRoot += name
                    inOtherRoots.size < MAX_NAMES -> inOtherRoots += name
                }
                inOwnerRoot.size < MAX_NAMES
            },
        )
        val names = (inOwnerRoot + inOtherRoots).take(MAX_NAMES)
        return cache.putIfAbsent(ownerName, names) ?: names
    }

    /** The class or source root of the library or JDK that contains this class. */
    private fun PsiClass.libraryRoot(fileIndex: ProjectFileIndex): VirtualFile? {
        val file = containingFile?.virtualFile ?: return null
        return fileIndex.getClassRootForFile(file) ?: fileIndex.getSourceRootForFile(file)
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

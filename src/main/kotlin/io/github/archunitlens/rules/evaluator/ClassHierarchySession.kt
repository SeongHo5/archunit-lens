package io.github.archunitlens.rules.evaluator

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope
import io.github.archunitlens.rules.findClassByBinaryName
import io.github.archunitlens.rules.findClassesByBinaryName
import java.util.IdentityHashMap

/** Looks up the class that a rule names by its JVM binary name. */
internal typealias ClassTargetLookup = (Project, String, GlobalSearchScope) -> PsiClass?

/** Looks up every class of the project and its libraries that has a JVM binary name. */
internal typealias ProjectClassesLookup = (Project, String) -> List<PsiClass>

/**
 * Memoizes the hierarchy facts that the class rules of one inspection pass ask for many times: the class each rule names
 * as its type argument, and whether the `extends`/`implements` hierarchy of a class can be proven. Keys and values are
 * PSI, so an instance must not outlive the visitor that created it. [targetLookup] is last, so a trailing lambda
 * replaces it.
 */
internal class ClassHierarchySession(
    private val projectClassesLookup: ProjectClassesLookup = { project, binaryName ->
        findClassesByBinaryName(project, binaryName, GlobalSearchScope.allScope(project))
    },
    private val targetLookup: ClassTargetLookup = ::findClassByBinaryName,
) {
    private val targets = HashMap<TargetKey, PsiClass?>()
    private val projectClasses = HashMap<String, List<PsiClass>>()
    private val unprovableHierarchies = IdentityHashMap<PsiClass, Boolean>()

    /** The class named [binaryName] as seen from [context], looked up once per name and resolve scope. */
    fun target(context: PsiElement, binaryName: String): PsiClass? {
        val key = TargetKey(binaryName, context.resolveScope)
        if (targets.containsKey(key)) return targets[key]
        return targetLookup(context.project, binaryName, key.scope).also { targets[key] = it }
    }

    /**
     * Every class named [binaryName] in the project and its libraries, whichever module declares it, looked up once per
     * name. Which of them the classpath of an execution path holds is for the caller to decide.
     */
    fun projectClasses(project: Project, binaryName: String): List<PsiClass> = projectClasses.getOrPut(binaryName) { projectClassesLookup(project, binaryName) }

    /**
     * Whether an `extends`/`implements` reference, or the base type of an anonymous class, anywhere in the hierarchy of
     * [aClass] is unresolved or cyclic, since such a hierarchy cannot be compiled yet.
     */
    fun hasUnprovableSupertype(aClass: PsiClass): Boolean {
        unprovableHierarchies[aClass]?.let { return it }
        val proven = mutableSetOf<PsiClass>()
        val unprovable = aClass.hasUnprovableSupertype(mutableSetOf(), proven)
        proven.forEach { unprovableHierarchies[it] = false }
        unprovableHierarchies[aClass] = unprovable
        return unprovable
    }

    private fun PsiClass.hasUnprovableSupertype(path: MutableSet<PsiClass>, proven: MutableSet<PsiClass>): Boolean {
        if (this in proven || unprovableHierarchies[this] == false) return false
        if (!path.add(this)) return true
        // An anonymous class has neither list; its only declared supertype is its base type.
        val supertypes = if (this is PsiAnonymousClass) {
            listOf(baseClassType)
        } else {
            extendsList?.referencedTypes.orEmpty().asList() + implementsList?.referencedTypes.orEmpty().asList()
        }
        if (supertypes.any { type -> type.resolve()?.hasUnprovableSupertype(path, proven) ?: true }) return true
        path.remove(this)
        proven.add(this)
        return false
    }

    private data class TargetKey(val binaryName: String, val scope: GlobalSearchScope)
}

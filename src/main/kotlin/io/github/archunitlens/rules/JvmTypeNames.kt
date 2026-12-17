package io.github.archunitlens.rules

import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.ClassUtil
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil

/*
 * Rule type names are JVM binary names (`pkg.Outer$Nested`), which ArchUnit compares through
 * `JavaClass.getName()`. Top-level names are identical to PSI qualified names; nested names are not.
 */

/**
 * The JVM binary name, or `null` for type parameters and for anonymous and local classes and their members, whose
 * javac numbering depends on attribution order.
 */
internal val PsiClass.jvmBinaryName: String?
    get() {
        if (this is PsiTypeParameter) return null
        if (PsiUtil.isLocalOrAnonymousClass(this)) return null
        return ClassUtil.getBinaryClassName(this)
    }

/**
 * The qualified names [findClassByBinaryName] looks up for [binaryName]: the name itself, then every prefix that ends
 * before a `$` of the simple name.
 */
internal fun binaryNameLookups(binaryName: String): List<String> {
    val names = mutableListOf(binaryName)
    var separator = binaryName.indexOf('$', binaryName.lastIndexOf('.') + 2)
    while (separator >= 0) {
        names += binaryName.substring(0, separator)
        separator = binaryName.indexOf('$', separator + 1)
    }
    return names
}

/** Finds the class whose JVM binary name is exactly [binaryName], so a dotted nested name finds nothing. */
internal fun findClassByBinaryName(
    project: Project,
    binaryName: String,
    scope: GlobalSearchScope,
): PsiClass? = findClassByBinaryName(binaryName) { name -> JavaPsiFacade.getInstance(project).findClass(name, scope)?.let(::listOf).orEmpty() }

/** Finds the class [ref] stands for: the class with its binary name that is declared in its file. */
internal fun findClassByRef(
    project: Project,
    ref: ClassRef,
    scope: GlobalSearchScope,
): PsiClass? = findClassByBinaryName(ref.binaryName) { name ->
    JavaPsiFacade.getInstance(project).findClasses(name, scope).filter { ClassRef.of(it)?.fileUrl == ref.fileUrl }
}

/** Every class in [scope] whose JVM binary name is exactly [binaryName], such as the classes of one name in two modules. */
internal fun findClassesByBinaryName(
    project: Project,
    binaryName: String,
    scope: GlobalSearchScope,
): List<PsiClass> = classesByBinaryName(binaryName) { name -> JavaPsiFacade.getInstance(project).findClasses(name, scope).asList() }.toList()

private fun findClassByBinaryName(
    binaryName: String,
    findClasses: (String) -> List<PsiClass>,
): PsiClass? = classesByBinaryName(binaryName, findClasses).firstOrNull()

private fun classesByBinaryName(
    binaryName: String,
    findClasses: (String) -> List<PsiClass>,
): Sequence<PsiClass> = sequence {
    yieldAll(findClasses(binaryName).filter { it.jvmBinaryName == binaryName })

    // A dollar can belong to a legal identifier. Follow only declared member classes, never javac's
    // numbered local/anonymous classes (ClassUtil.findPsiClass parses their suffix as an Int).
    val candidates = ArrayDeque<PsiClass>()
    binaryNameLookups(binaryName).drop(1).forEach { prefix ->
        findClasses(prefix).filter { it.jvmBinaryName == prefix }.forEach(candidates::addLast)
    }
    while (candidates.isNotEmpty()) {
        for (nested in candidates.removeFirst().innerClasses) {
            val name = nested.jvmBinaryName ?: continue
            if (name == binaryName) {
                yield(nested)
            } else if (binaryName.startsWith("$name\$")) {
                candidates.addLast(nested)
            }
        }
    }
}

/**
 * The erased JVM type name used for parameter and owner types: a primitive keyword, a class binary name,
 * or an element name followed by `[]` per array dimension. An unresolved class keeps its written text.
 */
internal fun PsiType.erasedJvmTypeName(): String {
    val erased = TypeConversionUtil.erasure((this as? PsiEllipsisType)?.toArrayType() ?: this)
    return when (erased) {
        is PsiPrimitiveType -> erased.canonicalText
        is PsiArrayType -> erased.componentType.erasedJvmTypeName() + "[]"
        else -> PsiUtil.resolveClassInClassTypeOnly(erased)?.jvmBinaryName ?: erased.canonicalText
    }
}

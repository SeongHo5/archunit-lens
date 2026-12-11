package io.github.archunitlens.rules

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiManager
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
        if (generateSequence(this) { it.containingClass }.any(PsiUtil::isLocalOrAnonymousClass)) return null
        return ClassUtil.getBinaryClassName(this)
    }

/** Finds the class whose JVM binary name is exactly [binaryName], so a dotted nested name finds nothing. */
internal fun findClassByBinaryName(
    project: Project,
    binaryName: String,
    scope: GlobalSearchScope,
): PsiClass? = ClassUtil.findPsiClass(PsiManager.getInstance(project), binaryName, null, true, scope)
    ?.takeIf { it.jvmBinaryName == binaryName }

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

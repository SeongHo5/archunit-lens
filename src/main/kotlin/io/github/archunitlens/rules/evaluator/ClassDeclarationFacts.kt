package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.PsiUtil
import io.github.archunitlens.rules.jvmBinaryName

/**
 * Class facts that ArchUnit 1.4.1 reads from the class file, derived from the declaration the way javac writes them.
 * `null` means the declaration does not determine the fact, so a rule that needs it produces no warning.
 *
 * Reads only the declaration and never resolves a reference.
 */
internal object ClassDeclarationFacts {
    /**
     * ArchUnit takes the simple name of a nested, local, or anonymous class from its `InnerClasses` entry (empty for an
     * anonymous class), but derives the simple name of a top-level class from its binary name, cutting at the last `$`.
     * A top-level name that contains `$` is therefore unknown.
     */
    fun simpleName(aClass: PsiClass): String? = when {
        aClass is PsiTypeParameter -> null
        aClass is PsiAnonymousClass -> ""
        aClass.isTopLevelDeclaration -> aClass.name?.takeUnless { '$' in it }
        else -> aClass.name
    }

    /**
     * The JVM binary name, which ArchUnit returns as the fully qualified name. Unknown for a local or anonymous class and
     * for every class declared inside one, because javac numbers them in attribution order.
     */
    fun binaryName(aClass: PsiClass): String? {
        if (aClass is PsiTypeParameter) return null
        if (generateSequence(aClass) { it.containingClass }.any { PsiUtil.isLocalOrAnonymousClass(it) }) return null
        return aClass.jvmBinaryName
    }

    private val PsiClass.isTopLevelDeclaration: Boolean
        get() = containingClass == null && !PsiUtil.isLocalClass(this)
}

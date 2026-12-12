package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDeclarationStatement
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiTypeParameter
import io.github.archunitlens.rules.ClassPosition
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
    fun binaryName(aClass: PsiClass): String? = aClass.jvmBinaryName

    /** `null` only for a type parameter, which ArchUnit does not see as a class. */
    fun hasPosition(
        aClass: PsiClass,
        position: ClassPosition,
    ): Boolean? {
        if (aClass is PsiTypeParameter) return null
        val anonymous = aClass is PsiAnonymousClass
        val local = aClass.isLocal
        val member = !anonymous && !local && aClass.containingClass != null
        return when (position) {
            ClassPosition.TOP_LEVEL -> !anonymous && !local && !member
            ClassPosition.NESTED -> anonymous || local || member
            ClassPosition.MEMBER -> member
            ClassPosition.INNER -> (anonymous || local || member) && isStatic(aClass) == false
            ClassPosition.ANONYMOUS -> anonymous
            ClassPosition.LOCAL -> local
        }
    }

    /**
     * Whether ArchUnit reports `STATIC`, which it reads from the `InnerClasses` flags of a member class and from the class
     * flags otherwise. javac sets it for member classes declared `static`, for member interfaces, annotations, enums, and
     * records, and for every member of an interface; ArchUnit adds it for every record. Local and anonymous classes never
     * have it otherwise, even in a static context or for a local enum or interface.
     */
    fun isStatic(aClass: PsiClass): Boolean? {
        if (aClass is PsiTypeParameter) return null
        if (aClass.isRecord) return true
        if (aClass is PsiAnonymousClass || aClass.isLocal) return false
        val outer = aClass.containingClass ?: return false
        return aClass.hasModifierProperty(PsiModifier.STATIC) || aClass.isInterface || aClass.isEnum || outer.isInterface
    }

    private val PsiClass.isTopLevelDeclaration: Boolean
        get() = containingClass == null && !isLocal

    /** Declared in a code block. Unlike `PsiUtil.isLocalClass`, a class declared inside a local class is a member class. */
    private val PsiClass.isLocal: Boolean
        get() = parent is PsiDeclarationStatement
}

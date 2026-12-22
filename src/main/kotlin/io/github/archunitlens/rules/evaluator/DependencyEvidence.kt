package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode

/**
 * The kinds of dependency ArchUnit 1.4.1 `JavaClassDependencies` reads from a class file.
 *
 * [isAccess] marks the accesses (`JavaAccess`): field accesses, calls, and method and constructor references, which
 * ArchUnit records with the owner javac writes into the instruction. The other kinds come from declarations and from
 * `instanceof` checks and class literals in code. [CATCH_CLAUSE] is read by ArchUnit 1.5.0 and later only.
 */
internal enum class DependencyCategory(val isAccess: Boolean) {
    FIELD_ACCESS(true),
    METHOD_CALL(true),
    CONSTRUCTOR_CALL(true),
    METHOD_REFERENCE(true),
    CONSTRUCTOR_REFERENCE(true),
    INHERITANCE(false),
    FIELD_TYPE(false),
    RETURN_TYPE(false),
    PARAMETER_TYPE(false),
    THROWS_CLAUSE(false),
    TYPE_PARAMETER_BOUND(false),
    ANNOTATION(false),
    ANNOTATION_MEMBER(false),
    INSTANCEOF_CHECK(false),
    CLASS_LITERAL(false),
    CATCH_CLAUSE(false),
}

/**
 * A class that a dependency points to.
 *
 * [name] is the JVM binary name (`pkg.Outer$Nested`) or, for an array, the element name followed by `[]` per
 * dimension (`pkg.Infra[]`, `int[]`). It is `null` for a local or anonymous class, a class nested in one, and an array
 * of one: javac numbers their binary names. [packageName] is the package ArchUnit assigns: an array resides in the
 * package of its element, and a primitive array in `java.lang`. [declaration] is the class, or for an array its element
 * class, when the dependency was found by resolving it, and `null` when only its name is known, as for the owner of an
 * access, and for a primitive array. [arrayDimensions] is 0 for a class.
 */
internal data class DependencyTarget(
    val name: String?,
    val packageName: String,
    val declaration: PsiClass? = null,
    val arrayDimensions: Int = 0,
)

/**
 * One dependency or access that ArchUnit 1.4.1 would read from the class file of [origin], found in source.
 *
 * [origin] is the exact class whose class file holds the dependency, which can be a nested, local, or anonymous class;
 * it is `null` for the `package-info` class of an annotated package declaration. [anchor] is the source element to
 * highlight. Evidence holds PSI and must not outlive the inspection pass that collected it.
 *
 * [isAccessTarget] is true when [target] is the target of an access (`JavaAccess.getTargetOwner()`): the owner that
 * javac records for an access category. For an access to a member of an array, ArchUnit also reads a dependency on the
 * element class and on the arrays of fewer dimensions, which are not the target of the access. [isSelf] is true when
 * [target] is [origin] itself, which only an access target can be: ArchUnit reads no dependency of a class on itself,
 * but counts its accesses to itself.
 *
 * [isGenerated] is true for an access that javac writes without code in the source, such as the superclass constructor
 * call of an implicit `super()`. A dependency rule does not count it, although ArchUnit reads a dependency from it: the
 * `extends` clause already gives the one on a written superclass, and one without any source element of its own, such as
 * on `java.lang.Object`, is a documented difference.
 *
 * [isOwnerProven] is false when [target] is only one of the classes that javac may record as the owner of the access;
 * each of them comes as evidence of its own. [target] is `null` when not even those are known. Neither can name the
 * class of a warning. An access rule, for which the owner is the only evidence, counts them, and so does a dependency
 * rule that allows only some classes ([isCountedBy]).
 *
 * [isInSwitchMapClass] is true for a call that is not in the class file of [origin] but in the synthetic class that javac
 * writes for the enum `switch` statements of its top-level class: `Outer$` and a number. The call of [origin] on the same
 * [anchor] is evidence of its own. A dependency condition does not count the one of the synthetic class; a layer rule does,
 * because it may ignore a dependency of [origin] by name.
 */
internal data class DependencyEvidence(
    val origin: PsiClass?,
    val target: DependencyTarget?,
    val category: DependencyCategory,
    val anchor: PsiElement,
    val isAccessTarget: Boolean = false,
    val isSelf: Boolean = false,
    val isGenerated: Boolean = false,
    val isOwnerProven: Boolean = true,
    val isInSwitchMapClass: Boolean = false,
)

/** Whether [condition] counts this evidence, whatever class it points to. */
internal fun DependencyEvidence.isCountedBy(condition: ConditionExpr.Dependency): Boolean {
    if (isInSwitchMapClass) return false
    return when (condition.kind) {
        DependencyKind.DEPEND_ON -> !isSelf && !isGenerated && (isOwnerProven || condition.mode.countsUnprovenOwners)
        DependencyKind.ACCESS -> isAccessTarget
    }
}

/**
 * Whether a dependency rule of this mode counts an access whose owner is not proven, which withholds its verdict. A rule
 * that forbids some classes stays silent on it; one that allows only some classes cannot tell that the owner is one of
 * them, which concerns any access.
 */
private val DependencyMode.countsUnprovenOwners: Boolean
    get() = when (this) {
        DependencyMode.ANY -> false
        DependencyMode.ONLY -> true
    }

/**
 * Whether a dependency condition of this kind counts evidence other than accesses: the types that declarations,
 * annotations, `instanceof` checks, class literals, and `catch` clauses name.
 */
internal val DependencyKind.countsTypeReferences: Boolean
    get() = when (this) {
        DependencyKind.DEPEND_ON -> true
        DependencyKind.ACCESS -> false
    }

/** Whether a dependency condition of this kind counts the accesses that javac generates ([DependencyEvidence.isGenerated]). */
internal val DependencyKind.countsGeneratedAccesses: Boolean
    get() = when (this) {
        DependencyKind.DEPEND_ON -> false
        DependencyKind.ACCESS -> true
    }

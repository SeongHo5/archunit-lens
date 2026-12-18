package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement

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
 * package of its element, and a primitive array in `java.lang`. [declaration] is the class when the dependency was found
 * by resolving it, and `null` when only its name is known, as for the owner of an access and for an array.
 */
internal data class DependencyTarget(
    val name: String?,
    val packageName: String,
    val declaration: PsiClass? = null,
)

/**
 * One dependency that ArchUnit 1.4.1 would read from the class file of [origin], found in source.
 *
 * [origin] is the exact class whose class file holds the dependency, which can be a nested, local, or anonymous class;
 * it is `null` for the `package-info` class of an annotated package declaration. [anchor] is the source element to
 * highlight. Evidence holds PSI and must not outlive the inspection pass that collected it.
 */
internal data class DependencyEvidence(
    val origin: PsiClass?,
    val target: DependencyTarget,
    val category: DependencyCategory,
    val anchor: PsiElement,
)

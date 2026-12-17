package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiPackageStatement
import io.github.archunitlens.rules.jvmBinaryName

/** Matches only annotation paths that the compiler retains in class files as declaration annotations, including direct matches. */
internal object MetaAnnotationFacts {
    fun matches(annotation: PsiAnnotation, qualifiedName: String): Boolean? {
        val declared = DeclarationAnnotationFacts.of(annotation) ?: return null
        return matches(declared, qualifiedName)
    }

    fun matches(owner: PsiModifierListOwner, qualifiedName: String): Boolean? = matchesAny(DeclarationAnnotationFacts.of(owner), qualifiedName)

    fun matches(packageStatement: PsiPackageStatement, qualifiedName: String): Boolean? = matchesAny(DeclarationAnnotationFacts.of(packageStatement), qualifiedName)

    /** Whether one of [declared], the entries of one declaration, carries [qualifiedName]. */
    fun matches(declared: List<DeclarationAnnotation>, qualifiedName: String): Boolean? = matchesAny(declared, qualifiedName)

    /** Whether the single entry [declared] carries [qualifiedName]. */
    fun matches(declared: DeclarationAnnotation, qualifiedName: String): Boolean? = matches(declared, qualifiedName, mutableSetOf())

    private fun matchesAny(declared: List<DeclarationAnnotation>, qualifiedName: String): Boolean? = declared
        .map { matches(it, qualifiedName, mutableSetOf()) }
        .anyMatch()

    private fun matches(
        declared: DeclarationAnnotation,
        qualifiedName: String,
        visited: MutableSet<String>,
    ): Boolean? = when (declared) {
        is DeclarationAnnotation.Stored -> matches(declared.type, qualifiedName, visited)
        is DeclarationAnnotation.NotStored -> false
        is DeclarationAnnotation.UnresolvedType,
        is DeclarationAnnotation.Undetermined,
        -> null
    }

    private fun matches(
        annotationClass: PsiClass,
        qualifiedName: String,
        visited: MutableSet<String>,
    ): Boolean? {
        val current = annotationClass.jvmBinaryName ?: return null
        if (current == qualifiedName) return true
        if (!visited.add(current)) return false
        var unresolved = false
        DeclarationAnnotationFacts.of(annotationClass).forEach { metaAnnotation ->
            when (matches(metaAnnotation, qualifiedName, visited)) {
                true -> return true
                null -> unresolved = true
                false -> Unit
            }
        }
        return if (unresolved) null else false
    }
}

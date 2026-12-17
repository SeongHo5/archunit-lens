package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationMemberValue
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifierList
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReferenceExpression
import io.github.archunitlens.rules.jvmBinaryName
import java.util.IdentityHashMap

private const val RETENTION_ANNOTATION = "java.lang.annotation.Retention"
private const val RETENTION_POLICY = "java.lang.annotation.RetentionPolicy"
private const val TARGET_ANNOTATION = "java.lang.annotation.Target"
private const val ELEMENT_TYPE = "java.lang.annotation.ElementType"
private const val REPEATABLE_ANNOTATION = "java.lang.annotation.Repeatable"
private const val TYPE_USE = "TYPE_USE"
private const val PACKAGE = "PACKAGE"

/**
 * One declaration annotation as javac records it in the class file, derived from the source annotations of the
 * same type written on one declaration. ArchUnit imports exactly these annotations.
 */
internal sealed interface DeclarationAnnotation {
    /** Source annotations that this entry was compiled from; more than one only for a repeated annotation. */
    val sources: List<PsiAnnotation>

    /** Recorded as a declaration annotation of [type]; a repeated `@Repeatable` annotation is recorded as its container. */
    data class Stored(val type: PsiClass, override val sources: List<PsiAnnotation>) : DeclarationAnnotation

    /** Not recorded as a declaration annotation: SOURCE retention, or a member annotation whose `@Target` is type-use only. */
    data class NotStored(override val sources: List<PsiAnnotation>) : DeclarationAnnotation

    /**
     * The annotation type does not resolve. [sources] holds every unresolved annotation written with the same simple
     * name, so more than one source means a possibly repeated annotation that javac would record as an unknown container.
     */
    data class UnresolvedType(override val sources: List<PsiAnnotation>) : DeclarationAnnotation

    /** The annotation type resolves, but its retention, `@Target`, or repeatable container cannot be determined. */
    data class Undetermined(override val sources: List<PsiAnnotation>) : DeclarationAnnotation
}

/** Whether this entry is recorded as the JVM binary name [binaryName]; `null` when that cannot be determined. */
internal fun DeclarationAnnotation.matches(binaryName: String): Boolean? = when (this) {
    is DeclarationAnnotation.Stored -> type.jvmBinaryName?.let { it == binaryName }
    is DeclarationAnnotation.NotStored -> false
    // Java has no import aliases, so a single unresolved annotation can be the target only under the target's simple
    // name. A repeated one may be recorded as a container whose name is unknown, so it can be any target.
    is DeclarationAnnotation.UnresolvedType -> if (sources.size > 1 || sources.any { it.mayName(binaryName) }) null else false
    is DeclarationAnnotation.Undetermined -> null
}

private fun PsiAnnotation.mayName(qualifiedName: String): Boolean {
    val writtenName = nameReferenceElement?.referenceName ?: return true
    return writtenName == qualifiedName.substringAfterLast('.').substringAfterLast('$')
}

/** Three-valued "any": `true` when any element is `true`, otherwise `null` when any element is unknown. */
internal fun Iterable<Boolean?>.anyMatch(): Boolean? {
    var unknown = false
    forEach { match ->
        when (match) {
            true -> return true
            null -> unknown = true
            false -> Unit
        }
    }
    return if (unknown) null else false
}

/**
 * Memoizes [DeclarationAnnotationFacts.of] per declaration for one inspection visitor, so the rules that read the
 * annotations of one declaration and their warnings resolve those annotations once. Instances must not outlive that
 * visitor because the keys are raw PSI declarations.
 */
internal class DeclarationAnnotationCache {
    private val entries = IdentityHashMap<PsiModifierListOwner, List<DeclarationAnnotation>>()

    fun of(owner: PsiModifierListOwner): List<DeclarationAnnotation> = entries.getOrPut(owner) { DeclarationAnnotationFacts.of(owner) }

    /** The entry of [owner] compiled from [annotation], or `null` when [annotation] is not one of its annotations. */
    fun of(owner: PsiModifierListOwner, annotation: PsiAnnotation): DeclarationAnnotation? = of(owner).firstOrNull { entry -> entry.sources.any { it === annotation } }
}

/** Derives the declaration annotations that remain in the class file, shared by direct and meta-annotation matching. */
internal object DeclarationAnnotationFacts {
    fun of(owner: PsiModifierListOwner): List<DeclarationAnnotation> = of(owner.modifierList?.annotations.orEmpty()) { type ->
        isDeclarationAnnotationOn(type, owner)
    }

    /** The annotations of the `package-info` class that javac compiles from the annotated [packageStatement]. */
    fun of(packageStatement: PsiPackageStatement): List<DeclarationAnnotation> = of(packageStatement.annotationList?.annotations.orEmpty()) { type ->
        isDeclarationAnnotationOn(type, PACKAGE)
    }

    private fun of(annotations: Array<out PsiAnnotation>, isDeclarationAnnotation: (PsiClass) -> Boolean?): List<DeclarationAnnotation> {
        val entries = mutableListOf<DeclarationAnnotation>()
        val sourcesByType = linkedMapOf<String, Pair<PsiClass, MutableList<PsiAnnotation>>>()
        val unresolvedByName = linkedMapOf<String, MutableList<PsiAnnotation>>()
        annotations.forEach { annotation ->
            val type = annotation.annotationClass()
            val qualifiedName = type?.qualifiedName
            val writtenName = annotation.nameReferenceElement?.referenceName
            when {
                type == null && writtenName != null -> unresolvedByName.getOrPut(writtenName, ::mutableListOf) += annotation
                type == null -> entries += DeclarationAnnotation.UnresolvedType(listOf(annotation))
                qualifiedName == null -> entries += DeclarationAnnotation.Undetermined(listOf(annotation))
                else -> sourcesByType.getOrPut(qualifiedName) { type to mutableListOf() }.second += annotation
            }
        }
        unresolvedByName.values.forEach { sources -> entries += DeclarationAnnotation.UnresolvedType(sources) }
        sourcesByType.values.forEach { (type, sources) ->
            entries += if (sources.size == 1) {
                type.declarationAnnotationOn(sources, isDeclarationAnnotation)
            } else {
                type.repeatableContainer()?.declarationAnnotationOn(sources, isDeclarationAnnotation)
                    ?: DeclarationAnnotation.Undetermined(sources)
            }
        }
        return entries
    }

    /** The entry compiled from [annotation], or `null` when it is not written in a declaration modifier list. */
    fun of(annotation: PsiAnnotation): DeclarationAnnotation? {
        val owner = (annotation.owner as? PsiModifierList)?.parent as? PsiModifierListOwner ?: return null
        return of(owner).firstOrNull { entry -> entry.sources.any { it === annotation } }
    }

    fun isAnnotatedWith(owner: PsiModifierListOwner, qualifiedName: String): Boolean? = of(owner).map { it.matches(qualifiedName) }.anyMatch()

    fun isAnnotatedWith(packageStatement: PsiPackageStatement, qualifiedName: String): Boolean? = of(packageStatement).map { it.matches(qualifiedName) }.anyMatch()

    private fun PsiAnnotation.annotationClass(): PsiClass? = resolveAnnotationType()
        ?: qualifiedName?.let { JavaPsiFacade.getInstance(project).findClass(it, resolveScope) }

    private fun PsiClass.declarationAnnotationOn(
        sources: List<PsiAnnotation>,
        isDeclarationAnnotation: (PsiClass) -> Boolean?,
    ): DeclarationAnnotation {
        val stored = when (isRetainedInClassFile(this)) {
            false -> false
            null -> null
            true -> isDeclarationAnnotation(this)
        }
        return when (stored) {
            true -> DeclarationAnnotation.Stored(this, sources)
            false -> DeclarationAnnotation.NotStored(sources)
            null -> DeclarationAnnotation.Undetermined(sources)
        }
    }

    /** Retention of [annotationType]: `false` for SOURCE, `true` for CLASS/RUNTIME or the default CLASS, `null` when unknown. */
    fun isRetainedInClassFile(annotationType: PsiClass): Boolean? {
        val retention = when (val lookup = annotationType.metaAnnotation(RETENTION_ANNOTATION)) {
            MetaAnnotationLookup.Absent -> return true
            MetaAnnotationLookup.Unknown -> return null
            is MetaAnnotationLookup.Found -> lookup.annotation
        }
        return when (retention.findDeclaredAttributeValue("value")?.enumConstantName(RETENTION_POLICY)) {
            "SOURCE" -> false
            "CLASS", "RUNTIME" -> true
            else -> null
        }
    }

    /**
     * Whether an [annotationType] annotation written on [owner] is recorded as a declaration annotation, ignoring retention;
     * `null` when `@Target` cannot be resolved or [owner] is not a class, field, method, constructor, parameter, or record
     * component.
     *
     * javac records a class annotation as a declaration annotation, including a type-use-only one, but records a
     * type-use-only member or parameter annotation only as a type annotation of the field, return, parameter, or
     * constructed type. A record component annotation counts when javac propagates it to the implicit private field;
     * one that applies only to the accessor, the canonical constructor parameter, or the component stays `null`.
     */
    fun isDeclarationAnnotationOn(annotationType: PsiClass, owner: PsiModifierListOwner): Boolean? = when (owner) {
        is PsiClass -> true
        is PsiField, is PsiRecordComponent -> isDeclarationAnnotationOn(annotationType, "FIELD")
        is PsiMethod -> isDeclarationAnnotationOn(annotationType, if (owner.isConstructor) "CONSTRUCTOR" else "METHOD")
        is PsiParameter -> isDeclarationAnnotationOn(annotationType, "PARAMETER")
        else -> null
    }

    /**
     * Whether an [annotationType] annotation on a declaration of the `@Target` element type [declarationTarget] is
     * recorded as a declaration annotation. Without `@Target` an annotation applies to every declaration context. On a
     * package, any other `@Target` does not compile, so it stays unknown.
     */
    private fun isDeclarationAnnotationOn(annotationType: PsiClass, declarationTarget: String): Boolean? {
        val target = when (val lookup = annotationType.metaAnnotation(TARGET_ANNOTATION)) {
            MetaAnnotationLookup.Absent -> return true
            MetaAnnotationLookup.Unknown -> return null
            is MetaAnnotationLookup.Found -> lookup.annotation
        }
        val value = target.findDeclaredAttributeValue("value") ?: return null
        val elements = (value as? PsiArrayInitializerMemberValue)?.initializers?.toList() ?: listOf(value)
        val elementTypes = elements.map { it.enumConstantName(ELEMENT_TYPE) ?: return null }
        return when {
            declarationTarget in elementTypes -> true
            declarationTarget != PACKAGE && TYPE_USE in elementTypes -> false
            else -> null
        }
    }

    private fun PsiClass.repeatableContainer(): PsiClass? {
        val repeatable = (metaAnnotation(REPEATABLE_ANNOTATION) as? MetaAnnotationLookup.Found)?.annotation ?: return null
        val container = repeatable.findDeclaredAttributeValue("value") as? PsiClassObjectAccessExpression ?: return null
        return (container.operand.type as? PsiClassType)?.resolve()
    }

    private fun PsiClass.metaAnnotation(qualifiedName: String): MetaAnnotationLookup {
        val annotations = modifierList?.annotations.orEmpty()
        val matches = annotations.filter { it.qualifiedName == qualifiedName }
        if (matches.size > 1) return MetaAnnotationLookup.Unknown
        matches.singleOrNull()?.let { return MetaAnnotationLookup.Found(it) }
        // An unresolved declaration of the same simple name cannot establish the default.
        val simpleName = qualifiedName.substringAfterLast('.')
        return if (annotations.any { it.nameReferenceElement?.referenceName == simpleName && it.resolveAnnotationType() == null }) {
            MetaAnnotationLookup.Unknown
        } else {
            MetaAnnotationLookup.Absent
        }
    }

    private fun PsiAnnotationMemberValue.enumConstantName(enumQualifiedName: String): String? {
        val constant = (this as? PsiReferenceExpression)?.resolve() as? PsiEnumConstant ?: return null
        return constant.name.takeIf { constant.containingClass?.qualifiedName == enumQualifiedName }
    }

    private sealed interface MetaAnnotationLookup {
        data object Absent : MetaAnnotationLookup
        data object Unknown : MetaAnnotationLookup
        data class Found(val annotation: PsiAnnotation) : MetaAnnotationLookup
    }
}

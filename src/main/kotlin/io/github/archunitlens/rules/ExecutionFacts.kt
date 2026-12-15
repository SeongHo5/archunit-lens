package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationMemberValue
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiUtil

/*
 * Facts that decide which rules ArchUnit's JUnit 5 engine runs from which test class, read from PSI and kept as plain
 * data: class names, annotation lookups, and member names, never PSI.
 */

/** A field or a method, the two kinds of `@ArchTest` member; the engine tells same-name members apart by kind. */
enum class RuleMemberKind {
    FIELD,
    METHOD,
}

/**
 * A class by its JVM binary name and the URL of the file that declares it. Two modules can each declare a class with
 * the same binary name; each test run loads one of them, so the graph keeps them apart.
 */
internal data class ClassRef(
    val binaryName: String,
    val fileUrl: String,
) : Comparable<ClassRef> {
    override fun compareTo(other: ClassRef): Int = compareValuesBy(this, other, ClassRef::binaryName, ClassRef::fileUrl)

    companion object {
        /** The reference of [psiClass], or `null` for a class without a binary name or a file. */
        fun of(psiClass: PsiClass): ClassRef? {
            val binaryName = psiClass.jvmBinaryName ?: return null
            val file = psiClass.containingFile?.originalFile?.virtualFile ?: return null
            return ClassRef(binaryName, file.url)
        }
    }
}

/** The key of [member], declared in this class. */
internal fun ClassRef.ruleKey(member: MemberFact): DeclaredRuleKey = DeclaredRuleKey(fileUrl, RuleId(binaryName, member.kind, member.name))

/**
 * The scope an `@AnalyzeClasses` annotation asks for. [TestClassPackage] stands for empty `packages` and
 * `packagesOf`, which ArchUnit resolves to the package of the test class that runs, not of the class that declares
 * the annotation; it keeps the annotation's import options.
 */
internal sealed interface ScopeTemplate {
    data class Fixed(
        val scope: AnalyzeScope,
    ) : ScopeTemplate

    data class TestClassPackage(
        val importOptions: Set<BuiltInImportOption> = emptySet(),
    ) : ScopeTemplate

    fun resolveFor(testClassPackage: String): AnalyzeScope = when (this) {
        is Fixed -> scope
        is TestClassPackage -> AnalyzeScope.Packages(listOf(testClassPackage), importOptions)
    }
}

/** What the engine's depth-first search for `@AnalyzeClasses` finds through one annotation. */
internal sealed interface AnalyzeClassesLookup {
    data class Found(
        val template: ScopeTemplate,
    ) : AnalyzeClassesLookup

    data object NotFound : AnalyzeClassesLookup

    /** An annotation on the search path did not resolve, or its retention did not resolve. */
    data object Unresolved : AnalyzeClassesLookup
}

/**
 * One annotation declared on a class, in source order. [typeName] is the annotation type's binary name, or `null`
 * when it does not resolve; [inherited] tells whether subclasses see it through `@Inherited`.
 */
internal data class AnnotationFact(
    val typeName: String?,
    val inherited: Boolean,
    val lookup: AnalyzeClassesLookup,
)

/** The class an `@ArchTest ArchTests` field includes through `ArchTests.in(...)`. */
internal sealed interface InclusionTarget {
    data class Resolved(
        val target: ClassRef,
    ) : InclusionTarget

    /** The argument is not a class literal of a resolvable class. */
    data object Unresolved : InclusionTarget
}

/** One `@ArchTest` member; [inclusion] is set for an `ArchTests` field. */
internal data class MemberFact(
    val kind: RuleMemberKind,
    val name: String,
    val archIgnored: Boolean,
    val inclusion: InclusionTarget?,
)

/**
 * What the execution graph needs of one class. [superclass] and [interfaces] hold the classes in declaration order,
 * `null` for a supertype that does not resolve or, for [superclass], is not declared. [members] of a compiled class are
 * read from its stub, so they hide same-name members of later supertypes; the class literal of an `ArchTests.in(...)`
 * initializer is not in a class file, so its inclusions are [InclusionTarget.Unresolved].
 *
 * [archIgnored] tells whether the class's own annotations carry `@ArchIgnore`, directly or as a meta-annotation;
 * [passesOnArchIgnore] whether one of them is an `@Inherited` annotation that carries it, which subclasses see too.
 */
internal data class ClassFacts(
    val ref: ClassRef,
    val packageName: String,
    val isInterface: Boolean,
    val superclass: ClassRef?,
    val interfaces: List<ClassRef?>,
    val annotations: List<AnnotationFact>,
    val members: List<MemberFact>,
    val archIgnored: Boolean,
    val passesOnArchIgnore: Boolean,
    val runsWithArchUnitRunner: Boolean,
)

/**
 * Reads [ClassFacts] from PSI. Every class, annotation, reference, and inclusion initializer it reads is added to
 * [consulted], so the caller can record the files the facts depend on. Must run in a read action.
 *
 * An annotation whose type does not resolve counts as not leading to `@AnalyzeClasses`, unless it is written as
 * `@AnalyzeClasses` itself; code with such an annotation does not compile, and the plugin keeps reading the rest of it
 * as before. A resolved annotation type whose own annotations or retention do not resolve gives
 * [AnalyzeClassesLookup.Unresolved].
 */
internal class ExecutionFactsReader(
    private val consulted: MutableCollection<PsiElement> = ArrayList(),
) {
    fun read(psiClass: PsiClass): ClassFacts? {
        val ref = ClassRef.of(psiClass) ?: return null
        consulted += psiClass
        val superclassReference = if (psiClass.isInterface) null else psiClass.extendsList?.referenceElements?.firstOrNull()
        val interfaceReferences = (if (psiClass.isInterface) psiClass.extendsList else psiClass.implementsList)
            ?.referenceElements.orEmpty()
        return ClassFacts(
            ref = ref,
            packageName = PsiUtil.getPackageName(psiClass).orEmpty(),
            isInterface = psiClass.isInterface,
            superclass = superclassReference?.let(::resolveClassName),
            interfaces = interfaceReferences.map(::resolveClassName),
            annotations = psiClass.modifierList?.annotations.orEmpty().map(::annotationFact),
            members = members(psiClass),
            archIgnored = isArchIgnored(psiClass),
            passesOnArchIgnore = !psiClass.isInterface && passesOnArchIgnore(psiClass),
            runsWithArchUnitRunner = psiClass.modifierList?.annotations.orEmpty().any(::isRunWithArchUnitRunner),
        )
    }

    private fun members(psiClass: PsiClass): List<MemberFact> {
        val fields = psiClass.fields.filter { it !is PsiEnumConstant }.mapNotNull { field ->
            if (!hasArchTest(field)) return@mapNotNull null
            MemberFact(RuleMemberKind.FIELD, field.name, isArchIgnored(field), inclusionOf(field))
        }
        val methods = psiClass.methods.filterNot(PsiMethod::isConstructor).mapNotNull { method ->
            if (!hasArchTest(method)) return@mapNotNull null
            MemberFact(RuleMemberKind.METHOD, method.name, isArchIgnored(method), null)
        }
        return fields + methods
    }

    /** Only an annotation written with the simple name `ArchTest` can resolve to it, so no other one is consulted. */
    private fun hasArchTest(member: PsiMember): Boolean = member.modifierList?.annotations.orEmpty().any { annotation ->
        annotation.nameReferenceElement?.referenceName == ARCH_TEST_SIMPLE_NAME &&
            annotation.also { consulted += it }.isArchTestAnnotation()
    }

    private fun inclusionOf(field: PsiField): InclusionTarget? {
        val declared = (field.type as? PsiClassType)?.resolve()
        field.typeElement?.innermostComponentReferenceElement?.let { consulted += it }
        if (declared?.qualifiedName != ARCH_TESTS_FQN) return null
        val initializer = field.initializer ?: return InclusionTarget.Unresolved
        consulted += initializer
        return archTestsInclusionTarget(initializer)
    }

    private fun resolveClassName(reference: PsiJavaCodeReferenceElement): ClassRef? {
        consulted += reference
        return (reference.resolve() as? PsiClass)?.let(ClassRef::of)
    }

    private fun annotationFact(annotation: PsiAnnotation): AnnotationFact {
        consulted += annotation
        val type = annotation.nameReferenceElement?.resolve() as? PsiClass
        if (type == null) {
            val lookup = if (annotation.isAnalyzeClassesAnnotation()) {
                AnalyzeClassesLookup.Found(annotation.analyzeScopeTemplate())
            } else {
                AnalyzeClassesLookup.NotFound
            }
            return AnnotationFact(typeName = null, inherited = false, lookup = lookup)
        }
        val lookup = if (type.qualifiedName == ANALYZE_CLASSES_FQN) {
            AnalyzeClassesLookup.Found(annotation.analyzeScopeTemplate())
        } else {
            metaLookup(type, HashSet())
        }
        return AnnotationFact(typeName = type.jvmBinaryName, inherited = isInherited(type), lookup = lookup)
    }

    /**
     * Follows ArchUnit's `ReflectionUtils.tryFindAnnotation`: an annotation is seen only when its type is retained at
     * runtime, and its own annotations are searched depth-first in declaration order, each type once.
     */
    private fun metaLookup(
        type: PsiClass,
        visited: MutableSet<PsiClass>,
    ): AnalyzeClassesLookup {
        if (!visited.add(type)) return AnalyzeClassesLookup.NotFound
        if (type.qualifiedName?.startsWith(JAVA_LANG_ANNOTATION_PREFIX) == true) return AnalyzeClassesLookup.NotFound
        when (retentionOf(type)) {
            Retention.RUNTIME -> Unit
            Retention.INVISIBLE -> return AnalyzeClassesLookup.NotFound
            Retention.UNRESOLVED -> return AnalyzeClassesLookup.Unresolved
        }
        var unresolved = false
        for (meta in type.modifierList?.annotations.orEmpty()) {
            consulted += meta
            val metaType = meta.nameReferenceElement?.resolve() as? PsiClass
            val lookup = when {
                metaType == null -> AnalyzeClassesLookup.Unresolved
                metaType.qualifiedName == ANALYZE_CLASSES_FQN -> AnalyzeClassesLookup.Found(meta.analyzeScopeTemplate())
                else -> metaLookup(metaType, visited)
            }
            when (lookup) {
                is AnalyzeClassesLookup.Found -> return if (unresolved) AnalyzeClassesLookup.Unresolved else lookup
                AnalyzeClassesLookup.Unresolved -> unresolved = true
                AnalyzeClassesLookup.NotFound -> Unit
            }
        }
        return if (unresolved) AnalyzeClassesLookup.Unresolved else AnalyzeClassesLookup.NotFound
    }

    private enum class Retention { RUNTIME, INVISIBLE, UNRESOLVED }

    private fun retentionOf(type: PsiClass): Retention {
        val retention = type.modifierList?.annotations.orEmpty().firstOrNull { annotation ->
            annotation.nameReferenceElement?.referenceName == "Retention"
        } ?: return Retention.INVISIBLE
        consulted += retention
        if (retention.qualifiedName != RETENTION_FQN) return Retention.UNRESOLVED
        val value = retention.findAttributeValue("value") as? PsiReferenceExpression ?: return Retention.UNRESOLVED
        val constant = value.resolve() as? PsiEnumConstant ?: return Retention.UNRESOLVED
        return if (constant.name == "RUNTIME") Retention.RUNTIME else Retention.INVISIBLE
    }

    private fun isInherited(type: PsiClass): Boolean = type.modifierList?.annotations.orEmpty().any { annotation ->
        consulted += annotation
        annotation.qualifiedName == INHERITED_FQN
    }

    /** `@ArchIgnore` present directly or as a runtime-retained meta-annotation, as JUnit's `findAnnotation` sees it. */
    fun isArchIgnored(owner: PsiModifierListOwner): Boolean = owner.modifierList?.annotations.orEmpty().any { annotation ->
        consulted += annotation
        val type = annotation.nameReferenceElement?.resolve() as? PsiClass ?: return@any false
        type.isArchIgnore() || metaAnnotatedWithArchIgnore(type, HashSet())
    }

    private fun passesOnArchIgnore(psiClass: PsiClass): Boolean = psiClass.modifierList?.annotations.orEmpty().any { annotation ->
        consulted += annotation
        val type = annotation.nameReferenceElement?.resolve() as? PsiClass ?: return@any false
        isInherited(type) && (type.isArchIgnore() || metaAnnotatedWithArchIgnore(type, HashSet()))
    }

    private fun metaAnnotatedWithArchIgnore(
        type: PsiClass,
        visited: MutableSet<PsiClass>,
    ): Boolean {
        if (!visited.add(type) || retentionOf(type) != Retention.RUNTIME) return false
        return type.modifierList?.annotations.orEmpty().any { meta ->
            consulted += meta
            val metaType = meta.nameReferenceElement?.resolve() as? PsiClass ?: return@any false
            metaType.isArchIgnore() || metaAnnotatedWithArchIgnore(metaType, visited)
        }
    }

    private fun PsiClass.isArchIgnore(): Boolean = isAnnotationType && qualifiedName == ARCH_IGNORE_FQN

    private fun isRunWithArchUnitRunner(annotation: PsiAnnotation): Boolean {
        if (annotation.nameReferenceElement?.referenceName != "RunWith") return false
        consulted += annotation
        if (annotation.qualifiedName != RUN_WITH_FQN) return false
        val runner = annotation.findDeclaredAttributeValue("value") as? PsiClassObjectAccessExpression ?: return false
        return PsiUtil.resolveClassInClassTypeOnly(runner.operand.type)?.qualifiedName == ARCH_UNIT_RUNNER_FQN
    }
}

/**
 * The class that `ArchTests.in(X.class)` includes, read from a field initializer: [InclusionTarget.Resolved] for a
 * class literal of a resolvable class, otherwise [InclusionTarget.Unresolved].
 */
internal fun archTestsInclusionTarget(initializer: PsiExpression): InclusionTarget {
    val call = PsiUtil.skipParenthesizedExprDown(initializer) as? PsiMethodCallExpression ?: return InclusionTarget.Unresolved
    if (call.methodExpression.referenceName != "in") return InclusionTarget.Unresolved
    if (call.resolveMethod()?.containingClass?.qualifiedName != ARCH_TESTS_FQN) return InclusionTarget.Unresolved
    val argument = call.argumentList.expressions.singleOrNull()
        ?.let(PsiUtil::skipParenthesizedExprDown) as? PsiClassObjectAccessExpression
        ?: return InclusionTarget.Unresolved
    val target = PsiUtil.resolveClassInClassTypeOnly(argument.operand.type)?.let(ClassRef::of) ?: return InclusionTarget.Unresolved
    return InclusionTarget.Resolved(target)
}

/** Recognizes `@ArchTest` by its resolved or written name. */
internal fun PsiAnnotation.isArchTestAnnotation(): Boolean {
    val name = qualifiedName ?: text.removePrefix("@").substringBefore("(")
    return name == ARCH_TEST_FQN || (name == ARCH_TEST_SIMPLE_NAME && containingJavaFile().imports(ARCH_TEST_FQN))
}

/** Recognizes `@AnalyzeClasses` by its resolved or written name, so a project without ArchUnit keeps its scopes. */
internal fun PsiAnnotation.isAnalyzeClassesAnnotation(): Boolean {
    val name = qualifiedName ?: text.removePrefix("@").substringBefore("(")
    return name == ANALYZE_CLASSES_FQN || (name == "AnalyzeClasses" && containingJavaFile().imports(ANALYZE_CLASSES_FQN))
}

/**
 * The scope of one `@AnalyzeClasses` annotation. Nonempty `locations` or `classes`, an `importOptions` class that is
 * not one of [BuiltInImportOption] or does not resolve, `wholeClasspath = true`, an unknown or repeated attribute, and a
 * value that does not resolve give [AnalyzeScope.Unknown].
 */
internal fun PsiAnnotation.analyzeScopeTemplate(): ScopeTemplate {
    val unknown = ScopeTemplate.Fixed(AnalyzeScope.Unknown)
    val attributes = parameterList.attributes
    if (attributes.any { it.name !in ANALYZE_CLASSES_ATTRIBUTES || it.value == null } || attributes.map { it.name }.distinct().size != attributes.size) {
        return unknown
    }
    if (listOf("locations", "classes").any { !hasEmptyAttribute(it) }) return unknown
    val wholeClasspath = findDeclaredAttributeValue("wholeClasspath")
    if (wholeClasspath != null && wholeClasspath.constantValue() != false) return unknown
    val importOptions = classLiteralValues("importOptions") { BuiltInImportOption.ofQualifiedName(it.qualifiedName) }?.toSet() ?: return unknown

    val packages = attributeValues("packages") { it.constantValue() as? String } ?: return unknown
    val packagesOf = classLiteralValues("packagesOf") { (it.containingFile as? PsiJavaFile)?.packageName } ?: return unknown
    val configured = (packages + packagesOf).distinct()
    return if (configured.isEmpty()) {
        ScopeTemplate.TestClassPackage(importOptions)
    } else {
        ScopeTemplate.Fixed(AnalyzeScope.Packages(configured, importOptions))
    }
}

/** What [extract] gives for each class literal of attribute [name], or `null` when one is not a resolvable class literal or gives `null`. */
private fun <T : Any> PsiAnnotation.classLiteralValues(
    name: String,
    extract: (PsiClass) -> T?,
): List<T>? = attributeValues(name) { value ->
    val classLiteral = value as? PsiClassObjectAccessExpression ?: return@attributeValues null
    PsiUtil.resolveClassInClassTypeOnly(classLiteral.operand.type)?.let(extract)
}

private fun PsiAnnotation.hasEmptyAttribute(name: String): Boolean {
    val value = findDeclaredAttributeValue(name) ?: return true
    return value is PsiArrayInitializerMemberValue && value.initializers.isEmpty()
}

private fun <T : Any> PsiAnnotation.attributeValues(
    name: String,
    extract: (PsiAnnotationMemberValue) -> T?,
): List<T>? {
    val value = findDeclaredAttributeValue(name) ?: return emptyList()
    val values = if (value is PsiArrayInitializerMemberValue) value.initializers.toList() else listOf(value)
    return values.map { extract(it) ?: return null }
}

private fun PsiAnnotationMemberValue.constantValue(): Any? = (this as? PsiExpression)?.let {
    JavaPsiFacade.getInstance(project).constantEvaluationHelper.computeConstantExpression(it)
}

private fun PsiAnnotation.containingJavaFile(): PsiJavaFile? = containingFile as? PsiJavaFile

internal fun PsiJavaFile?.imports(qualifiedName: String): Boolean = this?.importList
    ?.allImportStatements
    ?.filterIsInstance<PsiImportStatement>()
    ?.any { it.qualifiedName == qualifiedName } == true

private val ANALYZE_CLASSES_ATTRIBUTES = setOf("packages", "packagesOf", "locations", "importOptions", "wholeClasspath", "cacheMode", "classes")

internal const val ARCH_TEST_FQN = "com.tngtech.archunit.junit.ArchTest"
internal const val ARCH_TEST_SIMPLE_NAME = "ArchTest"
internal const val ARCH_TESTS_FQN = "com.tngtech.archunit.junit.ArchTests"
internal const val ARCH_IGNORE_FQN = "com.tngtech.archunit.junit.ArchIgnore"
internal const val ANALYZE_CLASSES_FQN = "com.tngtech.archunit.junit.AnalyzeClasses"
private const val ARCH_UNIT_RUNNER_FQN = "com.tngtech.archunit.junit.ArchUnitRunner"
private const val RUN_WITH_FQN = "org.junit.runner.RunWith"
private const val RETENTION_FQN = "java.lang.annotation.Retention"
private const val INHERITED_FQN = "java.lang.annotation.Inherited"
private const val JAVA_LANG_ANNOTATION_PREFIX = "java.lang.annotation."

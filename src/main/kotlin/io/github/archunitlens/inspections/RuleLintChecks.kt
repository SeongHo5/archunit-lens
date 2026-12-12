package io.github.archunitlens.inspections

import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiField
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiParameter
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.DirectClassInheritorsSearch
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.quickfix.ReplaceWithBinaryNameQuickFix
import io.github.archunitlens.rules.PackagePattern
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.evaluator.DeclarationAnnotationFacts
import io.github.archunitlens.rules.findClassByBinaryName
import io.github.archunitlens.rules.jvmBinaryName
import io.github.archunitlens.ui.hint
import io.github.archunitlens.ui.label

/**
 * The checks of [ArchUnitLensRuleLintInspection] for one inspection pass over one rule file.
 *
 * A call is checked only when it resolves to a method declared in an ArchUnit class (`com.tngtech.archunit`) and the
 * argument is passed to a `String` or `Class` parameter of that method, so same-name project helpers and overloads that
 * take predicates are never reported. Calls inside lambdas and anonymous classes of the initializer are skipped because
 * they may never run. Every check stays silent when a type, a constant, or a retention does not resolve.
 *
 * The leaf names come from the ArchUnit 1.4.1 sources: the DSL methods and their `Predicates`/`ArchConditions`
 * factories that pass the argument to `PackageMatcher`, to `CanBeAnnotated.Predicates.annotatedWith(Class)`, or that
 * compare it with `JavaClass.getName()`, which is the JVM binary name.
 */
internal class RuleLintChecks(
    private val holder: ProblemsHolder,
    private val resolveScope: GlobalSearchScope,
) {
    private val project = holder.project
    private val firstSubtypes = HashMap<PsiClass, PsiClass?>()

    /** Reports an `@ArchTest` field that ArchUnit runs but that is not `static final`, with the Rule Overview wording. */
    fun checkDeclaration(
        field: PsiField,
        shape: UnsupportedDeclarationShape?,
    ) {
        if (shape != UnsupportedDeclarationShape.NOT_STATIC && shape != UnsupportedDeclarationShape.NOT_FINAL) return
        val reason = UnsupportedReason.UnsupportedDeclaration(shape)
        holder.registerProblem(
            field.nameIdentifier,
            ArchUnitLensBundle.message("ruleLint.archTestField", reason.label(), reason.hint().orEmpty()),
            ProblemHighlightType.INFORMATION,
        )
    }

    /** Checks the ArchUnit calls of a rule field initializer. */
    fun checkInitializer(initializer: PsiExpression) {
        initializer.accept(
            object : JavaRecursiveElementWalkingVisitor() {
                override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                    super.visitMethodCallExpression(expression)
                    checkCall(expression)
                }

                override fun visitLambdaExpression(expression: PsiLambdaExpression) = Unit

                override fun visitClass(aClass: PsiClass) = Unit
            },
        )
    }

    private fun checkCall(call: PsiMethodCallExpression) {
        val name = call.methodExpression.referenceName ?: return
        if (name !in PACKAGE_IDENTIFIER_LEAVES && name !in ANNOTATION_LEAVES && name !in TYPE_NAME_LEAVES && name !in OWNER_LEAVES) return
        ProgressManager.checkCanceled()
        val method = call.resolveMethod()?.takeIf { it.isArchUnitMethod() } ?: return
        val arguments = call.argumentList.expressions
        PACKAGE_IDENTIFIER_LEAVES[name]?.let { firstIndex ->
            arguments.forEachIndexed { index, argument ->
                if (index >= firstIndex && method.parameterFor(index).isString()) checkPackageIdentifier(argument)
            }
        }
        if (name in ANNOTATION_LEAVES) arguments.singleOrNull()?.let { checkAnnotationRetention(it, method.parameterFor(0)) }
        TYPE_NAME_LEAVES[name]?.let { positions ->
            arguments.forEachIndexed { index, argument ->
                if (positions.includes(index, arguments.size) && method.parameterFor(index).isString()) checkTypeName(argument)
            }
        }
        if (name in OWNER_LEAVES && arguments.size >= 2) checkOwner(name, arguments[0], arguments[1], method.parameterFor(0))
    }

    private fun checkPackageIdentifier(argument: PsiExpression) {
        val identifier = argument.constantString() ?: return
        val reason = PackagePattern.invalidReason(identifier) ?: return
        holder.registerProblem(
            argument,
            ArchUnitLensBundle.message("ruleLint.packageIdentifier.invalid", identifier, reason),
            ProblemHighlightType.GENERIC_ERROR,
        )
    }

    private fun checkAnnotationRetention(
        argument: PsiExpression,
        parameter: PsiParameter?,
    ) {
        val classLiteral = argument as? PsiClassObjectAccessExpression
        val annotation = when {
            classLiteral != null && parameter.isClass() -> PsiUtil.resolveClassInClassTypeOnly(classLiteral.operand.type)
            classLiteral == null && parameter.isString() -> argument.constantString()?.let { findClassByBinaryName(project, it, resolveScope) }
            else -> null
        } ?: return
        if (!annotation.isAnnotationType || DeclarationAnnotationFacts.isRetainedInClassFile(annotation) != false) return
        val annotationName = annotation.jvmBinaryName ?: return
        val key = if (classLiteral != null) "ruleLint.annotation.sourceRetention.classLiteral" else "ruleLint.annotation.sourceRetention.name"
        holder.registerProblem(argument, ArchUnitLensBundle.message(key, annotationName), ProblemHighlightType.WARNING)
    }

    private fun checkTypeName(argument: PsiExpression) {
        val typeName = argument.constantString()?.takeIf { it.contains('.') } ?: return
        val facade = JavaPsiFacade.getInstance(project)
        val nested = facade.findClasses(typeName, resolveScope).singleOrNull { it.containingClass != null } ?: return
        val binaryName = nested.jvmBinaryName?.takeIf { it != typeName } ?: return
        // A top-level class in a package named like the outer class has the dotted name as its binary name.
        if (facade.findClasses(typeName, GlobalSearchScope.allScope(project)).any { it.jvmBinaryName == typeName }) return
        if (findClassByBinaryName(project, typeName, GlobalSearchScope.allScope(project)) != null) return
        val literal = argument as? PsiLiteralExpression
        holder.registerProblem(
            argument,
            ArchUnitLensBundle.message("ruleLint.typeName.nested", typeName, binaryName),
            ProblemHighlightType.WARNING,
            *listOfNotNull(literal?.let { ReplaceWithBinaryNameQuickFix(binaryName) }).toTypedArray(),
        )
    }

    private fun checkOwner(
        leafName: String,
        ownerArgument: PsiExpression,
        memberArgument: PsiExpression,
        ownerParameter: PsiParameter?,
    ) {
        val classLiteral = ownerArgument as? PsiClassObjectAccessExpression
        val owner = when {
            classLiteral != null && ownerParameter.isClass() -> PsiUtil.resolveClassInClassTypeOnly(classLiteral.operand.type)
            classLiteral == null && ownerParameter.isString() ->
                ownerArgument.constantString()?.let { findClassByBinaryName(project, it, resolveScope) }
            else -> null
        } ?: return
        // javac records `Object` itself as the owner of `Object` members called on a class receiver.
        if (owner.hasModifierProperty(PsiModifier.FINAL) || owner.qualifiedName == CommonClassNames.JAVA_LANG_OBJECT) return
        val memberName = memberArgument.constantString()
        if (memberName != null && owner.declaresOnlyUninherited(leafName, memberName)) return
        val subtype = firstSubtype(owner) ?: return
        val ownerName = owner.jvmBinaryName ?: return
        val memberPredicate = memberName?.let { ".and(target(name(\"$it\")))" }.orEmpty()
        holder.registerProblem(
            ownerArgument,
            ArchUnitLensBundle.message(
                "ruleLint.owner.subtypes",
                ownerName,
                subtype.jvmBinaryName ?: subtype.name.orEmpty(),
                "${leafName}Where(target(owner(assignableTo(${ownerArgument.text})))$memberPredicate)",
            ),
            ProblemHighlightType.WEAK_WARNING,
        )
    }

    /**
     * The first named class that directly extends or implements [owner] in the resolve scope of the rule file, which
     * holds the classes ArchUnit can import for the rule's test. Project sources are searched first so that the message
     * names a familiar class; each search stops at the first match.
     */
    private fun firstSubtype(owner: PsiClass): PsiClass? = firstSubtypes.getOrPut(owner) {
        ProgressManager.checkCanceled()
        val projectScope = GlobalSearchScope.projectScope(project).intersectWith(resolveScope)
        DirectClassInheritorsSearch.search(owner, projectScope, false).findFirst()
            ?: DirectClassInheritorsSearch.search(owner, resolveScope, false).findFirst()
    }

    /** Whether every member named [memberName] that this class declares is private or a static interface method. */
    private fun PsiClass.declaresOnlyUninherited(
        leafName: String,
        memberName: String,
    ): Boolean {
        val members = if (leafName == "callMethod") {
            findMethodsByName(memberName, false).toList()
        } else {
            listOfNotNull(findFieldByName(memberName, false))
        }
        return members.isNotEmpty() &&
            members.all { member ->
                member.hasModifierProperty(PsiModifier.PRIVATE) ||
                    (isInterface && member is PsiMethod && member.hasModifierProperty(PsiModifier.STATIC))
            }
    }

    private fun PsiExpression.constantString(): String? = JavaPsiFacade.getInstance(project)
        .constantEvaluationHelper
        .computeConstantExpression(this) as? String

    private fun PsiMethod.isArchUnitMethod(): Boolean = containingClass?.qualifiedName?.startsWith(ARCHUNIT_PACKAGE_PREFIX) == true

    /** The parameter that receives argument [index], following a trailing varargs parameter. */
    private fun PsiMethod.parameterFor(index: Int): PsiParameter? {
        val parameters = parameterList.parameters
        return parameters.getOrNull(index) ?: parameters.lastOrNull()?.takeIf { it.isVarArgs }
    }

    private fun PsiParameter?.isString(): Boolean {
        val type = this?.type ?: return false
        val elementType = (type as? PsiEllipsisType)?.componentType ?: type
        return elementType.equalsToText(CommonClassNames.JAVA_LANG_STRING)
    }

    private fun PsiParameter?.isClass(): Boolean {
        val type = this?.type ?: return false
        return TypeConversionUtil.erasure(type).equalsToText(CommonClassNames.JAVA_LANG_CLASS)
    }
}

/** Which arguments of a type-name leaf are type names: all of them, or the owner and the parameter types of a target. */
private enum class TypeNamePositions {
    ALL,
    OWNER,
    OWNER_AND_PARAMETERS_AFTER_NAME,
    ;

    fun includes(
        index: Int,
        argumentCount: Int,
    ): Boolean = when (this) {
        ALL -> true
        OWNER -> index == 0 && argumentCount == 2
        OWNER_AND_PARAMETERS_AFTER_NAME -> index == 0 || index >= 2
    }
}

private const val ARCHUNIT_PACKAGE_PREFIX = "com.tngtech.archunit."

/** Leaves whose `String` arguments from the given index on reach `PackageMatcher.of`. */
private val PACKAGE_IDENTIFIER_LEAVES: Map<String, Int> = listOf(
    "resideInAPackage", "resideInAnyPackage", "resideOutsideOfPackage", "resideOutsideOfPackages",
    "accessClassesThatResideIn", "accessClassesThatResideInAnyPackage", "onlyBeAccessedByAnyPackage", "byAnyPackage",
    "onlyHaveDependentsInAnyPackage", "onlyHaveDependenciesInAnyPackage", "definedBy",
    "consideringOnlyDependenciesInAnyPackage", "ensureAllClassesAreContainedInArchitectureIgnoring",
    "domainModels", "domainServices", "applicationServices", "matching", "defineByPackages", "definedByPackages",
).associateWith { 0 } + ("adapter" to 1)

/** Leaves that look up an annotation type; the `Class` overloads reject SOURCE retention, the `String` ones never match it. */
private val ANNOTATION_LEAVES = setOf(
    "areAnnotatedWith", "areNotAnnotatedWith", "beAnnotatedWith", "notBeAnnotatedWith",
    "areMetaAnnotatedWith", "areNotMetaAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
    "annotatedWith", "metaAnnotatedWith",
)

/** Leaves whose `String` type names ArchUnit compares with `JavaClass.getName()`. */
private val TYPE_NAME_LEAVES: Map<String, TypeNamePositions> = (
    ANNOTATION_LEAVES + listOf(
        "haveFullyQualifiedName", "notHaveFullyQualifiedName", "fullyQualifiedName",
        "areAssignableTo", "areNotAssignableTo", "areAssignableFrom", "areNotAssignableFrom",
        "beAssignableTo", "notBeAssignableTo", "beAssignableFrom", "notBeAssignableFrom", "assignableTo", "assignableFrom",
        "implement", "doNotImplement", "notImplement", "be", "notBe", "theClass", "noClass",
        "areDeclaredIn", "areNotDeclaredIn", "beDeclaredIn", "notBeDeclaredIn", "declaredIn",
        "haveRawType", "notHaveRawType", "rawType", "haveRawReturnType", "notHaveRawReturnType", "rawReturnType",
        "haveRawParameterTypes", "notHaveRawParameterTypes", "rawParameterTypes",
        "declareThrowableOfType", "notDeclareThrowableOfType", "callConstructor",
    )
    ).associateWith { TypeNamePositions.ALL } +
    listOf("accessField", "getField", "setField").associateWith { TypeNamePositions.OWNER } +
    ("callMethod" to TypeNamePositions.OWNER_AND_PARAMETERS_AFTER_NAME)

/** Exact field access and method call leaves, whose owner ArchUnit compares with the static type of the receiver. */
private val OWNER_LEAVES = setOf("callMethod", "accessField", "getField", "setField")

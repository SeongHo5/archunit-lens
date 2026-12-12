package io.github.archunitlens.inspections

import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.psi.CommonClassNames
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiLambdaExpression
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.DirectClassInheritorsSearch
import com.intellij.psi.util.PsiUtil
import com.intellij.psi.util.TypeConversionUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.quickfix.ReplaceWithBinaryNameQuickFix
import io.github.archunitlens.rules.PackagePattern
import io.github.archunitlens.rules.evaluator.DeclarationAnnotationFacts
import io.github.archunitlens.rules.findClassByBinaryName
import io.github.archunitlens.rules.jvmBinaryName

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
    private val firstSubtypeNames = HashMap<PsiClass, String?>()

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
        if (name in OWNER_LEAVES && arguments.size >= 2) checkOwner(name, arguments, method)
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
        // The Class overloads throw when the rule is created; the String overloads create a rule that never matches.
        if (classLiteral != null) {
            holder.registerProblem(
                argument,
                ArchUnitLensBundle.message("ruleLint.annotation.sourceRetention.classLiteral", annotationName),
                ProblemHighlightType.GENERIC_ERROR,
            )
        } else {
            holder.registerProblem(
                argument,
                ArchUnitLensBundle.message("ruleLint.annotation.sourceRetention.name", annotationName),
                ProblemHighlightType.WARNING,
            )
        }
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
        arguments: Array<PsiExpression>,
        method: PsiMethod,
    ) {
        val ownerArgument = arguments[0]
        val memberArgument = arguments[1]
        val ownerParameter = method.parameterFor(0)
        val classLiteral = ownerArgument as? PsiClassObjectAccessExpression
        val owner = when {
            classLiteral != null && ownerParameter.isClass() -> PsiUtil.resolveClassInClassTypeOnly(classLiteral.operand.type)
            classLiteral == null && ownerParameter.isString() ->
                ownerArgument.constantString()?.let { findClassByBinaryName(project, it, resolveScope) }
            else -> null
        } ?: return
        if (owner.hasModifierProperty(PsiModifier.FINAL) || owner.qualifiedName == CommonClassNames.JAVA_LANG_OBJECT) return
        val memberName = memberArgument.constantString()
        if (memberName != null && owner.declaresOnlyUninherited(leafName, memberName)) return
        // javac records `Object` as the owner of a call to a method that only `Object` declares, whatever the receiver
        // class, so neither this rule nor the `assignableTo` form matches such a call.
        if (memberName != null && leafName == "callMethod" && owner.targetsOnlyObjectMethods(memberName, parameterTypeNames(arguments, method))) return
        val subtypeName = firstSubtypeName(owner) ?: return
        val ownerName = owner.jvmBinaryName ?: return
        // The replacement widens the owner only: it keeps the rule's own name and, for a method, its parameter types,
        // which ArchUnit's `callMethod` always compares, an empty list included.
        val ownerPredicate = "target(owner(assignableTo(${ownerArgument.text})))"
        val namePredicate = "target(name(${memberArgument.text}))"
        val message = if (leafName == "callMethod") {
            val parameterTypes = arguments.drop(2).joinToString { it.text }.ifEmpty { NO_PARAMETER_TYPES }
            // The parameter types come first: only `JavaCall.Predicates.target` accepts them, and a predicate that
            // `JavaAccess.Predicates.target` built first would turn the next `.and(...)` into the static
            // `DescribedPredicate.and`, which drops the predicates before it, when a file imports both.
            ArchUnitLensBundle.message(
                "ruleLint.owner.subtypes.call",
                ownerName,
                subtypeName,
                "callMethodWhere(target(rawParameterTypes($parameterTypes)).and($ownerPredicate).and($namePredicate))",
            )
        } else {
            ArchUnitLensBundle.message("ruleLint.owner.subtypes", ownerName, subtypeName, "${leafName}Where($ownerPredicate.and($namePredicate))")
        }
        holder.registerProblem(ownerArgument, message, ProblemHighlightType.WEAK_WARNING)
    }

    /**
     * The binary name of a named class that directly extends or implements [owner] in the resolve scope of the rule
     * file, which holds the classes ArchUnit can import for the rule's test, or null when there is none.
     *
     * The platform computes all direct subclasses of the owner over its use scope before it returns the first one, and
     * drops that result on every PSI change. A JDK or library owner has the whole project and its libraries as use
     * scope, so its library subtypes come from [LibrarySubtypes], which keeps them until the project roots change;
     * only an owner without a library subtype is searched again, for a subtype in the project sources. A project owner
     * keeps the plain search, whose use scope is the project.
     */
    private fun firstSubtypeName(owner: PsiClass): String? = firstSubtypeNames.getOrPut(owner) {
        ProgressManager.checkCanceled()
        val ownerFile = owner.containingFile?.virtualFile
        if (ownerFile != null && ProjectFileIndex.getInstance(project).isInContent(ownerFile)) {
            return@getOrPut DirectClassInheritorsSearch.search(owner, resolveScope, false).findFirst()?.jvmBinaryName
        }
        LibrarySubtypes.directSubtypeNames(owner).firstOrNull { findClassByBinaryName(project, it, resolveScope) != null }
            ?: DirectClassInheritorsSearch.search(owner, GlobalSearchScope.projectScope(project).intersectWith(resolveScope), false)
                .findFirst()?.jvmBinaryName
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

    /**
     * Whether every method named [methodName] that this class declares or inherits, and that takes exactly the
     * [parameterTypeNames] of the rule, is declared in `java.lang.Object`. An interface inherits the public `Object`
     * methods too. When the rule's parameter types are not known, every method of that name counts.
     */
    private fun PsiClass.targetsOnlyObjectMethods(
        methodName: String,
        parameterTypeNames: List<String>?,
    ): Boolean {
        val objectMethods = if (isInterface) {
            JavaPsiFacade.getInstance(project).findClass(CommonClassNames.JAVA_LANG_OBJECT, resolveScope)
                ?.findMethodsByName(methodName, false)
                .orEmpty()
                .filter { it.hasModifierProperty(PsiModifier.PUBLIC) }
        } else {
            emptyList()
        }
        val candidates = (findMethodsByName(methodName, true).toList() + objectMethods).distinct()
        val targets = if (parameterTypeNames == null) {
            candidates
        } else {
            candidates.filter { candidate -> candidate.parameterList.parameters.map { it.type.archUnitTypeName() } == parameterTypeNames }
        }
        return targets.isNotEmpty() && targets.all { it.containingClass?.qualifiedName == CommonClassNames.JAVA_LANG_OBJECT }
    }

    /**
     * The parameter types that a `callMethod` rule names after the method name, as `JavaClass.getName()` spells them,
     * or null when one of them is not a resolved class literal or a constant string.
     */
    private fun parameterTypeNames(
        arguments: Array<PsiExpression>,
        method: PsiMethod,
    ): List<String>? = arguments.drop(2).mapIndexed { offset, argument ->
        val parameter = method.parameterFor(offset + 2)
        val classLiteral = argument as? PsiClassObjectAccessExpression
        when {
            classLiteral != null && parameter.isClass() -> classLiteral.operand.type.archUnitTypeName()
            classLiteral == null && parameter.isString() -> argument.constantString()
            else -> null
        } ?: return null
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
        val elementType = (type as? PsiEllipsisType)?.componentType ?: type
        return TypeConversionUtil.erasure(elementType).equalsToText(CommonClassNames.JAVA_LANG_CLASS)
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

/**
 * The argument of `rawParameterTypes` that matches a method without parameters. A call without arguments is ambiguous
 * between its `Class<?>...` and `String...` overloads.
 */
private const val NO_PARAMETER_TYPES = "new String[0]"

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
        "declareThrowableOfType", "notDeclareThrowableOfType", "doNotDeclareThrowableOfType", "callConstructor",
    )
    ).associateWith { TypeNamePositions.ALL } +
    listOf("accessField", "getField", "setField").associateWith { TypeNamePositions.OWNER } +
    ("callMethod" to TypeNamePositions.OWNER_AND_PARAMETERS_AFTER_NAME)

/** Exact field access and method call leaves, whose owner ArchUnit compares with the static type of the receiver. */
private val OWNER_LEAVES = setOf("callMethod", "accessField", "getField", "setField")

/**
 * The name ArchUnit gives the erasure of this type with `JavaClass.getName()`: the binary name of a class, the keyword
 * of a primitive type, and the JVM descriptor form of an array, such as `[Ljava.lang.String;`. Null when it does not
 * resolve.
 */
private fun PsiType.archUnitTypeName(): String? = when (val erased = TypeConversionUtil.erasure(this)) {
    is PsiPrimitiveType -> erased.name
    is PsiArrayType -> erased.componentType.descriptor()?.let { "[$it" }
    is PsiClassType -> erased.resolve()?.jvmBinaryName
    else -> null
}

private fun PsiType.descriptor(): String? = when (this) {
    is PsiPrimitiveType -> PRIMITIVE_DESCRIPTORS[name]
    is PsiArrayType -> componentType.descriptor()?.let { "[$it" }
    is PsiClassType -> resolve()?.jvmBinaryName?.let { "L$it;" }
    else -> null
}

private val PRIMITIVE_DESCRIPTORS = mapOf(
    "boolean" to "Z",
    "byte" to "B",
    "char" to "C",
    "short" to "S",
    "int" to "I",
    "long" to "J",
    "float" to "F",
    "double" to "D",
)

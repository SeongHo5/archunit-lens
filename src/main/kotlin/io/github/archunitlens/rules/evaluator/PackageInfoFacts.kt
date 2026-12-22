package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiPackageStatement
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.PredicateExpr

/**
 * Class facts of `package-info`, which javac compiles to an interface named `package-info` whenever the package
 * declaration carries an annotation (`-Xpkginfo:legacy`, the default), and which ArchUnit imports as a class.
 *
 * The package, the simple name, the class kind, and the annotations are known: `package-info` is an abstract
 * synthetic interface that is neither an enum nor a record, is not final, and extends only `Object`, and its class
 * annotations are the package annotations that javac retains, with retention and `@Target` handled as for any other
 * declaration. Assignability facts stay unknown, so a rule that depends on them produces no warning.
 */
internal object PackageInfoFacts {
    const val SIMPLE_NAME = "package-info"

    /** javac writes `ACC_INTERFACE | ACC_ABSTRACT | ACC_SYNTHETIC`, so the class is package-private. */
    private val MODIFIERS = setOf(ClassModifier.ABSTRACT, ClassModifier.SYNTHETIC)

    /** Whether [statement] is the annotated package declaration of a `package-info.java` that javac compiles to a class. */
    fun isCompiledToClass(statement: PsiPackageStatement): Boolean {
        val file = statement.containingFile as? PsiJavaFile ?: return false
        return file.name == "$SIMPLE_NAME.java" && statement.annotationList?.annotations?.isNotEmpty() == true
    }

    fun matches(rule: ClassConventionRule, statement: PsiPackageStatement, packageName: String): Boolean = rule.analyzeScope.includes(packageName) && evaluatePredicate(statement, packageName, rule.predicate) == true

    fun violations(rule: ClassConventionRule, statement: PsiPackageStatement, packageName: String): List<ClassConditionViolation> = rule.effectiveCondition
        ?.let { violationsOf(rule, evaluateCondition(statement, packageName, it, JoinEvaluation.of(rule))) }
        .orEmpty()

    /** [matches] without folding an undecided selector to `false`: `null` when the scope includes the package but the selector is undecided. */
    fun selection(rule: ClassConventionRule, statement: PsiPackageStatement, packageName: String): Boolean? = if (rule.analyzeScope.includes(packageName)) {
        evaluatePredicate(statement, packageName, rule.predicate)
    } else {
        false
    }

    /**
     * [violations] without folding an undecided condition to no violation: `null` when the condition is undecided. A
     * condition without a class-fact negation has no violation, as in [violations].
     */
    fun conditionViolations(rule: ClassConventionRule, statement: PsiPackageStatement, packageName: String): List<ClassConditionViolation>? {
        val condition = rule.effectiveCondition ?: return emptyList()
        return violationsOf(rule, evaluateCondition(statement, packageName, condition, JoinEvaluation.of(rule)))
    }

    private fun evaluatePredicate(statement: PsiPackageStatement, packageName: String, predicate: PredicateExpr): Boolean? = when (predicate) {
        PredicateExpr.All -> true
        is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(packageName) }
        is PredicateExpr.ResideOutsideOfPackages -> predicate.compiledPatterns.none { it.matches(packageName) }
        is PredicateExpr.HaveSimpleNameEndingWith -> SIMPLE_NAME.endsWith(predicate.suffix)
        is PredicateExpr.HaveSimpleNameNotEndingWith -> !SIMPLE_NAME.endsWith(predicate.suffix)
        is PredicateExpr.HaveSimpleName -> (SIMPLE_NAME == predicate.name) == predicate.expected
        is PredicateExpr.HaveSimpleNameStartingWith -> SIMPLE_NAME.startsWith(predicate.prefix) == predicate.expected
        is PredicateExpr.HaveSimpleNameContaining -> SIMPLE_NAME.contains(predicate.infix) == predicate.expected
        is PredicateExpr.HaveFullyQualifiedName -> (binaryName(packageName) == predicate.name) == predicate.expected
        is PredicateExpr.HaveNameMatching -> predicate.compiledPattern.matches(binaryName(packageName)) == predicate.expected
        is PredicateExpr.HavePosition -> (predicate.position == ClassPosition.TOP_LEVEL) == predicate.expected
        is PredicateExpr.HaveVisibility -> (predicate.visibility == ClassVisibility.PACKAGE_PRIVATE) == predicate.expected
        is PredicateExpr.HaveModifier -> (predicate.modifier in MODIFIERS) == predicate.expected
        is PredicateExpr.AreInterfaces -> predicate.expected
        is PredicateExpr.AreAnnotations -> !predicate.expected
        is PredicateExpr.AreEnums -> !predicate.expected
        is PredicateExpr.AreRecords -> !predicate.expected
        is PredicateExpr.AreAnnotatedWith -> DeclarationAnnotationFacts.isAnnotatedWith(statement, predicate.qualifiedName)
        is PredicateExpr.AreNotAnnotatedWith -> DeclarationAnnotationFacts.isAnnotatedWith(statement, predicate.qualifiedName)?.not()
        is PredicateExpr.AreMetaAnnotatedWith -> MetaAnnotationFacts.matches(statement, predicate.qualifiedName)
            ?.let { isMetaAnnotated -> isMetaAnnotated == predicate.expected }
        is PredicateExpr.And -> combine(evaluatePredicate(statement, packageName, predicate.left), evaluatePredicate(statement, packageName, predicate.right), Boolean::and)
        is PredicateExpr.Or -> combine(evaluatePredicate(statement, packageName, predicate.left), evaluatePredicate(statement, packageName, predicate.right), Boolean::or)
        is PredicateExpr.Leaf,
        is PredicateExpr.AreAssignableTo,
        is PredicateExpr.AreAssignableFrom,
        is PredicateExpr.Implement,
        -> null
    }

    private fun evaluateCondition(
        statement: PsiPackageStatement,
        packageName: String,
        condition: ConditionExpr,
        join: JoinEvaluation,
    ): List<ClassConditionViolation>? = when (condition) {
        is ConditionExpr.ResideInPackages -> violationUnless(
            condition.compiledPatterns.any { it.matches(packageName) },
            ClassConditionViolation.OutsidePackages(condition.patterns),
        )
        is ConditionExpr.ResideOutsideOfPackages -> violationUnless(
            condition.compiledPatterns.none { it.matches(packageName) },
            ClassConditionViolation.InsidePackages(condition.patterns),
        )
        is ConditionExpr.HaveSimpleNameEndingWith -> when {
            SIMPLE_NAME.endsWith(condition.suffix) == condition.required -> emptyList()
            condition.required -> listOf(ClassConditionViolation.MissingSuffix(condition.suffix))
            else -> listOf(ClassConditionViolation.ForbiddenSuffix(condition.suffix))
        }
        is ConditionExpr.HaveSimpleName -> requirement(
            SIMPLE_NAME == condition.name,
            condition.required,
            ClassConditionViolation.MissingSimpleName(condition.name),
            ClassConditionViolation.ForbiddenSimpleName(condition.name),
        )
        is ConditionExpr.HaveSimpleNameStartingWith -> requirement(
            SIMPLE_NAME.startsWith(condition.prefix),
            condition.required,
            ClassConditionViolation.MissingPrefix(condition.prefix),
            ClassConditionViolation.ForbiddenPrefix(condition.prefix),
        )
        is ConditionExpr.HaveSimpleNameContaining -> requirement(
            SIMPLE_NAME.contains(condition.infix),
            condition.required,
            ClassConditionViolation.MissingInfix(condition.infix),
            ClassConditionViolation.ForbiddenInfix(condition.infix),
        )
        is ConditionExpr.HaveFullyQualifiedName -> requirement(
            binaryName(packageName) == condition.name,
            condition.required,
            ClassConditionViolation.MissingFullyQualifiedName(condition.name),
            ClassConditionViolation.ForbiddenFullyQualifiedName(condition.name),
        )
        is ConditionExpr.HaveNameMatching -> requirement(
            condition.compiledPattern.matches(binaryName(packageName)),
            condition.required,
            ClassConditionViolation.MissingNamePattern(condition.pattern),
            ClassConditionViolation.ForbiddenNamePattern(condition.pattern),
        )
        is ConditionExpr.HavePosition -> requirement(
            condition.position == ClassPosition.TOP_LEVEL,
            condition.required,
            ClassConditionViolation.MissingPosition(condition.position),
            ClassConditionViolation.ForbiddenPosition(condition.position),
        )
        is ConditionExpr.HaveVisibility -> requirement(
            condition.visibility == ClassVisibility.PACKAGE_PRIVATE,
            condition.required,
            ClassConditionViolation.MissingVisibility(condition.visibility),
            ClassConditionViolation.ForbiddenVisibility(condition.visibility),
        )
        is ConditionExpr.BeInterfaces -> violationUnless(condition.required, ClassConditionViolation.MustNotBeInterface)
        is ConditionExpr.BeEnums -> violationUnless(!condition.required, ClassConditionViolation.MustBeEnum)
        is ConditionExpr.BeRecords -> violationUnless(!condition.required, ClassConditionViolation.MustBeRecord)
        is ConditionExpr.HaveModifier -> requirement(
            condition.modifier in MODIFIERS,
            condition.required,
            ClassConditionViolation.MissingModifier(condition.modifier),
            ClassConditionViolation.ForbiddenModifier(condition.modifier),
        )
        is ConditionExpr.BeAnnotatedWith -> DeclarationAnnotationFacts.isAnnotatedWith(statement, condition.qualifiedName)?.let { annotated ->
            requirement(
                annotated,
                condition.required,
                ClassConditionViolation.MissingAnnotation(condition.qualifiedName),
                ClassConditionViolation.ForbiddenAnnotation(condition.qualifiedName),
            )
        }
        is ConditionExpr.BeMetaAnnotatedWith -> MetaAnnotationFacts.matches(statement, condition.qualifiedName)?.let { metaAnnotated ->
            requirement(
                metaAnnotated,
                condition.required,
                ClassConditionViolation.MissingMetaAnnotation(condition.qualifiedName),
                ClassConditionViolation.ForbiddenMetaAnnotation(condition.qualifiedName),
            )
        }
        is ConditionExpr.And -> conjunction(join, evaluateCondition(statement, packageName, condition.left, join)) {
            evaluateCondition(statement, packageName, condition.right, join)
        }
        is ConditionExpr.Or -> disjunction(condition, join, evaluateCondition(statement, packageName, condition.left, join.forAlternatives)) {
            evaluateCondition(statement, packageName, condition.right, join.forAlternatives)
        }
        is ConditionExpr.Leaf,
        is ConditionExpr.BeAssignableTo,
        is ConditionExpr.BeAssignableFrom,
        is ConditionExpr.Implement,
        is ConditionExpr.AccessField,
        is ConditionExpr.CallMethod,
        is ConditionExpr.CallConstructor,
        is ConditionExpr.Dependency,
        -> null
    }

    private fun binaryName(packageName: String): String = if (packageName.isEmpty()) SIMPLE_NAME else "$packageName.$SIMPLE_NAME"

    private fun requirement(
        actual: Boolean,
        required: Boolean,
        missing: ClassConditionViolation,
        forbidden: ClassConditionViolation,
    ): List<ClassConditionViolation> = when (actual) {
        required -> emptyList()
        else -> listOf(if (required) missing else forbidden)
    }

    private fun violationUnless(satisfied: Boolean, violation: ClassConditionViolation): List<ClassConditionViolation> = if (satisfied) emptyList() else listOf(violation)

    private fun combine(left: Boolean?, right: Boolean?, operation: (Boolean, Boolean) -> Boolean): Boolean? = if (left == null || right == null) null else operation(left, right)
}

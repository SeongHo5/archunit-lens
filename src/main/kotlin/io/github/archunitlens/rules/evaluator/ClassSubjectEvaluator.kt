package io.github.archunitlens.rules.evaluator

import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiEnumConstantInitializer
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.ImportedClasses
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.jvmBinaryName

internal sealed interface ClassConditionViolation {
    data class MissingAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class OutsidePackages(val patterns: List<String>) : ClassConditionViolation
    data class InsidePackages(val patterns: List<String>) : ClassConditionViolation
    data class MissingSuffix(val suffix: String) : ClassConditionViolation
    data class ForbiddenSuffix(val suffix: String) : ClassConditionViolation
    data class MissingSimpleName(val name: String) : ClassConditionViolation
    data class ForbiddenSimpleName(val name: String) : ClassConditionViolation
    data class MissingPrefix(val prefix: String) : ClassConditionViolation
    data class ForbiddenPrefix(val prefix: String) : ClassConditionViolation
    data class MissingInfix(val infix: String) : ClassConditionViolation
    data class ForbiddenInfix(val infix: String) : ClassConditionViolation
    data class MissingFullyQualifiedName(val name: String) : ClassConditionViolation
    data class ForbiddenFullyQualifiedName(val name: String) : ClassConditionViolation
    data class MissingNamePattern(val pattern: String) : ClassConditionViolation
    data class ForbiddenNamePattern(val pattern: String) : ClassConditionViolation
    data class MissingPosition(val position: ClassPosition) : ClassConditionViolation
    data class ForbiddenPosition(val position: ClassPosition) : ClassConditionViolation
    data class MissingVisibility(val visibility: ClassVisibility) : ClassConditionViolation
    data class ForbiddenVisibility(val visibility: ClassVisibility) : ClassConditionViolation
    data class ForbiddenAssignableType(val qualifiedName: String) : ClassConditionViolation
    data class MissingAssignableFrom(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenAssignableFrom(val qualifiedName: String) : ClassConditionViolation
    data class MissingImplementation(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenImplementation(val qualifiedName: String) : ClassConditionViolation
    data object MustBeInterface : ClassConditionViolation
    data object MustNotBeInterface : ClassConditionViolation
    data object MustBeEnum : ClassConditionViolation
    data object MustNotBeEnum : ClassConditionViolation
    data object MustBeRecord : ClassConditionViolation
    data object MustNotBeRecord : ClassConditionViolation
    data class MissingModifier(val modifier: ClassModifier) : ClassConditionViolation
    data class ForbiddenModifier(val modifier: ClassModifier) : ClassConditionViolation
    data class MissingMetaAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenMetaAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class MissingAssignableType(val qualifiedName: String) : ClassConditionViolation

    /**
     * The class satisfies neither side of the `orShould()` [condition] of a positive rule: one violation for the
     * condition, because either side would satisfy it.
     */
    data class UnmetAlternatives(val condition: ConditionExpr.Or) : ClassConditionViolation

    /** The joined [condition] that a negative rule, such as a `noClasses()` rule, forbids holds for the class. */
    data class ForbiddenCondition(val condition: ConditionExpr) : ClassConditionViolation
}

/** Which sides of a joined condition are evaluated after the first one. */
internal enum class JoinEvaluation {
    /** Both sides of every joined condition: an explanation records a step for each. */
    EVERY_SIDE,

    /** Both sides of an `and`, whose violations are reported one by one, and those of an `or` until one is satisfied. */
    EVERY_VIOLATION,

    /** The sides until one decides the verdict, which is reported as a single violation of the whole condition. */
    VERDICT,
    ;

    /** For the sides of an `or`, whose own violations are not reported. */
    val forAlternatives: JoinEvaluation
        get() = if (this == EVERY_VIOLATION) VERDICT else this

    companion object {
        fun of(
            rule: ClassConventionRule,
            trace: EvaluationTrace? = null,
        ): JoinEvaluation = when {
            trace != null -> EVERY_SIDE
            rule.polarity == RulePolarity.NEGATIVE -> VERDICT
            else -> EVERY_VIOLATION
        }
    }
}

/**
 * Three-valued `and` of two condition results, each `null` when unknown, empty when satisfied, and otherwise the
 * violations: every conjunct that is definitely violated is reported, whatever the other one is.
 */
internal inline fun conjunction(
    join: JoinEvaluation,
    left: List<ClassConditionViolation>?,
    evaluateRight: () -> List<ClassConditionViolation>?,
): List<ClassConditionViolation>? {
    if (join == JoinEvaluation.VERDICT && !left.isNullOrEmpty()) return left
    val right = evaluateRight()
    return when {
        left == null -> right?.takeIf { it.isNotEmpty() }
        right == null -> left.takeIf { it.isNotEmpty() }
        else -> left + right
    }
}

/**
 * Three-valued `or` of the results of the sides of [condition]: violated, with one violation, only when both are
 * definitely violated.
 */
internal inline fun disjunction(
    condition: ConditionExpr.Or,
    join: JoinEvaluation,
    left: List<ClassConditionViolation>?,
    evaluateRight: () -> List<ClassConditionViolation>?,
): List<ClassConditionViolation>? {
    if (join != JoinEvaluation.EVERY_SIDE && left?.isEmpty() == true) return emptyList()
    val right = evaluateRight()
    return when {
        left?.isEmpty() == true || right?.isEmpty() == true -> emptyList()
        left == null || right == null -> null
        else -> listOf(ClassConditionViolation.UnmetAlternatives(condition))
    }
}

/**
 * The violations of [rule] for the [result] of its [ClassConventionRule.effectiveCondition]. A negative rule forbids its
 * joined condition as a whole, as ArchUnit negates it, so the violation names that condition and not its negated sides.
 */
internal fun violationsOf(
    rule: ClassConventionRule,
    result: List<ClassConditionViolation>?,
): List<ClassConditionViolation>? {
    val joined = rule.condition is ConditionExpr.And || rule.condition is ConditionExpr.Or
    val forbidden = rule.polarity == RulePolarity.NEGATIVE && joined && !result.isNullOrEmpty()
    return if (forbidden) listOf(ClassConditionViolation.ForbiddenCondition(rule.condition)) else result
}

/**
 * Common evaluator for statically supported class-subject ArchUnit descriptors.
 *
 * The evaluator never executes ArchUnit or user helper code. It only consumes PSI
 * facts that are already available to the IntelliJ inspection.
 */
object ClassSubjectEvaluator {
    /**
     * [session] memoizes hierarchy facts across the rules and classes of one inspection pass. [imports] are the classes
     * the rule imports together with [aClass]; by default every class of a package in its scope. [trace], which only
     * an explanation passes, records the scope step and the selector steps.
     */
    internal fun matches(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
        session: ClassHierarchySession = ClassHierarchySession(),
        imports: ImportedClasses = ImportedClasses.byPackage(rule.analyzeScope),
        trace: EvaluationTrace? = null,
    ): Boolean = scopeIncludes(rule.analyzeScope, packageName, trace) &&
        evaluatePredicate(aClass, packageName, rule.predicate, imports, session, trace) == true

    /**
     * [trace], which only an explanation passes, records the steps of [predicate]. [imports] are the classes the rule
     * imports together with [aClass], which decide `areAssignableFrom`; by default none, which leaves it unknown for a
     * proper supertype. [typeContext] is where `areAssignableTo` and `implement` look up the class they name when the
     * resolve scope of [aClass] does not hold it: for the target of a dependency, the code that depends on it, since a
     * class of the JDK or a library does not see the classes of the project and so cannot extend them.
     *
     * A class of another JVM language ([ClassFactSource.FOREIGN]) decides only the leaves on its name and package.
     */
    internal fun matchesPredicate(
        aClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
        session: ClassHierarchySession = ClassHierarchySession(),
        trace: EvaluationTrace? = null,
        imports: ImportedClasses = NO_IMPORTS,
        typeContext: PsiElement = aClass,
    ): Boolean? = evaluatePredicate(aClass, packageName, predicate, imports, session, trace, typeContext)

    /** [trace], which only an explanation passes, records the steps of the condition a selected class must satisfy. */
    internal fun violations(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
        session: ClassHierarchySession = ClassHierarchySession(),
        imports: ImportedClasses = ImportedClasses.byPackage(rule.analyzeScope),
        trace: EvaluationTrace? = null,
    ): List<ClassConditionViolation> = rule.effectiveCondition
        ?.let { violationsOf(rule, evaluateCondition(aClass, packageName, it, imports, session, JoinEvaluation.of(rule, trace), trace)) }
        .orEmpty()

    /**
     * [matches] without folding an undecided selector: `true` or `false` as [matches] decides, and `null` when the scope
     * includes [packageName] but the selector cannot be decided, where [matches] returns `false`.
     */
    internal fun selection(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
        session: ClassHierarchySession,
        imports: ImportedClasses,
    ): Boolean? = if (rule.analyzeScope.includes(packageName)) {
        evaluatePredicate(aClass, packageName, rule.predicate, imports, session, null)
    } else {
        false
    }

    /**
     * [violations] without folding an undecided condition: the violations [violations] returns, and `null` where it
     * returns none because the condition cannot be decided. A condition without a class-fact negation, which is not
     * judged per class, has no violation here, as in [violations].
     */
    internal fun conditionViolations(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
        session: ClassHierarchySession,
        imports: ImportedClasses,
    ): List<ClassConditionViolation>? {
        val condition = rule.effectiveCondition ?: return emptyList()
        return violationsOf(rule, evaluateCondition(aClass, packageName, condition, imports, session, JoinEvaluation.of(rule), null))
    }

    /**
     * The value of [predicate] for every class in [packageName], when its package leaves decide it alone: a package
     * leaf, a conjunction with a side that is `false`, and a disjunction with a side that is `true`; `null` when it
     * also needs facts of the class. The target of a dependency is decided this way first, so a package target never
     * needs the class it names.
     */
    internal fun packageValue(
        predicate: PredicateExpr,
        packageName: String,
    ): Boolean? = when (predicate) {
        PredicateExpr.All -> true
        is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(packageName) }
        is PredicateExpr.ResideOutsideOfPackages -> predicate.compiledPatterns.none { it.matches(packageName) }
        is PredicateExpr.And -> {
            val left = packageValue(predicate.left, packageName)
            val right = packageValue(predicate.right, packageName)
            when {
                left == false || right == false -> false
                left == true && right == true -> true
                else -> null
            }
        }
        is PredicateExpr.Or -> {
            val left = packageValue(predicate.left, packageName)
            val right = packageValue(predicate.right, packageName)
            when {
                left == true || right == true -> true
                left == false && right == false -> false
                else -> null
            }
        }
        else -> null
    }

    /**
     * The class [qualifiedName] that a rule names, looked up in the resolve scope of [aClass] and, when that does not hold
     * it, in the one of [typeContext]. A class that the scope of [aClass] does not hold is no supertype of it.
     */
    private fun ruleType(
        aClass: PsiClass,
        qualifiedName: String,
        session: ClassHierarchySession,
        typeContext: PsiElement,
    ): PsiClass? = session.target(aClass, qualifiedName) ?: typeContext.takeUnless { it === aClass }?.let { session.target(it, qualifiedName) }

    /** Whether [aClass] implements the interface [qualifiedName]; `null` when that name is no resolvable interface. */
    private fun implementsInterface(
        aClass: PsiClass,
        qualifiedName: String,
        session: ClassHierarchySession,
        typeContext: PsiElement = aClass,
    ): Boolean? {
        val target = aClass.implementsListTypes
            .mapNotNull(PsiClassType::resolve)
            .firstOrNull { it.jvmBinaryName == qualifiedName }
            ?: ruleType(aClass, qualifiedName, session, typeContext)
                ?.takeIf { it.isInterface } ?: return null
        val implementsTarget = !aClass.isInterface &&
            (
                aClass.implementsListTypes.any {
                    it.canonicalText == target.qualifiedName || it.resolve()?.qualifiedName == target.qualifiedName
                } ||
                    aClass.implementsList?.referenceElements?.any {
                        it.qualifiedName == target.qualifiedName || (it.resolve() as? PsiClass)?.qualifiedName == target.qualifiedName
                    } == true ||
                    aClass.interfaces.any { it.qualifiedName == target.qualifiedName } ||
                    aClass.isInheritor(target, true)
                )
        return implementsTarget
    }

    /**
     * ArchUnit's `implement`: a class or enum that is assignable to the interface [qualifiedName]; never true when
     * [qualifiedName] names a class that is not an interface. `null` when the name does not resolve, or when [aClass] does
     * not inherit it and its hierarchy is unprovable.
     */
    private fun implement(
        aClass: PsiClass,
        qualifiedName: String,
        session: ClassHierarchySession,
        typeContext: PsiElement = aClass,
    ): Boolean? {
        val declared = aClass.implementsListTypes.any { it.resolve()?.jvmBinaryName == qualifiedName }
        if (!declared && ruleType(aClass, qualifiedName, session, typeContext)?.isInterface == false) return false
        val implements = implementsInterface(aClass, qualifiedName, session, typeContext) ?: return null
        return if (!implements && !aClass.isInterface && session.hasUnprovableSupertype(aClass)) null else implements
    }

    /** `null` when the target does not resolve or [aClass] does not inherit it and its hierarchy is unprovable. */
    private fun assignableTo(
        aClass: PsiClass,
        qualifiedName: String,
        session: ClassHierarchySession,
        typeContext: PsiElement = aClass,
    ): Boolean? {
        val target = ruleType(aClass, qualifiedName, session, typeContext) ?: return null
        return aClass.jvmBinaryName == qualifiedName || (isAssignableTo(aClass, target, session) ?: return null)
    }

    /**
     * ArchUnit's `isAssignableFrom`: [aClass] is the class [qualifiedName] or one of its supertypes. ArchUnit finds the
     * class among the imported subclasses of [aClass], so a subclass that [imports] may not hold, or that is compiled
     * library code, leaves the fact unknown. A class that the module of [aClass] does not see is decided by
     * [assignableFromOnPathClasspath].
     */
    private fun assignableFrom(
        aClass: PsiClass,
        qualifiedName: String,
        imports: ImportedClasses,
        session: ClassHierarchySession,
    ): Boolean? {
        if (aClass.jvmBinaryName == qualifiedName) return true
        val source = session.target(aClass, qualifiedName) ?: return assignableFromOnPathClasspath(aClass, qualifiedName, imports, session)
        if (source == aClass) return true
        if (source.inherits(aClass)) {
            return if (source !is PsiCompiledElement && imports.includes(source)) true else null
        }
        return if (session.hasUnprovableSupertype(source)) null else false
    }

    /**
     * `isAssignableFrom` for a class [qualifiedName] that the module of [aClass] does not see, such as a subclass in a
     * module that depends on that module. ArchUnit imports it from the classpath of the test class that runs the rule,
     * so it is looked up among the classes of that name in the project, and the verdict is `true` when one of them
     * inherits [aClass] and a path that imports [aClass] imports it with no other class of that name on its classpath.
     * Otherwise it stays unknown: with no such class, with a class of that name in compiled code, whose place on a
     * classpath is not known, and for a class that does not inherit [aClass], since another path may load another
     * class of the name.
     */
    private fun assignableFromOnPathClasspath(
        aClass: PsiClass,
        qualifiedName: String,
        imports: ImportedClasses,
        session: ClassHierarchySession,
    ): Boolean? {
        val namesakes = session.projectClasses(aClass.project, qualifiedName)
        if (namesakes.any { it is PsiCompiledElement }) return null
        return if (namesakes.any { it.inherits(aClass) && imports.includesAlone(it, namesakes) }) true else null
    }

    /**
     * `null` when [aClass] does not inherit [target] but an `extends`/`implements` reference in its hierarchy is
     * unresolved or cyclic, since such a hierarchy cannot be compiled yet.
     */
    private fun isAssignableTo(aClass: PsiClass, target: PsiClass, session: ClassHierarchySession): Boolean? = when {
        aClass == target || aClass.inherits(target) -> true
        aClass.isInterface && target.isJavaLangObject -> false
        session.hasUnprovableSupertype(aClass) -> null
        else -> false
    }

    /**
     * Whether this class extends or implements [supertype], as ArchUnit's class hierarchy shows it. ArchUnit drops the
     * superclass that the class file of an interface or annotation type names, so these are not assignable to `Object`.
     */
    private fun PsiClass.inherits(supertype: PsiClass): Boolean = !(isInterface && supertype.isJavaLangObject) && isInheritor(supertype, true)

    private val PsiClass.isJavaLangObject: Boolean
        get() = qualifiedName == CommonClassNames.JAVA_LANG_OBJECT

    private fun PsiClass.metaAnnotationState(qualifiedName: String): Boolean? = MetaAnnotationFacts.matches(this, qualifiedName)

    /**
     * [imports] are the classes the rule imports together with [aClass]; they decide what `areAssignableFrom` sees.
     * [typeContext] is where a class that the predicate names is looked up when [aClass] does not see it, see
     * [matchesPredicate]. Without a [trace] this is [predicateValue] itself; with one, it also records the result as a step.
     */
    private fun evaluatePredicate(
        aClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
        imports: ImportedClasses,
        session: ClassHierarchySession,
        trace: EvaluationTrace?,
        typeContext: PsiElement = aClass,
    ): Boolean? {
        if (trace == null) return predicateValue(aClass, packageName, predicate, imports, session, null, typeContext)
        return trace.record(
            EvaluationStepKind.ClassPredicate(predicate),
            StepVerdict::of,
            { classPredicateReason(aClass, packageName, predicate, it) },
        ) { predicateValue(aClass, packageName, predicate, imports, session, trace, typeContext) }
    }

    private fun predicateValue(
        aClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
        imports: ImportedClasses,
        session: ClassHierarchySession,
        trace: EvaluationTrace?,
        typeContext: PsiElement,
    ): Boolean? {
        if (predicate.readsClassFile && ClassFactSource.of(aClass) == ClassFactSource.FOREIGN) return null
        return when (predicate) {
            PredicateExpr.All -> true
            is PredicateExpr.Leaf -> null
            is PredicateExpr.AreAnnotatedWith -> aClass.annotationMatch(predicate.qualifiedName)
            is PredicateExpr.AreNotAnnotatedWith -> aClass.annotationMatch(predicate.qualifiedName)?.not()
            is PredicateExpr.AreAssignableTo -> if (predicate.expected) {
                val target = ruleType(aClass, predicate.qualifiedName, session, typeContext) ?: return null
                aClass == target || aClass.inherits(target)
            } else {
                assignableTo(aClass, predicate.qualifiedName, session, typeContext)?.not()
            }
            is PredicateExpr.Implement -> if (predicate.expected) {
                implementsInterface(aClass, predicate.qualifiedName, session, typeContext)
            } else {
                implement(aClass, predicate.qualifiedName, session, typeContext)?.not()
            }
            is PredicateExpr.AreAssignableFrom -> assignableFrom(aClass, predicate.qualifiedName, imports, session)?.let { it == predicate.expected }
            is PredicateExpr.AreAnnotations -> aClass.isAnnotationType == predicate.expected
            is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(packageName) }
            is PredicateExpr.ResideOutsideOfPackages -> predicate.compiledPatterns.none { it.matches(packageName) }
            is PredicateExpr.HaveSimpleNameEndingWith -> aClass.archUnitSimpleName?.endsWith(predicate.suffix)
            is PredicateExpr.HaveSimpleNameNotEndingWith -> aClass.archUnitSimpleName?.endsWith(predicate.suffix)?.not()
            is PredicateExpr.HaveSimpleName -> ClassDeclarationFacts.simpleName(aClass)
                ?.let { (it == predicate.name) == predicate.expected }
            is PredicateExpr.HaveSimpleNameStartingWith -> ClassDeclarationFacts.simpleName(aClass)
                ?.let { it.startsWith(predicate.prefix) == predicate.expected }
            is PredicateExpr.HaveSimpleNameContaining -> ClassDeclarationFacts.simpleName(aClass)
                ?.let { it.contains(predicate.infix) == predicate.expected }
            is PredicateExpr.HaveFullyQualifiedName -> ClassDeclarationFacts.hasBinaryName(aClass, predicate.name)
                ?.let { it == predicate.expected }
            is PredicateExpr.HaveNameMatching -> ClassDeclarationFacts.binaryName(aClass)
                ?.let { predicate.compiledPattern.matches(it) == predicate.expected }
            is PredicateExpr.HavePosition -> ClassDeclarationFacts.hasPosition(aClass, predicate.position)
                ?.let { it == predicate.expected }
            is PredicateExpr.HaveVisibility -> ClassDeclarationFacts.hasVisibility(aClass, predicate.visibility)
                ?.let { it == predicate.expected }
            is PredicateExpr.HaveModifier -> ClassDeclarationFacts.hasModifier(aClass, predicate.modifier)
                ?.let { it == predicate.expected }
            is PredicateExpr.AreInterfaces -> aClass.isInterface == predicate.expected
            is PredicateExpr.AreEnums -> aClass.archUnitIsEnum == predicate.expected
            is PredicateExpr.AreRecords -> aClass.isRecord == predicate.expected
            is PredicateExpr.AreMetaAnnotatedWith -> aClass.metaAnnotationState(predicate.qualifiedName)
                ?.let { isMetaAnnotated -> isMetaAnnotated == predicate.expected }
            is PredicateExpr.And -> {
                val left = evaluatePredicate(aClass, packageName, predicate.left, imports, session, trace, typeContext) ?: return null
                val right = evaluatePredicate(aClass, packageName, predicate.right, imports, session, trace, typeContext) ?: return null
                left && right
            }
            is PredicateExpr.Or -> {
                val left = evaluatePredicate(aClass, packageName, predicate.left, imports, session, trace, typeContext) ?: return null
                val right = evaluatePredicate(aClass, packageName, predicate.right, imports, session, trace, typeContext) ?: return null
                left || right
            }
        }
    }

    private fun PsiClass.annotationMatch(qualifiedName: String): Boolean? = DeclarationAnnotationFacts.isAnnotatedWith(this, qualifiedName)

    /** Without a [trace] this is [conditionValue] itself; with one, it also records the result as a step. */
    private fun evaluateCondition(
        aClass: PsiClass,
        packageName: String,
        condition: ConditionExpr,
        imports: ImportedClasses,
        session: ClassHierarchySession,
        join: JoinEvaluation,
        trace: EvaluationTrace?,
    ): List<ClassConditionViolation>? {
        if (trace == null) return conditionValue(aClass, packageName, condition, imports, session, join, null)
        return trace.record(
            EvaluationStepKind.ClassCondition(condition),
            ::classConditionVerdict,
            { classConditionReason(aClass, packageName, condition, it) },
        ) { conditionValue(aClass, packageName, condition, imports, session, join, trace) }
    }

    private fun conditionValue(
        aClass: PsiClass,
        packageName: String,
        condition: ConditionExpr,
        imports: ImportedClasses,
        session: ClassHierarchySession,
        join: JoinEvaluation,
        trace: EvaluationTrace?,
    ): List<ClassConditionViolation>? = when (condition) {
        is ConditionExpr.Leaf -> null
        is ConditionExpr.BeAnnotatedWith -> {
            val annotated = aClass.annotationMatch(condition.qualifiedName) ?: return null
            if (annotated == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingAnnotation(condition.qualifiedName))
            } else {
                listOf(ClassConditionViolation.ForbiddenAnnotation(condition.qualifiedName))
            }
        }
        is ConditionExpr.ResideInPackages -> if (condition.compiledPatterns.any { it.matches(packageName) }) {
            emptyList()
        } else {
            listOf(ClassConditionViolation.OutsidePackages(condition.patterns))
        }
        is ConditionExpr.ResideOutsideOfPackages -> if (condition.compiledPatterns.none { it.matches(packageName) }) {
            emptyList()
        } else {
            listOf(ClassConditionViolation.InsidePackages(condition.patterns))
        }
        is ConditionExpr.HaveSimpleNameEndingWith -> {
            val endsWith = aClass.archUnitSimpleName?.endsWith(condition.suffix) ?: return null
            if (endsWith == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingSuffix(condition.suffix))
            } else {
                listOf(ClassConditionViolation.ForbiddenSuffix(condition.suffix))
            }
        }
        is ConditionExpr.HaveSimpleName -> requirement(
            ClassDeclarationFacts.simpleName(aClass)?.let { it == condition.name },
            condition.required,
            ClassConditionViolation.MissingSimpleName(condition.name),
            ClassConditionViolation.ForbiddenSimpleName(condition.name),
        )
        is ConditionExpr.HaveSimpleNameStartingWith -> requirement(
            ClassDeclarationFacts.simpleName(aClass)?.startsWith(condition.prefix),
            condition.required,
            ClassConditionViolation.MissingPrefix(condition.prefix),
            ClassConditionViolation.ForbiddenPrefix(condition.prefix),
        )
        is ConditionExpr.HaveSimpleNameContaining -> requirement(
            ClassDeclarationFacts.simpleName(aClass)?.contains(condition.infix),
            condition.required,
            ClassConditionViolation.MissingInfix(condition.infix),
            ClassConditionViolation.ForbiddenInfix(condition.infix),
        )
        is ConditionExpr.HaveFullyQualifiedName -> requirement(
            ClassDeclarationFacts.hasBinaryName(aClass, condition.name),
            condition.required,
            ClassConditionViolation.MissingFullyQualifiedName(condition.name),
            ClassConditionViolation.ForbiddenFullyQualifiedName(condition.name),
        )
        is ConditionExpr.HaveNameMatching -> requirement(
            ClassDeclarationFacts.binaryName(aClass)?.let(condition.compiledPattern::matches),
            condition.required,
            ClassConditionViolation.MissingNamePattern(condition.pattern),
            ClassConditionViolation.ForbiddenNamePattern(condition.pattern),
        )
        is ConditionExpr.HavePosition -> requirement(
            ClassDeclarationFacts.hasPosition(aClass, condition.position),
            condition.required,
            ClassConditionViolation.MissingPosition(condition.position),
            ClassConditionViolation.ForbiddenPosition(condition.position),
        )
        is ConditionExpr.HaveVisibility -> requirement(
            ClassDeclarationFacts.hasVisibility(aClass, condition.visibility),
            condition.required,
            ClassConditionViolation.MissingVisibility(condition.visibility),
            ClassConditionViolation.ForbiddenVisibility(condition.visibility),
        )
        is ConditionExpr.BeInterfaces -> if (aClass.isInterface == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeInterface)
        } else {
            listOf(ClassConditionViolation.MustNotBeInterface)
        }
        is ConditionExpr.BeEnums -> if (aClass.archUnitIsEnum == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeEnum)
        } else {
            listOf(ClassConditionViolation.MustNotBeEnum)
        }
        is ConditionExpr.BeRecords -> if (aClass.isRecord == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeRecord)
        } else {
            listOf(ClassConditionViolation.MustNotBeRecord)
        }
        is ConditionExpr.HaveModifier -> requirement(
            ClassDeclarationFacts.hasModifier(aClass, condition.modifier),
            condition.required,
            ClassConditionViolation.MissingModifier(condition.modifier),
            ClassConditionViolation.ForbiddenModifier(condition.modifier),
        )
        is ConditionExpr.BeMetaAnnotatedWith -> {
            val isMetaAnnotated = aClass.metaAnnotationState(condition.qualifiedName) ?: return null
            if (isMetaAnnotated == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingMetaAnnotation(condition.qualifiedName))
            } else {
                listOf(ClassConditionViolation.ForbiddenMetaAnnotation(condition.qualifiedName))
            }
        }
        is ConditionExpr.BeAssignableTo -> requirement(
            assignableTo(aClass, condition.qualifiedName, session),
            condition.required,
            ClassConditionViolation.MissingAssignableType(condition.qualifiedName),
            ClassConditionViolation.ForbiddenAssignableType(condition.qualifiedName),
        )
        is ConditionExpr.BeAssignableFrom -> requirement(
            assignableFrom(aClass, condition.qualifiedName, imports, session),
            condition.required,
            ClassConditionViolation.MissingAssignableFrom(condition.qualifiedName),
            ClassConditionViolation.ForbiddenAssignableFrom(condition.qualifiedName),
        )
        is ConditionExpr.Implement -> requirement(
            implement(aClass, condition.qualifiedName, session),
            condition.required,
            ClassConditionViolation.MissingImplementation(condition.qualifiedName),
            ClassConditionViolation.ForbiddenImplementation(condition.qualifiedName),
        )
        is ConditionExpr.And -> conjunction(join, evaluateCondition(aClass, packageName, condition.left, imports, session, join, trace)) {
            evaluateCondition(aClass, packageName, condition.right, imports, session, join, trace)
        }
        is ConditionExpr.Or -> disjunction(
            condition,
            join,
            evaluateCondition(aClass, packageName, condition.left, imports, session, join.forAlternatives, trace),
        ) { evaluateCondition(aClass, packageName, condition.right, imports, session, join.forAlternatives, trace) }
        is ConditionExpr.AccessField,
        is ConditionExpr.CallMethod,
        is ConditionExpr.CallConstructor,
        is ConditionExpr.Dependency,
        -> null
    }

    /** No violation when [actual] equals [required]; `null` when [actual] is unknown. */
    private fun requirement(
        actual: Boolean?,
        required: Boolean,
        missing: ClassConditionViolation,
        forbidden: ClassConditionViolation,
    ): List<ClassConditionViolation>? = when (actual) {
        null -> null
        required -> emptyList()
        else -> listOf(if (required) missing else forbidden)
    }

    /** ArchUnit's simple name: empty for an anonymous class, whose PSI name is `null`. */
    private val PsiClass.archUnitSimpleName: String?
        get() = if (this is PsiAnonymousClass) "" else name

    /**
     * ArchUnit reads enum and modifier facts of an anonymous class from its class access flags. javac marks an enum
     * constant body `ACC_FINAL | ACC_ENUM` and a plain anonymous class neither, while PSI reports every anonymous
     * class as final and none as an enum.
     */
    private val PsiClass.archUnitIsEnum: Boolean
        get() = if (this is PsiAnonymousClass) isEnumConstantBody else isEnum

    private val PsiAnonymousClass.isEnumConstantBody: Boolean
        get() = this is PsiEnumConstantInitializer
}

/** For a predicate outside a rule's own selection, where no imported class set is known. */
private val NO_IMPORTS = ImportedClasses { false }

/**
 * Whether this leaf reads a fact of the class file other than the name and the package of the class, which a class of
 * another JVM language does not show ([ClassFactSource.FOREIGN]). A new leaf must be sorted in here.
 */
private val PredicateExpr.readsClassFile: Boolean
    get() = when (this) {
        PredicateExpr.All,
        is PredicateExpr.Leaf,
        is PredicateExpr.And,
        is PredicateExpr.Or,
        is PredicateExpr.ResideInPackages,
        is PredicateExpr.ResideOutsideOfPackages,
        is PredicateExpr.HaveSimpleNameEndingWith,
        is PredicateExpr.HaveSimpleNameNotEndingWith,
        is PredicateExpr.HaveSimpleName,
        is PredicateExpr.HaveSimpleNameStartingWith,
        is PredicateExpr.HaveSimpleNameContaining,
        is PredicateExpr.HaveFullyQualifiedName,
        is PredicateExpr.HaveNameMatching,
        -> false
        is PredicateExpr.AreAnnotatedWith,
        is PredicateExpr.AreNotAnnotatedWith,
        is PredicateExpr.AreMetaAnnotatedWith,
        is PredicateExpr.AreAssignableTo,
        is PredicateExpr.AreAssignableFrom,
        is PredicateExpr.Implement,
        is PredicateExpr.HavePosition,
        is PredicateExpr.HaveVisibility,
        is PredicateExpr.HaveModifier,
        is PredicateExpr.AreAnnotations,
        is PredicateExpr.AreInterfaces,
        is PredicateExpr.AreEnums,
        is PredicateExpr.AreRecords,
        -> true
    }

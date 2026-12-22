package io.github.archunitlens.rules

import io.github.archunitlens.rules.evaluator.conjunction
import io.github.archunitlens.rules.evaluator.disjunction

/**
 * A class that javac writes without a source element, so ArchUnit checks it and ArchUnit Lens does not evaluate it: the
 * class `Outer$1` that holds the case numbers of a `switch` on an enum, or the field `$assertionsDisabled` of an
 * interface with an `assert` statement, or that marks the constructor through which javac below target 11 calls a
 * private one of another class of `Outer` (#325). ArchUnit reads it as an anonymous class without a simple name that is
 * inner, package-private, and synthetic, extends `java.lang.Object`, and has no annotation and no interface. Its package
 * and its number depend on the code.
 */
internal object GeneratedClass {
    /** Whether ArchUnit may report the class for [rule]: neither its selector nor its condition rules that out. */
    fun mayViolate(rule: ClassConventionRule): Boolean {
        if (holds(rule.predicate) == false) return false
        val satisfied = holds(rule.condition)
        return when (rule.polarity) {
            RulePolarity.POSITIVE -> satisfied != true
            RulePolarity.NEGATIVE -> satisfied != false
        }
    }

    private fun holds(predicate: PredicateExpr): Boolean? = when (predicate) {
        PredicateExpr.All -> true
        is PredicateExpr.Leaf, is PredicateExpr.ResideInPackages, is PredicateExpr.ResideOutsideOfPackages -> null
        is PredicateExpr.AreAnnotatedWith -> false
        is PredicateExpr.AreNotAnnotatedWith -> true
        is PredicateExpr.AreMetaAnnotatedWith -> !predicate.expected
        is PredicateExpr.AreAssignableTo -> (predicate.qualifiedName == OBJECT) == predicate.expected
        is PredicateExpr.AreAssignableFrom -> hasName(predicate.qualifiedName).holds(predicate.expected)
        is PredicateExpr.Implement -> !predicate.expected
        is PredicateExpr.HaveSimpleNameEndingWith -> predicate.suffix.isEmpty()
        is PredicateExpr.HaveSimpleNameNotEndingWith -> predicate.suffix.isNotEmpty()
        is PredicateExpr.HaveSimpleName -> predicate.name.isEmpty() == predicate.expected
        is PredicateExpr.HaveSimpleNameStartingWith -> predicate.prefix.isEmpty() == predicate.expected
        is PredicateExpr.HaveSimpleNameContaining -> predicate.infix.isEmpty() == predicate.expected
        is PredicateExpr.HaveFullyQualifiedName -> hasName(predicate.name).holds(predicate.expected)
        is PredicateExpr.HaveNameMatching -> null
        is PredicateExpr.HavePosition -> (predicate.position in POSITIONS) == predicate.expected
        is PredicateExpr.HaveVisibility -> (predicate.visibility == ClassVisibility.PACKAGE_PRIVATE) == predicate.expected
        is PredicateExpr.HaveModifier -> (predicate.modifier == ClassModifier.SYNTHETIC) == predicate.expected
        is PredicateExpr.AreAnnotations -> !predicate.expected
        is PredicateExpr.AreInterfaces -> !predicate.expected
        is PredicateExpr.AreEnums -> !predicate.expected
        is PredicateExpr.AreRecords -> !predicate.expected
        is PredicateExpr.And -> conjunction(holds(predicate.left), holds(predicate.right))
        is PredicateExpr.Or -> disjunction(holds(predicate.left), holds(predicate.right))
    }

    private fun holds(condition: ConditionExpr): Boolean? = when (condition) {
        // Decided per access or dependency, not for the class.
        is ConditionExpr.Leaf,
        is ConditionExpr.AccessField,
        is ConditionExpr.CallMethod,
        is ConditionExpr.CallConstructor,
        is ConditionExpr.Dependency,
        is ConditionExpr.ResideInPackages,
        is ConditionExpr.ResideOutsideOfPackages,
        -> null
        is ConditionExpr.BeAnnotatedWith -> !condition.required
        is ConditionExpr.BeMetaAnnotatedWith -> !condition.required
        is ConditionExpr.BeAssignableTo -> (condition.qualifiedName == OBJECT) == condition.required
        is ConditionExpr.BeAssignableFrom -> hasName(condition.qualifiedName).holds(condition.required)
        is ConditionExpr.Implement -> !condition.required
        is ConditionExpr.HaveSimpleNameEndingWith -> condition.suffix.isEmpty() == condition.required
        is ConditionExpr.HaveSimpleName -> condition.name.isEmpty() == condition.required
        is ConditionExpr.HaveSimpleNameStartingWith -> condition.prefix.isEmpty() == condition.required
        is ConditionExpr.HaveSimpleNameContaining -> condition.infix.isEmpty() == condition.required
        is ConditionExpr.HaveFullyQualifiedName -> hasName(condition.name).holds(condition.required)
        is ConditionExpr.HaveNameMatching -> null
        is ConditionExpr.HavePosition -> (condition.position in POSITIONS) == condition.required
        is ConditionExpr.HaveVisibility -> (condition.visibility == ClassVisibility.PACKAGE_PRIVATE) == condition.required
        is ConditionExpr.HaveModifier -> (condition.modifier == ClassModifier.SYNTHETIC) == condition.required
        is ConditionExpr.BeInterfaces -> !condition.required
        is ConditionExpr.BeEnums -> !condition.required
        is ConditionExpr.BeRecords -> !condition.required
        is ConditionExpr.And -> conjunction(holds(condition.left), holds(condition.right))
        is ConditionExpr.Or -> disjunction(holds(condition.left), holds(condition.right))
    }

    /** Whether [binaryName] may be the name of the class, which ends with `$` and a number. */
    private fun hasName(binaryName: String): Boolean? {
        val number = binaryName.substringAfterLast('$', "")
        return if (number.isNotEmpty() && number.all { it in '0'..'9' }) null else false
    }

    private const val OBJECT = "java.lang.Object"

    private val POSITIONS = setOf(ClassPosition.NESTED, ClassPosition.INNER, ClassPosition.ANONYMOUS)
}

internal fun Boolean?.holds(required: Boolean): Boolean? = this?.let { it == required }

package io.github.archunitlens.rules.evaluator

import io.github.archunitlens.rules.DependencyEnd
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerDependencyScope
import io.github.archunitlens.rules.LayerRule

/**
 * Where the classes of one package are in a [LayerRule]: in [layers], by name, and [isConsidered] when the rule considers a
 * dependency that one of them is an end of, as far as this end decides it.
 */
internal data class LayerPlace(
    val layers: Set<String>,
    val isConsidered: Boolean,
)

/**
 * Decides which constraints of a [LayerRule] a dependency violates, as ArchUnit 1.4.1 `LayeredArchitecture.evaluate` does.
 *
 * ArchUnit checks each constraint on the classes of its layer. For [DependencyEnd.TARGET], the target of every dependency of
 * such a class must be in the layer itself or in an allowed one; for [DependencyEnd.ORIGIN], the origin of every dependency
 * on such a class must be. A dependency that the rule does not consider, or that it ignores, violates no constraint.
 */
internal object LayerRuleEvaluator {
    fun placeOf(
        rule: LayerRule,
        packageName: String,
    ): LayerPlace {
        val layers = rule.layers.filter { layer -> layer.compiledPatterns.any { it.matches(packageName) } }.mapTo(LinkedHashSet()) { it.name }
        val isConsidered = when (val dependencies = rule.dependencies) {
            LayerDependencyScope.All -> true
            LayerDependencyScope.InLayers -> layers.isNotEmpty()
            is LayerDependencyScope.InAnyPackage -> dependencies.compiledPatterns.any { it.matches(packageName) }
        }
        return LayerPlace(layers, isConsidered)
    }

    /**
     * The constraints that a dependency of a class at [origin] can violate, whatever its target is. Without one, no
     * dependency of the class has to be looked at.
     */
    fun constraintsOn(
        rule: LayerRule,
        origin: LayerPlace,
    ): List<LayerConstraint> = if (!origin.isConsidered) {
        emptyList()
    } else {
        rule.constraints.filter { constraint ->
            when (constraint.restrictedEnd) {
                DependencyEnd.ORIGIN -> !constraint.allows(origin)
                DependencyEnd.TARGET -> constraint.layer in origin.layers
            }
        }
    }

    /**
     * The constraints that a dependency from a class at [origin] on a class at [target] violates, in the order of the rule.
     * ArchUnit checks one of [DependencyEnd.ORIGIN] only when it imports the target, which the caller decides.
     */
    fun violatedConstraints(
        rule: LayerRule,
        origin: LayerPlace,
        target: LayerPlace,
    ): List<LayerConstraint> = if (!target.isConsidered) {
        emptyList()
    } else {
        constraintsOn(rule, origin).filter { constraint ->
            when (constraint.restrictedEnd) {
                DependencyEnd.ORIGIN -> constraint.layer in target.layers
                DependencyEnd.TARGET -> !constraint.allows(target)
            }
        }
    }

    /** Whether [rule] may forbid a class of one of its layers to depend on a class in the package [targetPackage]. */
    fun mayForbidTargetsIn(
        rule: LayerRule,
        targetPackage: String,
    ): Boolean {
        val target = placeOf(rule, targetPackage)
        return target.isConsidered && rule.constraints.any { it.restrictedEnd == DependencyEnd.TARGET && !it.allows(target) }
    }

    /**
     * Whether an `ignoreDependency(...)` of [rule] names the two classes of a dependency, or `null` when a number that javac
     * puts into the name of one decides it. A class whose name is not known at all has no shape.
     */
    fun isIgnored(
        rule: LayerRule,
        origin: BinaryNameShape?,
        target: BinaryNameShape?,
    ): Boolean? {
        var undecided = false
        rule.ignoredDependencies.forEach { ignored ->
            val originMatches = origin?.isNamed(ignored.origin)
            val targetMatches = if (originMatches == false) false else target?.isNamed(ignored.target)
            when {
                originMatches == true && targetMatches == true -> return true
                originMatches != false && targetMatches != false -> undecided = true
            }
        }
        return if (undecided) null else false
    }

    /** Whether a class at [place] may be the restricted end of a dependency of this constraint. */
    private fun LayerConstraint.allows(place: LayerPlace): Boolean = layer in place.layers || allowedLayers.any { it in place.layers }
}

package io.github.archunitlens.rules

/**
 * A `layeredArchitecture()` rule as ArchUnit 1.4.1 holds it after the last call of its chain. The texts of `as(...)` and
 * `because(...)` are the [RuleModifier]s of the rule.
 *
 * [layers] are in ArchUnit's order: the order of their first definition, where a later definition of the same name
 * replaces the earlier one. [constraints] are in source order; ArchUnit checks each of them on its own, so two for one
 * layer both apply. A dependency that one of [ignoredDependencies] names violates no constraint.
 *
 * [optionalLayers] is the value of the last `withOptionalLayers(...)` or `allowEmptyShould(...)`, which ArchUnit defines as
 * the same call: when it is set, no layer has to contain a class. It never changes which dependencies violate the rule.
 * [describedAsOptional] is the value that ArchUnit's description states. The two differ only when an
 * `allowEmptyShould(...)` follows `because(...)`, which fixes the description but not the setting.
 */
data class LayerRule(
    val dependencies: LayerDependencyScope,
    val layers: List<LayerDefinition>,
    val constraints: List<LayerConstraint>,
    val ignoredDependencies: List<IgnoredLayerDependency> = emptyList(),
    val optionalLayers: Boolean = false,
    val describedAsOptional: Boolean = optionalLayers,
)

/** Which dependencies a [LayerRule] considers, the call that follows `layeredArchitecture()`. */
sealed interface LayerDependencyScope {
    /** `consideringAllDependencies()`: also a dependency from or to a class in no layer, such as `java.lang.Object`. */
    data object All : LayerDependencyScope

    /** `consideringOnlyDependenciesInLayers()`: only a dependency whose origin and target are each in a layer. */
    data object InLayers : LayerDependencyScope

    /**
     * `consideringOnlyDependenciesInAnyPackage(patterns)`: only a dependency whose origin and target are each in a package
     * that one of [patterns] matches, which [PackagePattern.of] accepts; they are compiled once here.
     */
    data class InAnyPackage(val patterns: List<String>) : LayerDependencyScope {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }
}

/**
 * `layer(name).definedBy(patterns)`, or `optionalLayer(name).definedBy(patterns)` when [optional] is set: the classes in a
 * package that one of [patterns] matches, which [PackagePattern.of] accepts; they are compiled once here. A class can be in
 * several layers.
 */
data class LayerDefinition(
    val name: String,
    val patterns: List<String>,
    val optional: Boolean = false,
) {
    internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
}

/**
 * `whereLayer(layer)` and the constraint after it: the class at [restrictedEnd] of a dependency of [layer] must be in
 * [layer] itself or in one of [allowedLayers], the layer names as the call lists them. They are empty exactly for
 * `mayNotBeAccessedByAnyLayer()` and `mayNotAccessAnyLayer()`, because ArchUnit rejects the other two calls without a name.
 */
data class LayerConstraint(
    val layer: String,
    val restrictedEnd: DependencyEnd,
    val allowedLayers: List<String> = emptyList(),
) {
    /** The DSL method of the constraint, such as `mayOnlyBeAccessedByLayers`. */
    val dslMethodName: String
        get() = when (restrictedEnd) {
            DependencyEnd.ORIGIN -> if (allowedLayers.isEmpty()) "mayNotBeAccessedByAnyLayer" else "mayOnlyBeAccessedByLayers"
            DependencyEnd.TARGET -> if (allowedLayers.isEmpty()) "mayNotAccessAnyLayer" else "mayOnlyAccessLayers"
        }
}

/** One of the two classes of a dependency, which ArchUnit's `LayerDependencyConstraint` calls by the same names. */
enum class DependencyEnd {
    /** The class that has the dependency: who may access the layer. */
    ORIGIN,

    /** The class that the dependency is on: what the layer may access. */
    TARGET,
}

/**
 * `ignoreDependency(origin, target)` with two classes or two class names: the dependencies of the class [origin] on the
 * class [target], both by the JVM binary name that ArchUnit compares.
 */
data class IgnoredLayerDependency(
    val origin: String,
    val target: String,
)

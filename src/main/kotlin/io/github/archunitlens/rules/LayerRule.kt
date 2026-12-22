package io.github.archunitlens.rules

/**
 * A `layeredArchitecture()` or `onionArchitecture()` rule as ArchUnit 1.4.1 holds it after the last call of its chain. The
 * texts of `as(...)` and `because(...)` are the [RuleModifier]s of the rule. ArchUnit evaluates an onion rule as a layered
 * one that it builds from the [onionParts], and so does ArchUnit Lens: [ofOnion] gives its layers and constraints.
 *
 * [layers] are in ArchUnit's order: the order of their first definition, where a later definition of the same name
 * replaces the earlier one. [constraints] are in source order; ArchUnit checks each of them on its own, so two for one
 * layer both apply. A dependency that one of [ignoredDependencies] names violates no constraint.
 *
 * [optionalLayers] is the value of the last `withOptionalLayers(...)` or `allowEmptyShould(...)`, which ArchUnit defines as
 * the same call: when it is set, no layer has to contain a class. It never changes which dependencies violate the rule.
 * [describedAsOptional] is the value that ArchUnit's description states. The two differ only when an
 * `allowEmptyShould(...)` follows `because(...)`, which fixes the description but not the setting. [isOptionalWith] tells
 * the value of an ArchUnit release, which is [optionalLayersIfNotCopied] for an old one.
 */
data class LayerRule(
    val dependencies: LayerDependencyScope,
    val layers: List<LayerDefinition>,
    val constraints: List<LayerConstraint>,
    val ignoredDependencies: List<IgnoredLayerDependency> = emptyList(),
    val optionalLayers: Boolean = false,
    val describedAsOptional: Boolean = optionalLayers,
    val onionParts: OnionParts? = null,
    val optionalLayersIfNotCopied: Boolean = optionalLayers,
) {
    /**
     * Whether ArchUnit [version] lets every layer of this rule be empty. The `as(...)` and `because(...)` of an onion rule
     * return a copy, which has the setting only since
     * [VersionBehaviorTable.ArchUnitBehavior.ONION_COPY_KEEPS_OPTIONAL_LAYERS]. For an unknown version, only when they may be
     * empty in every release.
     */
    internal fun isOptionalWith(version: ArchUnitVersion?): Boolean = when (VersionBehaviorTable.ArchUnitBehavior.ONION_COPY_KEEPS_OPTIONAL_LAYERS.isPresentIn(version)) {
        true -> optionalLayers
        false -> optionalLayersIfNotCopied
        null -> optionalLayers && optionalLayersIfNotCopied
    }

    companion object {
        private const val DOMAIN_MODEL = "domain model"
        private const val DOMAIN_SERVICE = "domain service"
        private const val APPLICATION_SERVICE = "application service"
        private const val ADAPTER = "adapter"

        /**
         * The rule that ArchUnit 1.4.1 `OnionArchitecture.layeredArchitectureDelegate` builds from [parts]: it considers all
         * dependencies, and it has a layer for each of the three inner parts, one for all adapters, and one for each adapter,
         * with ArchUnit's names. A part that no call defines is a layer without a class, not an optional layer. Each inner
         * layer may be accessed only by the ones around it, and an adapter by no other layer. ArchUnit constrains the empty
         * layers too, but no dependency can violate that, so only the constraints on a layer with package identifiers are here.
         */
        internal fun ofOnion(
            parts: OnionParts,
            ignoredDependencies: List<IgnoredLayerDependency>,
            optionalLayers: Boolean,
        ): LayerRule {
            val adapters = parts.adapters.map { (name, patterns) -> LayerDefinition("$name $ADAPTER", patterns) }
            val layers = listOf(
                LayerDefinition(DOMAIN_MODEL, parts.domainModels.orEmpty()),
                LayerDefinition(DOMAIN_SERVICE, parts.domainServices.orEmpty()),
                LayerDefinition(APPLICATION_SERVICE, parts.applicationServices.orEmpty()),
                LayerDefinition(ADAPTER, parts.adapters.values.flatten()),
            ) + adapters
            val filled = layers.filter { it.patterns.isNotEmpty() }.mapTo(HashSet()) { it.name }
            val constraints = listOf(
                LayerConstraint(DOMAIN_MODEL, DependencyEnd.ORIGIN, listOf(DOMAIN_SERVICE, APPLICATION_SERVICE, ADAPTER)),
                LayerConstraint(DOMAIN_SERVICE, DependencyEnd.ORIGIN, listOf(APPLICATION_SERVICE, ADAPTER)),
                LayerConstraint(APPLICATION_SERVICE, DependencyEnd.ORIGIN, listOf(ADAPTER)),
            ) + adapters.map { LayerConstraint(it.name, DependencyEnd.ORIGIN) }
            return LayerRule(LayerDependencyScope.All, layers, constraints.filter { it.layer in filled }, ignoredDependencies, optionalLayers, onionParts = parts)
        }
    }
}

/**
 * The parts of an `onionArchitecture()` rule by the package identifiers of the last call that defines each of them, `null`
 * for a part that no call defines. A call without package identifiers defines a part without a class. [adapters] are by
 * name, in the order in which the names first occur.
 */
data class OnionParts(
    val domainModels: List<String>? = null,
    val domainServices: List<String>? = null,
    val applicationServices: List<String>? = null,
    val adapters: Map<String, List<String>> = emptyMap(),
)

/** Which dependencies a [LayerRule] considers, the call that follows `layeredArchitecture()`. An onion rule has [All]. */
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
 * several layers. Only a layer of [LayerRule.ofOnion] can have no pattern, and then no class is in it.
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

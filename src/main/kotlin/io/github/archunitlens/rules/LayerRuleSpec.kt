package io.github.archunitlens.rules

/*
 * The grammar of a `layeredArchitecture()` or `onionArchitecture()` chain: one row per method that ArchUnit Lens reads, with
 * the type it is called on, its arguments, the type it returns, and what it adds to the rule. LayerRuleParser follows the
 * rows from the type that the entry point returns, so a method without a row keeps the rule metadata-only.
 * LayerRuleSpecReferenceTest checks every row against the ArchUnit reference version.
 */

/**
 * A type of ArchUnit's `Architectures` whose methods continue a layer rule chain, by its [qualifiedName]. Only a chain that
 * ends with a type that [isRule] is complete.
 */
internal enum class LayerChainType(
    val qualifiedName: String,
    val isRule: Boolean = false,
) {
    /** What `layeredArchitecture()` returns; it is no rule until one of its methods is called. */
    DEPENDENCY_SETTINGS("com.tngtech.archunit.library.Architectures.LayeredArchitecture.DependencySettings"),

    LAYERED_ARCHITECTURE("com.tngtech.archunit.library.Architectures.LayeredArchitecture", isRule = true),

    /** What `layer(...)` returns, until `definedBy(...)`. */
    LAYER_DEFINITION("com.tngtech.archunit.library.Architectures.LayeredArchitecture.LayerDefinition"),

    /** What `whereLayer(...)` returns, until a constraint. */
    LAYER_DEPENDENCY_SPECIFICATION("com.tngtech.archunit.library.Architectures.LayeredArchitecture.LayerDependencySpecification"),

    /** What `onionArchitecture()` and each of its methods return; it is a rule from the start. */
    ONION_ARCHITECTURE("com.tngtech.archunit.library.Architectures.OnionArchitecture", isRule = true),
}

/** The argument kinds of the methods of a layer rule chain; [read] takes the arguments of one call from a reader. */
internal sealed class LayerArguments<out A>(val read: (LayerArgumentReader) -> DslRead<A>) {
    data object None : LayerArguments<Unit>(LayerArgumentReader::none)

    /** The name of a layer that the call begins to define. */
    data object NewLayer : LayerArguments<String>(LayerArgumentReader::newLayer)

    /** The name of a layer that an earlier call of the chain defines. */
    data object DefinedLayer : LayerArguments<String>(LayerArgumentReader::definedLayer)

    /** One or more names of layers that earlier calls of the chain define. */
    data object DefinedLayers : LayerArguments<List<String>>(LayerArgumentReader::definedLayers)

    /** One or more package identifiers that ArchUnit accepts. */
    data object PackageIdentifiers : LayerArguments<List<String>>(LayerArgumentReader::packageIdentifiers)

    /** Any number of package identifiers that ArchUnit accepts, also none: an onion part may have no class. */
    data object PartIdentifiers : LayerArguments<List<String>>(LayerArgumentReader::partIdentifiers)

    /** The name of an adapter, which may be empty, and its [PartIdentifiers]. */
    data object NamedPart : LayerArguments<Pair<String, List<String>>>(LayerArgumentReader::namedPart)

    data object Flag : LayerArguments<Boolean>(LayerArgumentReader::flag)

    /** Two class literals or two class names. */
    data object OriginAndTarget : LayerArguments<IgnoredLayerDependency>(LayerArgumentReader::originAndTarget)
}

/**
 * Reads the arguments of one call as a [LayerArguments] kind describes them. Each function returns the reason that names
 * the call when an argument is not statically known, or when ArchUnit rejects it while the rule is built.
 */
internal interface LayerArgumentReader {
    fun none(): DslRead<Unit>

    fun newLayer(): DslRead<String>

    fun definedLayer(): DslRead<String>

    fun definedLayers(): DslRead<List<String>>

    fun packageIdentifiers(): DslRead<List<String>>

    fun partIdentifiers(): DslRead<List<String>>

    fun namedPart(): DslRead<Pair<String, List<String>>>

    fun flag(): DslRead<Boolean>

    fun originAndTarget(): DslRead<IgnoredLayerDependency>
}

/** One row: the method [name] of [on] with [arguments], which returns [returns] and changes the rule by [effect]. */
internal class LayerChainMethod<A>(
    val on: LayerChainType,
    val name: String,
    val arguments: LayerArguments<A>,
    val returns: LayerChainType,
    private val effect: LayerRuleDraft.(A) -> Unit,
) {
    /** Applies a call of this method to [draft], or returns why its arguments, read by [reader], keep the rule metadata-only. */
    fun applyTo(
        draft: LayerRuleDraft,
        reader: LayerArgumentReader,
    ): DslRead<Unit> = arguments.read(reader).map { draft.effect(it) }
}

/** The rows, by type in the order of a chain. `because`, `as`, and `allowEmptyShould` are the rule modifiers of every rule. */
internal val LAYER_CHAIN_METHODS: List<LayerChainMethod<*>> = buildList {
    fun <A> row(
        on: LayerChainType,
        name: String,
        arguments: LayerArguments<A>,
        returns: LayerChainType,
        effect: LayerRuleDraft.(A) -> Unit,
    ) {
        add(LayerChainMethod(on, name, arguments, returns, effect))
    }

    val settings = LayerChainType.DEPENDENCY_SETTINGS
    val architecture = LayerChainType.LAYERED_ARCHITECTURE
    val definition = LayerChainType.LAYER_DEFINITION
    val specification = LayerChainType.LAYER_DEPENDENCY_SPECIFICATION

    row(settings, "consideringAllDependencies", LayerArguments.None, architecture) { dependencies = LayerDependencyScope.All }
    row(settings, "consideringOnlyDependenciesInLayers", LayerArguments.None, architecture) { dependencies = LayerDependencyScope.InLayers }
    row(settings, "consideringOnlyDependenciesInAnyPackage", LayerArguments.PackageIdentifiers, architecture) {
        dependencies = LayerDependencyScope.InAnyPackage(it)
    }

    row(architecture, "layer", LayerArguments.NewLayer, definition) { beginLayer(it, optional = false) }
    row(architecture, "optionalLayer", LayerArguments.NewLayer, definition) { beginLayer(it, optional = true) }
    row(definition, "definedBy", LayerArguments.PackageIdentifiers, architecture) { defineLayer(it) }

    row(architecture, "whereLayer", LayerArguments.DefinedLayer, specification) { beginConstraint(it) }
    row(specification, "mayNotBeAccessedByAnyLayer", LayerArguments.None, architecture) { constrain(DependencyEnd.ORIGIN, emptyList()) }
    row(specification, "mayOnlyBeAccessedByLayers", LayerArguments.DefinedLayers, architecture) { constrain(DependencyEnd.ORIGIN, it) }
    row(specification, "mayNotAccessAnyLayer", LayerArguments.None, architecture) { constrain(DependencyEnd.TARGET, emptyList()) }
    row(specification, "mayOnlyAccessLayers", LayerArguments.DefinedLayers, architecture) { constrain(DependencyEnd.TARGET, it) }

    row(architecture, "ignoreDependency", LayerArguments.OriginAndTarget, architecture) { ignoredDependencies += it }
    row(architecture, "withOptionalLayers", LayerArguments.Flag, architecture) { optionalLayers = it }

    val onion = LayerChainType.ONION_ARCHITECTURE

    row(onion, "domainModels", LayerArguments.PartIdentifiers, onion) { onionParts = onionParts.copy(domainModels = it) }
    row(onion, "domainServices", LayerArguments.PartIdentifiers, onion) { onionParts = onionParts.copy(domainServices = it) }
    row(onion, "applicationServices", LayerArguments.PartIdentifiers, onion) { onionParts = onionParts.copy(applicationServices = it) }
    // An adapter that is defined again keeps its first place, as in ArchUnit's `LinkedHashMap`.
    row(onion, "adapter", LayerArguments.NamedPart, onion) { onionParts = onionParts.copy(adapters = onionParts.adapters + it) }

    row(onion, "ignoreDependency", LayerArguments.OriginAndTarget, onion) { ignoredDependencies += it }
    row(onion, "withOptionalLayers", LayerArguments.Flag, onion) { optionalLayers = it }
}

/**
 * The state that the calls of a chain build up, in the way ArchUnit's `LayeredArchitecture` and `OnionArchitecture` do. The
 * rows of the one type never change what [toRule] reads for the other.
 */
internal class LayerRuleDraft {
    var dependencies: LayerDependencyScope = LayerDependencyScope.All
    var optionalLayers: Boolean = false
    var onionParts: OnionParts = OnionParts()
    val ignoredDependencies = mutableListOf<IgnoredLayerDependency>()
    private val layers = LinkedHashMap<String, LayerDefinition>()
    private val constraints = mutableListOf<LayerConstraint>()

    /** The layer of the last `layer(...)`, and the layer name of the last `whereLayer(...)`; the next call completes them. */
    private lateinit var begunLayer: LayerDefinition
    private lateinit var constrainedLayer: String

    fun defines(layer: String): Boolean = layer in layers

    fun beginLayer(
        name: String,
        optional: Boolean,
    ) {
        begunLayer = LayerDefinition(name, emptyList(), optional)
    }

    /** A layer that is defined again keeps its first place, as in ArchUnit's `LinkedHashMap`. */
    fun defineLayer(patterns: List<String>) {
        layers[begunLayer.name] = begunLayer.copy(patterns = patterns)
    }

    fun beginConstraint(layer: String) {
        constrainedLayer = layer
    }

    fun constrain(
        restrictedEnd: DependencyEnd,
        allowedLayers: List<String>,
    ) {
        constraints += LayerConstraint(constrainedLayer, restrictedEnd, allowedLayers)
    }

    /** The rule of a complete chain, which ends with [type]. */
    fun toRule(type: LayerChainType): LayerRule = when (type) {
        LayerChainType.ONION_ARCHITECTURE -> LayerRule.ofOnion(onionParts, ignoredDependencies.toList(), optionalLayers)
        else -> LayerRule(dependencies, layers.values.toList(), constraints.toList(), ignoredDependencies.toList(), optionalLayers)
    }
}

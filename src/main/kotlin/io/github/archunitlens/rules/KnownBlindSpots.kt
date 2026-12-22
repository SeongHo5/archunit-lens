package io.github.archunitlens.rules

import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator
import io.github.archunitlens.rules.evaluator.LayerRuleEvaluator

/** The DSL leaf whose live evaluation a [KnownBlindSpot] concerns. */
internal enum class BlindSpotLeaf {
    ACCESS_FIELD,
    CALL_METHOD,
    CALL_CONSTRUCTOR,

    /**
     * `dependOnClassesThat()`, whatever the target packages: the blind spot depends on the code, not on the target. A
     * constraint of a layer rule judges the same dependencies.
     */
    DEPEND_ON_CLASSES_THAT,

    /** `accessClassesThat()`, whatever the target packages, as for [DEPEND_ON_CLASSES_THAT]. */
    ACCESS_CLASSES_THAT,

    /**
     * `onlyDependOnClassesThat()` with a target whose packages do not allow every class of the [KnownBlindSpot.packages]:
     * what javac writes there violates the rule in ArchUnit. [DEPEND_ON_CLASSES_THAT] concerns such a rule as well. So does
     * a layer rule that restricts what a layer accesses and allows it not every one of these packages.
     */
    ONLY_DEPEND_ON_CLASSES_THAT,

    /** `onlyAccessClassesThat()` with such a target, as for [ONLY_DEPEND_ON_CLASSES_THAT]. */
    ONLY_ACCESS_CLASSES_THAT,

    /**
     * The selector and the condition of a class rule, which read the declaration of a [GeneratedClass], and a constraint of a
     * layer rule on what a layer accesses that forbids its superclass, `java.lang.Object`.
     */
    CLASS_DECLARATION,

    /** The selector and the condition of a member rule, which read the declaration of a member that javac generates. */
    MEMBER_DECLARATION,

    /** `layer(...)` of a layer rule that lets no layer be empty, neither all of them nor each by `optionalLayer(...)`. */
    LAYER,

    /**
     * A part of an onion rule, as for [LAYER], that no call defines or whose call has no package identifier. No class can be in
     * it, so ArchUnit reports it as empty in every project.
     */
    PART_WITHOUT_PACKAGES,

    /**
     * Such a part of a rule that lets every layer be empty, but whose setting an ArchUnit before 1.3.0 loses
     * ([LayerRule.optionalLayersIfNotCopied]): only such a release reports the part.
     */
    PART_WITHOUT_PACKAGES_BEFORE_1_3,

    /**
     * A constraint of a layer rule on who may access a layer, in a rule that a test class runs without importing every class:
     * ArchUnit finds the dependencies on the layer also among the classes that it only resolves.
     */
    LAYER_ACCESS,
}

/**
 * A member that javac accesses in code it generates, named as a leaf of [BlindSpotLeaf] names its target. `null`
 * matches any value: any [owner] (the JVM binary name of the class), any [member] name, or any [parameterTypes]. An
 * owner declared directly in one of [excludedOwnerPackages] does not match: a JDK type there that is known, by its name
 * alone, not to be the kind of type javac generates the access on, such as `java.util.Map` for `values()`. The blind
 * spots of the dependency conditions have no target.
 */
internal data class BlindSpotTarget(
    val owner: String? = null,
    val member: String? = null,
    val parameterTypes: List<String>? = null,
    val excludedOwnerPackages: Set<String> = emptySet(),
)

/**
 * A documented case in which a live rule gives no warning where ArchUnit reports a violation, because ArchUnit Lens does
 * not synthesize what javac generates there, or because no single file shows the violation. [descriptionKey] names the text
 * that the Rule Overview shows, [targets] the members of [leaf] that the case accesses (none for a dependency leaf), and
 * [issue] the issue that tracks the row of the "Known differences from ArchUnit" table of `docs/rule-support-matrix.md` that
 * documents it. A [BlindSpotLeaf.MEMBER_DECLARATION] blind spot has no target but the generated [members] that ArchUnit
 * checks, a [BlindSpotLeaf.CLASS_DECLARATION] one has none at all, because every [GeneratedClass] has the same facts, and
 * one of a rule that allows only some classes has the JDK [packages] of the classes that only javac names.
 */
internal data class KnownBlindSpot(
    val descriptionKey: String,
    val leaf: BlindSpotLeaf,
    val targets: List<BlindSpotTarget>,
    val issue: Int,
    val members: List<GeneratedMember> = emptyList(),
    val packages: List<String> = emptyList(),
)

/**
 * The known blind spots of live rules, one entry per documented row and leaf, keyed by the leaf and its target so that
 * the DSL specification table of #277 can take them over. Only the rows of "Known differences from ArchUnit" whose
 * accesses, dependencies, members, or classes ArchUnit Lens does not evaluate at all are listed; a row whose verdict Lens
 * decides, even when it differs, is not a blind spot. An enum constant read in a `switch` label
 * (`accessField(Color.class, "RED")`) is not listed: the rule names the field, and only the PSI tells that its owner is
 * an enum.
 *
 * The table holds no PSI, so it knows an owner by its name only. An entry that javac generates on an owner of a kind,
 * an `Iterable` for `iterator()` or an enum for `values()` and `ordinal()`, matches any owner except the JDK packages
 * whose types are known not to be of that kind; a project type of another kind that declares such a method still lists
 * the entry.
 */
internal object KnownBlindSpots {
    val TABLE: List<KnownBlindSpot> = listOf(
        KnownBlindSpot(
            "blindSpot.enhancedFor",
            BlindSpotLeaf.CALL_METHOD,
            listOf(
                // javac calls iterator() on the static type of the iterated expression, which can be any Iterable; the
                // streams declare iterator() without being Iterable.
                BlindSpotTarget(member = "iterator", parameterTypes = emptyList(), excludedOwnerPackages = NOT_ITERABLE_PACKAGES),
                BlindSpotTarget("java.util.Iterator", "hasNext", emptyList()),
                BlindSpotTarget("java.util.Iterator", "next", emptyList()),
            ),
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.boxing",
            BlindSpotLeaf.CALL_METHOD,
            WRAPPERS.flatMap { (wrapper, primitive) ->
                listOf(
                    BlindSpotTarget(wrapper, "valueOf", listOf(primitive)),
                    BlindSpotTarget(wrapper, "${primitive}Value", emptyList()),
                )
            },
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.boundMethodReference",
            BlindSpotLeaf.CALL_METHOD,
            listOf(BlindSpotTarget("java.util.Objects", "requireNonNull", listOf("java.lang.Object"))),
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.primitiveClassLiteral",
            BlindSpotLeaf.ACCESS_FIELD,
            (WRAPPERS.map { it.first } + "java.lang.Void").map { BlindSpotTarget(it, "TYPE") },
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.assert",
            BlindSpotLeaf.CALL_CONSTRUCTOR,
            listOf(BlindSpotTarget("java.lang.AssertionError")),
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.assert",
            BlindSpotLeaf.ACCESS_FIELD,
            listOf(BlindSpotTarget(member = "\$assertionsDisabled")),
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.addSuppressed",
            BlindSpotLeaf.CALL_METHOD,
            listOf(BlindSpotTarget("java.lang.Throwable", "addSuppressed", listOf("java.lang.Throwable"))),
            issue = 139,
        ),
        KnownBlindSpot(
            "blindSpot.enumSwitchMap",
            BlindSpotLeaf.CALL_METHOD,
            // The switch map calls values() and ordinal() of the enum, which can be any enum; the collections, maps, and
            // streams declare values() without being enums.
            listOf(
                BlindSpotTarget(member = "values", parameterTypes = emptyList(), excludedOwnerPackages = NOT_ENUM_PACKAGES),
                BlindSpotTarget(member = "ordinal", parameterTypes = emptyList(), excludedOwnerPackages = NOT_ENUM_PACKAGES),
            ),
            issue = 139,
        ),
        // Any field can be initialized in its declaration, and only the PSI tells whether it is.
        KnownBlindSpot("blindSpot.initializerWrite", BlindSpotLeaf.ACCESS_FIELD, listOf(BlindSpotTarget()), issue = 139),
        KnownBlindSpot("blindSpot.diamondAnonymousClass", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
        KnownBlindSpot("blindSpot.enclosingInstance", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
        KnownBlindSpot("blindSpot.recordPatternMerge", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
        // An access rule counts an access of a class to itself, and these are the ones that Lens does not synthesize.
        KnownBlindSpot("blindSpot.syntheticFields", BlindSpotLeaf.ACCESS_CLASSES_THAT, emptyList(), issue = 167),
        KnownBlindSpot("blindSpot.assert", BlindSpotLeaf.ACCESS_CLASSES_THAT, emptyList(), issue = 167),
        KnownBlindSpot("blindSpot.bridgeMethodCall", BlindSpotLeaf.ACCESS_CLASSES_THAT, emptyList(), issue = 167),
        // A rule that allows only some classes is violated by every other class, so also by those of the JDK that only the
        // code of javac names. A target that packages do not decide lists them too: the table looks up no class.
        generatedCode("blindSpot.implicitJdkTypes", BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT, IMPLICIT_TYPE_PACKAGES),
        generatedCode("blindSpot.generatedJdkCalls", BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT, GENERATED_CALL_PACKAGES),
        generatedCode("blindSpot.generatedJdkCalls", BlindSpotLeaf.ONLY_ACCESS_CLASSES_THAT, GENERATED_CALL_PACKAGES),
        // Whether a layer has a class is a question about every imported class, which no inspected file answers.
        KnownBlindSpot("blindSpot.emptyLayer", BlindSpotLeaf.LAYER, emptyList(), issue = 168),
        // The rule alone shows these two, but their violation blames no class, so no inspected file has a place for a warning.
        KnownBlindSpot("blindSpot.partWithoutPackages", BlindSpotLeaf.PART_WITHOUT_PACKAGES, emptyList(), issue = 168),
        KnownBlindSpot("blindSpot.partWithoutPackagesBefore13", BlindSpotLeaf.PART_WITHOUT_PACKAGES_BEFORE_1_3, emptyList(), issue = 168),
        // Which classes ArchUnit resolves depends on every imported class, and on the archunit.properties of the project.
        KnownBlindSpot("blindSpot.unimportedOrigin", BlindSpotLeaf.LAYER_ACCESS, emptyList(), issue = 168),
        KnownBlindSpot("blindSpot.generatedClass", BlindSpotLeaf.CLASS_DECLARATION, emptyList(), issue = 159),
        KnownBlindSpot("blindSpot.generatedConstructorClass", BlindSpotLeaf.CLASS_DECLARATION, emptyList(), issue = 325),
        generatedMember("blindSpot.enumValuesField", GeneratedMember.ENUM_VALUES_FIELD),
        generatedMember("blindSpot.enumValuesMethod", GeneratedMember.ENUM_VALUES_METHOD),
        generatedMember("blindSpot.enumConstantBodyConstructor", GeneratedMember.ENUM_CONSTANT_BODY_CONSTRUCTOR, issue = 325),
        generatedMember("blindSpot.staticInitializer", GeneratedMember.STATIC_INITIALIZER),
        generatedMember("blindSpot.enclosingInstanceField", GeneratedMember.ENCLOSING_INSTANCE_FIELD),
        generatedMember("blindSpot.capturedVariableField", GeneratedMember.CAPTURED_VARIABLE_FIELD),
        generatedMember("blindSpot.assertField", GeneratedMember.ASSERTIONS_DISABLED_FIELD),
        generatedMember("blindSpot.enumSwitchClass", GeneratedMember.SWITCH_MAP_FIELD, GeneratedMember.STATIC_INITIALIZER),
        generatedMember("blindSpot.deserializeLambda", GeneratedMember.DESERIALIZE_LAMBDA_METHOD),
        generatedMember("blindSpot.bridgeMethod", GeneratedMember.BRIDGE_METHOD),
    )

    /**
     * The blind spots of [rule], each once, in table order: those of the condition leaves of a class rule, or the
     * generated class when its selector and its declaration conditions do not rule it out; and for a member rule those of
     * the generated members that its subject, selector, and condition do not rule out, so a `fields()` rule lists no
     * method and a rule that a private member satisfies lists no private one. A layer rule has those of the dependencies
     * that its constraints judge, the generated class when it may not access `java.lang.Object`, and what no single file
     * shows: an empty layer, unless every ArchUnit of [archUnits], those that run the rule, lets the layers be empty
     * ([LayerRule.isOptionalWith]); and a class that accesses a layer and that one of the test classes, whose scopes are
     * [scopes], does not import.
     */
    fun of(
        rule: LiveArchRule,
        scopes: Collection<AnalyzeScope> = listOf(rule.analyzeScope),
        archUnits: Collection<ArchUnitVersion?> = listOf(null),
    ): List<KnownBlindSpot> = when (rule) {
        is ClassConventionRule -> {
            val leaves = rule.condition.leaves()
            val generatedClass = rule.conditionEvidence == ConditionEvidence.DECLARATION && GeneratedClass.mayViolate(rule)
            TABLE.filter { spot -> if (spot.leaf == BlindSpotLeaf.CLASS_DECLARATION) generatedClass else leaves.any { spot.matches(it) } }
        }
        is MemberConventionRule -> TABLE.filter { spot -> spot.members.any { it.mayViolate(rule) } }
        is LayerConventionRule -> TABLE.filter { it.concerns(rule.layerRule, scopes, archUnits) }
    }.distinctBy { it.descriptionKey }

    /**
     * The blind spots of the live rule of [discovery]; a metadata-only rule is not evaluated and has none. Each test class
     * that runs the rule with an ArchUnit it is evaluated for counts with its own scope: the scope of the rule itself is the
     * [AnalyzeScope.union] of all of them, which does not keep import options that differ between them.
     */
    fun of(discovery: DiscoveredArchRule): List<KnownBlindSpot> {
        val rule = discovery.liveRule ?: return emptyList()
        val paths = discovery.executionPaths.filter { it.evaluates(rule) }.ifEmpty { return of(rule) }
        return of(rule, paths.map(ExecutionPath::scope), paths.map { it.baseline.archUnit })
    }

    private fun generatedMember(
        descriptionKey: String,
        vararg members: GeneratedMember,
        issue: Int = 159,
    ) = KnownBlindSpot(descriptionKey, BlindSpotLeaf.MEMBER_DECLARATION, emptyList(), issue, members.toList())

    private fun generatedCode(
        descriptionKey: String,
        leaf: BlindSpotLeaf,
        packages: List<String>,
    ) = KnownBlindSpot(descriptionKey, leaf, emptyList(), issue = 167, packages = packages)

    private fun KnownBlindSpot.matches(leaf: ConditionExpr): Boolean = when (leaf) {
        is ConditionExpr.AccessField ->
            this.leaf == BlindSpotLeaf.ACCESS_FIELD &&
                targets.any { it.matches(leaf.ownerQualifiedName, leaf.fieldName, null) }
        is ConditionExpr.CallMethod ->
            this.leaf == BlindSpotLeaf.CALL_METHOD &&
                targets.any { it.matches(leaf.ownerQualifiedName, leaf.methodName, leaf.parameterTypeQualifiedNames) }
        is ConditionExpr.CallConstructor ->
            this.leaf == BlindSpotLeaf.CALL_CONSTRUCTOR &&
                targets.any { it.matches(leaf.ownerQualifiedName, null, leaf.parameterTypeQualifiedNames) }
        is ConditionExpr.Dependency -> when (this.leaf) {
            BlindSpotLeaf.DEPEND_ON_CLASSES_THAT -> leaf.kind == DependencyKind.DEPEND_ON
            BlindSpotLeaf.ACCESS_CLASSES_THAT -> leaf.kind == DependencyKind.ACCESS
            BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT -> leaf.kind == DependencyKind.DEPEND_ON && leaf.mayForbidAnyOf(packages)
            BlindSpotLeaf.ONLY_ACCESS_CLASSES_THAT -> leaf.kind == DependencyKind.ACCESS && leaf.mayForbidAnyOf(packages)
            else -> false
        }
        else -> false
    }

    private fun KnownBlindSpot.concerns(
        rule: LayerRule,
        scopes: Collection<AnalyzeScope>,
        archUnits: Collection<ArchUnitVersion?>,
    ): Boolean = when (leaf) {
        BlindSpotLeaf.DEPEND_ON_CLASSES_THAT -> rule.constraints.isNotEmpty()
        BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT -> packages.any { LayerRuleEvaluator.mayForbidTargetsIn(rule, it) }
        BlindSpotLeaf.CLASS_DECLARATION -> LayerRuleEvaluator.mayForbidTargetsIn(rule, "java.lang")
        BlindSpotLeaf.LAYER -> rule.layers.any { !it.optional && it.patterns.isNotEmpty() } && !archUnits.all(rule::isOptionalWith)
        BlindSpotLeaf.PART_WITHOUT_PACKAGES -> !rule.optionalLayers && rule.hasLayerWithoutPackages()
        BlindSpotLeaf.PART_WITHOUT_PACKAGES_BEFORE_1_3 ->
            rule.optionalLayers && rule.hasLayerWithoutPackages() && !archUnits.all(rule::isOptionalWith)
        BlindSpotLeaf.LAYER_ACCESS -> rule.constraints.any { it.restrictedEnd == DependencyEnd.ORIGIN } && !scopes.all { it.importsEveryClass() }
        else -> false
    }

    private fun LayerRule.hasLayerWithoutPackages(): Boolean = layers.any { !it.optional && it.patterns.isEmpty() }

    /** Whether a test class with this scope imports every class of its class path. Only a scope of all packages includes the root package. */
    private fun AnalyzeScope.importsEveryClass(): Boolean = includes("") && (this as? AnalyzeScope.Packages)?.importOptions.isNullOrEmpty()

    /** Whether this condition allows only some classes, and its packages do not allow every class of [packages]. */
    private fun ConditionExpr.Dependency.mayForbidAnyOf(packages: List<String>): Boolean = mode == DependencyMode.ONLY &&
        packages.any { ClassSubjectEvaluator.packageValue(target, it) != true }

    private fun BlindSpotTarget.matches(
        leafOwner: String,
        leafMember: String?,
        leafParameterTypes: List<String>?,
    ): Boolean = (owner == null || owner == leafOwner) &&
        leafOwner.declaringPackage() !in excludedOwnerPackages &&
        (member == null || member == leafMember) &&
        (parameterTypes == null || parameterTypes == leafParameterTypes)

    /** The package that declares the class of this binary name directly; `null` for a nested class. */
    private fun String.declaringPackage(): String? = if ('$' in this) null else substringBeforeLast('.', "")
}

/**
 * The packages of the implicit supertypes, of which only the one of an annotation type is outside `java.lang`, and of the
 * types of the members that javac adds to enums and records.
 */
private val IMPLICIT_TYPE_PACKAGES = listOf("java.lang", "java.lang.annotation")

/** The packages of the JDK classes that generated code accesses: the wrapper classes, among others, and `java.util.Objects`. */
private val GENERATED_CALL_PACKAGES = listOf("java.lang", "java.util")

/** The JDK packages whose classes are not `Iterable`, by name: the streams, which declare `iterator()`. */
private val NOT_ITERABLE_PACKAGES = setOf("java.util.stream")

/**
 * The JDK packages whose top-level classes are not enums, by name: the collections, maps, and streams, which declare
 * `values()`. Nested classes, such as the enum `java.util.Locale$Category`, are not excluded.
 */
private val NOT_ENUM_PACKAGES = setOf("java.util", "java.util.stream")

/** The wrapper classes with the primitive type each boxes. */
private val WRAPPERS: List<Pair<String, String>> = listOf(
    "java.lang.Boolean" to "boolean",
    "java.lang.Byte" to "byte",
    "java.lang.Character" to "char",
    "java.lang.Short" to "short",
    "java.lang.Integer" to "int",
    "java.lang.Long" to "long",
    "java.lang.Float" to "float",
    "java.lang.Double" to "double",
)

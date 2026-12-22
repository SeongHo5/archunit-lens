package io.github.archunitlens.rules

import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator

/** The DSL leaf whose live evaluation a [KnownBlindSpot] concerns. */
internal enum class BlindSpotLeaf {
    ACCESS_FIELD,
    CALL_METHOD,
    CALL_CONSTRUCTOR,

    /** `dependOnClassesThat()`, whatever the target packages: the blind spot depends on the code, not on the target. */
    DEPEND_ON_CLASSES_THAT,

    /** `accessClassesThat()`, whatever the target packages, as for [DEPEND_ON_CLASSES_THAT]. */
    ACCESS_CLASSES_THAT,

    /**
     * `onlyDependOnClassesThat()` with a target whose packages do not allow every class of [GENERATED_CODE_PACKAGES]:
     * what javac writes there violates the rule in ArchUnit. [DEPEND_ON_CLASSES_THAT] concerns such a rule as well.
     */
    ONLY_DEPEND_ON_CLASSES_THAT,

    /** `onlyAccessClassesThat()` with such a target, as for [ONLY_DEPEND_ON_CLASSES_THAT]. */
    ONLY_ACCESS_CLASSES_THAT,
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
 * not synthesize what javac generates there. [descriptionKey] names the text that the Rule Overview shows, [targets] the
 * members of [leaf] that the case accesses (none for a dependency leaf), and [issue] the issue that tracks the row of the
 * "Known differences from ArchUnit" table of `docs/rule-support-matrix.md` that documents it.
 */
internal data class KnownBlindSpot(
    val descriptionKey: String,
    val leaf: BlindSpotLeaf,
    val targets: List<BlindSpotTarget>,
    val issue: Int,
)

/**
 * The known blind spots of live rules, one entry per documented row and leaf, keyed by the leaf and its target so that
 * the DSL specification table of #277 can take them over. Only the rows of "Known differences from ArchUnit" whose
 * accesses or dependencies ArchUnit Lens does not evaluate at all are listed; a row whose verdict Lens decides, even
 * when it differs, is not a blind spot. An enum constant read in a `switch` label (`accessField(Color.class, "RED")`) is
 * not listed: the rule names the field, and only the PSI tells that its owner is an enum.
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
        KnownBlindSpot("blindSpot.implicitJdkTypes", BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT, emptyList(), issue = 167),
        KnownBlindSpot("blindSpot.generatedJdkCalls", BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT, emptyList(), issue = 167),
        KnownBlindSpot("blindSpot.generatedJdkCalls", BlindSpotLeaf.ONLY_ACCESS_CLASSES_THAT, emptyList(), issue = 167),
    )

    /**
     * The blind spots of the leaves of [rule], each once, in table order. A member rule has none: its leaves read
     * declarations, which javac does not generate accesses for.
     */
    fun of(rule: LiveArchRule): List<KnownBlindSpot> {
        val leaves = (rule as? ClassConventionRule)?.condition?.leaves() ?: return emptyList()
        return TABLE.filter { spot -> leaves.any { spot.matches(it) } }.distinctBy { it.descriptionKey }
    }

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
            BlindSpotLeaf.ONLY_DEPEND_ON_CLASSES_THAT -> leaf.kind == DependencyKind.DEPEND_ON && leaf.mayForbidGeneratedCode()
            BlindSpotLeaf.ONLY_ACCESS_CLASSES_THAT -> leaf.kind == DependencyKind.ACCESS && leaf.mayForbidGeneratedCode()
            else -> false
        }
        else -> false
    }

    /** Whether this condition allows only some classes, and its packages do not allow all of [GENERATED_CODE_PACKAGES]. */
    private fun ConditionExpr.Dependency.mayForbidGeneratedCode(): Boolean = mode == DependencyMode.ONLY &&
        GENERATED_CODE_PACKAGES.any { ClassSubjectEvaluator.packageValue(target, it) != true }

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
 * The packages of the JDK classes that javac names in a class file without a source element: the implicit supertypes and
 * the types of the members of enums and records, the wrapper classes, and `java.util.Objects`.
 */
private val GENERATED_CODE_PACKAGES = listOf("java.lang", "java.util")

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

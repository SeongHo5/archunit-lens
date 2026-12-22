package io.github.archunitlens.rules

/** The DSL leaf whose live evaluation a [KnownBlindSpot] concerns. */
internal enum class BlindSpotLeaf {
    ACCESS_FIELD,
    CALL_METHOD,
    CALL_CONSTRUCTOR,

    /** `dependOnClassesThat()`, whatever the target packages: the blind spot depends on the code, not on the target. */
    DEPEND_ON_CLASSES_THAT,

    /** `accessClassesThat()`, whatever the target packages, as for [DEPEND_ON_CLASSES_THAT]. */
    ACCESS_CLASSES_THAT,

    /** The selector and the condition of a class rule, which read the declaration of a [GeneratedClass]. */
    CLASS_DECLARATION,

    /** The selector and the condition of a member rule, which read the declaration of a member that javac generates. */
    MEMBER_DECLARATION,
}

/**
 * A member that javac accesses in code it generates, named as a leaf of [BlindSpotLeaf] names its target. `null`
 * matches any value: any [owner] (the JVM binary name of the class), any [member] name, or any [parameterTypes]. An
 * owner declared directly in one of [excludedOwnerPackages] does not match: a JDK type there that is known, by its name
 * alone, not to be the kind of type javac generates the access on, such as `java.util.Map` for `values()`. A
 * [BlindSpotLeaf.DEPEND_ON_CLASSES_THAT] or [BlindSpotLeaf.ACCESS_CLASSES_THAT] blind spot has no target.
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
 * "Known differences from ArchUnit" table of `docs/rule-support-matrix.md` that documents it. A
 * [BlindSpotLeaf.MEMBER_DECLARATION] blind spot has no target but the generated [members] that ArchUnit checks, and a
 * [BlindSpotLeaf.CLASS_DECLARATION] one has none at all: every [GeneratedClass] has the same facts.
 */
internal data class KnownBlindSpot(
    val descriptionKey: String,
    val leaf: BlindSpotLeaf,
    val targets: List<BlindSpotTarget>,
    val issue: Int,
    val members: List<GeneratedMember> = emptyList(),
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
        KnownBlindSpot("blindSpot.generatedClass", BlindSpotLeaf.CLASS_DECLARATION, emptyList(), issue = 159),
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
     * method and a rule that a private member satisfies lists no private one.
     */
    fun of(rule: LiveArchRule): List<KnownBlindSpot> = when (rule) {
        is ClassConventionRule -> {
            val leaves = rule.condition.leaves()
            val generatedClass = rule.conditionEvidence == ConditionEvidence.DECLARATION && GeneratedClass.mayViolate(rule)
            TABLE.filter { spot -> if (spot.leaf == BlindSpotLeaf.CLASS_DECLARATION) generatedClass else leaves.any { spot.matches(it) } }
        }
        is MemberConventionRule -> TABLE.filter { spot -> spot.members.any { it.mayViolate(rule) } }
    }.distinctBy { it.descriptionKey }

    private fun generatedMember(
        descriptionKey: String,
        vararg members: GeneratedMember,
        issue: Int = 159,
    ) = KnownBlindSpot(descriptionKey, BlindSpotLeaf.MEMBER_DECLARATION, emptyList(), issue, members.toList())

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
        is ConditionExpr.Dependency -> this.leaf == when (leaf.kind) {
            DependencyKind.DEPEND_ON -> BlindSpotLeaf.DEPEND_ON_CLASSES_THAT
            DependencyKind.ACCESS -> BlindSpotLeaf.ACCESS_CLASSES_THAT
        }
        else -> false
    }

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

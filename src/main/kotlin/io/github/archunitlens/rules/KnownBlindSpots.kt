package io.github.archunitlens.rules

/** The DSL leaf whose live evaluation a [KnownBlindSpot] concerns. */
internal enum class BlindSpotLeaf {
    ACCESS_FIELD,
    CALL_METHOD,
    CALL_CONSTRUCTOR,

    /** `dependOnClassesThat()`, whatever the target packages: the blind spot depends on the code, not on the target. */
    DEPEND_ON_CLASSES_THAT,
}

/**
 * A member that javac accesses in code it generates, named as a leaf of [BlindSpotLeaf] names its target. `null`
 * matches any value: any [owner] (the JVM binary name of the class), any [member] name, or any [parameterTypes]. A
 * [BlindSpotLeaf.DEPEND_ON_CLASSES_THAT] blind spot has no target.
 */
internal data class BlindSpotTarget(
    val owner: String? = null,
    val member: String? = null,
    val parameterTypes: List<String>? = null,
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
 */
internal object KnownBlindSpots {
    val TABLE: List<KnownBlindSpot> = listOf(
        KnownBlindSpot(
            "blindSpot.enhancedFor",
            BlindSpotLeaf.CALL_METHOD,
            listOf(
                // javac calls iterator() on the static type of the iterated expression, which can be any Iterable.
                BlindSpotTarget(member = "iterator", parameterTypes = emptyList()),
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
            listOf(
                BlindSpotTarget(member = "values", parameterTypes = emptyList()),
                BlindSpotTarget(member = "ordinal", parameterTypes = emptyList()),
            ),
            issue = 139,
        ),
        KnownBlindSpot("blindSpot.diamondAnonymousClass", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
        KnownBlindSpot("blindSpot.enclosingInstance", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
        KnownBlindSpot("blindSpot.recordPatternMerge", BlindSpotLeaf.DEPEND_ON_CLASSES_THAT, emptyList(), issue = 251),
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
        is ConditionExpr.Dependency -> this.leaf == BlindSpotLeaf.DEPEND_ON_CLASSES_THAT
        else -> false
    }

    private fun BlindSpotTarget.matches(
        leafOwner: String,
        leafMember: String?,
        leafParameterTypes: List<String>?,
    ): Boolean = (owner == null || owner == leafOwner) &&
        (member == null || member == leafMember) &&
        (parameterTypes == null || parameterTypes == leafParameterTypes)
}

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

package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiUtil
import java.util.regex.PatternSyntaxException

/** The rows of [ARCHUNIT_ENTRY_POINTS] by name. */
internal val ARCHUNIT_ENTRY_POINTS_BY_NAME: Map<String, DslEntryPoint> = ARCHUNIT_ENTRY_POINTS.associateBy { it.name }

/** Every entry point of [ARCHUNIT_ENTRY_POINTS]: a call of one of these names that begins a chain must be ArchUnit's own. */
internal val ARCHUNIT_ENTRY_POINT_NAMES: Set<String> = ARCHUNIT_ENTRY_POINTS_BY_NAME.keys

/** The entry points that begin a rule of a subject: every one of `ArchRuleDefinition` but the prefix `priority(...)`. */
internal val ARCHUNIT_SUBJECT_ENTRY_POINTS: Set<String> = ARCHUNIT_ENTRY_POINTS.filterIsInstance<SubjectEntryPoint>().mapTo(LinkedHashSet()) { it.name }

/**
 * The number of calls before the entry point of a rule chain whose call names are [names]: 1 when it begins with the
 * prefix `priority(...)` and continues with an entry point of the `Creator` that the prefix returns, otherwise 0.
 */
internal fun entryPointPrefixSize(names: List<String>): Int {
    val beginsWithPrefix = ARCHUNIT_ENTRY_POINTS_BY_NAME[names.firstOrNull()] is PrefixEntryPoint
    return if (beginsWithPrefix && ARCHUNIT_ENTRY_POINTS_BY_NAME[names.getOrNull(1)]?.onCreator == true) 1 else 0
}

/**
 * Conditions that make a `classes()` or `noClasses()` chain a code access rule, including the `...Where` forms, which
 * keep it metadata-only.
 */
private val CODE_ACCESS_CONDITION_NAMES = CODE_ACCESS_CONDITION_LEAVES.map { it.name }.toSet() + setOf("callMethodWhere", "callConstructorWhere")

/** Connectives that would join the target of a dependency condition or the condition itself with another part. */
private val DEPENDENCY_CONDITION_CONNECTIVES = setOf("and", "or", "andShould", "orShould")

/** `ArchRule` calls that change only rule text or empty-selection handling, never the violations. */
private val RULE_MODIFIER_NAMES = setOf(
    "because",
    "as",
    "allowEmptyShould",
)

/** ArchUnit's enum of the priorities that `priority(...)` takes. */
private const val ARCHUNIT_PRIORITY = "com.tngtech.archunit.lang.Priority"

internal val PRIMITIVE_TYPE_NAMES = setOf(
    "boolean",
    "byte",
    "char",
    "double",
    "float",
    "int",
    "long",
    "short",
    "void",
)

/**
 * What the parser decided for a rule call chain: a live rule, or an unsupported shape with the reason that names the
 * call where parsing stopped.
 */
private sealed interface RuleParseDecision {
    data class Matched(val rule: LiveArchRule) : RuleParseDecision
    data class Unsupported(val reason: UnsupportedReason) : RuleParseDecision
}

/** Why ArchUnit rejects the package [identifier], as the kind of an [UnsupportedReason.UnsupportedArgument], or `null`. */
internal fun invalidPackageIdentifierDetail(identifier: String): String? = PackagePattern.invalidReason(identifier)
    ?.let { "invalid package identifier '$identifier': $it" }

/** The value of a read, or the result of [rejected] for its reason, such as a non-local return of it. */
private inline fun <V> DslRead<V>.valueOr(rejected: (DslRead.Rejected) -> Nothing): V = when (this) {
    is DslRead.Value -> value
    is DslRead.Rejected -> rejected(this)
}

/**
 * Converts supported Java ArchUnit DSL method chains into live inspection rules.
 *
 * Unsupported or ambiguous chains return `null` rather than partially guessing.
 */
object ArchRuleParser {
    /**
     * Returns the discovery entry of [source]. An [UnsupportedArchTestSource] always becomes a metadata-only entry
     * with its declaration shape as the reason and is never parsed into a live rule. Returns `null` only for an
     * [ArchRuleSource] whose initializer is neither a method call nor a predefined rule of ArchUnit.
     */
    fun discover(source: ArchTestSource): DiscoveredArchRule? = when (source) {
        is ArchRuleSource -> discover(source)
        is UnsupportedArchTestSource -> discoverUnsupportedDeclaration(source)
    }

    fun discover(source: ArchRuleSource): DiscoveredArchRule? {
        val callsWithSource = RawCallExtractor.callsWithSource(source.initializer)
        source.initializer.predefinedRule(callsWithSource)?.let { return discoverPredefinedRule(source, it, callsWithSource) }
        if (callsWithSource.isEmpty()) return null
        val chain = callsWithSource.splitTrailingRuleModifiers()
        if (source.analyzeScope == AnalyzeScope.Unknown) {
            return DiscoveredArchRule(
                id = source.id,
                descriptor = unsupportedDescriptor(
                    source,
                    chain,
                    UnsupportedReason.UnsupportedArgument("AnalyzeClasses", 0, "unresolved or unsupported import scope"),
                ),
                liveRule = null,
            )
        }

        return RuleNormalizer.normalize(source, chain)
    }

    /**
     * The predefined rule of ArchUnit that this initializer, whose calls are [calls], refers to: by itself, or as the
     * constant that a run of [RULE_MODIFIER_NAMES] calls begins with, as in `NO_CLASSES_SHOULD_USE_JODATIME.because("...")`.
     * `null` for any other initializer.
     */
    private fun PsiExpression.predefinedRule(calls: List<Pair<RawCall, PsiMethodCallExpression>>): PredefinedRuleReference? {
        if (calls.any { (call, _) -> call.name !in RULE_MODIFIER_NAMES }) return null
        val constant = if (calls.isEmpty()) this else calls.first().second.methodExpression.qualifierExpression
        return constant?.let(PredefinedRuleCatalog::referenceOf)
    }

    /**
     * The entry of a field whose initializer refers to the predefined rule [reference] of ArchUnit: live with the
     * definition of [PredefinedRuleCatalog] for the ArchUnit release the reference resolves into, otherwise metadata-only
     * with [UnsupportedReason.PredefinedRule]. The [modifierCalls] of the initializer follow the modifiers of the
     * definition, so a written `because(...)` adds to its reason and a written `as(...)` replaces its description.
     */
    private fun discoverPredefinedRule(
        source: ArchRuleSource,
        reference: PredefinedRuleReference,
        modifierCalls: List<Pair<RawCall, PsiMethodCallExpression>>,
    ): DiscoveredArchRule {
        val writtenModifiers = modifierCalls.map { (call, sourceCall) -> ruleModifier(call, sourceCall) }
        val definition = when (val lookup = PredefinedRuleCatalog.lookup(reference)) {
            is PredefinedRuleLookup.Evaluated -> lookup.definition
            is PredefinedRuleLookup.NotEvaluated -> return DiscoveredArchRule(
                id = source.id,
                descriptor = RuleDescriptor(
                    subject = SubjectKind.NotDetermined,
                    sourcePointer = source.memberPointer,
                    scope = source.analyzeScope,
                    predicate = PredicateExpr.Leaf("unknown"),
                    condition = ConditionExpr.Leaf("unknown"),
                    reason = writtenModifiers.reasonText(),
                    supportStatus = SupportStatus.Unsupported(lookup.reason),
                    ruleModifiers = writtenModifiers,
                    predefinedRule = reference.constant,
                ),
                liveRule = null,
            )
        }
        val modifiers = definition.modifiers + writtenModifiers
        val rule = definition.liveRule(source).withModifiers(modifiers.reasonText(), modifiers.lastAs())
        val descriptor = rule.toDescriptor().copy(ruleModifiers = modifiers, predefinedRule = reference.constant)
        val failure = if (source.analyzeScope == AnalyzeScope.Unknown) {
            UnsupportedReason.UnsupportedArgument("AnalyzeClasses", 0, "unresolved or unsupported import scope")
        } else {
            modifierCalls.modifierArityFailure()
        }
        if (failure != null) {
            return DiscoveredArchRule(id = source.id, descriptor = descriptor.copy(supportStatus = SupportStatus.Unsupported(failure)), liveRule = null)
        }
        return DiscoveredArchRule(id = source.id, descriptor = descriptor, liveRule = rule)
    }

    /**
     * Reason that ends ArchUnit's final rule text. `because(r)` appends `", because " + r` to the
     * description and `as(...)` replaces the whole description, so only `because` calls after the
     * last `as(...)` contribute, joined with `", because "`. `null` when there is no such call or
     * one of them is not statically known.
     */
    private fun List<RuleModifier>.reasonText(): String? = takeLastWhile { it !is RuleModifier.As }
        .filterIsInstance<RuleModifier.Because>()
        .takeIf { becauses -> becauses.isNotEmpty() && becauses.all { it.reason != null } }
        ?.joinToString(separator = ", because ") { it.reason.orEmpty() }

    /** The last `as(...)`, whose text replaces ArchUnit's rule description, or `null` when there is none. */
    private fun List<RuleModifier>.lastAs(): RuleModifier.As? = filterIsInstance<RuleModifier.As>().lastOrNull()

    /** The first of these rule modifier calls that does not take its one argument, or `null`. */
    private fun List<Pair<RawCall, PsiMethodCallExpression>>.modifierArityFailure(): UnsupportedReason? = firstNotNullOfOrNull { (call, _) ->
        UnsupportedReason.InvalidArity(call.name, "1", call.arguments.size).takeIf { call.arguments.size != 1 }
    }

    private object RuleNormalizer {
        fun normalize(
            source: ArchRuleSource,
            chain: RuleChain,
        ): DiscoveredArchRule {
            val calls = chain.calls
            if (calls.first().name in ARCHUNIT_ENTRY_POINT_NAMES) {
                chain.foreignEntryPointCall()?.let { index ->
                    val call = calls[index]
                    return DiscoveredArchRule(
                        id = source.id,
                        descriptor = unsupportedDescriptor(
                            source,
                            chain,
                            listOf(call).validateStaticArguments() ?: UnsupportedReason.UnsupportedEntryPoint(call.name),
                        ),
                        liveRule = null,
                    )
                }
            }
            if (calls.first().name in ARCHUNIT_ENTRY_POINT_NAMES) {
                chain.modifierFailure?.let { reason ->
                    return DiscoveredArchRule(
                        id = source.id,
                        descriptor = unsupportedDescriptor(source, chain, reason),
                        liveRule = null,
                    )
                }
            }
            if (ARCHUNIT_ENTRY_POINTS_BY_NAME[calls.first().name] is ArchitectureEntryPoint) return normalizeArchitecture(source, chain)
            chain.ruleCalls.helperBackedCustomCondition()?.let { helper ->
                return DiscoveredArchRule(
                    id = source.id,
                    descriptor = unsupportedDescriptor(
                        source = source,
                        chain = chain,
                        reason = UnsupportedReason.HelperBackedCustomCondition,
                        condition = ConditionExpr.Leaf(helper.conditionMarker()),
                    ),
                    liveRule = null,
                )
            }

            return when (val decision = parseConvention(source, ChainCalls(chain.callsWithSource.drop(chain.prefixSize), chain.prefixSize))) {
                is RuleParseDecision.Matched -> liveRule(source, chain, decision.rule)
                is RuleParseDecision.Unsupported -> DiscoveredArchRule(
                    id = source.id,
                    descriptor = unsupportedDescriptor(source, chain, decision.reason),
                    liveRule = null,
                )
            }
        }

        /** A rule of an [ArchitectureEntryPoint] is live when every call of its chain is read. */
        private fun normalizeArchitecture(
            source: ArchRuleSource,
            chain: RuleChain,
        ): DiscoveredArchRule {
            val reason = when (val read = chain.layerRule) {
                is DslRead.Value -> return liveRule(source, chain, LayerConventionRule(source.id, read.value, source.memberPointer, source.analyzeScope))
                is DslRead.Rejected -> read.reason
                null -> UnsupportedReason.UnsupportedEntryPoint(chain.calls.first().name)
            }
            return DiscoveredArchRule(id = source.id, descriptor = unsupportedDescriptor(source, chain, reason), liveRule = null)
        }

        /** The live [rule] that [chain] writes, with its modifiers and its priority. */
        private fun liveRule(
            source: ArchRuleSource,
            chain: RuleChain,
            rule: LiveArchRule,
        ): DiscoveredArchRule {
            val modified = rule.withModifiers(chain.reason, chain.describedAs)
            return DiscoveredArchRule(
                id = source.id,
                descriptor = modified.toDescriptor().copy(ruleModifiers = chain.modifiers, priority = chain.priority),
                liveRule = modified,
            )
        }
    }

    /**
     * Extracted call chain split into the [calls] that decide violations and the trailing
     * [RuleModifier] run. The PSI half of [callsWithSource] is parser-only and must not be retained.
     */
    private class RuleChain(
        val callsWithSource: List<Pair<RawCall, PsiMethodCallExpression>>,
        val modifiers: List<RuleModifier>,
        /** Why the modifier calls keep a subject rule metadata-only, or `null` when they are well-formed. */
        val modifierFailure: UnsupportedReason?,
    ) {
        val calls: List<RawCall> = callsWithSource.map { it.first }

        /** The number of calls before the entry point: 1 after a `priority(...)` prefix ([entryPointPrefixSize]). */
        val prefixSize: Int = entryPointPrefixSize(calls.map { it.name })

        /** The [calls] from the entry point on, without the `priority(...)` prefix, which never changes the verdict. */
        val ruleCalls: List<RawCall> = calls.drop(prefixSize)

        /**
         * The priority that ArchUnit reports the rule with: [RulePriority.MEDIUM] without a `priority(...)` prefix, the
         * constant the prefix names, or `null` when its argument names no `Priority` constant.
         */
        val priority: RulePriority? = if (prefixSize == 0) RulePriority.MEDIUM else callsWithSource.first().second.priorityArgument()

        /**
         * The index of the call that keeps the entry point of the chain from being ArchUnit's own, or `null` when it is.
         * The first call must resolve to the static method of its name of its [DslEntryPoint.owner]; after the prefix
         * `priority(...)`, the next call must resolve to the method of its name of the `ArchRuleDefinition.Creator` that
         * the prefix returns, and is the call named when it does not, as it is without the prefix. The prefix alone
         * begins no rule.
         */
        fun foreignEntryPointCall(): Int? = when {
            !RawCallExtractor.isArchUnitEntryPoint(callsWithSource.first().second) -> 0
            ARCHUNIT_ENTRY_POINTS_BY_NAME[calls.first().name] !is PrefixEntryPoint -> null
            prefixSize == 0 -> 0
            RawCallExtractor.isArchUnitCreatorEntryPoint(callsWithSource[1].second) -> null
            else -> 1
        }

        /** The [reasonText] of the [modifiers]; a call that it leaves out still stays in [modifiers]. */
        val reason: String? = modifiers.reasonText()

        /** The [lastAs] of the [modifiers]. */
        val describedAs: RuleModifier.As? = modifiers.lastAs()

        /**
         * The layers and constraints of a chain that begins with ArchUnit's own `layeredArchitecture()` or
         * `onionArchitecture()`, or the call that cannot be read; `null` for a chain that begins with another call.
         */
        val layerRule: DslRead<LayerRule>? by lazy(LazyThreadSafetyMode.NONE) {
            (ARCHUNIT_ENTRY_POINTS_BY_NAME[calls.first().name] as? ArchitectureEntryPoint)?.chainType
                ?.takeIf { foreignEntryPointCall() == null }
                ?.let { LayerRuleParser.parse(it, callsWithSource, modifiers) }
        }
    }

    /**
     * Strips the maximal trailing run of [RULE_MODIFIER_NAMES] calls, never the root call. Whether
     * the remaining calls form a completed rule is left to the shape handlers, so a run attached to
     * an incomplete chain cannot make a rule live. A modifier name left in the remaining calls means
     * another call follows it, which keeps the rule metadata-only with the first such call as
     * [UnsupportedCallKind.MISPLACED_RULE_MODIFIER].
     */
    private fun List<Pair<RawCall, PsiMethodCallExpression>>.splitTrailingRuleModifiers(): RuleChain {
        var modifierStart = size
        while (modifierStart > 1 && this[modifierStart - 1].first.name in RULE_MODIFIER_NAMES) {
            modifierStart--
        }
        val verdictCalls = take(modifierStart)
        val modifierCalls = drop(modifierStart)
        val embeddedModifierFailure = verdictCalls.indexOfFirst { (call, _) -> call.name in RULE_MODIFIER_NAMES }
            .takeIf { it >= 0 }
            ?.let { index -> UnsupportedReason.UnsupportedCall(verdictCalls[index].first.name, index, UnsupportedCallKind.MISPLACED_RULE_MODIFIER) }
        return RuleChain(
            callsWithSource = verdictCalls,
            modifiers = modifierCalls.map { (call, sourceCall) -> ruleModifier(call, sourceCall) },
            modifierFailure = modifierCalls.modifierArityFailure() ?: embeddedModifierFailure,
        )
    }

    /**
     * Reads modifier values without executing user code. Only `because` is constant-folded; `as`
     * and `allowEmptyShould` keep literal values and record anything else, a constant included, as unknown.
     */
    private fun ruleModifier(
        call: RawCall,
        sourceCall: PsiMethodCallExpression,
    ): RuleModifier {
        val argument = sourceCall.argumentList.expressions.singleOrNull()
        val literalString = (call.arguments.singleOrNull() as? RawArgument.StringLiteral)?.takeUnless { it.fromConstant }?.value
        return when (call.name) {
            "because" -> RuleModifier.Because(literalString ?: argument?.constantString())
            "as" -> RuleModifier.As(literalString)
            else -> RuleModifier.AllowEmptyShould((argument as? PsiLiteralExpression)?.value as? Boolean)
        }
    }

    private fun PsiExpression.constantString(): String? = JavaPsiFacade.getInstance(project)
        .constantEvaluationHelper
        .computeConstantExpression(this) as? String

    /** The constant of ArchUnit's `Priority` that the only argument of this call refers to, or `null` for any other argument. */
    private fun PsiMethodCallExpression.priorityArgument(): RulePriority? {
        val argument = PsiUtil.skipParenthesizedExprDown(argumentList.expressions.singleOrNull()) as? PsiReferenceExpression ?: return null
        val constant = argument.resolve() as? PsiEnumConstant ?: return null
        if (constant.containingClass?.qualifiedName != ARCHUNIT_PRIORITY) return null
        return RulePriority.entries.firstOrNull { it.name == constant.name }
    }

    private fun LiveArchRule.withModifiers(
        reason: String?,
        describedAs: RuleModifier.As?,
    ): LiveArchRule = when (this) {
        is ClassConventionRule -> copy(reason = reason, describedAs = describedAs)
        is MemberConventionRule -> copy(reason = reason, describedAs = describedAs)
        is LayerConventionRule -> copy(reason = reason, describedAs = describedAs)
    }

    /** The helper call that is the only argument of the single `should(...)` of a rule; [this] begins at the entry point. */
    private fun List<RawCall>.helperBackedCustomCondition(): RawArgument.NestedCall? {
        if (firstOrNull()?.name !in ARCHUNIT_SUBJECT_ENTRY_POINTS) return null
        val shouldIndex = indexOfFirst { it.name == "should" }
        if (shouldIndex < 0 || count { it.name == "should" } != 1) return null
        if (drop(shouldIndex + 1).isNotEmpty()) return null
        return get(shouldIndex).arguments.singleOrNull() as? RawArgument.NestedCall
    }

    private fun RawArgument.NestedCall.conditionMarker(): String = "${methodName ?: "helper"}()"

    private fun invalidPackageIdentifierReason(
        methodName: String,
        position: Int,
        identifier: String,
    ): UnsupportedReason? = invalidPackageIdentifierDetail(identifier)?.let { UnsupportedReason.UnsupportedArgument(methodName, position, it) }

    /**
     * [chain] must already exclude the `priority(...)` prefix and the trailing rule modifier run; a matched rule carries
     * no reason until [discover] attaches it. The row of the entry point decides the path, the subject, and the polarity.
     */
    private fun parseConvention(
        source: ArchRuleSource,
        chain: ChainCalls,
    ): RuleParseDecision {
        val calls = chain.calls
        val entryPoint = ARCHUNIT_ENTRY_POINTS_BY_NAME[calls.first().name] as? SubjectEntryPoint
        return when (entryPoint?.path) {
            EntryPointPath.CLASS_RULE -> when {
                // A condition that starts with a dependency condition, or that has a code access condition, decides the
                // shape of a class rule, whatever its other calls are.
                calls.hasDependencyCondition() -> parseDependencyConvention(source, chain, entryPoint)
                calls.hasCodeAccessCondition() -> parseCodeAccessConvention(source, chain, entryPoint)
                else -> parseClassConvention(source, chain, entryPoint)
            }
            EntryPointPath.MEMBER_RULE -> parseMemberConvention(source, chain, entryPoint)
            EntryPointPath.METADATA_ONLY -> RuleParseDecision.Unsupported(calls.first().customTransformerReason())
            // The first call is no ArchUnit entry point.
            null -> RuleParseDecision.Unsupported(UnsupportedReason.UnsupportedEntryPoint(calls.first().name))
        }
    }

    /** Why `all(...)` or `no(...)` is not evaluated: its `ClassesTransformer` is project code, which decides the objects of the rule. */
    private fun RawCall.customTransformerReason(): UnsupportedReason = if (arguments.size == 1) {
        UnsupportedReason.UnsupportedArgument(name, 0, "custom ClassesTransformer")
    } else {
        UnsupportedReason.InvalidArity(name, "1", arguments.size)
    }

    /**
     * Whether the condition after the first `should()` starts with a [DEPENDENCY_CONDITION_LEAVES] row. A dependency
     * condition after another condition is left to the path of that condition, which names it as the call that blocks.
     */
    private fun List<RawCall>.hasDependencyCondition(): Boolean = dropAfterShould().firstOrNull()?.name in DEPENDENCY_CONDITION_LEAF_NAMES

    /**
     * A class rule with a dependency condition is live only as a rule of a polarity that its [DEPENDENCY_CONDITION_LEAVES]
     * row takes, whose condition is that row followed by exactly one [CLASS_PREDICATE_LEAVES] row, the target (see
     * [dependencyCondition]), and whose `that()` section, if any, is a class selector of the convention path
     * ([classPredicate]). Selector and target read their arguments alike, so a target also takes a constant array of
     * package identifiers or a `JavaModifier` constant. Any other such rule is unsupported with the first argument that
     * its calls reject, else with the first call of the selector, then of the condition, that blocks it.
     */
    private fun parseDependencyConvention(
        source: ArchRuleSource,
        chain: ChainCalls,
        entryPoint: SubjectEntryPoint,
    ): RuleParseDecision {
        val calls = chain.calls
        val factResolver = StaticClassFactResolver(source, chain.callsWithSource)
        calls.validateStaticClassArguments(factResolver)?.let { return RuleParseDecision.Unsupported(it) }
        // A dependency condition follows a should() call, so the selector is never the whole chain.
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        val predicate = calls.take(shouldIndex)
            .withIndexes()
            .classPredicate(chain, source.initializer, factResolver, entryPoint)
            .valueOr { return it.decision() }
        val condition = chain.dependencyCondition(shouldIndex, source.initializer, factResolver, entryPoint.polarity).valueOr { return it.decision() }
        return classRule(source, chain, entryPoint, predicate, condition)
    }

    /**
     * The condition of a rule of [polarity] after the `should()` at [shouldIndex], which [hasDependencyCondition] starts
     * with a [DEPENDENCY_CONDITION_LEAVES] row: that row if it takes the polarity, then its target, one
     * [CLASS_PREDICATE_LEAVES] row; or the call that blocks it. ArchUnit's `ClassesThat` of a dependency condition returns
     * the conjunction of the rule, so the target takes neither `and()` nor `or()`, and a dependency condition is never
     * joined with another condition.
     */
    private fun ChainCalls.dependencyCondition(
        shouldIndex: Int,
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        polarity: RulePolarity,
    ): DslRead<ConditionExpr> {
        val conditionCalls = calls.withIndexes().drop(shouldIndex + 1)
        val relationCall = conditionCalls.firstOrNull() ?: return blocked(shouldIndex, UnsupportedCallKind.INCOMPLETE_CHAIN)
        val relation = DEPENDENCY_CONDITIONS_BY_NAME.convertAt(this, relationCall.index, polarity, relationCall.classArgumentReader(context, factResolver))
            .valueOr { return it }
        val targetCall = conditionCalls.getOrNull(1) ?: return blocked(relationCall.index, UnsupportedCallKind.INCOMPLETE_CHAIN)
        val target = CLASS_PREDICATES_BY_NAME.convertAt(this, targetCall.index, polarity, targetCall.classArgumentReader(context, factResolver))
            .valueOr { return it }
        conditionCalls.getOrNull(2)?.let { next ->
            return if (next.call.name in DEPENDENCY_CONDITION_CONNECTIVES) {
                blocked(next.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
            } else {
                adjacent(next.index, CLASS_PREDICATE_LEAF_NAMES)
            }
        }
        return DslRead.Value(relation.condition(target))
    }

    private fun List<RawCall>.hasCodeAccessCondition(): Boolean = dropAfterShould().any { it.name in CODE_ACCESS_CONDITION_NAMES }

    /**
     * A class rule with a code access condition is live only as a negative rule whose conditions are all
     * [CODE_ACCESS_CONDITION_LEAF_NAMES] leaves (see [codeAccessCondition]) and whose `that()` section, if any, is a
     * class selector of the convention path ([classPredicate]). Any other such rule is unsupported with the first
     * argument that its calls reject, else with the first call of the selector, then of the condition, that blocks it.
     */
    private fun parseCodeAccessConvention(
        source: ArchRuleSource,
        chain: ChainCalls,
        entryPoint: SubjectEntryPoint,
    ): RuleParseDecision {
        val calls = chain.calls
        // A code access condition follows a should() call, so the selector is never the whole chain.
        val shouldIndex = calls.indexOfFirst { it.name == "should" }.coerceAtLeast(0)
        val selectorCalls = calls.take(shouldIndex)
        val factResolver = StaticClassFactResolver(source, chain.callsWithSource)
        // The selector takes the arguments of the convention path, such as a constant array of package identifiers.
        (selectorCalls.validateStaticClassArguments(factResolver) ?: calls.drop(selectorCalls.size).validateStaticArguments())
            ?.let { return RuleParseDecision.Unsupported(it) }
        val predicate = selectorCalls.withIndexes().classPredicate(chain, source.initializer, factResolver, entryPoint)
            .valueOr { return it.decision() }
        val condition = chain.codeAccessCondition(shouldIndex, source.initializer, entryPoint.polarity).valueOr { return it.decision() }
        return classRule(source, chain, entryPoint, predicate, condition)
    }

    /**
     * A class rule of either polarity: the selector before the first `should()` by [classPredicate], then the
     * condition after it by [classCondition]. Unsupported with the first argument that its calls reject, else with the
     * first call that blocks the selector or the condition, or the last call of a chain without `should()`.
     */
    private fun parseClassConvention(
        source: ArchRuleSource,
        chain: ChainCalls,
        entryPoint: SubjectEntryPoint,
    ): RuleParseDecision {
        val calls = chain.calls
        val factResolver = StaticClassFactResolver(source, chain.callsWithSource)
        calls.validateStaticClassArguments(factResolver)?.let { return RuleParseDecision.Unsupported(it) }
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        val predicate = calls.take(if (shouldIndex < 0) calls.size else shouldIndex)
            .withIndexes()
            .classPredicate(chain, source.initializer, factResolver, entryPoint)
            .valueOr { return it.decision() }
        if (shouldIndex < 0) return chain.blocked(calls.lastIndex, UnsupportedCallKind.INCOMPLETE_CHAIN).decision()
        val condition = calls.drop(shouldIndex + 1)
            .withIndexes(shouldIndex + 1)
            .classCondition(chain, shouldIndex, source.initializer, factResolver, entryPoint.polarity)
            .valueOr { return it.decision() }
        return classRule(source, chain, entryPoint, predicate, condition)
    }

    /** The class rule of [entryPoint], the first call of [chain], over the classes that [predicate] selects. */
    private fun classRule(
        source: ArchRuleSource,
        chain: ChainCalls,
        entryPoint: SubjectEntryPoint,
        predicate: PredicateExpr,
        condition: ConditionExpr,
    ): RuleParseDecision = RuleParseDecision.Matched(
        ClassConventionRule(
            id = source.id,
            predicate = predicate,
            condition = condition,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
            polarity = entryPoint.polarity,
            singleClassName = (predicate as? PredicateExpr.HaveFullyQualifiedName)?.name?.takeIf { entryPoint.argument == EntryPointArgument.CLASS },
            isSingleClassNamedByString = chain.calls.first().arguments.singleOrNull() is RawArgument.StringLiteral,
        ),
    )

    /**
     * A rule of an [EntryPointPath.MEMBER_RULE] entry point, of its member subject and polarity: the selector before the
     * first `should()` by [memberPredicate], then the condition after it by [memberCondition], with the first call that
     * blocks either as the reason, as in [parseClassConvention].
     */
    private fun parseMemberConvention(
        source: ArchRuleSource,
        chain: ChainCalls,
        entryPoint: SubjectEntryPoint,
    ): RuleParseDecision {
        val calls = chain.calls
        calls.validateStaticArguments()?.let { return RuleParseDecision.Unsupported(it) }
        // The row of an entry point of the member rule path names its member subject.
        val subject = checkNotNull(entryPoint.memberSubject)
        val polarity = entryPoint.polarity
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        val predicate = calls.take(if (shouldIndex < 0) calls.size else shouldIndex)
            .withIndexes()
            .memberPredicate(chain, source.initializer, subject, polarity)
            .valueOr { return it.decision() }
        if (shouldIndex < 0) return chain.blocked(calls.lastIndex, UnsupportedCallKind.INCOMPLETE_CHAIN).decision()
        val condition = calls.drop(shouldIndex + 1)
            .withIndexes(shouldIndex + 1)
            .memberCondition(chain, shouldIndex, source.initializer, subject)
            .valueOr { return it.decision() }
        return RuleParseDecision.Matched(
            MemberConventionRule(
                id = source.id,
                subject = subject,
                predicate = predicate,
                condition = condition,
                polarity = polarity,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
            ),
        )
    }

    private fun DslRead.Rejected.decision(): RuleParseDecision = RuleParseDecision.Unsupported(reason)

    /**
     * The calls of a rule chain from its entry point on, without the `priority(...)` prefix and the trailing rule
     * modifier run, with their PSI, to name the call that blocks evaluation. The PSI half is parser-only and must not be
     * retained; it is read only when a call has no row anywhere, to tell an ArchUnit method from an unknown one.
     */
    private class ChainCalls(
        val callsWithSource: List<Pair<RawCall, PsiMethodCallExpression>>,
        /** The number of prefix calls before [callsWithSource], which the index of a reason counts as the source does. */
        private val prefixSize: Int,
    ) {
        val calls: List<RawCall> = callsWithSource.map { it.first }

        /** The call at [index] keeps the rule metadata-only for [kind]. */
        fun blocked(
            index: Int,
            kind: UnsupportedCallKind,
        ): DslRead.Rejected = DslRead.Rejected(UnsupportedReason.UnsupportedCall(calls[index].name, prefixSize + index, kind))

        /**
         * The call at [index], where no row or grammar call of its name is taken: the parser takes the name at another
         * position, or the call is an ArchUnit method that the parser takes nowhere, or no ArchUnit method at all.
         */
        fun unplaced(index: Int): DslRead.Rejected = blocked(
            index,
            when {
                calls[index].name in EVALUATED_METHOD_NAMES -> UnsupportedCallKind.UNSUPPORTED_AT_POSITION
                RawCallExtractor.resolvesToArchUnitMethod(callsWithSource[index].second) -> UnsupportedCallKind.UNSUPPORTED_METHOD
                else -> UnsupportedCallKind.UNKNOWN_METHOD
            },
        )

        /**
         * The call at [index] that follows a leaf without a connective: a missing connective when [leafNames], the names
         * of that position, take it, otherwise a call that this position does not take.
         */
        fun adjacent(
            index: Int,
            leafNames: Set<String>,
        ): DslRead.Rejected = if (calls[index].name in leafNames) blocked(index, UnsupportedCallKind.UNSUPPORTED_COMBINATION) else unplaced(index)
    }

    /**
     * The condition of a rule of [polarity] whose conditions after the `should()` at [shouldIndex] are all
     * [CODE_ACCESS_CONDITION_LEAVES] rows that take that polarity, joined left to right by `andShould()` and
     * `orShould()`, or the call that blocks it; a class condition there is an [UnsupportedCallKind.UNSUPPORTED_COMBINATION].
     * The selector before `should()` is left to [classPredicate].
     */
    private fun ChainCalls.codeAccessCondition(
        shouldIndex: Int,
        context: PsiExpression,
        polarity: RulePolarity,
    ): DslRead<ConditionExpr> {
        val conditionCalls = calls.withIndexes().drop(shouldIndex + 1)
        if (conditionCalls.isEmpty()) return blocked(shouldIndex, UnsupportedCallKind.INCOMPLETE_CHAIN)
        var condition: ConditionExpr? = null
        var pendingOperator: IndexedRawCall? = null
        conditionCalls.forEach { indexed ->
            val call = indexed.call
            if (call.name == "andShould" || call.name == "orShould") {
                if (condition == null || pendingOperator != null) return blocked(indexed.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                pendingOperator = indexed
            } else {
                if (condition != null && pendingOperator == null) return adjacent(indexed.index, CODE_ACCESS_CONDITION_NAMES)
                // A code access condition is never joined with a class condition.
                if (call.name in CLASS_CONDITIONS_BY_NAME) return blocked(indexed.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                val leaf = CODE_ACCESS_CONDITIONS_BY_NAME.convertAt(this, indexed.index, polarity, argumentReader(call, context, classFacts = null))
                    .valueOr { return it }
                condition = when (pendingOperator?.call?.name) {
                    null -> leaf
                    "orShould" -> ConditionExpr.Or(checkNotNull(condition), leaf)
                    else -> ConditionExpr.And(checkNotNull(condition), leaf)
                }
                pendingOperator = null
            }
        }
        pendingOperator?.let { return blocked(it.index, UnsupportedCallKind.INCOMPLETE_CHAIN) }
        return DslRead.Value(checkNotNull(condition))
    }

    /**
     * The IR node of the call at [index] by the row of its name in this table of a class position, or why the call
     * blocks the rule: no row of its name here, a row that a rule of [polarity] does not take, or an argument that
     * [reader] rejects.
     */
    private fun <T> Map<String, DslLeaf<*, T>>.convertAt(
        chain: ChainCalls,
        index: Int,
        polarity: RulePolarity,
        reader: DslArgumentReader,
    ): DslRead<T> {
        val row = get(chain.calls[index].name) ?: return chain.unplaced(index)
        if (polarity !in row.polarities) return chain.blocked(index, UnsupportedCallKind.UNSUPPORTED_POLARITY)
        return row.convert(reader)
    }

    /**
     * The IR node of the call at [index] by the row of its name in this table of a member position, or why the call
     * blocks a rule of [subject], of either polarity: no row of its name here, a row that does not list [subject], or an
     * argument that [reader] rejects.
     */
    private fun <T> Map<String, DslLeaf<*, T>>.convertAt(
        chain: ChainCalls,
        index: Int,
        subject: MemberSubjectKind,
        reader: DslArgumentReader,
    ): DslRead<T> {
        val row = get(chain.calls[index].name) ?: return chain.unplaced(index)
        if (subject !in row.subjects) return chain.blocked(index, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT)
        return row.convert(subject, reader)
    }

    /** The static fact resolver of a class rule and the index of the call in its chain. */
    private class ClassFacts(
        val resolver: StaticClassFactResolver,
        val callIndex: Int,
    )

    /**
     * Reads the arguments of [call] without running code, and names the argument it rejects. Without [classFacts], as
     * in a member rule, a constant `String[]` of package identifiers and a `JavaModifier` constant are never read.
     */
    private fun argumentReader(
        call: RawCall,
        context: PsiExpression,
        classFacts: ClassFacts?,
    ): DslArgumentReader = object : DslArgumentReader {
        override fun text(): DslRead<String> = call.stringArgs.singleOrNull()?.let { DslRead.Value(it) } ?: rejected()

        override fun regex(): DslRead<String> = when (val text = text()) {
            is DslRead.Rejected -> text
            is DslRead.Value -> if (isValidRegex(text.value)) text else rejected(call.invalidClassNameRegexReason())
        }

        override fun typeName(lookup: TypeLookup): DslRead<String> {
            val type = when (lookup) {
                TypeLookup.QUALIFIED_NAME -> call.staticQualifiedType()
                TypeLookup.RESOLVED_CLASS, TypeLookup.RESOLVED_INTERFACE -> call.staticallyResolvableType(context)
            } ?: return DslRead.Rejected(UnsupportedReason.UnresolvedSymbol(call.name, call.typeArgumentSymbol()))
            if (lookup == TypeLookup.RESOLVED_INTERFACE) call.nonInterfaceTypeReason(type, context)?.let { return DslRead.Rejected(it) }
            return DslRead.Value(type)
        }

        override fun packageIdentifiers(single: Boolean): DslRead<List<String>> {
            if (single || classFacts == null || call.arguments.all { it is RawArgument.StringLiteral }) {
                call.arguments.filterIsInstance<RawArgument.StringLiteral>()
                    .firstNotNullOfOrNull { invalidPackageIdentifierReason(call.name, it.position, it.value) }
                    ?.let { return DslRead.Rejected(it) }
                return call.stringArgs.takeIf { it.isNotEmpty() }?.let { DslRead.Value(it) } ?: rejected()
            }
            return when (val resolved = classFacts.resolver.packagePatterns(classFacts.callIndex)) {
                is StaticArgumentResult.Resolved -> resolved.value.firstNotNullOfOrNull { invalidPackageIdentifierReason(call.name, 0, it) }
                    ?.let { DslRead.Rejected(it) }
                    ?: DslRead.Value(resolved.value)
                is StaticArgumentResult.Unresolved -> DslRead.Rejected(UnsupportedReason.UnresolvedSymbol(call.name, resolved.symbol))
                is StaticArgumentResult.Unsupported -> DslRead.Rejected(UnsupportedReason.UnsupportedArgument(call.name, 0, resolved.detail))
            }
        }

        override fun javaModifier(): DslRead<ClassModifier> {
            val facts = classFacts ?: return rejected()
            return when (val resolved = facts.resolver.modifier(facts.callIndex)) {
                is StaticArgumentResult.Resolved -> DslRead.Value(resolved.value)
                is StaticArgumentResult.Unresolved -> DslRead.Rejected(UnsupportedReason.UnresolvedSymbol(call.name, resolved.symbol))
                is StaticArgumentResult.Unsupported -> DslRead.Rejected(UnsupportedReason.UnsupportedArgument(call.name, 0, resolved.detail))
            }
        }

        override fun ownerAndName(): DslRead<CodeAccessTarget> {
            val owner = codeAccessOwner() ?: return rejected()
            val name = (call.arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return rejected()
            return DslRead.Value(CodeAccessTarget(owner, name, emptyList()))
        }

        override fun methodTarget(): DslRead<CodeAccessTarget> {
            val owner = codeAccessOwner() ?: return rejected()
            val name = (call.arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return rejected()
            val parameterTypes = call.arguments.drop(2).resolvedParameterTypeQualifiedNames() ?: return rejected()
            return DslRead.Value(CodeAccessTarget(owner, name, parameterTypes))
        }

        override fun constructorTarget(): DslRead<CodeAccessTarget> {
            val owner = codeAccessOwner() ?: return rejected()
            val parameterTypes = call.arguments.drop(1).resolvedParameterTypeQualifiedNames() ?: return rejected()
            return DslRead.Value(CodeAccessTarget(owner, "<init>", parameterTypes))
        }

        override fun parameterTypes(): DslRead<List<String>> = call.arguments.resolvedParameterTypeQualifiedNames()?.let { DslRead.Value(it) } ?: rejected()

        private fun codeAccessOwner(): String? = (call.arguments.firstOrNull() as? RawArgument.ClassLiteral)?.resolvedOwnerQualifiedName()

        /**
         * [reason], or the reason of the argument expectation of [call], which already rejects every argument that no
         * reader function names itself.
         */
        private fun rejected(reason: UnsupportedReason? = null): DslRead.Rejected = DslRead.Rejected(
            reason ?: ARGUMENT_EXPECTATIONS[call.name]?.validate(call) ?: UnsupportedReason.UnsupportedArgument(call.name, 0, "value not statically known"),
        )
    }

    private fun List<RawArgument>.resolvedParameterTypeQualifiedNames(): List<String>? = map { argument ->
        (argument as? RawArgument.ClassLiteral)?.resolvedQualifiedName ?: return null
    }

    private fun RawArgument.ClassLiteral.resolvedOwnerQualifiedName(): String? = resolvedQualifiedName?.takeUnless { name ->
        name.endsWith("[]") || name in PRIMITIVE_TYPE_NAMES
    }

    /**
     * Returns the reasons that the parser derives from [call] alone: its argument expectation, a trailing modifier
     * arity, invalid package identifier literals, and unresolved class literals. Reasons that need other calls of the
     * chain or resolved constants are not included.
     */
    internal fun callOwnReasons(call: RawCall): Set<UnsupportedReason> = buildSet {
        ARGUMENT_EXPECTATIONS[call.name]?.validate(call)?.let(::add)
        if (call.name in RULE_MODIFIER_NAMES && call.arguments.size != 1) {
            add(UnsupportedReason.InvalidArity(call.name, "1", call.arguments.size))
        }
        if (call.name in PACKAGE_IDENTIFIER_METHOD_NAMES) {
            call.arguments.filterIsInstance<RawArgument.StringLiteral>().forEach { argument ->
                invalidPackageIdentifierReason(call.name, argument.position, argument.value)?.let(::add)
            }
        }
        call.invalidClassNameRegexReason()?.let(::add)
        call.arguments.filterIsInstance<RawArgument.ClassLiteral>()
            .filter { it.resolvedQualifiedName == null }
            .forEach { add(UnsupportedReason.UnresolvedSymbol(call.name, it.canonicalName)) }
    }

    private fun List<RawCall>.validateStaticArguments(): UnsupportedReason? {
        for (call in this) {
            val expectation = ARGUMENT_EXPECTATIONS[call.name] ?: continue
            expectation.validate(call)?.let { return it }
        }
        return null
    }

    private val CLASS_PREDICATES_BY_NAME: Map<String, DslLeaf<*, PredicateExpr>> = CLASS_PREDICATE_LEAVES.associateBy { it.name }

    private val CLASS_CONDITIONS_BY_NAME: Map<String, DslLeaf<*, ConditionExpr>> = CLASS_CONDITION_LEAVES.associateBy { it.name }

    private val CODE_ACCESS_CONDITIONS_BY_NAME: Map<String, DslLeaf<*, ConditionExpr>> = CODE_ACCESS_CONDITION_LEAVES.associateBy { it.name }

    private val DEPENDENCY_CONDITIONS_BY_NAME: Map<String, DslLeaf<*, DependencyRelation>> = DEPENDENCY_CONDITION_LEAVES.associateBy { it.name }

    private val MEMBER_DECLARING_CLASS_PREDICATES_BY_NAME: Map<String, DslLeaf<*, PredicateExpr>> =
        MEMBER_DECLARING_CLASS_PREDICATE_LEAVES.associateBy { it.name }

    private val MEMBER_PREDICATES_BY_NAME: Map<String, DslLeaf<*, MemberPredicateExpr>> = MEMBER_PREDICATE_LEAVES.associateBy { it.name }

    private val MEMBER_CONDITIONS_BY_NAME: Map<String, DslLeaf<*, MemberConditionExpr>> = MEMBER_CONDITION_LEAVES.associateBy { it.name }

    /** The names of the rows of every [DSL_LEAF_TABLES] table whose arguments have one of [checks]. */
    private fun namesChecking(vararg checks: DslArgumentCheck): Set<String> = DSL_LEAF_TABLES.flatten()
        .filter { it.arguments.check in checks }
        .mapTo(LinkedHashSet()) { it.name }

    /** Methods whose String arguments are ArchUnit package identifiers. */
    private val PACKAGE_IDENTIFIER_METHOD_NAMES = namesChecking(DslArgumentCheck.PACKAGE_IDENTIFIER, DslArgumentCheck.PACKAGE_IDENTIFIERS)

    /** Package-list methods that a class rule also accepts with one same-class constant `String[]`. */
    private val PACKAGE_LIST_METHOD_NAMES = namesChecking(DslArgumentCheck.PACKAGE_IDENTIFIERS)

    /** Methods whose `JavaModifier` argument only the static fact resolver of a class rule reads. */
    private val JAVA_MODIFIER_METHOD_NAMES = namesChecking(DslArgumentCheck.JAVA_MODIFIER)

    /** Class name methods whose pattern ArchUnit compiles when the rule is created. */
    private val CLASS_NAME_PATTERN_METHOD_NAMES = namesChecking(DslArgumentCheck.REGEX)

    internal fun visibilityPredicateName(
        visibility: ClassVisibility,
        expected: Boolean,
    ): String = classVisibilityPredicateName(visibility, expected)

    internal fun visibilityConditionName(
        visibility: ClassVisibility,
        required: Boolean,
    ): String = classVisibilityConditionName(visibility, required)

    internal fun positionPredicateName(
        position: ClassPosition,
        expected: Boolean,
    ): String = classPositionPredicateName(position, expected)

    internal fun positionConditionName(
        position: ClassPosition,
        required: Boolean,
    ): String = classPositionConditionName(position, required)

    /** Names of the [CLASS_PREDICATE_LEAVES] rows: class predicates after `classes().that()`. */
    internal val CLASS_PREDICATE_LEAF_NAMES: Set<String> = CLASS_PREDICATES_BY_NAME.keys

    /** Names of the [CLASS_CONDITION_LEAVES] rows: class conditions of the class convention path. */
    internal val CLASS_CONDITION_LEAF_NAMES: Set<String> = CLASS_CONDITIONS_BY_NAME.keys

    /** Names of the [CODE_ACCESS_CONDITION_LEAVES] rows; a class rule never mixes them with other conditions. */
    internal val CODE_ACCESS_CONDITION_LEAF_NAMES: Set<String> = CODE_ACCESS_CONDITIONS_BY_NAME.keys

    /**
     * Names of the [DEPENDENCY_CONDITION_LEAVES] rows: class conditions that select the target classes of a
     * [ConditionExpr.Dependency] leaf with the next call; a class rule never mixes them with other conditions.
     */
    internal val DEPENDENCY_CONDITION_LEAF_NAMES: Set<String> = DEPENDENCY_CONDITIONS_BY_NAME.keys

    /** Names of the [MEMBER_PREDICATE_LEAVES] rows: member predicates after `that()` of a member rule. */
    internal val MEMBER_PREDICATE_LEAF_NAMES: Set<String> = MEMBER_PREDICATES_BY_NAME.keys

    /** Names of the [MEMBER_DECLARING_CLASS_PREDICATE_LEAVES] rows: class predicates after `areDeclaredInClassesThat()`. */
    internal val MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES: Set<String> = MEMBER_DECLARING_CLASS_PREDICATES_BY_NAME.keys

    /** Names of the [MEMBER_CONDITION_LEAVES] rows: member conditions after `should()` of a member rule. */
    internal val MEMBER_CONDITION_LEAF_NAMES: Set<String> = MEMBER_CONDITIONS_BY_NAME.keys

    /**
     * The argument check of every name the parser validates: the entry points of a subject on the evaluated paths, the
     * grammar calls, then the check of every row. Checks run by name over the whole chain, so rows of one name at different
     * positions, such as `beAnnotatedWith`, share theirs. The entry points of `Architectures` have none: a call of that name
     * with an argument is a project method, whose own arguments are no reason.
     */
    private val ARGUMENT_EXPECTATIONS: Map<String, ArgumentExpectation> = buildMap {
        ARCHUNIT_ENTRY_POINTS.filterIsInstance<SubjectEntryPoint>().forEach { row -> row.argument.expectation()?.let { put(row.name, it) } }
        listOf("that", "should", "andShould", "orShould", "and", "or", "areDeclaredInClassesThat").forEach { put(it, ArgumentExpectation.None) }
        DSL_LEAF_TABLES.flatten().forEach { row -> row.arguments.check.expectation()?.let { put(row.name, it) } }
    }

    /** The expectation of an entry point; `null` for an argument that never makes a rule live, or that never blocks one. */
    private fun EntryPointArgument.expectation(): ArgumentExpectation? = when (this) {
        EntryPointArgument.NONE -> ArgumentExpectation.None
        EntryPointArgument.CLASS -> ArgumentExpectation.Annotation
        EntryPointArgument.CLASSES_TRANSFORMER, EntryPointArgument.PRIORITY -> null
    }

    /**
     * The expectation that [validateStaticArguments] checks for [this]; `null` for a `JavaModifier` constant, which
     * [validateStaticClassArguments] checks through the static fact resolver of a class rule instead.
     */
    private fun DslArgumentCheck.expectation(): ArgumentExpectation? = when (this) {
        DslArgumentCheck.NONE -> ArgumentExpectation.None
        DslArgumentCheck.TEXT, DslArgumentCheck.REGEX, DslArgumentCheck.PACKAGE_IDENTIFIER -> ArgumentExpectation.Strings(exact = 1)
        DslArgumentCheck.PACKAGE_IDENTIFIERS -> ArgumentExpectation.Strings(minimum = 1)
        DslArgumentCheck.TYPE_NAME -> ArgumentExpectation.Annotation
        DslArgumentCheck.JAVA_MODIFIER -> null
        DslArgumentCheck.OWNER_AND_NAME -> ArgumentExpectation.ExactOwnerAndName
        DslArgumentCheck.METHOD_TARGET -> ArgumentExpectation.ExactMethodTarget
        DslArgumentCheck.CONSTRUCTOR_TARGET -> ArgumentExpectation.ExactConstructorTarget
        DslArgumentCheck.PARAMETER_TYPES -> ArgumentExpectation.ParameterTypes
    }

    internal val ARGUMENT_EXPECTATION_NAMES: Set<String> get() = ARGUMENT_EXPECTATIONS.keys

    /**
     * Every method name that the parser takes at some position: the entry points, the grammar calls, the rows of every
     * table, and the rule modifiers. A call of another name blocks a rule wherever it is.
     */
    private val EVALUATED_METHOD_NAMES: Set<String> = ARCHUNIT_ENTRY_POINT_NAMES + ARGUMENT_EXPECTATIONS.keys + RULE_MODIFIER_NAMES

    /** DSL methods whose argument names a type, which the parser may look up as a qualified class name. */
    internal val TYPE_NAME_ARGUMENT_NAMES: Set<String> = ARGUMENT_EXPECTATIONS.filterValues { it == ArgumentExpectation.Annotation }.keys

    private sealed interface ArgumentExpectation {
        fun validate(call: RawCall): UnsupportedReason?

        data object None : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? = if (call.arguments.isEmpty()) {
                null
            } else {
                UnsupportedReason.InvalidArity(call.name, "0", call.arguments.size)
            }
        }

        data class Strings(
            val exact: Int? = null,
            val minimum: Int? = null,
        ) : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? {
                val expected = exact?.toString() ?: "at least $minimum"
                if (exact != null && call.arguments.size != exact) {
                    return UnsupportedReason.InvalidArity(call.name, expected, call.arguments.size)
                }
                if (minimum != null && call.arguments.size < minimum) {
                    return UnsupportedReason.InvalidArity(call.name, expected, call.arguments.size)
                }
                val unsupported = call.arguments.firstOrNull { it !is RawArgument.StringLiteral }
                return unsupported?.let { UnsupportedReason.UnsupportedArgument(call.name, it.position, it.kindName()) }
            }
        }

        data object Annotation : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? {
                if (call.arguments.size != 1) {
                    return UnsupportedReason.InvalidArity(call.name, "1", call.arguments.size)
                }
                val unsupported = call.arguments.firstOrNull {
                    it !is RawArgument.StringLiteral && it !is RawArgument.ClassLiteral
                }
                unsupported?.let { return UnsupportedReason.UnsupportedArgument(call.name, it.position, it.kindName()) }
                return call.arguments
                    .filterIsInstance<RawArgument.ClassLiteral>()
                    .firstOrNull { it.resolvedQualifiedName == null }
                    ?.let { UnsupportedReason.UnresolvedSymbol(call.name, it.canonicalName) }
            }
        }

        data object ExactOwnerAndName : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? {
                if (call.arguments.size != 2) {
                    return UnsupportedReason.InvalidArity(call.name, "2", call.arguments.size)
                }
                validateOwner(call)?.let { return it }
                val name = call.arguments[1]
                if (name !is RawArgument.StringLiteral) {
                    return UnsupportedReason.UnsupportedArgument(call.name, name.position, name.kindName())
                }
                return null
            }
        }

        data object ExactMethodTarget : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? {
                if (call.arguments.size < 2) {
                    return UnsupportedReason.InvalidArity(call.name, "at least 2", call.arguments.size)
                }
                validateOwner(call)?.let { return it }
                val name = call.arguments[1]
                if (name !is RawArgument.StringLiteral) {
                    return UnsupportedReason.UnsupportedArgument(call.name, name.position, name.kindName())
                }
                return validateParameterTypes(call, call.arguments.drop(2))
            }
        }

        data object ExactConstructorTarget : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? {
                if (call.arguments.isEmpty()) {
                    return UnsupportedReason.InvalidArity(call.name, "at least 1", 0)
                }
                validateOwner(call)?.let { return it }
                return validateParameterTypes(call, call.arguments.drop(1))
            }
        }

        /** One class literal per parameter, each of which resolves; the String overload of ArchUnit is not read. */
        data object ParameterTypes : ArgumentExpectation {
            override fun validate(call: RawCall): UnsupportedReason? = validateParameterTypes(call, call.arguments)
        }

        companion object {
            private fun validateOwner(call: RawCall): UnsupportedReason? {
                val owner = call.arguments[0]
                if (owner !is RawArgument.ClassLiteral) {
                    return UnsupportedReason.UnsupportedArgument(call.name, owner.position, owner.kindName())
                }
                val resolvedOwner = owner.resolvedQualifiedName
                if (resolvedOwner == null) {
                    return UnsupportedReason.UnresolvedSymbol(call.name, owner.canonicalName)
                }
                if (resolvedOwner.endsWith("[]") || resolvedOwner in PRIMITIVE_TYPE_NAMES) {
                    return UnsupportedReason.UnsupportedArgument(call.name, owner.position, "non-class owner")
                }
                return null
            }

            private fun validateParameterTypes(
                call: RawCall,
                parameters: List<RawArgument>,
            ): UnsupportedReason? {
                val unsupported = parameters.firstOrNull { it !is RawArgument.ClassLiteral }
                if (unsupported != null) {
                    return UnsupportedReason.UnsupportedArgument(call.name, unsupported.position, unsupported.kindName())
                }
                return parameters
                    .filterIsInstance<RawArgument.ClassLiteral>()
                    .firstOrNull { it.resolvedQualifiedName == null }
                    ?.let { UnsupportedReason.UnresolvedSymbol(call.name, it.canonicalName) }
            }
        }
    }

    private fun List<RawCall>.validateStaticClassArguments(
        factResolver: StaticClassFactResolver,
    ): UnsupportedReason? {
        forEachIndexed { index, call ->
            val reason = when (call.name) {
                in PACKAGE_LIST_METHOD_NAMES -> {
                    if (call.arguments.all { it is RawArgument.StringLiteral }) {
                        ArgumentExpectation.Strings(minimum = 1).validate(call)
                    } else {
                        when (val resolved = factResolver.packagePatterns(index)) {
                            is StaticArgumentResult.Resolved ->
                                resolved.value.firstNotNullOfOrNull { invalidPackageIdentifierReason(call.name, 0, it) }
                            is StaticArgumentResult.Unresolved -> UnsupportedReason.UnresolvedSymbol(call.name, resolved.symbol)
                            is StaticArgumentResult.Unsupported -> UnsupportedReason.UnsupportedArgument(
                                call.name,
                                0,
                                resolved.detail,
                            )
                        }
                    }
                }
                in JAVA_MODIFIER_METHOD_NAMES -> {
                    if (call.arguments.size != 1) {
                        UnsupportedReason.InvalidArity(call.name, "1", call.arguments.size)
                    } else {
                        when (val resolved = factResolver.modifier(index)) {
                            is StaticArgumentResult.Resolved -> null
                            is StaticArgumentResult.Unresolved -> UnsupportedReason.UnresolvedSymbol(call.name, resolved.symbol)
                            is StaticArgumentResult.Unsupported -> UnsupportedReason.UnsupportedArgument(
                                call.name,
                                0,
                                resolved.detail,
                            )
                        }
                    }
                }
                else -> listOf(call).validateStaticArguments()
            }
            if (reason != null) return reason
        }
        return null
    }

    private data class IndexedRawCall(
        val index: Int,
        val call: RawCall,
    )

    private fun List<RawCall>.withIndexes(startIndex: Int = 0): List<IndexedRawCall> = mapIndexed { offset, call ->
        IndexedRawCall(startIndex + offset, call)
    }

    private fun <T> StaticArgumentResult<T>.resolvedOrNull(): T? = (this as? StaticArgumentResult.Resolved)?.value

    /**
     * The selector of a class rule of [entryPoint]: the entry point alone, or `that()` and [CLASS_PREDICATE_LEAVES] rows
     * that take its polarity, joined left to right by `and()` and `or()`; otherwise the call that blocks it. An entry
     * point that names a class, `theClass(...)` or `noClass(...)`, selects the class of that binary name, and ArchUnit's
     * `GivenClass` continues with `should()` only.
     */
    private fun List<IndexedRawCall>.classPredicate(
        chain: ChainCalls,
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        entryPoint: SubjectEntryPoint,
    ): DslRead<PredicateExpr> {
        val remaining = drop(1)
        if (entryPoint.argument == EntryPointArgument.CLASS) {
            remaining.firstOrNull()?.let { return chain.unplaced(it.index) }
            return first().classArgumentReader(context, factResolver).typeName(TypeLookup.RESOLVED_CLASS)
                .map { PredicateExpr.HaveFullyQualifiedName(it, expected = true) }
        }
        if (remaining.isEmpty()) return DslRead.Value(PredicateExpr.All)
        val that = remaining.first()
        if (that.call.name != "that") return chain.unplaced(that.index)
        val predicateCalls = remaining.drop(1).takeIf { it.isNotEmpty() } ?: return chain.blocked(that.index, UnsupportedCallKind.INCOMPLETE_CHAIN)

        var expression: PredicateExpr? = null
        var pendingOperator: IndexedRawCall? = null
        predicateCalls.forEach { call ->
            if (call.call.name == "and" || call.call.name == "or") {
                if (expression == null || pendingOperator != null) return chain.blocked(call.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                pendingOperator = call
            } else {
                if (expression != null && pendingOperator == null) return chain.adjacent(call.index, CLASS_PREDICATE_LEAF_NAMES)
                val leaf = CLASS_PREDICATES_BY_NAME.convertAt(chain, call.index, entryPoint.polarity, call.classArgumentReader(context, factResolver))
                    .valueOr { return it }
                expression = expression.appendPredicate(leaf, pendingOperator?.call?.name)
                pendingOperator = null
            }
        }
        pendingOperator?.let { return chain.blocked(it.index, UnsupportedCallKind.INCOMPLETE_CHAIN) }
        return DslRead.Value(checkNotNull(expression))
    }

    private fun IndexedRawCall.classArgumentReader(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
    ): DslArgumentReader = argumentReader(call, context, ClassFacts(factResolver, index))

    /**
     * The condition of a class rule after the `should()` at [shouldIndex]: [CLASS_CONDITION_LEAVES] rows that take
     * [polarity], joined left to right by `andShould()` and `orShould()` as ArchUnit joins them, or the call that blocks
     * it. A negative rule forbids the whole joined condition.
     */
    private fun List<IndexedRawCall>.classCondition(
        chain: ChainCalls,
        shouldIndex: Int,
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        polarity: RulePolarity,
    ): DslRead<ConditionExpr> {
        if (isEmpty()) return chain.blocked(shouldIndex, UnsupportedCallKind.INCOMPLETE_CHAIN)
        var expression: ConditionExpr? = null
        var pendingOperator: IndexedRawCall? = null
        forEach { call ->
            if (call.call.name == "andShould" || call.call.name == "orShould") {
                if (expression == null || pendingOperator != null) return chain.blocked(call.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                pendingOperator = call
            } else {
                if (expression != null && pendingOperator == null) return chain.adjacent(call.index, CLASS_CONDITION_LEAF_NAMES)
                val leaf = CLASS_CONDITIONS_BY_NAME.convertAt(chain, call.index, polarity, call.classArgumentReader(context, factResolver))
                    .valueOr { return it }
                expression = expression?.let {
                    if (pendingOperator?.call?.name == "orShould") ConditionExpr.Or(it, leaf) else ConditionExpr.And(it, leaf)
                } ?: leaf
                pendingOperator = null
            }
        }
        pendingOperator?.let { return chain.blocked(it.index, UnsupportedCallKind.INCOMPLETE_CHAIN) }
        return DslRead.Value(checkNotNull(expression))
    }

    /**
     * The selector of a member rule of [subject]: the entry point alone, or `that()` and [MEMBER_PREDICATE_LEAVES] rows
     * that such a rule takes, and `areDeclaredInClassesThat()` with one [MEMBER_DECLARING_CLASS_PREDICATE_LEAVES] row that
     * a rule of [polarity] takes, in any order and number, joined left to right by `and()` and `or()` as ArchUnit joins
     * them; otherwise the call that blocks it.
     */
    private fun List<IndexedRawCall>.memberPredicate(
        chain: ChainCalls,
        context: PsiExpression,
        subject: MemberSubjectKind,
        polarity: RulePolarity,
    ): DslRead<MemberPredicateExpr> {
        if (size == 1) return DslRead.Value(MemberPredicateExpr.All)
        val that = this[1]
        if (that.call.name != "that") return chain.unplaced(that.index)
        val predicateCalls = drop(2)
        if (predicateCalls.isEmpty()) return chain.blocked(that.index, UnsupportedCallKind.INCOMPLETE_CHAIN)

        var expression: MemberPredicateExpr? = null
        var pendingOperator: IndexedRawCall? = null
        var position = 0
        while (position < predicateCalls.size) {
            val call = predicateCalls[position]
            if (call.call.name == "and" || call.call.name == "or") {
                if (expression == null || pendingOperator != null) return chain.blocked(call.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                pendingOperator = call
                position += 1
                continue
            }
            if (expression != null && pendingOperator == null) return chain.adjacent(call.index, MEMBER_PREDICATE_LEAF_NAMES + "areDeclaredInClassesThat")
            val leaf: MemberPredicateExpr
            if (call.call.name == "areDeclaredInClassesThat") {
                // ArchUnit's ClassesThat takes exactly one class predicate, then returns to the member predicates.
                val classCall = predicateCalls.getOrNull(position + 1) ?: return chain.blocked(call.index, UnsupportedCallKind.INCOMPLETE_CHAIN)
                val classFact = MEMBER_DECLARING_CLASS_PREDICATES_BY_NAME
                    .convertAt(chain, classCall.index, polarity, argumentReader(classCall.call, context, classFacts = null))
                    .valueOr { return it }
                leaf = MemberPredicateExpr.DeclaredInClasses(classFact)
                position += 1
            } else {
                leaf = MEMBER_PREDICATES_BY_NAME.convertAt(chain, call.index, subject, argumentReader(call.call, context, classFacts = null))
                    .valueOr { return it }
            }
            expression = expression.appendMemberPredicate(leaf, pendingOperator?.call?.name)
            pendingOperator = null
            position += 1
        }
        pendingOperator?.let { return chain.blocked(it.index, UnsupportedCallKind.INCOMPLETE_CHAIN) }
        return DslRead.Value(checkNotNull(expression))
    }

    private fun MemberPredicateExpr?.appendMemberPredicate(
        next: MemberPredicateExpr,
        operator: String?,
    ): MemberPredicateExpr = when {
        this == null -> next
        operator == "or" -> MemberPredicateExpr.Or(this, next)
        else -> MemberPredicateExpr.And(this, next)
    }

    /**
     * The condition of a member rule of [subject], of either polarity, after the `should()` at [shouldIndex]:
     * [MEMBER_CONDITION_LEAVES] rows that such a rule takes, joined left to right by `andShould()` and `orShould()` as
     * ArchUnit joins them; or the call that blocks it. A negative rule forbids the whole joined condition.
     */
    private fun List<IndexedRawCall>.memberCondition(
        chain: ChainCalls,
        shouldIndex: Int,
        context: PsiExpression,
        subject: MemberSubjectKind,
    ): DslRead<MemberConditionExpr> {
        if (isEmpty()) return chain.blocked(shouldIndex, UnsupportedCallKind.INCOMPLETE_CHAIN)
        var expression: MemberConditionExpr? = null
        var pendingOperator: IndexedRawCall? = null
        forEach { call ->
            if (call.call.name == "andShould" || call.call.name == "orShould") {
                if (expression == null || pendingOperator != null) return chain.blocked(call.index, UnsupportedCallKind.UNSUPPORTED_COMBINATION)
                pendingOperator = call
            } else {
                if (expression != null && pendingOperator == null) return chain.adjacent(call.index, MEMBER_CONDITION_LEAF_NAMES)
                val leaf = MEMBER_CONDITIONS_BY_NAME.convertAt(chain, call.index, subject, argumentReader(call.call, context, classFacts = null))
                    .valueOr { return it }
                expression = expression?.let {
                    if (pendingOperator?.call?.name == "orShould") MemberConditionExpr.Or(it, leaf) else MemberConditionExpr.And(it, leaf)
                } ?: leaf
                pendingOperator = null
            }
        }
        pendingOperator?.let { return chain.blocked(it.index, UnsupportedCallKind.INCOMPLETE_CHAIN) }
        return DslRead.Value(checkNotNull(expression))
    }

    private fun isValidRegex(pattern: String): Boolean = runCatching { Regex(pattern) }.isSuccess

    /** ArchUnit compiles the pattern of a class name leaf when the rule is created, so an invalid one fails the rule. */
    private fun RawCall.invalidClassNameRegexReason(): UnsupportedReason? {
        if (name !in CLASS_NAME_PATTERN_METHOD_NAMES) return null
        val pattern = arguments.singleOrNull() as? RawArgument.StringLiteral ?: return null
        val error = runCatching { Regex(pattern.value) }.exceptionOrNull() as? PatternSyntaxException ?: return null
        return UnsupportedReason.UnsupportedArgument(name, 0, "invalid regular expression: ${error.description}")
    }

    private fun RawCall.staticQualifiedType(): String? = stringArgs.singleOrNull()?.takeIf { it.contains('.') }
        ?: (arguments.singleOrNull() as? RawArgument.ClassLiteral)?.resolvedQualifiedName

    /**
     * ArchUnit's `implement(Class)` throws when the rule is created if the class is not an interface. A String names a
     * type that is never implemented instead, so only a class literal of [binaryName] is rejected.
     */
    private fun RawCall.nonInterfaceTypeReason(
        binaryName: String,
        context: PsiExpression,
    ): UnsupportedReason? {
        if (arguments.singleOrNull() !is RawArgument.ClassLiteral) return null
        val target = findClassByBinaryName(context.project, binaryName, context.resolveScope) ?: return null
        return if (target.isInterface) null else UnsupportedReason.UnsupportedArgument(name, 0, "$binaryName is not an interface")
    }

    private fun RawCall.staticallyResolvableType(context: PsiExpression): String? {
        val binaryName = staticQualifiedType() ?: return null
        return findClassByBinaryName(context.project, binaryName, context.resolveScope)?.jvmBinaryName
    }

    /** The type argument of [this] as written, for an [UnsupportedReason.UnresolvedSymbol]. */
    private fun RawCall.typeArgumentSymbol(): String = when (val argument = arguments.singleOrNull()) {
        null -> ""
        is RawArgument.StringLiteral -> argument.value
        is RawArgument.ClassLiteral -> argument.canonicalName
        is RawArgument.Reference -> argument.text
        is RawArgument.NestedCall -> argument.methodName ?: "helper"
        is RawArgument.Lambda -> "lambda"
        is RawArgument.CustomExpression -> argument.text
    }

    /**
     * The rule call chain of a declaration that is not evaluated still shows its subject, predicate, and condition, and an
     * initializer that refers to a predefined rule of ArchUnit names it; a method, an `ArchTests` inclusion, or any other
     * initializer without a call chain shows only the reason.
     */
    private fun discoverUnsupportedDeclaration(source: UnsupportedArchTestSource): DiscoveredArchRule {
        val reason = UnsupportedReason.UnsupportedDeclaration(source.shape)
        val initializer = source.initializer
            ?.takeIf {
                source.shape != UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION &&
                    source.shape != UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION
            }
        val callsWithSource = initializer?.let(RawCallExtractor::callsWithSource).orEmpty()
        val predefinedRule = initializer?.predefinedRule(callsWithSource)
        val descriptor = if (initializer != null && callsWithSource.isNotEmpty() && predefinedRule == null) {
            unsupportedDescriptor(source, initializer, callsWithSource.splitTrailingRuleModifiers(), reason)
        } else {
            val modifiers = callsWithSource.map { (call, sourceCall) -> ruleModifier(call, sourceCall) }
            RuleDescriptor(
                subject = SubjectKind.NotDetermined,
                sourcePointer = source.memberPointer,
                scope = source.analyzeScope,
                predicate = PredicateExpr.Leaf("unknown"),
                condition = ConditionExpr.Leaf("unknown"),
                reason = modifiers.reasonText(),
                supportStatus = SupportStatus.Unsupported(reason),
                ruleModifiers = modifiers,
                predefinedRule = predefinedRule?.constant,
            )
        }
        return DiscoveredArchRule(id = source.id, descriptor = descriptor, liveRule = null)
    }

    private fun unsupportedDescriptor(
        source: ArchRuleSource,
        chain: RuleChain,
        reason: UnsupportedReason,
        condition: ConditionExpr = ConditionExpr.Leaf(
            chain.ruleCalls.dropAfterShould().joinToString(".") { it.name }.ifBlank { "unknown" },
        ),
    ): RuleDescriptor = unsupportedDescriptor(source, source.initializer, chain, reason, condition)

    /** The subject, polarity, predicate, and condition come from the calls after a `priority(...)` prefix. */
    private fun unsupportedDescriptor(
        source: ArchTestSource,
        initializer: PsiExpression,
        chain: RuleChain,
        reason: UnsupportedReason,
        condition: ConditionExpr = ConditionExpr.Leaf(
            chain.ruleCalls.dropAfterShould().joinToString(".") { it.name }.ifBlank { "unknown" },
        ),
    ): RuleDescriptor = RuleDescriptor(
        subject = chain.subjectKind(),
        sourcePointer = source.memberPointer,
        scope = source.analyzeScope,
        predicate = chain.ruleCalls.predicateExpr(initializer)
            ?: PredicateExpr.Leaf(chain.ruleCalls.takeUntilShould().joinToString(".") { it.name }.ifBlank { "unknown" }),
        condition = condition,
        reason = chain.reason,
        supportStatus = SupportStatus.Unsupported(reason),
        polarity = chain.ruleCalls.rootPolarity(),
        ruleModifiers = chain.modifiers,
        priority = chain.priority,
        layerRule = (chain.layerRule as? DslRead.Value)?.value,
    )

    /**
     * The descriptor of a live rule; a member rule keeps its predicate and condition as their [dslText]. A layer rule has
     * neither, and its content is [RuleDescriptor.layerRule].
     */
    internal fun LiveArchRule.toDescriptor(): RuleDescriptor = when (this) {
        is ClassConventionRule -> RuleDescriptor(
            subject = if (singleClassName == null) SubjectKind.Classes else SubjectKind.SingleClass,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = predicate,
            condition = condition,
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = polarity,
        )
        is MemberConventionRule -> RuleDescriptor(
            subject = when (subject) {
                MemberSubjectKind.Members -> SubjectKind.Members
                MemberSubjectKind.Fields -> SubjectKind.Fields
                MemberSubjectKind.CodeUnits -> SubjectKind.CodeUnits
                MemberSubjectKind.Methods -> SubjectKind.Methods
                MemberSubjectKind.Constructors -> SubjectKind.Constructors
            },
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = PredicateExpr.Leaf(predicate.dslText()),
            condition = ConditionExpr.Leaf(condition.dslText()),
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = polarity,
        )
        is LayerConventionRule -> RuleDescriptor(
            subject = SubjectKind.Layers,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = PredicateExpr.All,
            condition = ConditionExpr.Leaf("unknown"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = RulePolarity.POSITIVE,
            layerRule = layerRule,
        )
    }

    /** The row of the entry point that begins [this] calls, or `null` when they begin with another call. */
    private fun List<RawCall>.subjectEntryPoint(): SubjectEntryPoint? = ARCHUNIT_ENTRY_POINTS_BY_NAME[firstOrNull()?.name] as? SubjectEntryPoint

    /** The polarity of the row of the entry point; positive for a chain that begins with another call. */
    private fun List<RawCall>.rootPolarity(): RulePolarity = subjectEntryPoint()?.polarity ?: RulePolarity.POSITIVE

    /** The subject of the row of the entry point; a project method named as an entry point of `Architectures` has no layers. */
    private fun RuleChain.subjectKind(): SubjectKind {
        val name = ruleCalls.firstOrNull()?.name
        val entryPoint = ARCHUNIT_ENTRY_POINTS_BY_NAME[name]
        return when {
            entryPoint is SubjectEntryPoint -> entryPoint.subject
            entryPoint is ArchitectureEntryPoint && foreignEntryPointCall() == null -> SubjectKind.Layers
            else -> SubjectKind.CustomTransformer(name)
        }
    }

    private fun List<RawCall>.takeUntilShould(): List<RawCall> {
        val shouldIndex = indexOfFirst { it.name == "should" }
        return if (shouldIndex < 0) this else take(shouldIndex)
    }

    private fun List<RawCall>.dropAfterShould(): List<RawCall> {
        val shouldIndex = indexOfFirst { it.name == "should" }
        return if (shouldIndex < 0) emptyList() else drop(shouldIndex + 1)
    }

    private fun List<RawCall>.predicateExpr(context: PsiExpression): PredicateExpr? {
        val predicateCalls = takeUntilShould()
            .drop(1)
            .filterNot { it.name == "that" }
        if (predicateCalls.isEmpty()) return PredicateExpr.All

        var expression: PredicateExpr? = null
        var pendingOperator: String? = null
        var index = 0
        while (index < predicateCalls.size) {
            val call = predicateCalls[index]
            when (call.name) {
                "and", "or" -> {
                    pendingOperator = call.name
                }
                "areDeclaredInClassesThat" -> {
                    val next = predicateCalls.getOrNull(index + 1)
                    if (next?.name != "areInterfaces") return null
                    expression = expression.appendPredicate(
                        PredicateExpr.Leaf(dslCall(call.name, listOf(dslCall("areInterfaces", emptyList())))),
                        pendingOperator,
                    )
                    pendingOperator = null
                    index += 1
                }
                else -> {
                    val leaf = call.predicateLeaf(context) ?: return null
                    expression = expression.appendPredicate(leaf, pendingOperator)
                    pendingOperator = null
                }
            }
            index += 1
        }
        return expression ?: PredicateExpr.All
    }

    private fun PredicateExpr?.appendPredicate(
        next: PredicateExpr,
        operator: String?,
    ): PredicateExpr = when {
        this == null -> next
        operator == "or" -> PredicateExpr.Or(this, next)
        else -> PredicateExpr.And(this, next)
    }

    /** The notation of a raw selector call of a rule that is not evaluated, as [dslCall] writes it. */
    private fun RawCall.predicateLeaf(context: PsiExpression): PredicateExpr? = when (name) {
        "resideInAPackage", "haveSimpleNameEndingWith" -> stringArgs.firstOrNull()?.let { PredicateExpr.Leaf(dslCall(name, listOf(it))) }
        "resideInAnyPackage" -> stringArgs.takeIf { it.isNotEmpty() }?.let { PredicateExpr.Leaf(dslCall(name, it)) }
        "areInterfaces" -> PredicateExpr.Leaf(dslCall(name, emptyList()))
        "areAnnotatedWith" -> annotationArg(context)?.let { PredicateExpr.Leaf(dslCall(name, listOf(it))) }
        else -> null
    }

    private fun RawCall.annotationArg(context: PsiExpression): String? = stringArgs.firstOrNull()
        ?: arguments.filterIsInstance<RawArgument.ClassLiteral>().firstOrNull()
            ?.let { it.resolvedQualifiedName ?: qualifyClassLiteral(it.canonicalName, context) }

    private fun qualifyClassLiteral(name: String, context: PsiExpression): String? {
        if (name.contains('.')) return name
        val javaFile = context.containingFile as? PsiJavaFile ?: return null
        return javaFile.importList
            ?.allImportStatements
            ?.filterIsInstance<PsiImportStatement>()
            ?.firstOrNull { it.qualifiedName?.endsWith(".$name") == true }
            ?.qualifiedName
    }
}

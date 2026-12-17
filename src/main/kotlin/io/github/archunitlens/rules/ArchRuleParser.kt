package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethodCallExpression
import java.util.regex.PatternSyntaxException

internal val ARCHUNIT_SUBJECT_ENTRY_POINTS = setOf(
    "classes",
    "noClasses",
    "theClass",
    "members",
    "fields",
    "noFields",
    "codeUnits",
    "constructors",
    "methods",
    "noMethods",
)

/**
 * Conditions that make a `classes()` or `noClasses()` chain a code access rule, including the `...Where` forms, which
 * keep it metadata-only.
 */
private val CODE_ACCESS_CONDITION_NAMES = CODE_ACCESS_CONDITION_LEAVES.map { it.name }.toSet() + setOf("callMethodWhere", "callConstructorWhere")

/** `ArchRule` calls that change only rule text or empty-selection handling, never the violations. */
private val RULE_MODIFIER_NAMES = setOf(
    "because",
    "as",
    "allowEmptyShould",
)

private val PRIMITIVE_TYPE_NAMES = setOf(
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
 * What the parser decided for a rule call chain: a live rule, an unsupported shape with its reason, or a chain that no
 * shape takes, whose reason [ArchRuleParser] guesses from its calls.
 */
private sealed interface RuleParseDecision {
    data class Matched(val rule: LiveArchRule) : RuleParseDecision
    data class Unsupported(val reason: UnsupportedReason) : RuleParseDecision
    data object NotApplicable : RuleParseDecision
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
        if (callsWithSource.isEmpty()) return discoverPredefinedRule(source)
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
     * The entry of a field whose initializer refers to a predefined rule of ArchUnit: live with the definition of
     * [PredefinedRuleCatalog] for the ArchUnit release the reference resolves into, otherwise metadata-only with
     * [UnsupportedReason.PredefinedRule]; `null` when the initializer is no such reference.
     */
    private fun discoverPredefinedRule(source: ArchRuleSource): DiscoveredArchRule? {
        val reference = PredefinedRuleCatalog.referenceOf(source.initializer) ?: return null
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
                    reason = null,
                    supportStatus = SupportStatus.Unsupported(lookup.reason),
                ),
                liveRule = null,
            )
        }
        val rule = definition.liveRule(source).withModifiers(definition.reason, RuleModifier.As(definition.description))
        val descriptor = rule.toDescriptor().copy(ruleModifiers = definition.modifiers)
        if (source.analyzeScope == AnalyzeScope.Unknown) {
            val reason = UnsupportedReason.UnsupportedArgument("AnalyzeClasses", 0, "unresolved or unsupported import scope")
            return DiscoveredArchRule(id = source.id, descriptor = descriptor.copy(supportStatus = SupportStatus.Unsupported(reason)), liveRule = null)
        }
        return DiscoveredArchRule(id = source.id, descriptor = descriptor, liveRule = rule)
    }

    private object RuleNormalizer {
        fun normalize(
            source: ArchRuleSource,
            chain: RuleChain,
        ): DiscoveredArchRule {
            val calls = chain.calls
            val callsWithSource = chain.callsWithSource
            if (calls.first().name in ARCHUNIT_SUBJECT_ENTRY_POINTS &&
                !RawCallExtractor.isArchUnitEntryPoint(callsWithSource.first().second)
            ) {
                return DiscoveredArchRule(
                    id = source.id,
                    descriptor = unsupportedDescriptor(
                        source,
                        chain,
                        calls.take(1).validateStaticArguments() ?: UnsupportedReason.UnsupportedEntryPoint(calls.first().name),
                    ),
                    liveRule = null,
                )
            }
            if (calls.first().name in ARCHUNIT_SUBJECT_ENTRY_POINTS) {
                chain.modifierFailure?.let { reason ->
                    return DiscoveredArchRule(
                        id = source.id,
                        descriptor = unsupportedDescriptor(source, chain, reason),
                        liveRule = null,
                    )
                }
            }
            calls.helperBackedCustomCondition()?.let { helper ->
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

            return when (val decision = parseConvention(source, calls, callsWithSource)) {
                is RuleParseDecision.Matched -> {
                    val rule = decision.rule.withModifiers(chain.reason, chain.describedAs)
                    DiscoveredArchRule(
                        id = source.id,
                        descriptor = rule.toDescriptor().copy(ruleModifiers = chain.modifiers),
                        liveRule = rule,
                    )
                }
                is RuleParseDecision.Unsupported -> DiscoveredArchRule(
                    id = source.id,
                    descriptor = unsupportedDescriptor(source, chain, decision.reason),
                    liveRule = null,
                )
                RuleParseDecision.NotApplicable -> DiscoveredArchRule(
                    id = source.id,
                    descriptor = unsupportedDescriptor(source, chain),
                    liveRule = null,
                )
            }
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

        /**
         * Reason that ends ArchUnit's final rule text. `because(r)` appends `", because " + r` to the
         * description and `as(...)` replaces the whole description, so only `because` calls after the
         * last `as(...)` contribute, joined with `", because "`. `null` when there is no such call or
         * one of them is not statically known; every call still stays in [modifiers].
         */
        val reason: String? = modifiers.takeLastWhile { it !is RuleModifier.As }
            .filterIsInstance<RuleModifier.Because>()
            .takeIf { becauses -> becauses.isNotEmpty() && becauses.all { it.reason != null } }
            ?.joinToString(separator = ", because ") { it.reason.orEmpty() }

        /** The last `as(...)`, whose text replaces ArchUnit's rule description, or `null` when there is none. */
        val describedAs: RuleModifier.As? = modifiers.filterIsInstance<RuleModifier.As>().lastOrNull()
    }

    /**
     * Strips the maximal trailing run of [RULE_MODIFIER_NAMES] calls, never the root call. Whether
     * the remaining calls form a completed rule is left to the shape handlers, so a run attached to
     * an incomplete chain cannot make a rule live. A modifier name left in the remaining calls means
     * another call follows it, which keeps the rule metadata-only.
     */
    private fun List<Pair<RawCall, PsiMethodCallExpression>>.splitTrailingRuleModifiers(): RuleChain {
        var modifierStart = size
        while (modifierStart > 1 && this[modifierStart - 1].first.name in RULE_MODIFIER_NAMES) {
            modifierStart--
        }
        val verdictCalls = take(modifierStart)
        val modifierCalls = drop(modifierStart)
        val arityFailure = modifierCalls.firstNotNullOfOrNull { (call, _) ->
            UnsupportedReason.InvalidArity(call.name, "1", call.arguments.size).takeIf { call.arguments.size != 1 }
        }
        val embeddedModifierFailure = UnsupportedReason.UnsupportedOrAmbiguousRuleChain
            .takeIf { verdictCalls.any { (call, _) -> call.name in RULE_MODIFIER_NAMES } }
        return RuleChain(
            callsWithSource = verdictCalls,
            modifiers = modifierCalls.map { (call, sourceCall) -> ruleModifier(call, sourceCall) },
            modifierFailure = arityFailure ?: embeddedModifierFailure,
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

    private fun LiveArchRule.withModifiers(
        reason: String?,
        describedAs: RuleModifier.As?,
    ): LiveArchRule = when (this) {
        is ClassConventionRule -> copy(reason = reason, describedAs = describedAs)
        is MemberConventionRule -> copy(reason = reason, describedAs = describedAs)
    }

    private fun List<RawCall>.helperBackedCustomCondition(): RawArgument.NestedCall? {
        if (firstOrNull()?.name !in ARCHUNIT_SUBJECT_ENTRY_POINTS) return null
        val shouldIndex = indexOfFirst { it.name == "should" }
        if (shouldIndex < 0 || count { it.name == "should" } != 1) return null
        if (drop(shouldIndex + 1).isNotEmpty()) return null
        return get(shouldIndex).arguments.singleOrNull() as? RawArgument.NestedCall
    }

    private fun RawArgument.NestedCall.conditionMarker(): String = "${methodName ?: "helper"}()"

    private fun List<RawCall>.invalidPackageIdentifierReason(): UnsupportedReason? {
        for (call in this) {
            if (call.name !in PACKAGE_IDENTIFIER_METHOD_NAMES) continue
            for (argument in call.arguments.filterIsInstance<RawArgument.StringLiteral>()) {
                invalidPackageIdentifierReason(call.name, argument.position, argument.value)?.let { return it }
            }
        }
        return null
    }

    private fun invalidPackageIdentifierReason(
        methodName: String,
        position: Int,
        identifier: String,
    ): UnsupportedReason? = PackagePattern.invalidReason(identifier)?.let { detail ->
        UnsupportedReason.UnsupportedArgument(methodName, position, "invalid package identifier '$identifier': $detail")
    }

    /**
     * [calls] must already exclude the trailing rule modifier run; a matched rule carries no reason until [discover]
     * attaches it.
     */
    private fun parseConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, com.intellij.psi.PsiMethodCallExpression>>,
    ): RuleParseDecision {
        val entryPoint = calls.firstOrNull()?.name
        // A dependency or code access condition decides the shape of a class rule, whatever its other calls are.
        if ((entryPoint == "classes" || entryPoint == "noClasses") && calls.hasDependencyCondition()) {
            return parseDependencyConvention(source, calls, callsWithSource)
        }
        if ((entryPoint == "classes" || entryPoint == "noClasses") && calls.hasCodeAccessCondition()) {
            return parseCodeAccessConvention(source, calls, callsWithSource)
        }
        return when (entryPoint) {
            "classes" -> parseClassConvention(source, calls, callsWithSource, RulePolarity.POSITIVE)
            // Of the other noClasses() conditions, only a single class condition row that takes a negative rule is
            // evaluated as a class convention.
            "noClasses" -> if (calls.dropAfterShould().singleOrNull()?.name in NEGATIVE_CLASS_CONDITION_LEAF_NAMES) {
                parseClassConvention(source, calls, callsWithSource, RulePolarity.NEGATIVE)
            } else {
                RuleParseDecision.NotApplicable
            }
            "noFields", "methods", "noMethods", "constructors" -> parseMemberConvention(source, calls)
            else -> RuleParseDecision.NotApplicable
        }
    }

    private fun List<RawCall>.hasDependencyCondition(): Boolean = dropAfterShould().any { it.name in DEPENDENCY_CONDITION_LEAF_NAMES }

    /**
     * A class rule with a dependency condition is live only as a rule of a polarity that its [DEPENDENCY_CONDITION_LEAVES]
     * row takes, whose condition is that row followed by exactly one [CLASS_PREDICATE_LEAVES] row, the target, and whose
     * `that()` section, if any, is a class selector of the convention path ([classPredicate]). Selector and target read
     * their arguments alike, so a target also takes a constant array of package identifiers or a `JavaModifier`
     * constant. Any other such rule is unsupported with the first argument that its calls reject; else with
     * [classFallbackReason] or, when that names no cause, [unresolvedReason].
     */
    private fun parseDependencyConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, PsiMethodCallExpression>>,
    ): RuleParseDecision {
        val factResolver = StaticClassFactResolver(source, callsWithSource)
        calls.validateStaticClassArguments(factResolver)?.let { return RuleParseDecision.Unsupported(it) }
        // A dependency condition follows a should() call, so the selector is never the whole chain.
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        val polarity = if (calls.first().name == "noClasses") RulePolarity.NEGATIVE else RulePolarity.POSITIVE
        val condition = calls.drop(shouldIndex + 1)
            .withIndexes(shouldIndex + 1)
            .dependencyCondition(source.initializer, factResolver, polarity)
        val predicate = calls.take(shouldIndex).withIndexes().classPredicate(source.initializer, factResolver, polarity)
        if (condition == null || predicate == null) {
            return RuleParseDecision.Unsupported(
                calls.classFallbackReason(source.initializer)
                    .takeUnless { it == UnsupportedReason.UnsupportedOrAmbiguousRuleChain }
                    ?: calls.unresolvedReason(),
            )
        }
        return RuleParseDecision.Matched(
            ClassConventionRule(
                id = source.id,
                predicate = predicate,
                condition = condition,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
                polarity = polarity,
            ),
        )
    }

    /**
     * The condition of the calls after `should()` that are a [DEPENDENCY_CONDITION_LEAVES] row that takes [polarity]
     * and its target, one [CLASS_PREDICATE_LEAVES] row; `null` for any other calls. ArchUnit's `ClassesThat` of a
     * dependency condition returns the conjunction of the rule, so the target takes neither `and()` nor `or()`.
     */
    private fun List<IndexedRawCall>.dependencyCondition(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        polarity: RulePolarity,
    ): ConditionExpr? {
        val (relationCall, targetCall) = takeIf { it.size == 2 } ?: return null
        val relation = DEPENDENCY_CONDITIONS_BY_NAME.convert(relationCall.call, polarity, relationCall.classArgumentReader(context, factResolver))
            ?: return null
        val target = CLASS_PREDICATES_BY_NAME.convert(targetCall.call, polarity, targetCall.classArgumentReader(context, factResolver))
            ?: return null
        return relation.condition(target)
    }

    private fun List<RawCall>.hasCodeAccessCondition(): Boolean = dropAfterShould().any { it.name in CODE_ACCESS_CONDITION_NAMES }

    /**
     * A class rule with a code access condition is live only as a `noClasses()` rule whose conditions are all
     * [CODE_ACCESS_CONDITION_LEAF_NAMES] leaves (see [codeAccessCondition]) and whose `that()` section, if any, is a
     * class selector of the convention path ([classPredicate]). Any other such rule is unsupported with the first
     * argument that its calls reject; else, for a rejected condition, with [unresolvedReason], and for a rejected
     * selector, with [classFallbackReason] or, when that names no cause, [unresolvedReason].
     */
    private fun parseCodeAccessConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, PsiMethodCallExpression>>,
    ): RuleParseDecision {
        // A code access condition follows a should() call, so the selector is never the whole chain.
        val selectorCalls = calls.take(calls.indexOfFirst { it.name == "should" }.coerceAtLeast(0))
        val factResolver = StaticClassFactResolver(source, callsWithSource)
        // The selector takes the arguments of the convention path, such as a constant array of package identifiers.
        (selectorCalls.validateStaticClassArguments(factResolver) ?: calls.drop(selectorCalls.size).validateStaticArguments())
            ?.let { return RuleParseDecision.Unsupported(it) }
        val polarity = if (calls.first().name == "noClasses") RulePolarity.NEGATIVE else RulePolarity.POSITIVE
        val condition = calls.codeAccessCondition(source.initializer, polarity) ?: return RuleParseDecision.Unsupported(calls.unresolvedReason())
        val predicate = selectorCalls.withIndexes().classPredicate(source.initializer, factResolver, polarity)
            ?: return RuleParseDecision.Unsupported(
                calls.classFallbackReason(source.initializer)
                    .takeUnless { it == UnsupportedReason.UnsupportedOrAmbiguousRuleChain }
                    ?: calls.unresolvedReason(),
            )
        return RuleParseDecision.Matched(
            ClassConventionRule(
                id = source.id,
                predicate = predicate,
                condition = condition,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
                polarity = polarity,
            ),
        )
    }

    private fun parseClassConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, com.intellij.psi.PsiMethodCallExpression>>,
        polarity: RulePolarity,
    ): RuleParseDecision {
        val factResolver = StaticClassFactResolver(source, callsWithSource)
        calls.validateStaticClassArguments(factResolver)?.let { return RuleParseDecision.Unsupported(it) }
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 1) return RuleParseDecision.Unsupported(UnsupportedReason.UnsupportedOrAmbiguousRuleChain)
        val predicate = calls.take(shouldIndex).withIndexes().classPredicate(source.initializer, factResolver, polarity)
            ?: return RuleParseDecision.Unsupported(calls.classFallbackReason(source.initializer))
        val condition = calls.drop(shouldIndex + 1)
            .withIndexes(shouldIndex + 1)
            .classCondition(source.initializer, factResolver, polarity)
            ?: return RuleParseDecision.Unsupported(calls.classFallbackReason(source.initializer))

        return RuleParseDecision.Matched(
            ClassConventionRule(
                id = source.id,
                predicate = predicate,
                condition = condition,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
                polarity = polarity,
            ),
        )
    }

    private fun parseMemberConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): RuleParseDecision {
        calls.validateStaticArguments()?.let { return RuleParseDecision.Unsupported(it) }
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 1 || calls.count { it.name == "should" } != 1) {
            return RuleParseDecision.Unsupported(UnsupportedReason.UnsupportedOrAmbiguousRuleChain)
        }
        val subject = when (calls.first().name) {
            "noFields" -> MemberSubjectKind.Fields
            "methods", "noMethods" -> MemberSubjectKind.Methods
            "constructors" -> MemberSubjectKind.Constructors
            else -> return RuleParseDecision.NotApplicable
        }
        val polarity = when (calls.first().name) {
            "noFields", "noMethods" -> RulePolarity.NEGATIVE
            else -> RulePolarity.POSITIVE
        }
        val predicate = calls.take(shouldIndex).memberPredicate(source.initializer, subject, polarity)
            ?: return RuleParseDecision.Unsupported(calls.memberFallbackReason(source.initializer))
        val condition = calls.drop(shouldIndex + 1).memberCondition(
            source.initializer,
            subject,
            polarity,
        )
            ?: return RuleParseDecision.Unsupported(calls.memberFallbackReason(source.initializer))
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

    /**
     * The condition of a rule of [polarity] whose conditions are all [CODE_ACCESS_CONDITION_LEAVES] rows that take that
     * polarity, joined left to right by `andShould()` and `orShould()`; `null` for any other chain. `orShould()` is
     * accepted here only, since the inspection decides these leaves access by access. The selector before `should()`
     * is left to [classPredicate].
     */
    private fun List<RawCall>.codeAccessCondition(
        context: PsiExpression,
        polarity: RulePolarity,
    ): ConditionExpr? {
        val shouldIndex = indexOfFirst { it.name == "should" }
        if (shouldIndex < 1 || count { it.name == "should" } != 1) return null

        val conditionCalls = drop(shouldIndex + 1)
        if (conditionCalls.isEmpty()) return null
        var condition: ConditionExpr? = null
        var pendingOperator: String? = null
        conditionCalls.forEach { call ->
            if (call.name == "andShould" || call.name == "orShould") {
                if (condition == null || pendingOperator != null) return null
                pendingOperator = call.name
            } else {
                if (condition != null && pendingOperator == null) return null
                val leaf = CODE_ACCESS_CONDITIONS_BY_NAME.convert(call, polarity, argumentReader(call, context, classFacts = null))
                    ?: return null
                condition = when (pendingOperator) {
                    null -> leaf
                    "andShould" -> ConditionExpr.And(condition ?: return null, leaf)
                    "orShould" -> ConditionExpr.Or(condition ?: return null, leaf)
                    else -> return null
                }
                pendingOperator = null
            }
        }
        return condition.takeIf { pendingOperator == null }
    }

    /** The IR node of [call] by the row of its name that takes [polarity], or `null` when there is none or [reader] cannot read its arguments. */
    private fun <T> Map<String, DslLeaf<*, T>>.convert(
        call: RawCall,
        polarity: RulePolarity,
        reader: DslArgumentReader,
    ): T? = get(call.name)?.takeIf { polarity in it.polarities }?.convert(reader)

    /** The static fact resolver of a class rule and the index of the call in its chain. */
    private class ClassFacts(
        val resolver: StaticClassFactResolver,
        val callIndex: Int,
    )

    /**
     * Reads the arguments of [call] without running code. Without [classFacts], as in a member rule, a constant
     * `String[]` of package identifiers and a `JavaModifier` constant are never read.
     */
    private fun argumentReader(
        call: RawCall,
        context: PsiExpression,
        classFacts: ClassFacts?,
    ): DslArgumentReader = object : DslArgumentReader {
        override fun text(): String? = call.stringArgs.singleOrNull()

        override fun regex(): String? = call.stringArgs.singleOrNull()?.takeIf(::isValidRegex)

        override fun typeName(lookup: TypeLookup): String? = when (lookup) {
            TypeLookup.QUALIFIED_NAME -> call.staticQualifiedType()
            TypeLookup.RESOLVED_CLASS -> call.staticallyResolvableType(context)
            TypeLookup.RESOLVED_INTERFACE -> call.implementTarget(context)
        }

        override fun packageIdentifiers(single: Boolean): List<String>? = if (single || classFacts == null || call.arguments.all { it is RawArgument.StringLiteral }) {
            call.supportedPackagePatterns()
        } else {
            classFacts.resolver.packagePatterns(classFacts.callIndex).resolvedOrNull()
                ?.takeIf { patterns -> patterns.all { PackagePattern.isSupported(it) } }
        }

        override fun javaModifier(): ClassModifier? = classFacts?.resolver?.modifier(classFacts.callIndex)?.resolvedOrNull()

        override fun ownerAndName(): CodeAccessTarget? {
            val owner = codeAccessOwner() ?: return null
            val name = (call.arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return null
            return CodeAccessTarget(owner, name, emptyList())
        }

        override fun methodTarget(): CodeAccessTarget? {
            val owner = codeAccessOwner() ?: return null
            val name = (call.arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return null
            return CodeAccessTarget(owner, name, call.arguments.drop(2).resolvedParameterTypeQualifiedNames() ?: return null)
        }

        override fun constructorTarget(): CodeAccessTarget? {
            val owner = codeAccessOwner() ?: return null
            return CodeAccessTarget(owner, "<init>", call.arguments.drop(1).resolvedParameterTypeQualifiedNames() ?: return null)
        }

        private fun codeAccessOwner(): String? = (call.arguments.firstOrNull() as? RawArgument.ClassLiteral)?.resolvedOwnerQualifiedName()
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

    /** Methods whose class literal argument must name an interface at some position. */
    private val IMPLEMENT_LEAF_NAMES: Set<String> = DSL_LEAF_TABLES.flatten()
        .filter { it.arguments == DslArguments.TypeName(TypeLookup.RESOLVED_INTERFACE) }
        .mapTo(LinkedHashSet()) { it.name }

    /**
     * The type lookup of each class predicate and condition that takes a type argument, for [classFallbackReason]: it
     * names the first such call whose type is not found. A [TypeLookup.QUALIFIED_NAME] row's type is not found when its
     * argument names no qualified type; any other row's, when the class is not on the class path.
     */
    internal val CLASS_FALLBACK_TYPE_LOOKUPS: Map<String, TypeLookup> = (CLASS_PREDICATE_LEAVES + CLASS_CONDITION_LEAVES)
        .mapNotNull { row -> (row.arguments as? DslArguments.TypeName)?.let { row.name to it.lookup } }
        .toMap()

    /** Class conditions that may be the whole condition of a `noClasses()` class convention. */
    private val NEGATIVE_CLASS_CONDITION_LEAF_NAMES: Set<String> = CLASS_CONDITION_LEAVES
        .filter { RulePolarity.NEGATIVE in it.polarities }
        .mapTo(LinkedHashSet()) { it.name }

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

    internal val MEMBER_PREDICATE_LEAF_NAMES = setOf("areAnnotatedWith", "areMetaAnnotatedWith")

    /** Names of the [MEMBER_DECLARING_CLASS_PREDICATE_LEAVES] rows: class predicates after `areDeclaredInClassesThat()`. */
    internal val MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES: Set<String> = MEMBER_DECLARING_CLASS_PREDICATES_BY_NAME.keys

    internal val MEMBER_CONDITION_LEAF_NAMES = setOf(
        "bePrivate", "notBePrivate", "bePublic", "notBePublic", "beProtected", "notBeProtected",
        "bePackagePrivate", "notBePackagePrivate", "beStatic", "notBeStatic", "beFinal", "notBeFinal",
        "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
        "haveName", "notHaveName", "haveNameMatching", "haveRawReturnType",
    )

    /**
     * The argument check of every name the parser validates: the grammar calls and the member leaves that no row has,
     * listed here until the member positions have rows, then the check of every row. Checks run by name over the whole
     * chain, so a member leaf that shares its name with a row, such as `beAnnotatedWith`, is checked as the row says.
     */
    private val ARGUMENT_EXPECTATIONS: Map<String, ArgumentExpectation> = buildMap {
        listOf(
            "classes", "noClasses", "fields", "noFields", "methods", "noMethods", "constructors",
            "that", "should", "andShould", "orShould", "and", "or", "areDeclaredInClassesThat",
            "beStatic", "notBeStatic", "beFinal", "notBeFinal",
        ).forEach { put(it, ArgumentExpectation.None) }
        listOf("haveName", "notHaveName").forEach { put(it, ArgumentExpectation.Strings(exact = 1)) }
        put("haveRawReturnType", ArgumentExpectation.Annotation)
        DSL_LEAF_TABLES.flatten().forEach { row -> row.arguments.check.expectation()?.let { put(row.name, it) } }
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
    }

    internal val ARGUMENT_EXPECTATION_NAMES: Set<String> get() = ARGUMENT_EXPECTATIONS.keys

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

    private fun RawArgument.kindName(): String = when (this) {
        is RawArgument.StringLiteral -> if (fromConstant) "string constant" else "string literal"
        is RawArgument.ClassLiteral -> "class literal"
        is RawArgument.Reference -> "dynamic reference"
        is RawArgument.NestedCall -> "helper call"
        is RawArgument.Lambda -> "lambda"
        is RawArgument.CustomExpression -> "custom expression"
    }

    private fun List<RawCall>.unresolvedReason(): UnsupportedReason {
        forEach { call ->
            call.arguments.filterIsInstance<RawArgument.ClassLiteral>()
                .firstOrNull { it.resolvedQualifiedName == null }
                ?.let { return UnsupportedReason.UnresolvedSymbol(call.name, it.canonicalName) }
        }
        firstOrNull { it.name == "beAssignableTo" && it.stringArgs.isNotEmpty() }
            ?.let { return UnsupportedReason.UnresolvedSymbol(it.name, it.stringArgs.first()) }
        return UnsupportedReason.UnsupportedOrAmbiguousRuleChain
    }

    private data class IndexedRawCall(
        val index: Int,
        val call: RawCall,
    )

    private fun List<RawCall>.withIndexes(startIndex: Int = 0): List<IndexedRawCall> = mapIndexed { offset, call ->
        IndexedRawCall(startIndex + offset, call)
    }

    private fun <T> StaticArgumentResult<T>.resolvedOrNull(): T? = (this as? StaticArgumentResult.Resolved)?.value

    private fun List<IndexedRawCall>.classPredicate(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        polarity: RulePolarity,
    ): PredicateExpr? {
        if (firstOrNull()?.call?.name !in setOf("classes", "noClasses")) return null
        val remaining = drop(1)
        if (remaining.isEmpty()) return PredicateExpr.All
        if (remaining.first().call.name != "that") return null
        val predicateCalls = remaining.drop(1).takeIf { it.isNotEmpty() } ?: return null

        var expression: PredicateExpr? = null
        var pendingOperator: String? = null
        predicateCalls.forEach { call ->
            if (call.call.name == "and" || call.call.name == "or") {
                if (expression == null || pendingOperator != null) return null
                pendingOperator = call.call.name
            } else {
                if (expression != null && pendingOperator == null) return null
                val leaf = CLASS_PREDICATES_BY_NAME.convert(call.call, polarity, call.classArgumentReader(context, factResolver)) ?: return null
                expression = expression.appendPredicate(leaf, pendingOperator)
                pendingOperator = null
            }
        }
        return expression.takeIf { pendingOperator == null }
    }

    private fun IndexedRawCall.classArgumentReader(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
    ): DslArgumentReader = argumentReader(call, context, ClassFacts(factResolver, index))

    private fun List<IndexedRawCall>.classCondition(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
        polarity: RulePolarity,
    ): ConditionExpr? {
        if (isEmpty()) return null
        var expression: ConditionExpr? = null
        var expectsCondition = true
        forEach { call ->
            if (call.call.name == "andShould") {
                if (expectsCondition || expression == null) return null
                expectsCondition = true
            } else {
                if (!expectsCondition) return null
                val leaf = CLASS_CONDITIONS_BY_NAME.convert(call.call, polarity, call.classArgumentReader(context, factResolver)) ?: return null
                expression = expression?.let { ConditionExpr.And(it, leaf) } ?: leaf
                expectsCondition = false
            }
        }
        return expression.takeIf { !expectsCondition }
    }

    private fun List<RawCall>.memberPredicate(
        context: PsiExpression,
        subject: MemberSubjectKind,
        polarity: RulePolarity,
    ): MemberPredicateExpr? {
        if (firstOrNull()?.name !in setOf("noFields", "methods", "noMethods", "constructors")) return null
        if (size == 1) return MemberPredicateExpr.All
        if (getOrNull(1)?.name != "that") return null
        val predicateCalls = drop(2)
        if (predicateCalls.isEmpty()) return null

        var expression: MemberPredicateExpr? = null
        var pendingOperator: String? = null
        var encounteredDeclaringClass = false
        var index = 0
        while (index < predicateCalls.size) {
            val call = predicateCalls[index]
            if (call.name == "and" || call.name == "or") {
                if (expression == null || pendingOperator != null) return null
                pendingOperator = call.name
                index += 1
                continue
            }
            if (expression != null && pendingOperator == null) return null
            val leaf: MemberPredicateExpr
            if (call.name == "areDeclaredInClassesThat") {
                if (encounteredDeclaringClass) return null
                val classFact = predicateCalls.getOrNull(index + 1)?.memberDeclaringClassPredicateLeaf(context, polarity) ?: return null
                leaf = MemberPredicateExpr.DeclaredInClasses(classFact)
                encounteredDeclaringClass = true
                index += 1
            } else {
                if (encounteredDeclaringClass) return null
                if (subject == MemberSubjectKind.Constructors) return null
                leaf = call.memberPredicateLeaf(context) ?: return null
            }
            expression = expression.appendMemberPredicate(leaf, pendingOperator)
            pendingOperator = null
            index += 1
        }
        return expression?.takeIf { pendingOperator == null }
    }

    private fun RawCall.memberPredicateLeaf(context: PsiExpression): MemberPredicateExpr? = when (name) {
        !in MEMBER_PREDICATE_LEAF_NAMES -> null
        "areAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = false) }
        "areMetaAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = true) }
        else -> null
    }

    private fun RawCall.memberDeclaringClassPredicateLeaf(
        context: PsiExpression,
        polarity: RulePolarity,
    ): PredicateExpr? = MEMBER_DECLARING_CLASS_PREDICATES_BY_NAME.convert(this, polarity, argumentReader(this, context, classFacts = null))

    private fun MemberPredicateExpr?.appendMemberPredicate(
        next: MemberPredicateExpr,
        operator: String?,
    ): MemberPredicateExpr = when {
        this == null -> next
        operator == "or" -> MemberPredicateExpr.Or(this, next)
        else -> MemberPredicateExpr.And(this, next)
    }

    private fun List<RawCall>.memberCondition(
        context: PsiExpression,
        subject: MemberSubjectKind,
        polarity: RulePolarity,
    ): MemberConditionExpr? {
        if (isEmpty()) return null
        var expression: MemberConditionExpr? = null
        var expectsCondition = true
        var pendingOperator: String? = null
        forEach { call ->
            if (call.name == "andShould" || call.name == "orShould") {
                if (call.name == "orShould" && polarity != RulePolarity.NEGATIVE) return null
                if (expectsCondition || expression == null) return null
                pendingOperator = call.name
                expectsCondition = true
            } else {
                if (!expectsCondition) return null
                val leaf = call.memberConditionLeaf(context, subject, polarity) ?: return null
                expression = expression?.let {
                    if (pendingOperator == "orShould") MemberConditionExpr.Or(it, leaf) else MemberConditionExpr.And(it, leaf)
                } ?: leaf
                pendingOperator = null
                expectsCondition = false
            }
        }
        return expression.takeIf { !expectsCondition }
    }

    private fun RawCall.memberConditionLeaf(
        context: PsiExpression,
        subject: MemberSubjectKind,
        polarity: RulePolarity,
    ): MemberConditionExpr? = when (name) {
        !in MEMBER_CONDITION_LEAF_NAMES -> null
        "bePrivate" -> if (subject == MemberSubjectKind.Constructors) {
            MemberConditionExpr.BePrivate
        } else {
            MemberConditionExpr.HaveModifier("private", true).takeIf { polarity == RulePolarity.NEGATIVE }
        }
        "notBePrivate" -> MemberConditionExpr.HaveModifier("private", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "bePublic" -> MemberConditionExpr.HaveModifier("public", true).takeIf { polarity == RulePolarity.NEGATIVE }
        "notBePublic" -> MemberConditionExpr.HaveModifier("public", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "beProtected" -> MemberConditionExpr.HaveModifier("protected", true).takeIf { polarity == RulePolarity.NEGATIVE }
        "notBeProtected" -> MemberConditionExpr.HaveModifier("protected", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "bePackagePrivate" -> MemberConditionExpr.HaveModifier("package-private", true).takeIf { polarity == RulePolarity.NEGATIVE }
        "notBePackagePrivate" -> MemberConditionExpr.HaveModifier("package-private", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "beStatic" -> if (subject == MemberSubjectKind.Methods) MemberConditionExpr.BeStatic else MemberConditionExpr.HaveModifier("static", true).takeIf { subject == MemberSubjectKind.Fields }
        "notBeStatic" -> MemberConditionExpr.HaveModifier("static", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "beFinal" -> MemberConditionExpr.HaveModifier("final", true).takeIf { polarity == RulePolarity.NEGATIVE }
        "notBeFinal" -> MemberConditionExpr.HaveModifier("final", false).takeIf { polarity == RulePolarity.NEGATIVE }
        "beAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberConditionExpr.BeAnnotatedWith(it, false, true) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "notBeAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberConditionExpr.BeAnnotatedWith(it, false, false) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "beMetaAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberConditionExpr.BeAnnotatedWith(it, true, true) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "notBeMetaAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberConditionExpr.BeAnnotatedWith(it, true, false) }
            .takeIf { polarity == RulePolarity.NEGATIVE || subject == MemberSubjectKind.Methods }
        "haveName" -> stringArgs.singleOrNull()?.let { MemberConditionExpr.HaveName(it, true) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "notHaveName" -> stringArgs.singleOrNull()?.let { MemberConditionExpr.HaveName(it, false) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "haveNameMatching" -> stringArgs.singleOrNull()?.takeIf(::isValidRegex)?.let { MemberConditionExpr.HaveNameMatching(it, true) }.takeIf { polarity == RulePolarity.NEGATIVE }
        "haveRawReturnType" -> staticallyResolvableType(context)
            ?.takeIf { subject == MemberSubjectKind.Methods }
            ?.let(MemberConditionExpr::HaveRawReturnType)
        else -> null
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

    private fun RawCall.supportedPackagePatterns(): List<String>? = stringArgs.takeIf { patterns ->
        patterns.isNotEmpty() && patterns.all { PackagePattern.isSupported(it) }
    }

    /** The type argument of a class `implement` leaf, or `null` when it does not resolve or ArchUnit rejects it. */
    private fun RawCall.implementTarget(context: PsiExpression): String? = staticallyResolvableType(context)?.takeIf { nonInterfaceImplementTargetReason(context) == null }

    /**
     * ArchUnit's `implement(Class)` throws when the rule is created if the class is not an interface. A String names a
     * type that is never implemented instead, so only a class literal is rejected.
     */
    private fun RawCall.nonInterfaceImplementTargetReason(context: PsiExpression): UnsupportedReason? {
        if (name !in IMPLEMENT_LEAF_NAMES || arguments.singleOrNull() !is RawArgument.ClassLiteral) return null
        val binaryName = staticallyResolvableType(context) ?: return null
        val target = findClassByBinaryName(context.project, binaryName, context.resolveScope) ?: return null
        return if (target.isInterface) null else UnsupportedReason.UnsupportedArgument(name, 0, "$binaryName is not an interface")
    }

    private fun RawCall.staticallyResolvableType(context: PsiExpression): String? {
        val binaryName = staticQualifiedType() ?: return null
        return findClassByBinaryName(context.project, binaryName, context.resolveScope)?.jvmBinaryName
    }

    private fun List<RawCall>.classFallbackReason(context: PsiExpression): UnsupportedReason {
        invalidPackageIdentifierReason()?.let { return it }
        firstNotNullOfOrNull { call -> call.invalidClassNameRegexReason() }?.let { return it }
        firstNotNullOfOrNull { call -> call.nonInterfaceImplementTargetReason(context) }?.let { return it }
        val typeCall = firstOrNull {
            when (CLASS_FALLBACK_TYPE_LOOKUPS[it.name]) {
                null -> false
                TypeLookup.QUALIFIED_NAME -> it.staticQualifiedType() == null
                TypeLookup.RESOLVED_CLASS, TypeLookup.RESOLVED_INTERFACE -> it.staticallyResolvableType(context) == null
            }
        }
        if (typeCall != null) {
            val symbol = typeCall.arguments.singleOrNull()?.let { argument ->
                when (argument) {
                    is RawArgument.StringLiteral -> argument.value
                    is RawArgument.ClassLiteral -> argument.canonicalName
                    is RawArgument.Reference -> argument.text
                    is RawArgument.NestedCall -> argument.methodName ?: "helper"
                    is RawArgument.Lambda -> "lambda"
                    is RawArgument.CustomExpression -> argument.text
                }
            }.orEmpty()
            return UnsupportedReason.UnresolvedSymbol(typeCall.name, symbol)
        }
        return UnsupportedReason.UnsupportedOrAmbiguousRuleChain
    }

    private fun List<RawCall>.memberFallbackReason(context: PsiExpression): UnsupportedReason {
        invalidPackageIdentifierReason()?.let { return it }
        val typeCall = firstOrNull {
            it.name in setOf(
                "areAnnotatedWith", "areMetaAnnotatedWith", "areNotAnnotatedWith", "areNotMetaAnnotatedWith",
                "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
                "areAssignableTo", "areNotAssignableTo", "implement", "doNotImplement", "haveRawReturnType",
            ) &&
                it.staticallyResolvableType(context) == null
        }
        if (typeCall != null) {
            val symbol = typeCall.arguments.singleOrNull()?.let { argument ->
                when (argument) {
                    is RawArgument.StringLiteral -> argument.value
                    is RawArgument.ClassLiteral -> argument.canonicalName
                    is RawArgument.Reference -> argument.text
                    is RawArgument.NestedCall -> argument.methodName ?: "helper"
                    is RawArgument.Lambda -> "lambda"
                    is RawArgument.CustomExpression -> argument.text
                }
            }.orEmpty()
            return UnsupportedReason.UnresolvedSymbol(typeCall.name, symbol)
        }
        return UnsupportedReason.UnsupportedOrAmbiguousRuleChain
    }

    /**
     * The rule call chain of a declaration that is not evaluated still shows its subject, predicate, and condition;
     * a method, an `ArchTests` inclusion, or an initializer without a call chain shows only the reason.
     */
    private fun discoverUnsupportedDeclaration(source: UnsupportedArchTestSource): DiscoveredArchRule {
        val reason = UnsupportedReason.UnsupportedDeclaration(source.shape)
        val initializer = source.initializer
            ?.takeIf {
                source.shape != UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION &&
                    source.shape != UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION
            }
        val callsWithSource = initializer?.let(RawCallExtractor::callsWithSource).orEmpty()
        val descriptor = if (initializer != null && callsWithSource.isNotEmpty()) {
            unsupportedDescriptor(source, initializer, callsWithSource.splitTrailingRuleModifiers(), reason)
        } else {
            RuleDescriptor(
                subject = SubjectKind.NotDetermined,
                sourcePointer = source.memberPointer,
                scope = source.analyzeScope,
                predicate = PredicateExpr.Leaf("unknown"),
                condition = ConditionExpr.Leaf("unknown"),
                reason = null,
                supportStatus = SupportStatus.Unsupported(reason),
            )
        }
        return DiscoveredArchRule(id = source.id, descriptor = descriptor, liveRule = null)
    }

    private fun unsupportedDescriptor(
        source: ArchRuleSource,
        chain: RuleChain,
        reason: UnsupportedReason = chain.calls.unsupportedReason(),
        condition: ConditionExpr = ConditionExpr.Leaf(
            chain.calls.dropAfterShould().joinToString(".") { it.name }.ifBlank { "unknown" },
        ),
    ): RuleDescriptor = unsupportedDescriptor(source, source.initializer, chain, reason, condition)

    private fun unsupportedDescriptor(
        source: ArchTestSource,
        initializer: PsiExpression,
        chain: RuleChain,
        reason: UnsupportedReason,
        condition: ConditionExpr = ConditionExpr.Leaf(
            chain.calls.dropAfterShould().joinToString(".") { it.name }.ifBlank { "unknown" },
        ),
    ): RuleDescriptor = RuleDescriptor(
        subject = chain.calls.subjectKind(),
        sourcePointer = source.memberPointer,
        scope = source.analyzeScope,
        predicate = chain.calls.predicateExpr(initializer)
            ?: PredicateExpr.Leaf(chain.calls.takeUntilShould().joinToString(".") { it.name }.ifBlank { "unknown" }),
        condition = condition,
        reason = chain.reason,
        supportStatus = SupportStatus.Unsupported(reason),
        polarity = chain.calls.rootPolarity(),
        ruleModifiers = chain.modifiers,
    )

    /** The descriptor of a live rule; a member rule keeps its predicate and condition as their [dslText]. */
    internal fun LiveArchRule.toDescriptor(): RuleDescriptor = when (this) {
        is ClassConventionRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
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
                MemberSubjectKind.Fields -> SubjectKind.Fields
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
    }

    private fun List<RawCall>.rootPolarity(): RulePolarity = if (firstOrNull()?.name in setOf("noClasses", "noFields", "noMethods")) {
        RulePolarity.NEGATIVE
    } else {
        RulePolarity.POSITIVE
    }

    private fun List<RawCall>.subjectKind(): SubjectKind = when (firstOrNull()?.name) {
        "classes", "noClasses" -> SubjectKind.Classes
        "theClass" -> SubjectKind.SingleClass
        "members" -> SubjectKind.Members
        "fields", "noFields" -> SubjectKind.Fields
        "codeUnits" -> SubjectKind.CodeUnits
        "constructors" -> SubjectKind.Constructors
        "methods", "noMethods" -> SubjectKind.Methods
        else -> SubjectKind.CustomTransformer(firstOrNull()?.name)
    }

    private fun List<RawCall>.takeUntilShould(): List<RawCall> {
        val shouldIndex = indexOfFirst { it.name == "should" }
        return if (shouldIndex < 0) this else take(shouldIndex)
    }

    private fun List<RawCall>.dropAfterShould(): List<RawCall> {
        val shouldIndex = indexOfFirst { it.name == "should" }
        return if (shouldIndex < 0) emptyList() else drop(shouldIndex + 1)
    }

    private fun List<RawCall>.unsupportedReason(): UnsupportedReason = when {
        any { it.name == "notBeMetaAnnotatedWith" } -> UnsupportedReason.CustomOrMetaAnnotationPredicates
        firstOrNull()?.name !in ARCHUNIT_SUBJECT_ENTRY_POINTS ->
            UnsupportedReason.UnsupportedEntryPoint(firstOrNull()?.name ?: "unknown")
        any { it.name == "resideInAnyPackage" } -> UnsupportedReason.UnsupportedMultiPackageRuleShape
        else -> UnsupportedReason.UnsupportedOrAmbiguousRuleChain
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

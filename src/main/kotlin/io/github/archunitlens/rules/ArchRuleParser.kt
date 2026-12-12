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

private val CODE_ACCESS_CONDITION_NAMES = setOf(
    "accessField",
    "callMethod",
    "callConstructor",
    "callMethodWhere",
    "callConstructorWhere",
)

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

internal enum class ExactHandlerFamily {
    PACKAGE_DEPENDENCY_BAN,
    CLASS_NAME_SUFFIX,
    FORBIDDEN_ANNOTATION,
    ANNOTATION_EXCLUSIVITY,
    INTERFACE_NAMING,
    CLASS_META_ANNOTATION,
    METHOD_META_ANNOTATION,
    CODE_ACCESS,
}

internal sealed interface ExactHandlerDecision {
    data class Matched(val rule: LiveArchRule) : ExactHandlerDecision
    data class Unsupported(val reason: UnsupportedReason) : ExactHandlerDecision
    data object NotApplicable : ExactHandlerDecision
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
     * [ArchRuleSource] whose initializer has no method call.
     */
    fun discover(source: ArchTestSource): DiscoveredArchRule? = when (source) {
        is ArchRuleSource -> discover(source)
        is UnsupportedArchTestSource -> discoverUnsupportedDeclaration(source)
    }

    fun discover(source: ArchRuleSource): DiscoveredArchRule? {
        val callsWithSource = RawCallExtractor.callsWithSource(source.initializer)
        if (callsWithSource.isEmpty()) return null
        val chain = callsWithSource.splitTrailingRuleModifiers()
        if (source.analyzeScope == AnalyzeScope.Unknown) {
            return DiscoveredArchRule(
                ruleName = source.ruleName,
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
                    ruleName = source.ruleName,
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
                        ruleName = source.ruleName,
                        descriptor = unsupportedDescriptor(source, chain, reason),
                        liveRule = null,
                    )
                }
            }
            calls.helperBackedCustomCondition()?.let { helper ->
                return DiscoveredArchRule(
                    ruleName = source.ruleName,
                    descriptor = unsupportedDescriptor(
                        source = source,
                        chain = chain,
                        reason = UnsupportedReason.HelperBackedCustomCondition,
                        condition = ConditionExpr.Leaf(helper.conditionMarker()),
                    ),
                    liveRule = null,
                )
            }

            return when (
                val decision = routeExactHandlers(source, calls) {
                    parseConvention(source, calls, callsWithSource)
                }
            ) {
                is ExactHandlerDecision.Matched -> {
                    val rule = decision.rule.withReason(chain.reason)
                    DiscoveredArchRule(
                        ruleName = source.ruleName,
                        descriptor = rule.toDescriptor(calls, source).copy(ruleModifiers = chain.modifiers),
                        liveRule = rule,
                    )
                }
                is ExactHandlerDecision.Unsupported -> DiscoveredArchRule(
                    ruleName = source.ruleName,
                    descriptor = unsupportedDescriptor(source, chain, decision.reason),
                    liveRule = null,
                )
                ExactHandlerDecision.NotApplicable -> DiscoveredArchRule(
                    ruleName = source.ruleName,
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
     * and `allowEmptyShould` keep literal values and record anything else as unknown.
     */
    private fun ruleModifier(
        call: RawCall,
        sourceCall: PsiMethodCallExpression,
    ): RuleModifier {
        val argument = sourceCall.argumentList.expressions.singleOrNull()
        val literalString = (call.arguments.singleOrNull() as? RawArgument.StringLiteral)?.value
        return when (call.name) {
            "because" -> RuleModifier.Because(literalString ?: argument?.constantString())
            "as" -> RuleModifier.As(literalString)
            else -> RuleModifier.AllowEmptyShould((argument as? PsiLiteralExpression)?.value as? Boolean)
        }
    }

    private fun PsiExpression.constantString(): String? = JavaPsiFacade.getInstance(project)
        .constantEvaluationHelper
        .computeConstantExpression(this) as? String

    private fun LiveArchRule.withReason(reason: String?): LiveArchRule = when (this) {
        is ClassConventionRule -> copy(reason = reason)
        is PackageDependencyBanRule -> copy(reason = reason)
        is ClassNameSuffixRule -> copy(reason = reason)
        is ForbiddenAnnotationRule -> copy(reason = reason)
        is AnnotationExclusivityRule -> copy(reason = reason)
        is InterfaceNamingRule -> copy(reason = reason)
        is ClassMetaAnnotationRule -> copy(reason = reason)
        is MethodMetaAnnotationRule -> copy(reason = reason)
        is NoClassesCodeAccessRule -> copy(reason = reason)
        is MemberConventionRule -> copy(reason = reason)
    }

    private fun List<RawCall>.helperBackedCustomCondition(): RawArgument.NestedCall? {
        if (firstOrNull()?.name !in ARCHUNIT_SUBJECT_ENTRY_POINTS) return null
        val shouldIndex = indexOfFirst { it.name == "should" }
        if (shouldIndex < 0 || count { it.name == "should" } != 1) return null
        if (drop(shouldIndex + 1).isNotEmpty()) return null
        return get(shouldIndex).arguments.singleOrNull() as? RawArgument.NestedCall
    }

    private fun RawArgument.NestedCall.conditionMarker(): String = "${methodName ?: "helper"}()"

    /** [calls] must already exclude the trailing rule modifier run that [discover] splits off. */
    internal fun routeExactHandlers(
        source: ArchRuleSource,
        calls: List<RawCall>,
        fallback: () -> ExactHandlerDecision,
    ): ExactHandlerDecision {
        ExactHandlerFamily.entries.forEach { family ->
            when (val decision = classifyExactHandler(family, source, calls)) {
                ExactHandlerDecision.NotApplicable -> Unit
                else -> return decision
            }
        }
        return fallback()
    }

    /**
     * [calls] must already exclude the trailing rule modifier run; a matched rule carries no reason
     * until [discover] attaches it.
     */
    internal fun classifyExactHandler(
        family: ExactHandlerFamily,
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): ExactHandlerDecision {
        if (!family.owns(calls)) return ExactHandlerDecision.NotApplicable
        calls.validateStaticArguments()?.let { reason ->
            val metaAnnotationFamily = family == ExactHandlerFamily.CLASS_META_ANNOTATION ||
                family == ExactHandlerFamily.METHOD_META_ANNOTATION
            val stableReason = if (metaAnnotationFamily && reason !is UnsupportedReason.UnresolvedSymbol) {
                UnsupportedReason.CustomOrMetaAnnotationPredicates
            } else {
                reason
            }
            return ExactHandlerDecision.Unsupported(stableReason)
        }
        exactHandlerPackagePatternReason(family, calls)?.let { reason ->
            return ExactHandlerDecision.Unsupported(reason)
        }

        val rule = when (family) {
            ExactHandlerFamily.PACKAGE_DEPENDENCY_BAN -> parsePackageDependencyBan(source, calls)
            ExactHandlerFamily.CLASS_NAME_SUFFIX -> parseClassNameSuffix(source, calls)
            ExactHandlerFamily.FORBIDDEN_ANNOTATION -> parseForbiddenAnnotation(source, calls)
            ExactHandlerFamily.ANNOTATION_EXCLUSIVITY -> parseAnnotationExclusivity(source, calls)
            ExactHandlerFamily.INTERFACE_NAMING -> parseInterfaceNaming(source, calls)
            ExactHandlerFamily.CLASS_META_ANNOTATION -> parseClassMetaAnnotation(source, calls)
            ExactHandlerFamily.METHOD_META_ANNOTATION -> parseMethodMetaAnnotation(source, calls)
            ExactHandlerFamily.CODE_ACCESS -> parseNoClassesCodeAccess(source, calls)
        }
        return rule?.let(ExactHandlerDecision::Matched)
            ?: ExactHandlerDecision.Unsupported(calls.unresolvedReason())
    }

    private fun exactHandlerPackagePatternReason(
        family: ExactHandlerFamily,
        calls: List<RawCall>,
    ): UnsupportedReason? = when (family) {
        ExactHandlerFamily.PACKAGE_DEPENDENCY_BAN,
        ExactHandlerFamily.CLASS_NAME_SUFFIX,
        ExactHandlerFamily.FORBIDDEN_ANNOTATION,
        -> calls.invalidPackageIdentifierReason()

        else -> null
    }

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

    private fun parseConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, com.intellij.psi.PsiMethodCallExpression>>,
    ): ExactHandlerDecision = when (calls.firstOrNull()?.name) {
        "classes" -> parseClassConvention(source, calls, callsWithSource)
        "noFields", "methods", "noMethods", "constructors" -> parseMemberConvention(source, calls)
        else -> ExactHandlerDecision.NotApplicable
    }

    private fun parseClassConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
        callsWithSource: List<Pair<RawCall, com.intellij.psi.PsiMethodCallExpression>>,
    ): ExactHandlerDecision {
        if (calls.firstOrNull()?.name != "classes") return ExactHandlerDecision.NotApplicable
        val factResolver = StaticClassFactResolver(source, callsWithSource)
        calls.validateStaticClassArguments(factResolver)?.let { return ExactHandlerDecision.Unsupported(it) }
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 1) return ExactHandlerDecision.Unsupported(UnsupportedReason.UnsupportedOrAmbiguousRuleChain)
        val predicate = calls.take(shouldIndex).withIndexes().classPredicate(source.initializer, factResolver)
            ?: return ExactHandlerDecision.Unsupported(calls.classFallbackReason(source.initializer))
        val condition = calls.drop(shouldIndex + 1)
            .withIndexes(shouldIndex + 1)
            .classCondition(source.initializer, factResolver)
            ?: return ExactHandlerDecision.Unsupported(calls.classFallbackReason(source.initializer))

        return ExactHandlerDecision.Matched(
            ClassConventionRule(
                ruleName = source.ruleName,
                predicate = predicate,
                condition = condition,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
            ),
        )
    }

    private fun parseMemberConvention(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): ExactHandlerDecision {
        calls.validateStaticArguments()?.let { return ExactHandlerDecision.Unsupported(it) }
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 1 || calls.count { it.name == "should" } != 1) {
            return ExactHandlerDecision.Unsupported(UnsupportedReason.UnsupportedOrAmbiguousRuleChain)
        }
        val subject = when (calls.first().name) {
            "noFields" -> MemberSubjectKind.Fields
            "methods", "noMethods" -> MemberSubjectKind.Methods
            "constructors" -> MemberSubjectKind.Constructors
            else -> return ExactHandlerDecision.NotApplicable
        }
        val polarity = when (calls.first().name) {
            "noFields", "noMethods" -> RulePolarity.NEGATIVE
            else -> RulePolarity.POSITIVE
        }
        val predicate = calls.take(shouldIndex).memberPredicate(source.initializer, subject)
            ?: return ExactHandlerDecision.Unsupported(calls.memberFallbackReason(source.initializer))
        val condition = calls.drop(shouldIndex + 1).memberCondition(
            source.initializer,
            subject,
            polarity,
        )
            ?: return ExactHandlerDecision.Unsupported(calls.memberFallbackReason(source.initializer))
        return ExactHandlerDecision.Matched(
            MemberConventionRule(
                ruleName = source.ruleName,
                subject = subject,
                predicate = predicate,
                condition = condition,
                polarity = polarity,
                sourcePointer = source.fieldPointer,
                analyzeScope = source.analyzeScope,
            ),
        )
    }

    private fun parsePackageDependencyBan(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): PackageDependencyBanRule? {
        if (calls.firstOrNull()?.name != "noClasses") return null

        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        val dependencyIndex = calls.indexOfFirst { it.name == "dependOnClassesThat" }
        if (shouldIndex < 0 || dependencyIndex < 0 || dependencyIndex < shouldIndex) return null
        val predicateCalls = calls.take(shouldIndex)
        val conditionCalls = calls.drop(shouldIndex + 1)
        if (!predicateCalls.matchesPackagePredicateShape()) return null
        if (!conditionCalls.matchesDependencyConditionShape()) return null

        val sourcePatterns = predicateCalls.packagePatternArgs()
        if (sourcePatterns.isEmpty()) return null
        val forbiddenPatterns = conditionCalls.drop(1).packagePatternArgs()
        if (forbiddenPatterns.isEmpty()) return null

        return PackageDependencyBanRule(
            ruleName = source.ruleName,
            sourcePackagePatterns = sourcePatterns,
            forbiddenPackagePatterns = forbiddenPatterns,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseClassNameSuffix(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): ClassNameSuffixRule? {
        if (calls.firstOrNull()?.name != "classes") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("classes", "that", "resideInAPackage"),
                conditionNames = listOf("haveSimpleNameEndingWith"),
            )
        ) {
            return null
        }

        val sourcePattern = calls.take(shouldIndex)
            .firstStringArg("resideInAPackage") ?: return null
        val suffix = calls.firstStringArg("haveSimpleNameEndingWith") ?: return null

        return ClassNameSuffixRule(
            ruleName = source.ruleName,
            sourcePackagePattern = sourcePattern,
            requiredSuffix = suffix,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseForbiddenAnnotation(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): ForbiddenAnnotationRule? {
        if (calls.firstOrNull()?.name != "noClasses") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("noClasses", "that", "resideInAPackage"),
                conditionNames = listOf("beAnnotatedWith"),
            )
        ) {
            return null
        }

        val sourcePattern = calls.take(shouldIndex)
            .firstStringArg("resideInAPackage") ?: return null
        val annotationLiteral = calls.firstOrNull { it.name == "beAnnotatedWith" }
            ?.arguments
            ?.filterIsInstance<RawArgument.ClassLiteral>()
            ?.firstOrNull()
            ?: return null

        return ForbiddenAnnotationRule(
            ruleName = source.ruleName,
            sourcePackagePattern = sourcePattern,
            forbiddenAnnotationQualifiedName = annotationLiteral.resolvedQualifiedName ?: return null,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseAnnotationExclusivity(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): AnnotationExclusivityRule? {
        if (calls.firstOrNull()?.name != "classes") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("classes", "that", "areAnnotatedWith"),
                conditionNames = listOf("notBeAnnotatedWith"),
            )
        ) {
            return null
        }

        val requiredAnnotation = calls
            .take(shouldIndex)
            .firstAnnotationArg("areAnnotatedWith", source.initializer)
            ?: return null
        val forbiddenAnnotation = calls
            .drop(shouldIndex + 1)
            .firstAnnotationArg("notBeAnnotatedWith", source.initializer)
            ?: return null

        return AnnotationExclusivityRule(
            ruleName = source.ruleName,
            requiredAnnotationQualifiedName = requiredAnnotation,
            forbiddenAnnotationQualifiedName = forbiddenAnnotation,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseInterfaceNaming(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): InterfaceNamingRule? {
        if (calls.firstOrNull()?.name != "classes") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("classes", "that", "haveSimpleNameEndingWith"),
                conditionNames = listOf("beInterfaces", "andShould", "beAssignableTo"),
            )
        ) {
            return null
        }

        val requiredSuffix = calls
            .take(shouldIndex)
            .firstStringArg("haveSimpleNameEndingWith")
            ?: return null
        val conditionCalls = calls.drop(shouldIndex + 1)
        if (conditionCalls.none { it.name == "beInterfaces" }) return null
        val assignableTo = conditionCalls
            .firstAnnotationArg("beAssignableTo", source.initializer)
            ?.let { findClassByBinaryName(source.initializer.project, it, source.initializer.resolveScope)?.jvmBinaryName }
            ?: return null

        return InterfaceNamingRule(
            ruleName = source.ruleName,
            requiredSuffix = requiredSuffix,
            assignableToQualifiedName = assignableTo,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseClassMetaAnnotation(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): ClassMetaAnnotationRule? {
        if (calls.firstOrNull()?.name != "classes") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("classes", "that", "areInterfaces"),
                conditionNames = listOf("notBeMetaAnnotatedWith"),
            )
        ) {
            return null
        }
        if (calls.take(shouldIndex).none { it.name == "areInterfaces" }) return null

        val forbiddenMetaAnnotation = calls
            .drop(shouldIndex + 1)
            .firstAnnotationArg("notBeMetaAnnotatedWith", source.initializer)
            ?: return null

        return ClassMetaAnnotationRule(
            ruleName = source.ruleName,
            forbiddenMetaAnnotationQualifiedName = forbiddenMetaAnnotation,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseMethodMetaAnnotation(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): MethodMetaAnnotationRule? {
        if (calls.firstOrNull()?.name != "methods") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return null
        if (!calls.matchesExactShape(
                predicateNames = listOf("methods", "that", "areDeclaredInClassesThat", "areInterfaces"),
                conditionNames = listOf("notBeMetaAnnotatedWith"),
            )
        ) {
            return null
        }
        val predicateCalls = calls.take(shouldIndex)
        if (predicateCalls.none { it.name == "areDeclaredInClassesThat" }) return null
        if (predicateCalls.none { it.name == "areInterfaces" }) return null

        val forbiddenMetaAnnotation = calls
            .drop(shouldIndex + 1)
            .firstAnnotationArg("notBeMetaAnnotatedWith", source.initializer)
            ?: return null

        return MethodMetaAnnotationRule(
            ruleName = source.ruleName,
            forbiddenMetaAnnotationQualifiedName = forbiddenMetaAnnotation,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun parseNoClassesCodeAccess(
        source: ArchRuleSource,
        calls: List<RawCall>,
    ): NoClassesCodeAccessRule? {
        if (calls.firstOrNull()?.name != "noClasses") return null
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex != 1 || calls.count { it.name == "should" } != 1) return null

        val conditionCalls = calls.drop(shouldIndex + 1)
        if (conditionCalls.isEmpty()) return null
        var condition: ConditionExpr? = null
        var pendingOperator: String? = null
        conditionCalls.forEach { call ->
            if (call.name == "andShould" || call.name == "orShould") {
                if (condition == null || pendingOperator != null) return null
                pendingOperator = call.name
            } else {
                if (condition != null && pendingOperator == null) return null
                val leaf = call.exactCodeAccessLeaf() ?: return null
                condition = when (pendingOperator) {
                    null -> leaf
                    "andShould" -> ConditionExpr.And(condition ?: return null, leaf)
                    "orShould" -> ConditionExpr.Or(condition ?: return null, leaf)
                    else -> return null
                }
                pendingOperator = null
            }
        }
        if (pendingOperator != null) return null

        return NoClassesCodeAccessRule(
            ruleName = source.ruleName,
            condition = condition ?: return null,
            sourcePointer = source.fieldPointer,
            analyzeScope = source.analyzeScope,
        )
    }

    private fun RawCall.exactCodeAccessLeaf(): ConditionExpr? {
        val owner = (arguments.firstOrNull() as? RawArgument.ClassLiteral)?.resolvedOwnerQualifiedName() ?: return null
        return when (name) {
            "accessField" -> ConditionExpr.AccessField(
                owner,
                (arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return null,
            )
            "callMethod" -> ConditionExpr.CallMethod(
                owner,
                (arguments.getOrNull(1) as? RawArgument.StringLiteral)?.value ?: return null,
                arguments.drop(2).resolvedParameterTypeQualifiedNames() ?: return null,
            )
            "callConstructor" -> ConditionExpr.CallConstructor(
                owner,
                arguments.drop(1).resolvedParameterTypeQualifiedNames() ?: return null,
            )
            else -> null
        }
    }

    private fun List<RawArgument>.resolvedParameterTypeQualifiedNames(): List<String>? = map { argument ->
        (argument as? RawArgument.ClassLiteral)?.resolvedQualifiedName ?: return null
    }

    private fun RawArgument.ClassLiteral.resolvedOwnerQualifiedName(): String? = resolvedQualifiedName?.takeUnless { name ->
        name.endsWith("[]") || name in PRIMITIVE_TYPE_NAMES
    }

    private fun ExactHandlerFamily.owns(calls: List<RawCall>): Boolean {
        val shouldIndex = calls.indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return false
        val predicateNames = calls.take(shouldIndex).map { it.name }
        val conditionNames = calls.drop(shouldIndex + 1).map { it.name }
        return when (this) {
            ExactHandlerFamily.PACKAGE_DEPENDENCY_BAN ->
                (
                    predicateNames in listOf(
                        listOf("noClasses", "that", "resideInAPackage"),
                        listOf("noClasses", "that", "resideInAnyPackage"),
                    ) &&
                        conditionNames in listOf(
                            listOf("dependOnClassesThat", "resideInAPackage"),
                            listOf("dependOnClassesThat", "resideInAnyPackage"),
                        )
                    )
            ExactHandlerFamily.CLASS_NAME_SUFFIX -> predicateNames == listOf("classes", "that", "resideInAPackage") &&
                conditionNames == listOf("haveSimpleNameEndingWith")
            ExactHandlerFamily.FORBIDDEN_ANNOTATION -> predicateNames == listOf("noClasses", "that", "resideInAPackage") &&
                conditionNames == listOf("beAnnotatedWith")
            ExactHandlerFamily.ANNOTATION_EXCLUSIVITY -> predicateNames == listOf("classes", "that", "areAnnotatedWith") &&
                conditionNames == listOf("notBeAnnotatedWith")
            ExactHandlerFamily.INTERFACE_NAMING -> predicateNames == listOf("classes", "that", "haveSimpleNameEndingWith") &&
                conditionNames == listOf("beInterfaces", "andShould", "beAssignableTo")
            ExactHandlerFamily.CLASS_META_ANNOTATION -> predicateNames == listOf("classes", "that", "areInterfaces") &&
                conditionNames == listOf("notBeMetaAnnotatedWith")
            ExactHandlerFamily.METHOD_META_ANNOTATION ->
                predicateNames == listOf("methods", "that", "areDeclaredInClassesThat", "areInterfaces") &&
                    conditionNames == listOf("notBeMetaAnnotatedWith")
            ExactHandlerFamily.CODE_ACCESS ->
                predicateNames.firstOrNull() in setOf("classes", "noClasses") &&
                    conditionNames.any { it in CODE_ACCESS_CONDITION_NAMES }
        }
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

    /** Names the parser accepts as leaves of each position. Every leaf name needs an entry in [ARGUMENT_EXPECTATIONS]. */
    private val PACKAGE_IDENTIFIER_METHOD_NAMES = setOf("resideInAPackage", "resideInAnyPackage", "resideOutsideOfPackage", "resideOutsideOfPackages")

    private val IMPLEMENT_LEAF_NAMES = setOf("implement", "doNotImplement", "notImplement")

    /** Class predicates and conditions whose argument names a type that must resolve, apart from the annotation leaves. */
    private val CLASS_TYPE_ARGUMENT_LEAF_NAMES = setOf(
        "areAssignableTo", "areNotAssignableTo", "areAssignableFrom", "areNotAssignableFrom", "implement", "doNotImplement",
        "notBeAssignableTo", "beAssignableFrom", "notBeAssignableFrom", "notImplement",
    )

    private val CLASS_POSITION_PREDICATE_NAMES: Map<String, Pair<ClassPosition, Boolean>> = ClassPosition.entries
        .flatMap { listOf(positionPredicateName(it, true) to (it to true), positionPredicateName(it, false) to (it to false)) }
        .toMap()

    private val CLASS_POSITION_CONDITION_NAMES: Map<String, Pair<ClassPosition, Boolean>> = ClassPosition.entries
        .flatMap { listOf(positionConditionName(it, true) to (it to true), positionConditionName(it, false) to (it to false)) }
        .toMap()

    private val CLASS_VISIBILITY_PREDICATE_NAMES: Map<String, Pair<ClassVisibility, Boolean>> = ClassVisibility.entries
        .flatMap { listOf(visibilityPredicateName(it, true) to (it to true), visibilityPredicateName(it, false) to (it to false)) }
        .toMap()

    private val CLASS_VISIBILITY_CONDITION_NAMES: Map<String, Pair<ClassVisibility, Boolean>> = ClassVisibility.entries
        .flatMap { listOf(visibilityConditionName(it, true) to (it to true), visibilityConditionName(it, false) to (it to false)) }
        .toMap()

    internal fun visibilityPredicateName(
        visibility: ClassVisibility,
        expected: Boolean,
    ): String = "${if (expected) "are" else "areNot"}${visibility.dslName}"

    internal fun visibilityConditionName(
        visibility: ClassVisibility,
        required: Boolean,
    ): String = "${if (required) "be" else "notBe"}${visibility.dslName}"

    internal fun positionPredicateName(
        position: ClassPosition,
        expected: Boolean,
    ): String = "${if (expected) "are" else "areNot"}${position.dslName}Classes"

    internal fun positionConditionName(
        position: ClassPosition,
        required: Boolean,
    ): String = "${if (required) "be" else "notBe"}${position.dslName}Classes"

    internal val CLASS_PREDICATE_LEAF_NAMES = setOf(
        "areAnnotatedWith", "areNotAnnotatedWith", "areMetaAnnotatedWith", "areNotMetaAnnotatedWith",
        "resideInAPackage", "resideInAnyPackage", "haveSimpleNameEndingWith", "haveSimpleNameNotEndingWith",
        "areInterfaces", "areNotInterfaces", "areEnums", "areNotEnums", "areRecords", "areNotRecords",
        "haveSimpleName", "doNotHaveSimpleName", "haveSimpleNameStartingWith", "haveSimpleNameNotStartingWith",
        "haveSimpleNameContaining", "haveSimpleNameNotContaining",
        "haveFullyQualifiedName", "doNotHaveFullyQualifiedName", "haveNameMatching", "haveNameNotMatching",
        "haveModifier", "doNotHaveModifier", "areAnnotations", "areNotAnnotations", "resideOutsideOfPackage", "resideOutsideOfPackages",
        "areAssignableTo", "areNotAssignableTo", "areAssignableFrom", "areNotAssignableFrom", "implement", "doNotImplement",
    ) + CLASS_POSITION_PREDICATE_NAMES.keys + CLASS_VISIBILITY_PREDICATE_NAMES.keys

    internal val CLASS_CONDITION_LEAF_NAMES = setOf(
        "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
        "resideInAPackage", "resideInAnyPackage", "haveSimpleNameEndingWith", "haveSimpleNameNotEndingWith",
        "beInterfaces", "notBeInterfaces", "beEnums", "notBeEnums", "beRecords", "notBeRecords",
        "haveModifier", "notHaveModifier", "beAssignableTo",
        "haveSimpleName", "notHaveSimpleName", "haveSimpleNameStartingWith", "haveSimpleNameNotStartingWith",
        "haveSimpleNameContaining", "haveSimpleNameNotContaining",
        "haveFullyQualifiedName", "notHaveFullyQualifiedName", "haveNameMatching", "haveNameNotMatching",
        "notBeAssignableTo", "beAssignableFrom", "notBeAssignableFrom", "implement", "notImplement",
        "resideOutsideOfPackage", "resideOutsideOfPackages",
    ) + CLASS_POSITION_CONDITION_NAMES.keys + CLASS_VISIBILITY_CONDITION_NAMES.keys

    internal val MEMBER_PREDICATE_LEAF_NAMES = setOf("areAnnotatedWith", "areMetaAnnotatedWith")

    internal val MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES = setOf(
        "areAnnotatedWith", "areNotAnnotatedWith", "areMetaAnnotatedWith", "areAssignableTo", "implement",
        "resideInAPackage", "resideInAnyPackage", "haveSimpleNameEndingWith", "haveSimpleNameNotEndingWith",
        "areInterfaces", "areNotInterfaces", "areEnums", "areNotEnums",
    )

    internal val MEMBER_CONDITION_LEAF_NAMES = setOf(
        "bePrivate", "notBePrivate", "bePublic", "notBePublic", "beProtected", "notBeProtected",
        "bePackagePrivate", "notBePackagePrivate", "beStatic", "notBeStatic", "beFinal", "notBeFinal",
        "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
        "haveName", "notHaveName", "haveNameMatching", "haveRawReturnType",
    )

    private val ARGUMENT_EXPECTATIONS: Map<String, ArgumentExpectation> = buildMap {
        listOf(
            "classes", "noClasses", "fields", "noFields", "methods", "noMethods", "constructors",
            "that", "should", "andShould", "orShould", "dependOnClassesThat",
            "and", "or", "areInterfaces", "areNotInterfaces", "areEnums", "areNotEnums",
            "areRecords", "areNotRecords", "beInterfaces", "notBeInterfaces", "beEnums", "notBeEnums",
            "beRecords", "notBeRecords", "areDeclaredInClassesThat",
            "bePrivate", "notBePrivate", "bePublic", "notBePublic", "beProtected", "notBeProtected",
            "bePackagePrivate", "notBePackagePrivate", "beStatic", "notBeStatic", "beFinal", "notBeFinal",
        ).forEach { put(it, ArgumentExpectation.None) }
        (CLASS_POSITION_PREDICATE_NAMES.keys + CLASS_POSITION_CONDITION_NAMES.keys + CLASS_VISIBILITY_PREDICATE_NAMES.keys)
            .forEach { put(it, ArgumentExpectation.None) }
        listOf("areAnnotations", "areNotAnnotations").forEach { put(it, ArgumentExpectation.None) }
        put("resideInAnyPackage", ArgumentExpectation.Strings(minimum = 1))
        put("resideOutsideOfPackages", ArgumentExpectation.Strings(minimum = 1))
        listOf(
            "resideInAPackage",
            "resideOutsideOfPackage",
            "haveSimpleNameEndingWith",
            "haveSimpleNameNotEndingWith",
            "haveName",
            "notHaveName",
            "haveNameMatching",
            "haveSimpleName",
            "doNotHaveSimpleName",
            "notHaveSimpleName",
            "haveSimpleNameStartingWith",
            "haveSimpleNameNotStartingWith",
            "haveSimpleNameContaining",
            "haveSimpleNameNotContaining",
            "haveFullyQualifiedName",
            "doNotHaveFullyQualifiedName",
            "notHaveFullyQualifiedName",
            "haveNameNotMatching",
        ).forEach { put(it, ArgumentExpectation.Strings(exact = 1)) }
        listOf(
            "areAnnotatedWith", "areNotAnnotatedWith", "beAnnotatedWith", "notBeAnnotatedWith",
            "areMetaAnnotatedWith", "areNotMetaAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
            "beAssignableTo",
            "areAssignableTo", "areNotAssignableTo", "implement", "doNotImplement", "haveRawReturnType",
            "notBeAssignableTo", "areAssignableFrom", "areNotAssignableFrom", "beAssignableFrom", "notBeAssignableFrom",
            "notImplement",
        ).forEach { put(it, ArgumentExpectation.Annotation) }
        put("accessField", ArgumentExpectation.ExactOwnerAndName)
        put("callMethod", ArgumentExpectation.ExactMethodTarget)
        put("callConstructor", ArgumentExpectation.ExactConstructorTarget)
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
                "resideInAnyPackage", "resideOutsideOfPackages" -> {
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
                "haveModifier", "notHaveModifier", "doNotHaveModifier" -> {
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
        is RawArgument.StringLiteral -> "string literal"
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
    ): PredicateExpr? {
        if (firstOrNull()?.call?.name != "classes") return null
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
                val leaf = call.classPredicateLeaf(context, factResolver) ?: return null
                expression = expression.appendPredicate(leaf, pendingOperator)
                pendingOperator = null
            }
        }
        return expression.takeIf { pendingOperator == null }
    }

    private fun IndexedRawCall.classPredicateLeaf(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
    ): PredicateExpr? = when (call.name) {
        !in CLASS_PREDICATE_LEAF_NAMES -> null
        "areAnnotatedWith" -> call.staticQualifiedType(context)?.let(PredicateExpr::AreAnnotatedWith)
        "areNotAnnotatedWith" -> call.staticQualifiedType(context)?.let(PredicateExpr::AreNotAnnotatedWith)
        "areMetaAnnotatedWith" -> call.staticallyResolvableType(context)
            ?.let { PredicateExpr.AreMetaAnnotatedWith(it, expected = true) }
        "areNotMetaAnnotatedWith" -> call.staticallyResolvableType(context)
            ?.let { PredicateExpr.AreMetaAnnotatedWith(it, expected = false) }
        "resideInAPackage" -> call.supportedPackagePatterns()?.let(PredicateExpr::ResideInPackages)
        "resideInAnyPackage" -> resolvedPackagePatterns(factResolver)?.let(PredicateExpr::ResideInPackages)
        "resideOutsideOfPackage" -> call.supportedPackagePatterns()?.let(PredicateExpr::ResideOutsideOfPackages)
        "resideOutsideOfPackages" -> resolvedPackagePatterns(factResolver)?.let(PredicateExpr::ResideOutsideOfPackages)
        "haveSimpleNameEndingWith" -> call.stringArgs.singleOrNull()?.let(PredicateExpr::HaveSimpleNameEndingWith)
        "haveSimpleNameNotEndingWith" -> call.stringArgs.singleOrNull()?.let(PredicateExpr::HaveSimpleNameNotEndingWith)
        "haveSimpleName" -> call.stringArgs.singleOrNull()?.let { PredicateExpr.HaveSimpleName(it, expected = true) }
        "doNotHaveSimpleName" -> call.stringArgs.singleOrNull()?.let { PredicateExpr.HaveSimpleName(it, expected = false) }
        "haveSimpleNameStartingWith" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveSimpleNameStartingWith(it, expected = true) }
        "haveSimpleNameNotStartingWith" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveSimpleNameStartingWith(it, expected = false) }
        "haveSimpleNameContaining" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveSimpleNameContaining(it, expected = true) }
        "haveSimpleNameNotContaining" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveSimpleNameContaining(it, expected = false) }
        "haveFullyQualifiedName" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveFullyQualifiedName(it, expected = true) }
        "doNotHaveFullyQualifiedName" -> call.stringArgs.singleOrNull()
            ?.let { PredicateExpr.HaveFullyQualifiedName(it, expected = false) }
        "haveNameMatching" -> call.stringArgs.singleOrNull()?.takeIf(::isValidRegex)
            ?.let { PredicateExpr.HaveNameMatching(it, expected = true) }
        "haveNameNotMatching" -> call.stringArgs.singleOrNull()?.takeIf(::isValidRegex)
            ?.let { PredicateExpr.HaveNameMatching(it, expected = false) }
        in CLASS_POSITION_PREDICATE_NAMES -> CLASS_POSITION_PREDICATE_NAMES.getValue(call.name)
            .let { (position, expected) -> PredicateExpr.HavePosition(position, expected) }
        in CLASS_VISIBILITY_PREDICATE_NAMES -> CLASS_VISIBILITY_PREDICATE_NAMES.getValue(call.name)
            .let { (visibility, expected) -> PredicateExpr.HaveVisibility(visibility, expected) }
        "haveModifier" -> factResolver.modifier(index).resolvedOrNull()?.let { PredicateExpr.HaveModifier(it, expected = true) }
        "doNotHaveModifier" -> factResolver.modifier(index).resolvedOrNull()?.let { PredicateExpr.HaveModifier(it, expected = false) }
        "areAnnotations" -> PredicateExpr.AreAnnotations(expected = true)
        "areNotAnnotations" -> PredicateExpr.AreAnnotations(expected = false)
        "areAssignableTo" -> call.staticallyResolvableType(context)?.let { PredicateExpr.AreAssignableTo(it, expected = true) }
        "areNotAssignableTo" -> call.staticallyResolvableType(context)?.let { PredicateExpr.AreAssignableTo(it, expected = false) }
        "areAssignableFrom" -> call.staticallyResolvableType(context)?.let { PredicateExpr.AreAssignableFrom(it, expected = true) }
        "areNotAssignableFrom" -> call.staticallyResolvableType(context)?.let { PredicateExpr.AreAssignableFrom(it, expected = false) }
        "implement" -> call.implementTarget(context)?.let { PredicateExpr.Implement(it, expected = true) }
        "doNotImplement" -> call.implementTarget(context)?.let { PredicateExpr.Implement(it, expected = false) }
        "areInterfaces" -> PredicateExpr.AreInterfaces(expected = true)
        "areNotInterfaces" -> PredicateExpr.AreInterfaces(expected = false)
        "areEnums" -> PredicateExpr.AreEnums(expected = true)
        "areNotEnums" -> PredicateExpr.AreEnums(expected = false)
        "areRecords" -> PredicateExpr.AreRecords(expected = true)
        "areNotRecords" -> PredicateExpr.AreRecords(expected = false)
        else -> null
    }

    private fun List<IndexedRawCall>.classCondition(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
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
                val leaf = call.classConditionLeaf(context, factResolver) ?: return null
                expression = expression?.let { ConditionExpr.And(it, leaf) } ?: leaf
                expectsCondition = false
            }
        }
        return expression.takeIf { !expectsCondition }
    }

    private fun IndexedRawCall.classConditionLeaf(
        context: PsiExpression,
        factResolver: StaticClassFactResolver,
    ): ConditionExpr? = when (call.name) {
        !in CLASS_CONDITION_LEAF_NAMES -> null
        "beAnnotatedWith" -> call.staticQualifiedType(context)?.let { ConditionExpr.BeAnnotatedWith(it, required = true) }
        "notBeAnnotatedWith" -> call.staticQualifiedType(context)?.let { ConditionExpr.BeAnnotatedWith(it, required = false) }
        "beMetaAnnotatedWith" -> call.staticallyResolvableType(context)
            ?.let { ConditionExpr.BeMetaAnnotatedWith(it, required = true) }
        "notBeMetaAnnotatedWith" -> call.staticallyResolvableType(context)
            ?.let { ConditionExpr.BeMetaAnnotatedWith(it, required = false) }
        "resideInAPackage" -> call.supportedPackagePatterns()?.let(ConditionExpr::ResideInPackages)
        "resideInAnyPackage" -> resolvedPackagePatterns(factResolver)?.let(ConditionExpr::ResideInPackages)
        "resideOutsideOfPackage" -> call.supportedPackagePatterns()?.let(ConditionExpr::ResideOutsideOfPackages)
        "resideOutsideOfPackages" -> resolvedPackagePatterns(factResolver)?.let(ConditionExpr::ResideOutsideOfPackages)
        "haveSimpleNameEndingWith" -> call.stringArgs.singleOrNull()?.let {
            ConditionExpr.HaveSimpleNameEndingWith(it, required = true)
        }
        "haveSimpleNameNotEndingWith" -> call.stringArgs.singleOrNull()?.let {
            ConditionExpr.HaveSimpleNameEndingWith(it, required = false)
        }
        "haveSimpleName" -> call.stringArgs.singleOrNull()?.let { ConditionExpr.HaveSimpleName(it, required = true) }
        "notHaveSimpleName" -> call.stringArgs.singleOrNull()?.let { ConditionExpr.HaveSimpleName(it, required = false) }
        "haveSimpleNameStartingWith" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveSimpleNameStartingWith(it, required = true) }
        "haveSimpleNameNotStartingWith" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveSimpleNameStartingWith(it, required = false) }
        "haveSimpleNameContaining" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveSimpleNameContaining(it, required = true) }
        "haveSimpleNameNotContaining" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveSimpleNameContaining(it, required = false) }
        "haveFullyQualifiedName" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveFullyQualifiedName(it, required = true) }
        "notHaveFullyQualifiedName" -> call.stringArgs.singleOrNull()
            ?.let { ConditionExpr.HaveFullyQualifiedName(it, required = false) }
        "haveNameMatching" -> call.stringArgs.singleOrNull()?.takeIf(::isValidRegex)
            ?.let { ConditionExpr.HaveNameMatching(it, required = true) }
        "haveNameNotMatching" -> call.stringArgs.singleOrNull()?.takeIf(::isValidRegex)
            ?.let { ConditionExpr.HaveNameMatching(it, required = false) }
        "beInterfaces" -> ConditionExpr.BeInterfaces(required = true)
        "notBeInterfaces" -> ConditionExpr.BeInterfaces(required = false)
        "beEnums" -> ConditionExpr.BeEnums(required = true)
        "notBeEnums" -> ConditionExpr.BeEnums(required = false)
        in CLASS_POSITION_CONDITION_NAMES -> CLASS_POSITION_CONDITION_NAMES.getValue(call.name)
            .let { (position, required) -> ConditionExpr.HavePosition(position, required) }
        in CLASS_VISIBILITY_CONDITION_NAMES -> CLASS_VISIBILITY_CONDITION_NAMES.getValue(call.name)
            .let { (visibility, required) -> ConditionExpr.HaveVisibility(visibility, required) }
        "beRecords" -> ConditionExpr.BeRecords(required = true)
        "notBeRecords" -> ConditionExpr.BeRecords(required = false)
        "haveModifier" -> factResolver.modifier(index).resolvedOrNull()
            ?.let { ConditionExpr.HaveModifier(it, required = true) }
        "notHaveModifier" -> factResolver.modifier(index).resolvedOrNull()
            ?.let { ConditionExpr.HaveModifier(it, required = false) }
        "beAssignableTo" -> call.staticallyResolvableType(context)?.let { ConditionExpr.BeAssignableTo(it, required = true) }
        "notBeAssignableTo" -> call.staticallyResolvableType(context)?.let { ConditionExpr.BeAssignableTo(it, required = false) }
        "beAssignableFrom" -> call.staticallyResolvableType(context)?.let { ConditionExpr.BeAssignableFrom(it, required = true) }
        "notBeAssignableFrom" -> call.staticallyResolvableType(context)?.let { ConditionExpr.BeAssignableFrom(it, required = false) }
        "implement" -> call.implementTarget(context)?.let { ConditionExpr.Implement(it, required = true) }
        "notImplement" -> call.implementTarget(context)?.let { ConditionExpr.Implement(it, required = false) }
        else -> null
    }

    private fun List<RawCall>.memberPredicate(
        context: PsiExpression,
        subject: MemberSubjectKind,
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
                val classFact = predicateCalls.getOrNull(index + 1)?.memberDeclaringClassPredicateLeaf(context) ?: return null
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

    private fun RawCall.memberDeclaringClassPredicateLeaf(context: PsiExpression): PredicateExpr? = when (name) {
        !in MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES -> null
        "areAnnotatedWith" -> staticallyResolvableType(context)?.let(PredicateExpr::AreAnnotatedWith)
        "areNotAnnotatedWith" -> staticallyResolvableType(context)?.let(PredicateExpr::AreNotAnnotatedWith)
        "areMetaAnnotatedWith" -> staticallyResolvableType(context)?.let { PredicateExpr.AreMetaAnnotatedWith(it, true) }
        "areAssignableTo" -> staticallyResolvableType(context)?.let { PredicateExpr.AreAssignableTo(it, true) }
        "implement" -> staticallyResolvableType(context)?.let { PredicateExpr.Implement(it, true) }
        "resideInAPackage", "resideInAnyPackage" -> supportedPackagePatterns()?.let(PredicateExpr::ResideInPackages)
        "haveSimpleNameEndingWith" -> stringArgs.singleOrNull()?.let(PredicateExpr::HaveSimpleNameEndingWith)
        "haveSimpleNameNotEndingWith" -> stringArgs.singleOrNull()?.let(PredicateExpr::HaveSimpleNameNotEndingWith)
        "areInterfaces" -> PredicateExpr.AreInterfaces(expected = true)
        "areNotInterfaces" -> PredicateExpr.AreInterfaces(expected = false)
        "areEnums" -> PredicateExpr.AreEnums(expected = true)
        "areNotEnums" -> PredicateExpr.AreEnums(expected = false)
        else -> null
    }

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
        "notBeMetaAnnotatedWith" -> staticallyResolvableType(context)?.let { MemberConditionExpr.BeAnnotatedWith(it, true, false) }.takeIf { polarity == RulePolarity.NEGATIVE }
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
        if (name != "haveNameMatching" && name != "haveNameNotMatching") return null
        val pattern = arguments.singleOrNull() as? RawArgument.StringLiteral ?: return null
        val error = runCatching { Regex(pattern.value) }.exceptionOrNull() as? PatternSyntaxException ?: return null
        return UnsupportedReason.UnsupportedArgument(name, 0, "invalid regular expression: ${error.description}")
    }

    private fun RawCall.staticQualifiedType(context: PsiExpression): String? = stringArgs.singleOrNull()?.takeIf { it.contains('.') }
        ?: arguments.singleOrNull()
            ?.let { it as? RawArgument.ClassLiteral }
            ?.resolvedQualifiedName
            ?.let { qualifyClassLiteral(it, context) }

    private fun RawCall.supportedPackagePatterns(): List<String>? = stringArgs.takeIf { patterns ->
        patterns.isNotEmpty() && patterns.all { PackagePattern.isSupported(it) }
    }

    private fun IndexedRawCall.resolvedPackagePatterns(
        factResolver: StaticClassFactResolver,
    ): List<String>? = if (call.arguments.all { it is RawArgument.StringLiteral }) {
        call.supportedPackagePatterns()
    } else {
        factResolver.packagePatterns(index).resolvedOrNull()
            ?.takeIf { patterns -> patterns.all { PackagePattern.isSupported(it) } }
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
        val binaryName = staticQualifiedType(context) ?: return null
        return findClassByBinaryName(context.project, binaryName, context.resolveScope)?.jvmBinaryName
    }

    private fun List<RawCall>.classFallbackReason(context: PsiExpression): UnsupportedReason {
        invalidPackageIdentifierReason()?.let { return it }
        firstNotNullOfOrNull { call -> call.invalidClassNameRegexReason() }?.let { return it }
        firstNotNullOfOrNull { call -> call.nonInterfaceImplementTargetReason(context) }?.let { return it }
        val typeCall = firstOrNull {
            it.name in setOf(
                "areAnnotatedWith",
                "areNotAnnotatedWith",
                "beAnnotatedWith",
                "notBeAnnotatedWith",
                "areMetaAnnotatedWith",
                "areNotMetaAnnotatedWith",
                "beMetaAnnotatedWith",
                "notBeMetaAnnotatedWith",
                "beAssignableTo",
            ) + CLASS_TYPE_ARGUMENT_LEAF_NAMES &&
                if (it.name in setOf(
                        "beAssignableTo",
                        "areMetaAnnotatedWith",
                        "areNotMetaAnnotatedWith",
                        "beMetaAnnotatedWith",
                        "notBeMetaAnnotatedWith",
                    ) + CLASS_TYPE_ARGUMENT_LEAF_NAMES
                ) {
                    it.staticallyResolvableType(context) == null
                } else {
                    it.staticQualifiedType(context) == null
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
        return DiscoveredArchRule(ruleName = source.ruleName, descriptor = descriptor, liveRule = null)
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

    private fun LiveArchRule.toDescriptor(
        calls: List<RawCall>,
        source: ArchRuleSource,
    ): RuleDescriptor = when (this) {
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
        is PackageDependencyBanRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer)
                ?: PredicateExpr.Leaf("resideInPackages(${sourcePackagePatterns.joinToString()})"),
            condition = ConditionExpr.Leaf("dependOnClassesThat.resideInPackages(${forbiddenPackagePatterns.joinToString()})"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = calls.rootPolarity(),
        )
        is ClassNameSuffixRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer) ?: PredicateExpr.Leaf("resideInAPackage($sourcePackagePattern)"),
            condition = ConditionExpr.Leaf("haveSimpleNameEndingWith($requiredSuffix)"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
        )
        is ForbiddenAnnotationRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer) ?: PredicateExpr.Leaf("resideInAPackage($sourcePackagePattern)"),
            condition = ConditionExpr.Leaf("beAnnotatedWith($forbiddenAnnotationQualifiedName)"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = calls.rootPolarity(),
        )
        is AnnotationExclusivityRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer) ?: PredicateExpr.Leaf("areAnnotatedWith($requiredAnnotationQualifiedName)"),
            condition = ConditionExpr.Leaf("notBeAnnotatedWith($forbiddenAnnotationQualifiedName)"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
        )
        is InterfaceNamingRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer) ?: PredicateExpr.Leaf("haveSimpleNameEndingWith($requiredSuffix)"),
            condition = ConditionExpr.And(
                ConditionExpr.Leaf("beInterfaces"),
                ConditionExpr.Leaf("beAssignableTo($assignableToQualifiedName)"),
            ),
            reason = reason,
            supportStatus = SupportStatus.Supported,
        )
        is ClassMetaAnnotationRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = calls.predicateExpr(source.initializer) ?: PredicateExpr.Leaf("areInterfaces"),
            condition = ConditionExpr.Leaf("notBeMetaAnnotatedWith($forbiddenMetaAnnotationQualifiedName)"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
        )
        is MethodMetaAnnotationRule -> RuleDescriptor(
            subject = SubjectKind.Methods,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = PredicateExpr.Leaf("areDeclaredInClassesThat.areInterfaces"),
            condition = ConditionExpr.Leaf("notBeMetaAnnotatedWith($forbiddenMetaAnnotationQualifiedName)"),
            reason = reason,
            supportStatus = SupportStatus.Supported,
        )
        is NoClassesCodeAccessRule -> RuleDescriptor(
            subject = SubjectKind.Classes,
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = PredicateExpr.All,
            condition = condition,
            reason = reason,
            supportStatus = SupportStatus.Supported,
            polarity = RulePolarity.NEGATIVE,
        )
        is MemberConventionRule -> RuleDescriptor(
            subject = when (subject) {
                MemberSubjectKind.Fields -> SubjectKind.Fields
                MemberSubjectKind.Methods -> SubjectKind.Methods
                MemberSubjectKind.Constructors -> SubjectKind.Constructors
            },
            sourcePointer = sourcePointer,
            scope = analyzeScope,
            predicate = PredicateExpr.Leaf(predicate.display()),
            condition = ConditionExpr.Leaf(condition.display()),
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

    private fun MemberPredicateExpr.display(): String = when (this) {
        MemberPredicateExpr.All -> "all"
        is MemberPredicateExpr.IsAnnotatedWith -> {
            val name = if (metaAnnotated) "areMetaAnnotatedWith" else "areAnnotatedWith"
            "$name($qualifiedName)"
        }
        is MemberPredicateExpr.DeclaredInClasses -> "areDeclaredInClassesThat(${predicate.display()})"
        is MemberPredicateExpr.And -> "(${left.display()} AND ${right.display()})"
        is MemberPredicateExpr.Or -> "(${left.display()} OR ${right.display()})"
    }

    private fun MemberConditionExpr.display(): String = when (this) {
        MemberConditionExpr.BePrivate -> "bePrivate"
        MemberConditionExpr.BeStatic -> "beStatic"
        is MemberConditionExpr.HaveRawReturnType -> "haveRawReturnType($qualifiedName)"
        is MemberConditionExpr.BeAnnotatedWith -> "${if (required) "be" else "notBe"}${if (metaAnnotated) "Meta" else ""}AnnotatedWith($qualifiedName)"
        is MemberConditionExpr.HaveModifier -> dslMethodName
        is MemberConditionExpr.HaveName -> "${if (required) "haveName" else "notHaveName"}($name)"
        is MemberConditionExpr.HaveNameMatching -> "${if (required) "haveNameMatching" else "haveNameNotMatching"}($pattern)"
        is MemberConditionExpr.And -> "(${left.display()} AND ${right.display()})"
        is MemberConditionExpr.Or -> "(${left.display()} OR ${right.display()})"
    }

    private fun PredicateExpr.display(): String = when (this) {
        PredicateExpr.All -> "all"
        is PredicateExpr.Leaf -> predicate
        is PredicateExpr.AreAnnotatedWith -> "areAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreNotAnnotatedWith -> "areNotAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreMetaAnnotatedWith -> "${if (expected) "are" else "areNot"}MetaAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreAssignableTo -> "${if (expected) "are" else "areNot"}AssignableTo($qualifiedName)"
        is PredicateExpr.Implement -> "${if (expected) "implement" else "doNotImplement"}($qualifiedName)"
        is PredicateExpr.ResideInPackages -> "resideInPackages(${patterns.joinToString()})"
        is PredicateExpr.ResideOutsideOfPackages -> "resideOutsideOfPackages(${patterns.joinToString()})"
        is PredicateExpr.HaveSimpleNameEndingWith -> "haveSimpleNameEndingWith($suffix)"
        is PredicateExpr.HaveSimpleNameNotEndingWith -> "haveSimpleNameNotEndingWith($suffix)"
        is PredicateExpr.HaveSimpleName -> "${if (expected) "haveSimpleName" else "doNotHaveSimpleName"}($name)"
        is PredicateExpr.HaveSimpleNameStartingWith ->
            "${if (expected) "haveSimpleNameStartingWith" else "haveSimpleNameNotStartingWith"}($prefix)"
        is PredicateExpr.HaveSimpleNameContaining ->
            "${if (expected) "haveSimpleNameContaining" else "haveSimpleNameNotContaining"}($infix)"
        is PredicateExpr.HaveFullyQualifiedName ->
            "${if (expected) "haveFullyQualifiedName" else "doNotHaveFullyQualifiedName"}($name)"
        is PredicateExpr.HaveNameMatching -> "${if (expected) "haveNameMatching" else "haveNameNotMatching"}($pattern)"
        is PredicateExpr.HavePosition -> positionPredicateName(position, expected)
        is PredicateExpr.HaveVisibility -> visibilityPredicateName(visibility, expected)
        is PredicateExpr.HaveModifier -> "${if (expected) "haveModifier" else "doNotHaveModifier"}(${modifier.name})"
        is PredicateExpr.AreAnnotations -> if (expected) "areAnnotations" else "areNotAnnotations"
        is PredicateExpr.AreAssignableFrom -> "${if (expected) "are" else "areNot"}AssignableFrom($qualifiedName)"
        is PredicateExpr.AreInterfaces -> if (expected) "areInterfaces" else "areNotInterfaces"
        is PredicateExpr.AreEnums -> if (expected) "areEnums" else "areNotEnums"
        is PredicateExpr.AreRecords -> if (expected) "areRecords" else "areNotRecords"
        is PredicateExpr.And -> "(${left.display()} AND ${right.display()})"
        is PredicateExpr.Or -> "(${left.display()} OR ${right.display()})"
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

    private fun List<RawCall>.firstStringArg(methodName: String): String? = firstOrNull { it.name == methodName }?.stringArgs?.firstOrNull()

    private fun List<RawCall>.matchesExactShape(
        predicateNames: List<String>,
        conditionNames: List<String>,
    ): Boolean {
        val shouldIndex = indexOfFirst { it.name == "should" }
        if (shouldIndex < 0) return false
        val actualPredicateNames = take(shouldIndex).map { it.name }
        val actualConditionNames = drop(shouldIndex + 1).map { it.name }
        return actualPredicateNames == predicateNames && actualConditionNames == conditionNames
    }

    private fun List<RawCall>.matchesPackagePredicateShape(): Boolean {
        val names = map { it.name }
        return names == listOf("noClasses", "that", "resideInAPackage") ||
            names == listOf("noClasses", "that", "resideInAnyPackage")
    }

    private fun List<RawCall>.matchesDependencyConditionShape(): Boolean {
        val names = map { it.name }
        return names == listOf("dependOnClassesThat", "resideInAPackage") ||
            names == listOf("dependOnClassesThat", "resideInAnyPackage")
    }

    private fun List<RawCall>.packagePatternArgs(): List<String> = flatMap { call ->
        when (call.name) {
            "resideInAPackage", "resideInAnyPackage" -> call.stringArgs
            else -> emptyList()
        }
    }

    private fun List<RawCall>.firstAnnotationArg(
        methodName: String,
        context: PsiExpression,
    ): String? {
        val call = firstOrNull { it.name == methodName } ?: return null
        return call.stringArgs.firstOrNull()
            ?: call.arguments.filterIsInstance<RawArgument.ClassLiteral>().firstOrNull()?.resolvedQualifiedName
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
                        PredicateExpr.Leaf("areDeclaredInClassesThat.areInterfaces"),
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

    private fun RawCall.predicateLeaf(context: PsiExpression): PredicateExpr? = when (name) {
        "resideInAPackage" -> stringArgs.firstOrNull()?.let { PredicateExpr.Leaf("resideInAPackage($it)") }
        "resideInAnyPackage" -> stringArgs.takeIf { it.isNotEmpty() }?.let { PredicateExpr.Leaf("resideInAnyPackage(${it.joinToString()})") }
        "haveSimpleNameEndingWith" -> stringArgs.firstOrNull()?.let { PredicateExpr.Leaf("haveSimpleNameEndingWith($it)") }
        "areInterfaces" -> PredicateExpr.Leaf("areInterfaces")
        "areAnnotatedWith" -> annotationArg(context)?.let { PredicateExpr.Leaf("areAnnotatedWith($it)") }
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

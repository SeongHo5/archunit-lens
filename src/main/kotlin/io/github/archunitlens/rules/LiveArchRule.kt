package io.github.archunitlens.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/**
 * Parsed ArchUnit rule that can be evaluated by the live inspection.
 */
sealed interface LiveArchRule {
    val id: RuleId

    /** Name of the field the rule is declared in. */
    val ruleName: String
        get() = id.name

    val sourcePointer: SmartPsiElementPointer<out PsiElement>
    val analyzeScope: AnalyzeScope
    val reason: String?
}

/**
 * Statically evaluable class convention composed only from supported typed
 * [predicate] and [condition] nodes. A [RulePolarity.NEGATIVE] rule, as `noClasses()`
 * writes it, is violated by a selected class that satisfies [condition]. A condition
 * reads either the declaration of a class or the code accesses in its own code, never
 * both; see [conditionEvidence].
 */
data class ClassConventionRule(
    override val id: RuleId,
    val predicate: PredicateExpr,
    val condition: ConditionExpr,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
    val polarity: RulePolarity = RulePolarity.POSITIVE,
) : LiveArchRule

/**
 * The condition a selected class must satisfy to comply with this rule; `null` when the condition of a
 * [RulePolarity.NEGATIVE] rule has a leaf without a negation.
 */
internal val ClassConventionRule.effectiveCondition: ConditionExpr?
    get() = when (polarity) {
        RulePolarity.POSITIVE -> condition
        RulePolarity.NEGATIVE -> condition.negated()
    }

/** What the inspection reads to decide the condition of a [ClassConventionRule]. */
internal enum class ConditionEvidence {
    /** Facts of the class declaration, decided once per class. */
    DECLARATION,

    /**
     * The field accesses, method calls, and constructor calls in the own code of a class, matched access by access: a
     * `noClasses()` rule whose condition has only `accessField`, `callMethod`, and `callConstructor` leaves.
     */
    CODE_ACCESS,
}

/**
 * The evidence the condition of this rule reads, or `null` when nothing can evaluate it: code access leaves together
 * with other leaves, or code access leaves in a [RulePolarity.POSITIVE] rule. The parser builds neither.
 */
internal val ClassConventionRule.conditionEvidence: ConditionEvidence?
    get() {
        val leaves = condition.leaves()
        return when {
            leaves.none { it.isCodeAccessLeaf } -> ConditionEvidence.DECLARATION
            // A matched access violates the rule, which is what `noClasses()` means.
            polarity == RulePolarity.NEGATIVE && leaves.all { it.isCodeAccessLeaf } -> ConditionEvidence.CODE_ACCESS
            else -> null
        }
    }

/**
 * Rule requiring classes in [sourcePackagePatterns] to avoid dependencies on
 * [forbiddenPackagePatterns]. Both lists must hold package identifiers that
 * [PackagePattern.of] accepts; they are compiled once per rule.
 */
data class PackageDependencyBanRule(
    override val id: RuleId,
    val sourcePackagePatterns: List<String>,
    val forbiddenPackagePatterns: List<String>,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule {
    internal val compiledSourcePackagePatterns = sourcePackagePatterns.map { PackagePattern.of(it) }
    internal val compiledForbiddenPackagePatterns = forbiddenPackagePatterns.map { PackagePattern.of(it) }
}

/**
 * A positive method or constructor declaration convention composed from typed
 * selector and condition facts.
 */
data class MemberConventionRule(
    override val id: RuleId,
    val subject: MemberSubjectKind,
    val predicate: MemberPredicateExpr,
    val condition: MemberConditionExpr,
    val polarity: RulePolarity = RulePolarity.POSITIVE,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

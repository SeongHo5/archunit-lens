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

    /**
     * The last `as(...)` of the rule, whose text replaces ArchUnit's rule description, or `null` when the rule has none.
     * Its [RuleModifier.As.description] is `null` when the text is not a literal.
     */
    val describedAs: RuleModifier.As?
}

/**
 * Statically evaluable class convention composed only from supported typed
 * [predicate] and [condition] nodes. A [RulePolarity.NEGATIVE] rule, as `noClasses()`
 * writes it, is violated by a selected class that satisfies [condition]. A condition
 * reads the declaration of a class, the code accesses in its own code, or its
 * dependencies, never two of them; see [conditionEvidence].
 */
data class ClassConventionRule(
    override val id: RuleId,
    val predicate: PredicateExpr,
    val condition: ConditionExpr,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
    val polarity: RulePolarity = RulePolarity.POSITIVE,
    override val describedAs: RuleModifier.As? = null,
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

    /**
     * The dependencies of the classes of a file, matched dependency by dependency: a `noClasses()` rule whose condition
     * is a single [ConditionExpr.Dependency] leaf and whose selector is a single package leaf. The package of the file
     * decides that selector, which `ArchRuleProjectService` applies before the inspection sees the rule, so the
     * inspection does not evaluate it per class.
     */
    DEPENDENCY,
}

/**
 * The evidence the condition of this rule reads, or `null` when nothing can evaluate it: code access or dependency
 * leaves together with other leaves, such leaves in a [RulePolarity.POSITIVE] rule, or a dependency leaf with a
 * selector that the package of a file does not decide. The parser builds none of them.
 */
internal val ClassConventionRule.conditionEvidence: ConditionEvidence?
    get() {
        val leaves = condition.leaves()
        return when {
            leaves.none { it.isCodeAccessLeaf || it is ConditionExpr.Dependency } -> ConditionEvidence.DECLARATION
            // A matched access or dependency violates the rule, which is what `noClasses()` means.
            polarity != RulePolarity.NEGATIVE -> null
            leaves.all { it.isCodeAccessLeaf } -> ConditionEvidence.CODE_ACCESS
            condition is ConditionExpr.Dependency && predicate is PredicateExpr.ResideInPackages -> ConditionEvidence.DEPENDENCY
            else -> null
        }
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
    override val describedAs: RuleModifier.As? = null,
) : LiveArchRule

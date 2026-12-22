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
    /**
     * The JVM binary name of the class of a `theClass(...)` or `noClass(...)` rule, the only class that [predicate]
     * selects; `null` for a rule that starts from every class.
     */
    val singleClassName: String? = null,
) : LiveArchRule {
    /**
     * The condition a selected class must satisfy to comply with this rule; `null` when the condition of a
     * [RulePolarity.NEGATIVE] rule has a leaf without a negation. Built once, because a leaf compiles its patterns.
     */
    internal val effectiveCondition: ConditionExpr? = when (polarity) {
        RulePolarity.POSITIVE -> condition
        RulePolarity.NEGATIVE -> condition.negated()
    }
}

/** What the inspection reads to decide the condition of a [ClassConventionRule]. */
internal enum class ConditionEvidence {
    /** Facts of the class declaration, decided once per class. */
    DECLARATION,

    /**
     * The field accesses, method calls, and constructor calls in the own code of a class, matched access by access: a
     * negative rule whose condition has only `accessField`, `callMethod`, and `callConstructor` leaves.
     */
    CODE_ACCESS,

    /**
     * The dependencies of the classes of a file, matched dependency by dependency: a negative rule whose condition is a
     * single [ConditionExpr.Dependency] leaf. The selector is evaluated on the class whose class file holds each
     * matched dependency, after `ArchRuleProjectService` dropped the rule from the packages it cannot select.
     */
    DEPENDENCY,
}

/**
 * The evidence the condition of this rule reads, or `null` when nothing can evaluate it: code access or dependency
 * leaves together with other leaves, or such leaves in a [RulePolarity.POSITIVE] rule. The parser builds none of them.
 */
internal val ClassConventionRule.conditionEvidence: ConditionEvidence?
    get() {
        val leaves = condition.leaves()
        return when {
            leaves.none { it.isCodeAccessLeaf || it is ConditionExpr.Dependency } -> ConditionEvidence.DECLARATION
            // A matched access or dependency violates the rule, which is what `noClasses()` means.
            polarity != RulePolarity.NEGATIVE -> null
            leaves.all { it.isCodeAccessLeaf } -> ConditionEvidence.CODE_ACCESS
            condition is ConditionExpr.Dependency -> ConditionEvidence.DEPENDENCY
            else -> null
        }
    }

/**
 * A declaration convention for the members of [subject], such as `fields()` or `noCodeUnits()`, composed from typed
 * selector and condition facts. A [RulePolarity.POSITIVE] rule requires its condition of every selected member, a
 * [RulePolarity.NEGATIVE] rule forbids it.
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

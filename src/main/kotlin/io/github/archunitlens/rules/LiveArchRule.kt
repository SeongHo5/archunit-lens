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
    /**
     * Whether the rule names [singleClassName] by a String. A rename of the class does not change the String, so ArchUnit
     * then fails the rule, while a class literal is renamed with the class.
     */
    val isSingleClassNamedByString: Boolean = false,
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
     * The dependencies of the classes of a file, matched dependency by dependency: a rule whose condition is a single
     * [ConditionExpr.Dependency] leaf, in the polarity that its DSL method takes ([livePolarities]). The selector is
     * evaluated on the class whose class file holds each dependency that the target leaf forbids, after
     * `ArchRuleProjectService` dropped the rule from the packages it cannot select.
     */
    DEPENDENCY,
}

/**
 * The evidence the condition of this rule reads, or `null` when nothing can evaluate it: code access or dependency
 * leaves together with other leaves, code access leaves in a [RulePolarity.POSITIVE] rule, or a dependency leaf in a
 * polarity that it does not take. The parser builds none of them.
 */
internal val ClassConventionRule.conditionEvidence: ConditionEvidence?
    get() {
        val leaves = condition.leaves()
        return when {
            leaves.none { it.isCodeAccessLeaf || it is ConditionExpr.Dependency } -> ConditionEvidence.DECLARATION
            condition is ConditionExpr.Dependency -> ConditionEvidence.DEPENDENCY.takeIf { polarity in condition.livePolarities }
            // A matched access violates the rule, which is what `noClasses()` means.
            polarity == RulePolarity.NEGATIVE && leaves.all { it.isCodeAccessLeaf } -> ConditionEvidence.CODE_ACCESS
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

/**
 * A rule about the dependencies between the layers of an architecture, as `layeredArchitecture()` or `onionArchitecture()`
 * writes it. [layerRule] says which dependencies violate it. The packages of the two classes of a dependency decide that,
 * and for a rule with ignored dependencies also their names.
 */
data class LayerConventionRule(
    override val id: RuleId,
    val layerRule: LayerRule,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
    override val describedAs: RuleModifier.As? = null,
) : LiveArchRule

/**
 * Whether the verdicts of this rule come from the dependencies or the accesses that ArchUnit reads for a class: a rule
 * with a dependency or access condition, such as `dependOnClassesThat()`, or with exact `accessField`, `callMethod`, and
 * `callConstructor` conditions, and every layer rule. Such a rule is evaluated only for an ArchUnit release that reads
 * those that ArchUnit Lens evaluates it with ([VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED]).
 */
internal val LiveArchRule.readsDependencies: Boolean
    get() = when (this) {
        is ClassConventionRule -> conditionEvidence != ConditionEvidence.DECLARATION
        is MemberConventionRule -> false
        is LayerConventionRule -> true
    }

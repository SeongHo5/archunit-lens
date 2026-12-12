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
 * writes it, is violated by a selected class that satisfies [condition].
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
 * Rule requiring classes in [sourcePackagePattern] to end with [requiredSuffix].
 * [sourcePackagePattern] must be a package identifier that [PackagePattern.of]
 * accepts; it is compiled once per rule.
 */
data class ClassNameSuffixRule(
    override val id: RuleId,
    val sourcePackagePattern: String,
    val requiredSuffix: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule {
    internal val compiledSourcePackagePattern = PackagePattern.of(sourcePackagePattern)
}

/**
 * Rule forbidding [forbiddenAnnotationQualifiedName] on classes in
 * [sourcePackagePattern]. [sourcePackagePattern] must be a package identifier
 * that [PackagePattern.of] accepts; it is compiled once per rule.
 */
data class ForbiddenAnnotationRule(
    override val id: RuleId,
    val sourcePackagePattern: String,
    val forbiddenAnnotationQualifiedName: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule {
    internal val compiledSourcePackagePattern = PackagePattern.of(sourcePackagePattern)
}

/**
 * Rule forbidding [forbiddenAnnotationQualifiedName] when a class already has
 * [requiredAnnotationQualifiedName].
 */
data class AnnotationExclusivityRule(
    override val id: RuleId,
    val requiredAnnotationQualifiedName: String,
    val forbiddenAnnotationQualifiedName: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

/**
 * Rule requiring classes with [requiredSuffix] to be interfaces and, when the
 * target type can be resolved, assignable to [assignableToQualifiedName].
 */
data class InterfaceNamingRule(
    override val id: RuleId,
    val requiredSuffix: String,
    val assignableToQualifiedName: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

/**
 * Rule forbidding annotations that are themselves annotated with
 * [forbiddenMetaAnnotationQualifiedName] on interfaces.
 */
data class ClassMetaAnnotationRule(
    override val id: RuleId,
    val forbiddenMetaAnnotationQualifiedName: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

/**
 * Rule forbidding annotations that are themselves annotated with
 * [forbiddenMetaAnnotationQualifiedName] on methods declared in interfaces.
 */
data class MethodMetaAnnotationRule(
    override val id: RuleId,
    val forbiddenMetaAnnotationQualifiedName: String,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

/**
 * Rule forbidding classes from performing any exact access represented by
 * [condition]. The parser only creates this rule from a complete `noClasses()`
 * chain whose code-access siblings are all statically supported.
 */
data class NoClassesCodeAccessRule(
    override val id: RuleId,
    val condition: ConditionExpr,
    override val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    override val analyzeScope: AnalyzeScope = AnalyzeScope.All,
    override val reason: String? = null,
) : LiveArchRule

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

package io.github.archunitlens.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/** The suffix that [this] class convention rule requires through a single `haveSimpleNameEndingWith` condition, or `null`. */
internal val LiveArchRule?.requiredSuffix: String?
    get() = ((this as? ClassConventionRule)?.condition as? ConditionExpr.HaveSimpleNameEndingWith)?.takeIf { it.required }?.suffix

/** [this] as a `noClasses()` code access rule, whose condition the inspection matches access by access, or `null`. */
internal val LiveArchRule?.asCodeAccessRule: ClassConventionRule?
    get() = (this as? ClassConventionRule)?.takeIf { it.conditionEvidence == ConditionEvidence.CODE_ACCESS }

/** [this] as a `noClasses()` dependency rule, whose condition the inspection matches dependency by dependency, or `null`. */
internal val LiveArchRule?.asDependencyRule: ClassConventionRule?
    get() = (this as? ClassConventionRule)?.takeIf { it.conditionEvidence == ConditionEvidence.DEPENDENCY }

/** The target package patterns of [this] dependency rule whose target is a package leaf, or `null` when it is none. */
internal val LiveArchRule?.dependencyTargetPackagePatterns: List<String>?
    get() = ((asDependencyRule?.condition as? ConditionExpr.Dependency)?.target as? PredicateExpr.ResideInPackages)?.patterns

/** The patterns of [this] class convention rule whose selector is a single package leaf, or `null`. */
internal val LiveArchRule?.selectorPackagePatterns: List<String>?
    get() = ((this as? ClassConventionRule)?.predicate as? PredicateExpr.ResideInPackages)?.patterns

/** The rule `classes().that().resideInAPackage(packagePattern).should().haveSimpleNameEndingWith(suffix)`. */
internal fun suffixConventionRule(
    id: RuleId,
    packagePattern: String,
    suffix: String,
    sourcePointer: SmartPsiElementPointer<out PsiElement>,
    reason: String? = null,
): ClassConventionRule = ClassConventionRule(
    id = id,
    predicate = PredicateExpr.ResideInPackages(listOf(packagePattern)),
    condition = ConditionExpr.HaveSimpleNameEndingWith(suffix, required = true),
    sourcePointer = sourcePointer,
    reason = reason,
)

package io.github.archunitlens.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/** The suffix that [this] class convention rule requires through a single `haveSimpleNameEndingWith` condition, or `null`. */
internal val LiveArchRule?.requiredSuffix: String?
    get() = ((this as? ClassConventionRule)?.condition as? ConditionExpr.HaveSimpleNameEndingWith)?.takeIf { it.required }?.suffix

/** The patterns of [this] class convention rule whose selector is a single package leaf, or `null`. */
internal val LiveArchRule?.selectorPackagePatterns: List<String>?
    get() = ((this as? ClassConventionRule)?.predicate as? PredicateExpr.ResideInPackages)?.patterns

/** The rule `classes().that().resideInAPackage(packagePattern).should().haveSimpleNameEndingWith(suffix)`. */
internal fun suffixConventionRule(
    ruleName: String,
    packagePattern: String,
    suffix: String,
    sourcePointer: SmartPsiElementPointer<out PsiElement>,
    reason: String? = null,
): ClassConventionRule = ClassConventionRule(
    ruleName = ruleName,
    predicate = PredicateExpr.ResideInPackages(listOf(packagePattern)),
    condition = ConditionExpr.HaveSimpleNameEndingWith(suffix, required = true),
    sourcePointer = sourcePointer,
    reason = reason,
)

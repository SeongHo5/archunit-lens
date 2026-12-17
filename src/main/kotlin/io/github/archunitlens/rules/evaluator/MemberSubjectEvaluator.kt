package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiModifierListOwner
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RulePolarity
import java.util.IdentityHashMap

internal sealed interface MemberConditionViolation {
    data object MustBePrivate : MemberConditionViolation
    data object MustBeStatic : MemberConditionViolation
    data class WrongRawReturnType(val qualifiedName: String) : MemberConditionViolation
    data class MissingAnnotation(val qualifiedName: String) : MemberConditionViolation
    data class ForbiddenAnnotation(val qualifiedName: String) : MemberConditionViolation
    data class ForbiddenMetaAnnotation(val qualifiedName: String) : MemberConditionViolation
    data class RequiredModifier(val modifier: String) : MemberConditionViolation
    data class ForbiddenModifier(val modifier: String) : MemberConditionViolation
    data class RequiredName(val name: String) : MemberConditionViolation
    data class ForbiddenName(val name: String) : MemberConditionViolation
    data class RequiredNamePattern(val pattern: String) : MemberConditionViolation
    data class ForbiddenNamePattern(val pattern: String) : MemberConditionViolation

    /** The forbidden [condition] of a `noMethods()` or `noFields()` rule holds for the member. */
    data class ForbiddenCondition(val condition: MemberConditionExpr) : MemberConditionViolation
}

internal typealias ClassPredicateEvaluator = (PsiClass, String, PredicateExpr) -> Boolean?

/**
 * Memoizes declaring-class predicates for one inspection visitor. Instances must not outlive that
 * visitor because the keys are raw PSI classes.
 */
internal class ClassPredicateEvaluationCache(
    private val evaluator: ClassPredicateEvaluator = ClassSubjectEvaluator::matchesPredicate,
) {
    private val results = IdentityHashMap<PsiClass, MutableMap<ClassPredicateKey, Boolean?>>()

    fun evaluate(aClass: PsiClass, packageName: String, predicate: PredicateExpr): Boolean? {
        val classResults = results.getOrPut(aClass, ::mutableMapOf)
        val key = ClassPredicateKey(packageName, predicate)
        if (classResults.containsKey(key)) return classResults[key]

        return evaluator(aClass, packageName, predicate).also { classResults[key] = it }
    }

    private data class ClassPredicateKey(val packageName: String, val predicate: PredicateExpr)
}

/** Evaluates declaration PSI only and fails closed whenever a required symbol cannot be resolved. */
internal object MemberSubjectEvaluator {
    fun matches(rule: MemberConventionRule, member: PsiMember, packageName: String): Boolean = matches(rule, member, packageName, ClassSubjectEvaluator::matchesPredicate)

    /**
     * [annotations] must not outlive the inspection visitor that passes it; see [DeclarationAnnotationCache]. [trace],
     * which only an explanation passes, records the scope, subject, and selector steps; the steps of a declaring-class
     * selector are recorded when [classPredicateEvaluator] passes the same trace to [ClassSubjectEvaluator.matchesPredicate].
     */
    fun matches(
        rule: MemberConventionRule,
        member: PsiMember,
        packageName: String,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache = DeclarationAnnotationCache(),
        trace: EvaluationTrace? = null,
    ): Boolean = scopeIncludes(rule.analyzeScope, packageName, trace) &&
        subjectMatches(rule.subject, member, trace) &&
        evaluatePredicate(member, packageName, rule.predicate, classPredicateEvaluator, annotations, trace) == true

    /**
     * [annotations] must not outlive the inspection visitor that passes it; see [DeclarationAnnotationCache]. [trace],
     * which only an explanation passes, records the steps of the condition as written, before the polarity applies.
     */
    fun violations(
        rule: MemberConventionRule,
        member: PsiMember,
        annotations: DeclarationAnnotationCache = DeclarationAnnotationCache(),
        trace: EvaluationTrace? = null,
    ): List<MemberConditionViolation> {
        val result = evaluateCondition(member, rule.condition, annotations, trace) ?: return emptyList()
        return violationsOf(rule, result)
    }

    /**
     * [matches] without folding an undecided selector: `true` or `false` as [matches] decides, and `null` when the scope
     * and the subject hold but the selector cannot be decided, where [matches] returns `false`.
     */
    fun selection(
        rule: MemberConventionRule,
        member: PsiMember,
        packageName: String,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache,
    ): Boolean? = if (rule.analyzeScope.includes(packageName) && subjectMatches(rule.subject, member)) {
        evaluatePredicate(member, packageName, rule.predicate, classPredicateEvaluator, annotations, null)
    } else {
        false
    }

    /**
     * [violations] without folding an undecided condition: the violations [violations] returns, and `null` where it
     * returns none because the condition cannot be decided.
     */
    fun conditionViolations(
        rule: MemberConventionRule,
        member: PsiMember,
        annotations: DeclarationAnnotationCache,
    ): List<MemberConditionViolation>? = evaluateCondition(member, rule.condition, annotations, null)?.let { violationsOf(rule, it) }

    private fun violationsOf(
        rule: MemberConventionRule,
        result: ConditionResult,
    ): List<MemberConditionViolation> = when (rule.polarity) {
        RulePolarity.POSITIVE -> if (result.satisfied) emptyList() else result.violations
        RulePolarity.NEGATIVE -> if (result.satisfied) {
            listOf(MemberConditionViolation.ForbiddenCondition(rule.condition))
        } else {
            emptyList()
        }
    }

    private fun subjectMatches(subject: MemberSubjectKind, member: PsiMember, trace: EvaluationTrace?): Boolean {
        if (trace == null) return subjectMatches(subject, member)
        return trace.record(EvaluationStepKind.Subject(subject), StepVerdict::of, { null }) { subjectMatches(subject, member) }
    }

    private fun subjectMatches(subject: MemberSubjectKind, member: PsiMember): Boolean = when (subject) {
        MemberSubjectKind.Fields -> member is PsiField
        MemberSubjectKind.Methods -> member is PsiMethod && !member.isConstructor
        MemberSubjectKind.Constructors -> member is PsiMethod && member.isConstructor
    }

    /** Without a [trace] this is [predicateValue] itself; with one, it also records the result as a step. */
    private fun evaluatePredicate(
        member: PsiMember,
        packageName: String,
        predicate: MemberPredicateExpr,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache,
        trace: EvaluationTrace?,
    ): Boolean? {
        if (trace == null) return predicateValue(member, packageName, predicate, classPredicateEvaluator, annotations, null)
        return trace.record(
            EvaluationStepKind.MemberPredicate(predicate),
            StepVerdict::of,
            { memberPredicateReason(member, predicate, it) },
        ) { predicateValue(member, packageName, predicate, classPredicateEvaluator, annotations, trace) }
    }

    private fun predicateValue(
        member: PsiMember,
        packageName: String,
        predicate: MemberPredicateExpr,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache,
        trace: EvaluationTrace?,
    ): Boolean? = when (predicate) {
        MemberPredicateExpr.All -> true
        is MemberPredicateExpr.IsAnnotatedWith ->
            member.annotationMatch(predicate.qualifiedName, predicate.metaAnnotated, annotations).holds(predicate.required)
        is MemberPredicateExpr.DeclaredInClasses -> member.containingClass?.let {
            classPredicateEvaluator(it, packageName, predicate.predicate)
        }
        is MemberPredicateExpr.DeclaredIn ->
            MemberDeclarationFacts.declaringClassName(member)?.let { it == predicate.qualifiedName }.holds(predicate.required)
        is MemberPredicateExpr.HaveModifier -> MemberDeclarationFacts.hasModifier(member, predicate.modifier) == predicate.required
        is MemberPredicateExpr.HaveName -> MemberDeclarationFacts.name(member)?.let { it == predicate.name }.holds(predicate.required)
        is MemberPredicateExpr.HaveNameMatching ->
            MemberDeclarationFacts.name(member)?.let(predicate.compiledPattern::matches).holds(predicate.required)
        is MemberPredicateExpr.HaveNameStartingWith ->
            MemberDeclarationFacts.name(member)?.startsWith(predicate.prefix).holds(predicate.required)
        is MemberPredicateExpr.HaveNameContaining -> MemberDeclarationFacts.name(member)?.contains(predicate.infix).holds(predicate.required)
        is MemberPredicateExpr.HaveNameEndingWith -> MemberDeclarationFacts.name(member)?.endsWith(predicate.suffix).holds(predicate.required)
        is MemberPredicateExpr.HaveRawReturnType ->
            MemberDeclarationFacts.hasRawReturnType(member, predicate.qualifiedName).holds(predicate.required)
        is MemberPredicateExpr.HaveRawParameterTypes ->
            rawParameterTypesEqual(member, predicate.qualifiedNames).holds(predicate.required)
        is MemberPredicateExpr.HaveRawType ->
            MemberDeclarationFacts.rawFieldType(member)?.let { it == predicate.qualifiedName }.holds(predicate.required)
        is MemberPredicateExpr.And -> combineBoolean(
            evaluatePredicate(member, packageName, predicate.left, classPredicateEvaluator, annotations, trace),
            evaluatePredicate(member, packageName, predicate.right, classPredicateEvaluator, annotations, trace),
        ) { left, right -> left && right }
        is MemberPredicateExpr.Or -> combineBoolean(
            evaluatePredicate(member, packageName, predicate.left, classPredicateEvaluator, annotations, trace),
            evaluatePredicate(member, packageName, predicate.right, classPredicateEvaluator, annotations, trace),
        ) { left, right -> left || right }
    }

    /** Without a [trace] this is [conditionValue] itself; with one, it also records the result as a step. */
    private fun evaluateCondition(
        member: PsiMember,
        condition: MemberConditionExpr,
        annotations: DeclarationAnnotationCache,
        trace: EvaluationTrace?,
    ): ConditionResult? {
        if (trace == null) return conditionValue(member, condition, annotations, null)
        return trace.record(
            EvaluationStepKind.MemberCondition(condition),
            { result: ConditionResult? -> if (result == null) StepVerdict.UNKNOWN else StepVerdict.of(result.satisfied) },
            { memberConditionReason(member, condition, it) },
        ) { conditionValue(member, condition, annotations, trace) }
    }

    private fun conditionValue(
        member: PsiMember,
        condition: MemberConditionExpr,
        annotations: DeclarationAnnotationCache,
        trace: EvaluationTrace?,
    ): ConditionResult? {
        return when (condition) {
            MemberConditionExpr.BePrivate -> modifierResult(member, PsiModifier.PRIVATE, MemberConditionViolation.MustBePrivate)
            MemberConditionExpr.BeStatic -> modifierResult(member, PsiModifier.STATIC, MemberConditionViolation.MustBeStatic)
            is MemberConditionExpr.HaveRawReturnType -> {
                // Only method rows take this condition; a field or a constructor leaves it undecided.
                if (member !is PsiMethod || member.isConstructor) return null
                val matches = MemberDeclarationFacts.hasRawReturnType(member, condition.qualifiedName) ?: return null
                conditionResult(matches, MemberConditionViolation.WrongRawReturnType(condition.qualifiedName))
            }
            is MemberConditionExpr.BeAnnotatedWith -> {
                val matches = member.annotationMatch(condition.qualifiedName, condition.metaAnnotated, annotations) ?: return null
                conditionResult(
                    matches == condition.required,
                    when {
                        condition.required -> MemberConditionViolation.MissingAnnotation(condition.qualifiedName)
                        condition.metaAnnotated -> MemberConditionViolation.ForbiddenMetaAnnotation(condition.qualifiedName)
                        else -> MemberConditionViolation.ForbiddenAnnotation(condition.qualifiedName)
                    },
                )
            }
            is MemberConditionExpr.HaveModifier -> {
                val present = MemberDeclarationFacts.hasModifier(member, condition.modifier)
                conditionResult(
                    present == condition.required,
                    if (condition.required) MemberConditionViolation.RequiredModifier(condition.modifier) else MemberConditionViolation.ForbiddenModifier(condition.modifier),
                )
            }
            is MemberConditionExpr.HaveName -> conditionResult(
                (MemberDeclarationFacts.name(member) == condition.name) == condition.required,
                if (condition.required) MemberConditionViolation.RequiredName(condition.name) else MemberConditionViolation.ForbiddenName(condition.name),
            )
            is MemberConditionExpr.HaveNameMatching -> {
                val matches = condition.compiledPattern.matches(MemberDeclarationFacts.name(member) ?: return null)
                conditionResult(
                    matches == condition.required,
                    if (condition.required) MemberConditionViolation.RequiredNamePattern(condition.pattern) else MemberConditionViolation.ForbiddenNamePattern(condition.pattern),
                )
            }
            is MemberConditionExpr.And -> conjunction(
                evaluateCondition(member, condition.left, annotations, trace),
                evaluateCondition(member, condition.right, annotations, trace),
            )
            is MemberConditionExpr.Or -> disjunction(
                evaluateCondition(member, condition.left, annotations, trace),
                evaluateCondition(member, condition.right, annotations, trace),
            )
        }
    }

    private fun modifierResult(member: PsiMember, modifier: String, violation: MemberConditionViolation) = conditionResult(MemberDeclarationFacts.hasModifier(member, modifier), violation)

    /** Whether this three-valued fact is [required]; `null` stays `null`. */
    private fun Boolean?.holds(required: Boolean): Boolean? = this?.let { it == required }

    /**
     * Whether the raw parameter types of [member] are [expected]: `false` as soon as the count or a resolved type differs,
     * `null` when a type does not resolve or the descriptor has parameters that the source does not show.
     */
    private fun rawParameterTypesEqual(member: PsiMember, expected: List<String>): Boolean? {
        val actual = MemberDeclarationFacts.rawParameterTypes(member) ?: return null
        if (actual.size != expected.size) return false
        if (actual.zip(expected).any { (type, name) -> type != null && type != name }) return false
        return if (actual.any { it == null }) null else true
    }

    private fun conditionResult(satisfied: Boolean, violation: MemberConditionViolation): ConditionResult = ConditionResult(satisfied, if (satisfied) emptyList() else listOf(violation))

    private fun PsiModifierListOwner.annotationMatch(
        qualifiedName: String,
        metaAnnotated: Boolean,
        annotations: DeclarationAnnotationCache,
    ): Boolean? {
        val declared = annotations.of(this)
        return if (metaAnnotated) {
            MetaAnnotationFacts.matches(declared, qualifiedName)
        } else {
            declared.map { it.matches(qualifiedName) }.anyMatch()
        }
    }

    /** Three-valued `and`: violated when either side is definitely violated, with the violations of those sides. */
    private fun conjunction(left: ConditionResult?, right: ConditionResult?): ConditionResult? {
        val violated = listOfNotNull(left, right).filterNot { it.satisfied }
        return when {
            violated.isNotEmpty() -> ConditionResult(false, violated.flatMap { it.violations })
            left == null || right == null -> null
            else -> ConditionResult(true, emptyList())
        }
    }

    /** Three-valued `or`: satisfied when either side is definitely satisfied, violated only when both are violated. */
    private fun disjunction(left: ConditionResult?, right: ConditionResult?): ConditionResult? = when {
        left?.satisfied == true || right?.satisfied == true -> ConditionResult(true, emptyList())
        left == null || right == null -> null
        else -> ConditionResult(false, left.violations + right.violations)
    }

    private fun combineBoolean(left: Boolean?, right: Boolean?, combine: (Boolean, Boolean) -> Boolean): Boolean? = if (left == null || right == null) null else combine(left, right)

    private data class ConditionResult(val satisfied: Boolean, val violations: List<MemberConditionViolation>)
}

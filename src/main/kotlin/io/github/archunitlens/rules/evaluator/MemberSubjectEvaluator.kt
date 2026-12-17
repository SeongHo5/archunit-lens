package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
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
import io.github.archunitlens.rules.jvmBinaryName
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
    data class ForbiddenCondition(val description: String) : MemberConditionViolation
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

    /** [annotations] must not outlive the inspection visitor that passes it; see [DeclarationAnnotationCache]. */
    fun matches(
        rule: MemberConventionRule,
        member: PsiMember,
        packageName: String,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache = DeclarationAnnotationCache(),
    ): Boolean = rule.analyzeScope.includes(packageName) &&
        subjectMatches(rule.subject, member) &&
        evaluatePredicate(member, packageName, rule.predicate, classPredicateEvaluator, annotations) == true

    /** [annotations] must not outlive the inspection visitor that passes it; see [DeclarationAnnotationCache]. */
    fun violations(
        rule: MemberConventionRule,
        member: PsiMember,
        annotations: DeclarationAnnotationCache = DeclarationAnnotationCache(),
    ): List<MemberConditionViolation> {
        val result = evaluateCondition(member, rule.condition, annotations) ?: return emptyList()
        return when (rule.polarity) {
            RulePolarity.POSITIVE -> if (result.satisfied) emptyList() else result.violations
            RulePolarity.NEGATIVE -> if (result.satisfied) {
                listOf(MemberConditionViolation.ForbiddenCondition(rule.condition.display()))
            } else {
                emptyList()
            }
        }
    }

    private fun subjectMatches(subject: MemberSubjectKind, member: PsiMember): Boolean = when (subject) {
        MemberSubjectKind.Fields -> member is PsiField
        MemberSubjectKind.Methods -> member is PsiMethod && !member.isConstructor
        MemberSubjectKind.Constructors -> member is PsiMethod && member.isConstructor
    }

    private fun evaluatePredicate(
        member: PsiMember,
        packageName: String,
        predicate: MemberPredicateExpr,
        classPredicateEvaluator: ClassPredicateEvaluator,
        annotations: DeclarationAnnotationCache,
    ): Boolean? = when (predicate) {
        MemberPredicateExpr.All -> true
        is MemberPredicateExpr.IsAnnotatedWith -> member.annotationMatch(predicate.qualifiedName, predicate.metaAnnotated, annotations)
        is MemberPredicateExpr.DeclaredInClasses -> member.containingClass?.let {
            classPredicateEvaluator(it, packageName, predicate.predicate)
        }
        is MemberPredicateExpr.And -> combineBoolean(
            evaluatePredicate(member, packageName, predicate.left, classPredicateEvaluator, annotations),
            evaluatePredicate(member, packageName, predicate.right, classPredicateEvaluator, annotations),
        ) { left, right -> left && right }
        is MemberPredicateExpr.Or -> combineBoolean(
            evaluatePredicate(member, packageName, predicate.left, classPredicateEvaluator, annotations),
            evaluatePredicate(member, packageName, predicate.right, classPredicateEvaluator, annotations),
        ) { left, right -> left || right }
    }

    private fun evaluateCondition(member: PsiMember, condition: MemberConditionExpr, annotations: DeclarationAnnotationCache): ConditionResult? {
        return when (condition) {
            MemberConditionExpr.BePrivate -> modifierResult(member, PsiModifier.PRIVATE, true, MemberConditionViolation.MustBePrivate)
            MemberConditionExpr.BeStatic -> modifierResult(member, PsiModifier.STATIC, true, MemberConditionViolation.MustBeStatic)
            is MemberConditionExpr.HaveRawReturnType -> {
                val returnType = (member as? PsiMethod)?.returnType ?: return null
                val resolved = (returnType as? PsiClassType)?.rawType()?.resolve()?.jvmBinaryName
                if (returnType is PsiClassType && resolved == null) return null
                conditionResult(resolved == condition.qualifiedName, MemberConditionViolation.WrongRawReturnType(condition.qualifiedName))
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
                val present = if (condition.modifier == "package-private") {
                    listOf(PsiModifier.PUBLIC, PsiModifier.PROTECTED, PsiModifier.PRIVATE).none(member::hasModifierProperty)
                } else {
                    member.hasModifierProperty(condition.modifier)
                }
                conditionResult(
                    present == condition.required,
                    if (condition.required) MemberConditionViolation.RequiredModifier(condition.modifier) else MemberConditionViolation.ForbiddenModifier(condition.modifier),
                )
            }
            is MemberConditionExpr.HaveName -> conditionResult(
                (member.name == condition.name) == condition.required,
                if (condition.required) MemberConditionViolation.RequiredName(condition.name) else MemberConditionViolation.ForbiddenName(condition.name),
            )
            is MemberConditionExpr.HaveNameMatching -> {
                val matches = condition.compiledPattern.matches(member.name ?: return null)
                conditionResult(
                    matches == condition.required,
                    if (condition.required) MemberConditionViolation.RequiredNamePattern(condition.pattern) else MemberConditionViolation.ForbiddenNamePattern(condition.pattern),
                )
            }
            is MemberConditionExpr.And -> conjunction(evaluateCondition(member, condition.left, annotations), evaluateCondition(member, condition.right, annotations))
            is MemberConditionExpr.Or -> disjunction(evaluateCondition(member, condition.left, annotations), evaluateCondition(member, condition.right, annotations))
        }
    }

    private fun modifierResult(member: PsiMember, modifier: String, required: Boolean, violation: MemberConditionViolation) = conditionResult(member.hasModifierProperty(modifier) == required, violation)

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
}

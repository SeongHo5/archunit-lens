package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiModifier
import io.github.archunitlens.rules.AnnotationExclusivityRule
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassMetaAnnotationRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassNameSuffixRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.ForbiddenAnnotationRule
import io.github.archunitlens.rules.InterfaceNamingRule
import io.github.archunitlens.rules.MethodMetaAnnotationRule
import io.github.archunitlens.rules.PackageDependencyBanRule
import io.github.archunitlens.rules.PredicateExpr

internal sealed interface ClassConditionViolation {
    data class MissingAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class OutsidePackages(val patterns: List<String>) : ClassConditionViolation
    data class MissingSuffix(val suffix: String) : ClassConditionViolation
    data class ForbiddenSuffix(val suffix: String) : ClassConditionViolation
    data object MustBeInterface : ClassConditionViolation
    data object MustNotBeInterface : ClassConditionViolation
    data object MustBeEnum : ClassConditionViolation
    data object MustNotBeEnum : ClassConditionViolation
    data object MustBeRecord : ClassConditionViolation
    data object MustNotBeRecord : ClassConditionViolation
    data class MissingModifier(val modifier: ClassModifier) : ClassConditionViolation
    data class ForbiddenModifier(val modifier: ClassModifier) : ClassConditionViolation
    data class MissingMetaAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class ForbiddenMetaAnnotation(val qualifiedName: String) : ClassConditionViolation
    data class MissingAssignableType(val qualifiedName: String) : ClassConditionViolation
}

/**
 * Common evaluator for statically supported class-subject ArchUnit descriptors.
 *
 * The evaluator never executes ArchUnit or user helper code. It only consumes PSI
 * facts that are already available to the IntelliJ inspection.
 */
object ClassSubjectEvaluator {
    fun matches(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
    ): Boolean = rule.analyzeScope.includes(packageName) && evaluatePredicate(aClass, packageName, rule.predicate) == true

    internal fun matchesPredicate(
        aClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
    ): Boolean? = evaluatePredicate(aClass, packageName, predicate)

    internal fun violations(
        rule: ClassConventionRule,
        aClass: PsiClass,
        packageName: String,
    ): List<ClassConditionViolation> = evaluateCondition(aClass, packageName, rule.condition).orEmpty()

    fun appliesToPackage(
        rule: PackageDependencyBanRule,
        packageName: String,
    ): Boolean = rule.analyzeScope.includes(packageName) &&
        rule.compiledSourcePackagePatterns.any { it.matches(packageName) }

    fun appliesToPackage(
        rule: ClassNameSuffixRule,
        packageName: String,
    ): Boolean = rule.analyzeScope.includes(packageName) && rule.compiledSourcePackagePattern.matches(packageName)

    fun appliesToPackage(
        rule: ForbiddenAnnotationRule,
        packageName: String,
    ): Boolean = rule.analyzeScope.includes(packageName) && rule.compiledSourcePackagePattern.matches(packageName)

    fun matchedForbiddenDependencyPattern(
        rule: PackageDependencyBanRule,
        targetPackageName: String,
    ): String? = rule.compiledForbiddenPackagePatterns.firstOrNull { it.matches(targetPackageName) }?.identifier

    fun isMissingRequiredSuffix(
        aClass: PsiClass,
        rule: ClassNameSuffixRule,
    ): Boolean = aClass.name?.endsWith(rule.requiredSuffix) == false

    fun isMissingInterface(aClass: PsiClass): Boolean = !aClass.isInterface

    fun isMissingAssignableType(
        aClass: PsiClass,
        rule: InterfaceNamingRule,
    ): Boolean {
        if (aClass.qualifiedName == rule.assignableToQualifiedName) return false
        val targetClass = JavaPsiFacade.getInstance(aClass.project).findClass(rule.assignableToQualifiedName, aClass.resolveScope)
            ?: return false
        return isAssignableTo(aClass, targetClass) == false
    }

    /**
     * `null` when [aClass] does not inherit [target] but an `extends`/`implements` reference in its hierarchy is
     * unresolved or cyclic, since such a hierarchy cannot be compiled yet.
     */
    private fun isAssignableTo(aClass: PsiClass, target: PsiClass): Boolean? = when {
        aClass == target || aClass.isInheritor(target, true) -> true
        aClass.hasUnprovableSupertype(mutableSetOf(), mutableSetOf()) -> null
        else -> false
    }

    private fun PsiClass.hasUnprovableSupertype(path: MutableSet<PsiClass>, checked: MutableSet<PsiClass>): Boolean {
        if (this in checked) return false
        if (!path.add(this)) return true
        val supertypes = extendsList?.referencedTypes.orEmpty().asList() + implementsList?.referencedTypes.orEmpty().asList()
        if (supertypes.any { type -> type.resolve()?.hasUnprovableSupertype(path, checked) ?: true }) return true
        path.remove(this)
        checked.add(this)
        return false
    }

    fun hasQualifiedAnnotation(
        aClass: PsiClass,
        rule: AnnotationExclusivityRule,
    ): Boolean = aClass.annotationMatch(rule.requiredAnnotationQualifiedName) == true

    fun isForbiddenAnnotation(
        annotation: PsiAnnotation,
        rule: ForbiddenAnnotationRule,
    ): Boolean = annotation.isDeclaredAs(rule.forbiddenAnnotationQualifiedName)

    fun isForbiddenAnnotation(
        annotation: PsiAnnotation,
        rule: AnnotationExclusivityRule,
        annotatedClass: PsiClass,
    ): Boolean = annotation.isDeclaredAs(rule.forbiddenAnnotationQualifiedName) && hasQualifiedAnnotation(annotatedClass, rule)

    private fun PsiAnnotation.isDeclaredAs(qualifiedName: String): Boolean = DeclarationAnnotationFacts.of(this)?.matches(qualifiedName) == true

    fun isForbiddenMetaAnnotation(
        annotation: PsiAnnotation,
        rule: ClassMetaAnnotationRule,
    ): Boolean = MetaAnnotationFacts.matches(annotation, rule.forbiddenMetaAnnotationQualifiedName) == true

    private fun PsiClass.metaAnnotationState(qualifiedName: String): Boolean? = MetaAnnotationFacts.matches(this, qualifiedName)

    fun isForbiddenMetaAnnotation(
        annotation: PsiAnnotation,
        rule: MethodMetaAnnotationRule,
    ): Boolean = MetaAnnotationFacts.matches(annotation, rule.forbiddenMetaAnnotationQualifiedName) == true

    private fun evaluatePredicate(
        aClass: PsiClass,
        packageName: String,
        predicate: PredicateExpr,
    ): Boolean? = when (predicate) {
        PredicateExpr.All -> true
        is PredicateExpr.Leaf -> null
        is PredicateExpr.AreAnnotatedWith -> aClass.annotationMatch(predicate.qualifiedName)
        is PredicateExpr.AreNotAnnotatedWith -> aClass.annotationMatch(predicate.qualifiedName)?.not()
        is PredicateExpr.AreAssignableTo -> {
            val target = JavaPsiFacade.getInstance(aClass.project).findClass(predicate.qualifiedName, aClass.resolveScope)
                ?: return null
            (aClass == target || aClass.isInheritor(target, true)) == predicate.expected
        }
        is PredicateExpr.Implement -> {
            val target = aClass.implementsListTypes
                .mapNotNull(PsiClassType::resolve)
                .firstOrNull { it.qualifiedName == predicate.qualifiedName }
                ?: JavaPsiFacade.getInstance(aClass.project).findClass(predicate.qualifiedName, aClass.resolveScope)
                    ?.takeIf { it.isInterface } ?: return null
            val implementsTarget = !aClass.isInterface &&
                (
                    aClass.implementsListTypes.any {
                        it.canonicalText == target.qualifiedName || it.resolve()?.qualifiedName == target.qualifiedName
                    } ||
                        aClass.implementsList?.referenceElements?.any {
                            it.qualifiedName == target.qualifiedName || (it.resolve() as? PsiClass)?.qualifiedName == target.qualifiedName
                        } == true ||
                        aClass.interfaces.any { it.qualifiedName == target.qualifiedName } ||
                        aClass.isInheritor(target, true)
                    )
            implementsTarget == predicate.expected
        }
        is PredicateExpr.ResideInPackages -> predicate.compiledPatterns.any { it.matches(packageName) }
        is PredicateExpr.HaveSimpleNameEndingWith -> aClass.name?.endsWith(predicate.suffix)
        is PredicateExpr.HaveSimpleNameNotEndingWith -> aClass.name?.endsWith(predicate.suffix)?.not()
        is PredicateExpr.AreInterfaces -> aClass.isInterface == predicate.expected
        is PredicateExpr.AreEnums -> aClass.isEnum == predicate.expected
        is PredicateExpr.AreRecords -> aClass.isRecord == predicate.expected
        is PredicateExpr.AreMetaAnnotatedWith -> aClass.metaAnnotationState(predicate.qualifiedName)
            ?.let { isMetaAnnotated -> isMetaAnnotated == predicate.expected }
        is PredicateExpr.And -> {
            val left = evaluatePredicate(aClass, packageName, predicate.left) ?: return null
            val right = evaluatePredicate(aClass, packageName, predicate.right) ?: return null
            left && right
        }
        is PredicateExpr.Or -> {
            val left = evaluatePredicate(aClass, packageName, predicate.left) ?: return null
            val right = evaluatePredicate(aClass, packageName, predicate.right) ?: return null
            left || right
        }
    }

    private fun PsiClass.annotationMatch(qualifiedName: String): Boolean? = DeclarationAnnotationFacts.isAnnotatedWith(this, qualifiedName)

    private fun evaluateCondition(
        aClass: PsiClass,
        packageName: String,
        condition: ConditionExpr,
    ): List<ClassConditionViolation>? = when (condition) {
        is ConditionExpr.Leaf -> null
        is ConditionExpr.BeAnnotatedWith -> {
            val annotated = aClass.annotationMatch(condition.qualifiedName) ?: return null
            if (annotated == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingAnnotation(condition.qualifiedName))
            } else {
                listOf(ClassConditionViolation.ForbiddenAnnotation(condition.qualifiedName))
            }
        }
        is ConditionExpr.ResideInPackages -> if (condition.compiledPatterns.any { it.matches(packageName) }) {
            emptyList()
        } else {
            listOf(ClassConditionViolation.OutsidePackages(condition.patterns))
        }
        is ConditionExpr.HaveSimpleNameEndingWith -> {
            val endsWith = aClass.name?.endsWith(condition.suffix) ?: return null
            if (endsWith == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingSuffix(condition.suffix))
            } else {
                listOf(ClassConditionViolation.ForbiddenSuffix(condition.suffix))
            }
        }
        is ConditionExpr.BeInterfaces -> if (aClass.isInterface == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeInterface)
        } else {
            listOf(ClassConditionViolation.MustNotBeInterface)
        }
        is ConditionExpr.BeEnums -> if (aClass.isEnum == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeEnum)
        } else {
            listOf(ClassConditionViolation.MustNotBeEnum)
        }
        is ConditionExpr.BeRecords -> if (aClass.isRecord == condition.required) {
            emptyList()
        } else if (condition.required) {
            listOf(ClassConditionViolation.MustBeRecord)
        } else {
            listOf(ClassConditionViolation.MustNotBeRecord)
        }
        is ConditionExpr.HaveModifier -> {
            val hasModifier = aClass.hasModifier(condition.modifier)
            if (hasModifier == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingModifier(condition.modifier))
            } else {
                listOf(ClassConditionViolation.ForbiddenModifier(condition.modifier))
            }
        }
        is ConditionExpr.BeMetaAnnotatedWith -> {
            val isMetaAnnotated = aClass.metaAnnotationState(condition.qualifiedName) ?: return null
            if (isMetaAnnotated == condition.required) {
                emptyList()
            } else if (condition.required) {
                listOf(ClassConditionViolation.MissingMetaAnnotation(condition.qualifiedName))
            } else {
                listOf(ClassConditionViolation.ForbiddenMetaAnnotation(condition.qualifiedName))
            }
        }
        is ConditionExpr.BeAssignableTo -> {
            val targetClass = JavaPsiFacade.getInstance(aClass.project).findClass(condition.qualifiedName, aClass.resolveScope)
                ?: return null
            val assignable = aClass.qualifiedName == condition.qualifiedName || (isAssignableTo(aClass, targetClass) ?: return null)
            if (assignable) {
                emptyList()
            } else {
                listOf(ClassConditionViolation.MissingAssignableType(condition.qualifiedName))
            }
        }
        is ConditionExpr.And -> {
            val left = evaluateCondition(aClass, packageName, condition.left) ?: return null
            val right = evaluateCondition(aClass, packageName, condition.right) ?: return null
            left + right
        }
        is ConditionExpr.AccessField,
        is ConditionExpr.CallMethod,
        is ConditionExpr.CallConstructor,
        is ConditionExpr.Or,
        -> null
    }

    private fun PsiClass.hasModifier(modifier: ClassModifier): Boolean = when (modifier) {
        ClassModifier.FINAL -> hasModifierProperty(PsiModifier.FINAL)
    }
}

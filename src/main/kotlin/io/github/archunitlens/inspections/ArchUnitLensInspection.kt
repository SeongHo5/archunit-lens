package io.github.archunitlens.inspections

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiDeconstructionPattern
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiField
import com.intellij.psi.PsiForeachStatement
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiInstanceOfExpression
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiModifierList
import com.intellij.psi.PsiNameHelper
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiResourceList
import com.intellij.psi.PsiSwitchExpression
import com.intellij.psi.PsiSwitchStatement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiTypeTestPattern
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnnotationExclusivityRule
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassMetaAnnotationRule
import io.github.archunitlens.rules.ClassNameSuffixRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.ForbiddenAnnotationRule
import io.github.archunitlens.rules.InterfaceNamingRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.MethodMetaAnnotationRule
import io.github.archunitlens.rules.NoClassesCodeAccessRule
import io.github.archunitlens.rules.PackageDependencyBanRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.evaluator.ClassPredicateEvaluationCache
import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator
import io.github.archunitlens.rules.evaluator.DependencyEvidence
import io.github.archunitlens.rules.evaluator.DependencyEvidenceCollector
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.rules.evaluator.ImplicitMembers
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.rules.evaluator.PackageInfoFacts
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.rules.jvmBinaryName
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.ArchUnitLensSettingsState

/**
 * Reports supported ArchUnit rule violations directly in Java source files.
 *
 * This inspection intentionally handles only statically understood rule subsets.
 * ArchUnit tests remain the source of truth; warnings here are early feedback.
 */
class ArchUnitLensInspection : LocalInspectionTool() {
    override fun getShortName() = "ArchUnitLens"

    override fun getDisplayName() = ArchUnitLensBundle.message("inspection.display.name")

    override fun getGroupDisplayName() = ArchUnitLensBundle.message("inspection.group.name")

    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor = buildVisitor(holder, ClassHierarchySession())

    /** [hierarchySession] memoizes class hierarchy facts for this visitor only; it holds PSI and must not outlive it. */
    internal fun buildVisitor(holder: ProblemsHolder, hierarchySession: ClassHierarchySession): PsiElementVisitor {
        // The offline inspection results viewer re-runs local inspections without waiting for smart mode.
        if (DumbService.isDumb(holder.project)) return PsiElementVisitor.EMPTY_VISITOR
        val javaFile = holder.file as? PsiJavaFile ?: return PsiElementVisitor.EMPTY_VISITOR
        val virtualFile = javaFile.virtualFile ?: return PsiElementVisitor.EMPTY_VISITOR
        if (!ProjectFileIndex.getInstance(holder.project).isInJavaSourceRoot(virtualFile)) return PsiElementVisitor.EMPTY_VISITOR
        val packageName = javaFile.packageName
        val settings = service<ArchUnitLensSettings>().state
        val rules = holder.project
            .service<ArchRuleProjectService>()
            .rulesForPackage(packageName)
            .filter { it.isEnabledBy(settings) }

        val dependencyRules = rules.filterIsInstance<PackageDependencyBanRule>()
        // Only a file in a package that a dependency rule applies to collects dependencies, so no other file resolves for them.
        val dependencies = dependencyRules.takeIf { it.isNotEmpty() }
            ?.let { DependencyEvidenceCollector(DependencyReporter(holder, it)::report) }
        val suffixRules = rules.filterIsInstance<ClassNameSuffixRule>()
        val annotationRules = rules.filterIsInstance<ForbiddenAnnotationRule>()
        val annotationExclusivityRules = rules.filterIsInstance<AnnotationExclusivityRule>()
        val interfaceNamingRules = rules.filterIsInstance<InterfaceNamingRule>()
        val classMetaAnnotationRules = rules.filterIsInstance<ClassMetaAnnotationRule>()
        val methodMetaAnnotationRules = rules.filterIsInstance<MethodMetaAnnotationRule>()
        val memberConventionRules = rules.filterIsInstance<MemberConventionRule>()
        val classConventionRules = rules.filterIsInstance<ClassConventionRule>()
        val codeAccessRules = rules.filterIsInstance<NoClassesCodeAccessRule>()
        val fieldAccessRulesByName = codeAccessRules
            .flatMap { rule -> rule.condition.codeAccessLeaves().filterIsInstance<ConditionExpr.AccessField>().map { rule to it } }
            .groupBy { it.second.fieldName }
        val methodCallRulesByName = codeAccessRules
            .flatMap { rule -> rule.condition.codeAccessLeaves().filterIsInstance<ConditionExpr.CallMethod>().map { rule to it } }
            .groupBy { it.second.methodName }
        val constructorCallRules = codeAccessRules
            .flatMap { rule -> rule.condition.codeAccessLeaves().filterIsInstance<ConditionExpr.CallConstructor>().map { rule to it } }
        val constructorCallRulesByClassName = constructorCallRules.groupBy { (_, condition) ->
            condition.ownerQualifiedName.substringAfterLast('.').substringAfterLast('$')
        }
        val codeAccessReporter = CodeAccessReporter(holder)
        val memberClassPredicateCache = ClassPredicateEvaluationCache { aClass, classPackageName, predicate ->
            ClassSubjectEvaluator.matchesPredicate(aClass, classPackageName, predicate, hierarchySession)
        }

        return object : JavaElementVisitor() {
            override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                if (expression !is PsiMethodReferenceExpression) dependencies?.visitReferenceExpression(expression)
                if (expression.parent is PsiMethodCallExpression) return
                if (PsiTreeUtil.getParentOfType(expression, PsiImportStatement::class.java) != null) return
                val candidates = fieldAccessRulesByName[expression.referenceName] ?: return
                val access = ExactCodeAccessEvaluator.resolveFieldAccess(expression) ?: return
                candidates
                    .filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, access) }
                    .forEach { (rule, condition) ->
                        codeAccessReporter.record(
                            rule,
                            condition,
                            expression.referenceNameElement ?: expression,
                            ArchUnitViolation.ForbiddenFieldAccess(rule, condition),
                        )
                    }
            }

            override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                dependencies?.visitMethodCallExpression(expression)
                val referenceName = expression.methodExpression.referenceName
                if (referenceName == "this" || referenceName == "super") {
                    if (constructorCallRules.isEmpty()) return
                    val call = ExactCodeAccessEvaluator.resolveExplicitConstructorCall(expression) ?: return
                    constructorCallRules
                        .filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
                        .forEach { (rule, condition) ->
                            codeAccessReporter.record(
                                rule,
                                condition,
                                expression.methodExpression.referenceNameElement ?: expression.methodExpression,
                                ArchUnitViolation.ForbiddenConstructorCall(rule, condition),
                            )
                        }
                    return
                }
                val candidates = methodCallRulesByName[referenceName] ?: return
                val call = ExactCodeAccessEvaluator.resolveMethodCall(expression) ?: return
                candidates
                    .filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
                    .forEach { (rule, condition) ->
                        codeAccessReporter.record(
                            rule,
                            condition,
                            expression.methodExpression.referenceNameElement ?: expression.methodExpression,
                            ArchUnitViolation.ForbiddenMethodCall(rule, condition),
                        )
                    }
            }

            override fun visitNewExpression(expression: PsiNewExpression) {
                dependencies?.visitNewExpression(expression)
                if (expression.anonymousClass != null) return
                val classReference = expression.classReference ?: return
                val candidates = constructorCallRulesByClassName[classReference.referenceName] ?: return
                val call = ExactCodeAccessEvaluator.resolveNewExpression(expression) ?: return
                candidates
                    .filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
                    .forEach { (rule, condition) ->
                        codeAccessReporter.record(
                            rule,
                            condition,
                            classReference.referenceNameElement ?: classReference,
                            ArchUnitViolation.ForbiddenConstructorCall(rule, condition),
                        )
                    }
            }

            override fun visitMethodReferenceExpression(expression: PsiMethodReferenceExpression) {
                dependencies?.visitMethodReferenceExpression(expression)
                super.visitMethodReferenceExpression(expression)
            }

            override fun visitInstanceOfExpression(expression: PsiInstanceOfExpression) {
                dependencies?.visitInstanceOfExpression(expression)
            }

            override fun visitClassObjectAccessExpression(expression: PsiClassObjectAccessExpression) {
                dependencies?.visitClassObjectAccessExpression(expression)
            }

            override fun visitResourceList(resourceList: PsiResourceList) {
                dependencies?.visitResourceList(resourceList)
            }

            override fun visitForeachStatement(statement: PsiForeachStatement) {
                dependencies?.visitForeachStatement(statement)
            }

            override fun visitSwitchStatement(statement: PsiSwitchStatement) {
                dependencies?.visitSwitchStatement(statement)
            }

            override fun visitSwitchExpression(expression: PsiSwitchExpression) {
                dependencies?.visitSwitchExpression(expression)
            }

            override fun visitDeconstructionPattern(pattern: PsiDeconstructionPattern) {
                dependencies?.visitDeconstructionPattern(pattern)
            }

            override fun visitTypeTestPattern(pattern: PsiTypeTestPattern) {
                dependencies?.visitTypeTestPattern(pattern)
            }

            override fun visitRecordComponent(recordComponent: PsiRecordComponent) {
                dependencies?.visitRecordComponent(recordComponent)
            }

            override fun visitClass(aClass: PsiClass) {
                if (aClass is PsiTypeParameter) return
                dependencies?.visitClass(aClass)
                if (aClass is PsiAnonymousClass) {
                    reportAnonymousClass(aClass)
                    return
                }
                val nameIdentifier = aClass.nameIdentifier ?: return
                val className = aClass.name ?: return
                classConventionRules
                    .filter { ClassSubjectEvaluator.matches(it, aClass, packageName, hierarchySession) }
                    .forEach { rule ->
                        ClassSubjectEvaluator.violations(rule, aClass, packageName, hierarchySession).forEach { detail ->
                            val violation = ArchUnitViolation.ClassConvention(rule, detail)
                            holder.registerProblem(
                                nameIdentifier,
                                violation.problemMessage(),
                                *violation.quickFixes(aClass::acceptsAppendedSuffix),
                            )
                        }
                    }
                suffixRules
                    .firstOrNull { ClassSubjectEvaluator.isMissingRequiredSuffix(aClass, it) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.MissingClassNameSuffix(rule, rule.requiredSuffix)
                        holder.registerProblem(
                            nameIdentifier,
                            violation.problemMessage(),
                            *violation.quickFixes(aClass::acceptsAppendedSuffix),
                        )
                    }
                interfaceNamingRules
                    .filter { className.endsWith(it.requiredSuffix) }
                    .firstOrNull { ClassSubjectEvaluator.isMissingInterface(aClass) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.MissingInterface(rule)
                        holder.registerProblem(
                            nameIdentifier,
                            violation.problemMessage(),
                            *violation.quickFixes(),
                        )
                    }
                reportImplicitMembers(aClass)
                interfaceNamingRules
                    .filter {
                        aClass.isInterface &&
                            className.endsWith(it.requiredSuffix)
                    }
                    .firstOrNull { rule -> ClassSubjectEvaluator.isMissingAssignableType(aClass, rule, hierarchySession) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.MissingAssignableType(rule, rule.assignableToQualifiedName)
                        holder.registerProblem(
                            nameIdentifier,
                            violation.problemMessage(),
                            *violation.quickFixes(),
                        )
                    }
            }

            override fun visitPackageStatement(statement: PsiPackageStatement) {
                dependencies?.visitPackageStatement(statement)
                if (classConventionRules.isEmpty() && suffixRules.isEmpty()) return
                if (!PackageInfoFacts.isCompiledToClass(statement)) return
                val anchor = statement.packageReference ?: return
                val target = ViolationTarget.PackageInfo(packageName)
                classConventionRules
                    .filter { PackageInfoFacts.matches(it, packageName) }
                    .forEach { rule ->
                        PackageInfoFacts.violations(rule, packageName).forEach { detail ->
                            reportUndeclared(anchor, ArchUnitViolation.ClassConvention(rule, detail), target)
                        }
                    }
                suffixRules
                    .firstOrNull(PackageInfoFacts::isMissingRequiredSuffix)
                    ?.let { rule ->
                        reportUndeclared(anchor, ArchUnitViolation.MissingClassNameSuffix(rule, rule.requiredSuffix), target)
                    }
            }

            /** ArchUnit checks an anonymous class like a named one; its simple name is empty. */
            private fun reportAnonymousClass(aClass: PsiAnonymousClass) {
                if (classConventionRules.isEmpty() && suffixRules.isEmpty()) return
                val violations = buildList<ArchUnitViolation> {
                    classConventionRules
                        .filter { ClassSubjectEvaluator.matches(it, aClass, packageName, hierarchySession) }
                        .forEach { rule ->
                            ClassSubjectEvaluator.violations(rule, aClass, packageName, hierarchySession)
                                .mapTo(this) { detail -> ArchUnitViolation.ClassConvention(rule, detail) }
                        }
                    suffixRules
                        .firstOrNull { ClassSubjectEvaluator.isMissingRequiredSuffix(aClass, it) }
                        ?.let { rule -> add(ArchUnitViolation.MissingClassNameSuffix(rule, rule.requiredSuffix)) }
                }
                if (violations.isEmpty()) return
                val anchor = if (aClass is PsiEnumConstantInitializer) {
                    aClass.lBrace
                } else {
                    aClass.baseClassReference.takeIf { it.isPhysical } ?: aClass.lBrace
                } ?: return
                val enclosingClass = generateSequence(PsiTreeUtil.getParentOfType(aClass, PsiClass::class.java)) {
                    PsiTreeUtil.getParentOfType(it, PsiClass::class.java)
                }.firstOrNull { it !is PsiAnonymousClass }
                val target = ViolationTarget.AnonymousClass(
                    typeName = aClass.baseClassType.presentableText,
                    enclosingName = enclosingClass?.jvmBinaryName ?: enclosingClass?.name ?: packageName,
                )
                violations.forEach { reportUndeclared(anchor, it, target) }
            }

            /** Evaluates member rules on the members the language mandates without a declaration in [aClass]. */
            private fun reportImplicitMembers(aClass: PsiClass) {
                if (memberConventionRules.isEmpty()) return
                ImplicitMembers.of(aClass).forEach { implicit ->
                    memberConventionRules
                        .filter { MemberSubjectEvaluator.matches(it, implicit.member, packageName, memberClassPredicateCache::evaluate) }
                        .forEach { rule ->
                            MemberSubjectEvaluator.violations(rule, implicit.member).forEach { detail ->
                                reportUndeclared(
                                    implicit.anchor,
                                    ArchUnitViolation.MemberConvention(rule, detail),
                                    ViolationTarget.ImplicitMember(implicit.signature),
                                )
                            }
                        }
                }
            }

            private fun reportUndeclared(anchor: PsiElement, violation: ArchUnitViolation, target: ViolationTarget) {
                val undeclared = ArchUnitViolation.UndeclaredTarget(violation, target)
                holder.registerProblem(anchor, undeclared.problemMessage(), *undeclared.quickFixes())
            }

            override fun visitAnnotation(annotation: PsiAnnotation) {
                val annotationOwner = annotation.owner as? PsiModifierList ?: return
                val annotatedClass = annotationOwner.parent as? PsiClass ?: return
                val annotationName = annotation.qualifiedName ?: return
                annotationRules
                    .firstOrNull { ClassSubjectEvaluator.isForbiddenAnnotation(annotation, it) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.ForbiddenAnnotation(
                            rule,
                            annotationName,
                            ForbiddenAnnotationKind.CLASS_ANNOTATION,
                            rule.forbiddenAnnotationQualifiedName,
                        )
                        holder.registerProblem(
                            annotation,
                            violation.problemMessage(),
                            *violation.quickFixes(),
                        )
                    }
                annotationExclusivityRules
                    .firstOrNull { rule -> ClassSubjectEvaluator.isForbiddenAnnotation(annotation, rule, annotatedClass) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.ForbiddenAnnotation(
                            rule,
                            annotationName,
                            ForbiddenAnnotationKind.CLASS_ANNOTATION,
                            rule.forbiddenAnnotationQualifiedName,
                        )
                        holder.registerProblem(
                            annotation,
                            violation.problemMessage(),
                            *violation.quickFixes(),
                        )
                    }
                classMetaAnnotationRules
                    .filter { annotatedClass.isInterface }
                    .firstOrNull { rule -> ClassSubjectEvaluator.isForbiddenMetaAnnotation(annotation, rule) }
                    ?.let { rule ->
                        val violation = ArchUnitViolation.ForbiddenAnnotation(
                            rule,
                            annotationName,
                            ForbiddenAnnotationKind.CLASS_META_ANNOTATION,
                            rule.forbiddenMetaAnnotationQualifiedName,
                        )
                        holder.registerProblem(
                            annotation,
                            violation.problemMessage(),
                            *violation.quickFixes(),
                        )
                    }
            }

            override fun visitMethod(method: PsiMethod) {
                dependencies?.visitMethod(method)
                if (!method.isConstructor) {
                    memberConventionRules
                        .filter { it.subject == MemberSubjectKind.Methods }
                        .filter {
                            MemberSubjectEvaluator.matches(
                                it,
                                method,
                                packageName,
                                memberClassPredicateCache::evaluate,
                            )
                        }
                        .forEach { rule ->
                            MemberSubjectEvaluator.violations(rule, method).forEach { detail ->
                                val violation = ArchUnitViolation.MemberConvention(rule, detail)
                                holder.registerProblem(
                                    method.nameIdentifier ?: method,
                                    violation.problemMessage(),
                                    *violation.quickFixes(),
                                )
                            }
                        }
                } else {
                    memberConventionRules
                        .filter { it.subject == MemberSubjectKind.Constructors }
                        .filter {
                            MemberSubjectEvaluator.matches(
                                it,
                                method,
                                packageName,
                                memberClassPredicateCache::evaluate,
                            )
                        }
                        .forEach { rule ->
                            MemberSubjectEvaluator.violations(rule, method).forEach { detail ->
                                val violation = ArchUnitViolation.MemberConvention(rule, detail)
                                holder.registerProblem(
                                    method.nameIdentifier ?: method,
                                    violation.problemMessage(),
                                    *violation.quickFixes(),
                                )
                            }
                        }
                }
                if (method.containingClass?.isInterface != true) return
                method.modifierList.annotations.forEach { annotation ->
                    val annotationName = annotation.qualifiedName ?: return@forEach
                    methodMetaAnnotationRules
                        .firstOrNull { rule -> ClassSubjectEvaluator.isForbiddenMetaAnnotation(annotation, rule) }
                        ?.let { rule ->
                            val violation = ArchUnitViolation.ForbiddenAnnotation(
                                rule,
                                annotationName,
                                ForbiddenAnnotationKind.METHOD_META_ANNOTATION,
                                rule.forbiddenMetaAnnotationQualifiedName,
                            )
                            holder.registerProblem(
                                annotation,
                                violation.problemMessage(),
                                *violation.quickFixes(),
                            )
                        }
                }
            }

            override fun visitField(field: PsiField) {
                dependencies?.visitField(field)
                memberConventionRules
                    .filter { it.subject == MemberSubjectKind.Fields }
                    .filter {
                        MemberSubjectEvaluator.matches(
                            it,
                            field,
                            packageName,
                            memberClassPredicateCache::evaluate,
                        )
                    }
                    .forEach { rule ->
                        MemberSubjectEvaluator.violations(rule, field).forEach { detail ->
                            val violation = ArchUnitViolation.MemberConvention(rule, detail)
                            holder.registerProblem(
                                field.nameIdentifier ?: field,
                                violation.problemMessage(),
                                *violation.quickFixes(),
                            )
                        }
                    }
            }
        }
    }
}

/**
 * Reports each dependency on every rule whose target packages it matches, at most once per element and rule. All
 * rules share one collection, so each element is resolved once however many rules apply.
 */
private class DependencyReporter(
    private val holder: ProblemsHolder,
    private val rules: List<PackageDependencyBanRule>,
) {
    private val matchesByPackage = HashMap<String, List<Pair<PackageDependencyBanRule, String>>>()
    private val reported = HashSet<Pair<PsiElement, PackageDependencyBanRule>>()

    fun report(evidence: DependencyEvidence) {
        val matches = matchesByPackage.getOrPut(evidence.target.packageName) {
            rules.mapNotNull { rule ->
                ClassSubjectEvaluator.matchedForbiddenDependencyPattern(rule, evidence.target.packageName)?.let { rule to it }
            }
        }
        matches.forEach { (rule, pattern) ->
            if (!reported.add(evidence.anchor to rule)) return@forEach
            val violation = ArchUnitViolation.ForbiddenDependency(rule, evidence.target.name, pattern, evidence.category)
            holder.registerProblem(evidence.anchor, violation.problemMessage(), *violation.quickFixes())
        }
    }
}

/** A suffix such as `-Impl` would rename the class to a name that is not a Java identifier at the file's language level. */
private fun PsiClass.acceptsAppendedSuffix(suffix: String): Boolean {
    val currentName = name ?: return false
    return PsiNameHelper.getInstance(project).isIdentifier(currentName + suffix, PsiUtil.getLanguageLevel(this))
}

private class CodeAccessReporter(
    private val holder: ProblemsHolder,
) {
    private val observationsByClass = mutableMapOf<PsiClass, MutableMap<NoClassesCodeAccessRule, MutableList<CodeAccessObservation>>>()

    fun record(
        rule: NoClassesCodeAccessRule,
        condition: ConditionExpr,
        element: PsiElement,
        violation: ArchUnitViolation,
    ) {
        val sourceClass = PsiTreeUtil.getParentOfType(element, PsiClass::class.java) ?: return
        val observations = observationsByClass
            .getOrPut(sourceClass, ::mutableMapOf)
            .getOrPut(rule, ::mutableListOf)
        if (observations.none { it.condition == condition && it.element === element }) {
            observations += CodeAccessObservation(condition, element, violation)
        }

        val matchedConditions = observations.mapTo(mutableSetOf()) { it.condition }
        val contributingConditions = rule.condition.contributingCodeAccessConditions(matchedConditions) ?: return
        observations
            .filter { !it.reported && it.condition in contributingConditions }
            .forEach { observation ->
                observation.reported = true
                holder.registerProblem(
                    observation.element,
                    observation.violation.problemMessage(),
                    *observation.violation.quickFixes(),
                )
            }
    }
}

private data class CodeAccessObservation(
    val condition: ConditionExpr,
    val element: PsiElement,
    val violation: ArchUnitViolation,
    var reported: Boolean = false,
)

private fun LiveArchRule.isEnabledBy(
    settings: ArchUnitLensSettingsState,
): Boolean = when (this) {
    is ClassNameSuffixRule -> settings.classNamingRulesEnabled
    is ClassConventionRule -> predicate.isEnabledBy(settings) && condition.isEnabledBy(settings)
    is PackageDependencyBanRule -> settings.dependencyRulesEnabled
    is ForbiddenAnnotationRule,
    is AnnotationExclusivityRule,
    is ClassMetaAnnotationRule,
    is MethodMetaAnnotationRule,
    -> settings.annotationRulesEnabled
    is MemberConventionRule -> settings.memberDeclarationRulesEnabled
    is InterfaceNamingRule -> settings.interfaceRulesEnabled
    is NoClassesCodeAccessRule -> settings.dependencyRulesEnabled
}

private fun ConditionExpr.codeAccessLeaves(): List<ConditionExpr> = when (this) {
    is ConditionExpr.And -> left.codeAccessLeaves() + right.codeAccessLeaves()
    is ConditionExpr.Or -> left.codeAccessLeaves() + right.codeAccessLeaves()
    else -> listOf(this)
}

private fun ConditionExpr.contributingCodeAccessConditions(matched: Set<ConditionExpr>): Set<ConditionExpr>? = when (this) {
    is ConditionExpr.AccessField,
    is ConditionExpr.CallMethod,
    is ConditionExpr.CallConstructor,
    -> setOf(this).takeIf { this in matched }
    is ConditionExpr.And -> {
        val leftContributors = left.contributingCodeAccessConditions(matched)
        val rightContributors = right.contributingCodeAccessConditions(matched)
        if (leftContributors != null && rightContributors != null) leftContributors + rightContributors else null
    }
    is ConditionExpr.Or -> listOfNotNull(
        left.contributingCodeAccessConditions(matched),
        right.contributingCodeAccessConditions(matched),
    ).takeIf { it.isNotEmpty() }?.flatten()?.toSet()
    else -> null
}

private fun PredicateExpr.isEnabledBy(settings: ArchUnitLensSettingsState): Boolean = when (this) {
    PredicateExpr.All -> true
    is PredicateExpr.Leaf -> false
    is PredicateExpr.AreAnnotatedWith,
    is PredicateExpr.AreNotAnnotatedWith,
    is PredicateExpr.AreMetaAnnotatedWith,
    -> settings.annotationRulesEnabled
    is PredicateExpr.ResideInPackages,
    is PredicateExpr.ResideOutsideOfPackages,
    is PredicateExpr.HaveSimpleNameEndingWith,
    is PredicateExpr.HaveSimpleNameNotEndingWith,
    is PredicateExpr.HaveSimpleName,
    is PredicateExpr.HaveSimpleNameStartingWith,
    is PredicateExpr.HaveSimpleNameContaining,
    is PredicateExpr.HaveFullyQualifiedName,
    is PredicateExpr.HaveNameMatching,
    -> settings.classNamingRulesEnabled
    is PredicateExpr.AreInterfaces,
    is PredicateExpr.AreEnums,
    is PredicateExpr.AreRecords,
    is PredicateExpr.HavePosition,
    is PredicateExpr.HaveVisibility,
    is PredicateExpr.HaveModifier,
    is PredicateExpr.AreAssignableTo,
    is PredicateExpr.AreAssignableFrom,
    is PredicateExpr.AreAnnotations,
    is PredicateExpr.Implement,
    -> settings.interfaceRulesEnabled
    is PredicateExpr.And -> left.isEnabledBy(settings) && right.isEnabledBy(settings)
    is PredicateExpr.Or -> left.isEnabledBy(settings) && right.isEnabledBy(settings)
}

private fun ConditionExpr.isEnabledBy(settings: ArchUnitLensSettingsState): Boolean = when (this) {
    is ConditionExpr.Leaf -> false
    is ConditionExpr.BeAnnotatedWith -> settings.annotationRulesEnabled
    is ConditionExpr.ResideInPackages,
    is ConditionExpr.ResideOutsideOfPackages,
    is ConditionExpr.HaveSimpleNameEndingWith,
    is ConditionExpr.HaveSimpleName,
    is ConditionExpr.HaveSimpleNameStartingWith,
    is ConditionExpr.HaveSimpleNameContaining,
    is ConditionExpr.HaveFullyQualifiedName,
    is ConditionExpr.HaveNameMatching,
    -> settings.classNamingRulesEnabled
    is ConditionExpr.BeInterfaces,
    is ConditionExpr.BeEnums,
    is ConditionExpr.BeRecords,
    is ConditionExpr.HavePosition,
    is ConditionExpr.HaveVisibility,
    is ConditionExpr.HaveModifier,
    is ConditionExpr.BeAssignableTo,
    is ConditionExpr.BeAssignableFrom,
    is ConditionExpr.Implement,
    -> settings.interfaceRulesEnabled
    is ConditionExpr.BeMetaAnnotatedWith -> settings.annotationRulesEnabled
    is ConditionExpr.And -> left.isEnabledBy(settings) && right.isEnabledBy(settings)
    is ConditionExpr.AccessField,
    is ConditionExpr.CallMethod,
    is ConditionExpr.CallConstructor,
    -> settings.dependencyRulesEnabled
    is ConditionExpr.Or -> left.isEnabledBy(settings) && right.isEnabledBy(settings)
}

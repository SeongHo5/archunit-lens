package io.github.archunitlens.inspections

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalInspectionToolSession
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.codeInspection.SuppressQuickFix
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.Key
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiCatchSection
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiEnumConstantInitializer
import com.intellij.psi.PsiExpressionList
import com.intellij.psi.PsiField
import com.intellij.psi.PsiForeachStatement
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiInstanceOfExpression
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiMethodReferenceExpression
import com.intellij.psi.PsiModifierListOwner
import com.intellij.psi.PsiNameHelper
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiPattern
import com.intellij.psi.PsiRecordComponent
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiResourceExpression
import com.intellij.psi.PsiResourceList
import com.intellij.psi.PsiResourceVariable
import com.intellij.psi.PsiSwitchExpression
import com.intellij.psi.PsiSwitchStatement
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.PsiTypeTestPattern
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PsiUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionEvidence
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.ImportedClasses
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.VersionBehaviorTable
import io.github.archunitlens.rules.conditionEvidence
import io.github.archunitlens.rules.evaluator.ArrayTypeFacts
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.evaluator.ClassPredicateEvaluationCache
import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator
import io.github.archunitlens.rules.evaluator.ConstantConditionBranches
import io.github.archunitlens.rules.evaluator.DeclarationAnnotationCache
import io.github.archunitlens.rules.evaluator.DependencyCategory
import io.github.archunitlens.rules.evaluator.DependencyEvidence
import io.github.archunitlens.rules.evaluator.DependencyEvidenceCollector
import io.github.archunitlens.rules.evaluator.DependencyTarget
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.rules.evaluator.ImplicitMembers
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.rules.evaluator.MetaAnnotationFacts
import io.github.archunitlens.rules.evaluator.PackageInfoFacts
import io.github.archunitlens.rules.evaluator.ResolvedConstructorCall
import io.github.archunitlens.rules.evaluator.codeOrigin
import io.github.archunitlens.rules.evaluator.countsGeneratedAccesses
import io.github.archunitlens.rules.evaluator.countsTypeReferences
import io.github.archunitlens.rules.evaluator.includes
import io.github.archunitlens.rules.evaluator.isCountedBy
import io.github.archunitlens.rules.evaluator.isStaticInitializer
import io.github.archunitlens.rules.evaluator.matches
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.rules.jvmBinaryName
import io.github.archunitlens.rules.leaves
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import io.github.archunitlens.settings.archUnitLensSettingsFor
import java.util.IdentityHashMap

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

    /**
     * Returns the platform actions, each unavailable on the package statement (see [PackageStatementSuppressGuard]), and the action
     * of [PackageStatementSuppressor], which is available there only. The array must not depend on [element]: the Inspect Code
     * results view reuses the array of one element for every element of the tool.
     */
    override fun getBatchSuppressActions(element: PsiElement?): Array<SuppressQuickFix> = super.getBatchSuppressActions(element).map(PackageStatementSuppressGuard::guard).toTypedArray()

    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor = buildVisitor(holder, ClassHierarchySession())

    /**
     * An editor pass collects the verdicts it withholds for the evaluation status of the file (#182), which
     * [inspectionFinished] hands to [EvaluationStatusStore]. A batch run, such as Inspect Code, collects nothing.
     */
    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
        session: LocalInspectionToolSession,
    ): PsiElementVisitor {
        if (!isOnTheFly) return buildVisitor(holder, isOnTheFly)
        val withheld = WithheldVerdictCollector()
        val visitor = buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
        if (visitor !== PsiElementVisitor.EMPTY_VISITOR) session.putUserData(WITHHELD_VERDICTS, withheld)
        return visitor
    }

    /** Called after the pass visited every element of its range; a cancelled pass never gets here and records nothing. */
    override fun inspectionFinished(
        session: LocalInspectionToolSession,
        problemsHolder: ProblemsHolder,
    ) {
        val withheld = session.getUserData(WITHHELD_VERDICTS) ?: return
        session.putUserData(WITHHELD_VERDICTS, null)
        problemsHolder.project.service<EvaluationStatusStore>().recordPass(session.file, session.restrictRange, withheld)
    }

    /**
     * [hierarchySession] memoizes class hierarchy facts and [removedCode] the constant conditions for this visitor only;
     * both hold PSI and must not outlive it.
     *
     * [ruleFilter] restricts the visitor to the rules it accepts among those the editor evaluates on the file, so the
     * Rule Overview lists the warnings of one rule exactly as the editor reports them. With a filter that accepts none of
     * them, the visitor is [PsiElementVisitor.EMPTY_VISITOR].
     *
     * [withheld], which only an editor pass passes, collects the verdicts that the visitor cannot decide; the verdicts
     * and the warnings are the same with or without it.
     */
    internal fun buildVisitor(
        holder: ProblemsHolder,
        hierarchySession: ClassHierarchySession,
        removedCode: ConstantConditionBranches = ConstantConditionBranches(),
        ruleFilter: ((LiveArchRule) -> Boolean)? = null,
        withheld: WithheldVerdictCollector? = null,
    ): PsiElementVisitor {
        // The offline inspection results viewer re-runs local inspections without waiting for smart mode.
        if (DumbService.isDumb(holder.project)) return PsiElementVisitor.EMPTY_VISITOR
        val javaFile = holder.file as? PsiJavaFile ?: return PsiElementVisitor.EMPTY_VISITOR
        val virtualFile = javaFile.virtualFile ?: return PsiElementVisitor.EMPTY_VISITOR
        if (!ProjectFileIndex.getInstance(holder.project).isInJavaSourceRoot(virtualFile)) return PsiElementVisitor.EMPTY_VISITOR
        val packageName = javaFile.packageName
        val settings = archUnitLensSettingsFor(holder.project)
        val fileRules = holder.project
            .service<ArchRuleProjectService>()
            .fileRules(virtualFile, packageName)
        val rules = fileRules.discoveries
            .mapNotNull { it.liveRule }
            .filter { it.isEnabledBy(settings) }
            .filter { ruleFilter?.invoke(it) ?: true }
        if (ruleFilter != null && rules.isEmpty()) return PsiElementVisitor.EMPTY_VISITOR
        withheld?.appliedRules = AppliedRules.of(fileRules.discoveries, rules)
        val importsByRule = IdentityHashMap<LiveArchRule, ImportedClasses>()
        fun importsOf(rule: LiveArchRule): ImportedClasses = importsByRule.getOrPut(rule) { fileRules.importedClasses(rule) }

        val memberConventionRules = rules.filterIsInstance<MemberConventionRule>()
        val classRulesByEvidence = rules.filterIsInstance<ClassConventionRule>().groupBy { it.conditionEvidence }
        val classConventionRules = classRulesByEvidence[ConditionEvidence.DECLARATION].orEmpty()
        // The service keeps only the rules whose selector may select this package; the selector of a dependency rule is
        // evaluated on the class whose class file holds each dependency that its target counts.
        val dependencyRules = classRulesByEvidence[ConditionEvidence.DEPENDENCY].orEmpty()
        // Those of a layer rule are kept only for a package whose classes one of its constraints concerns.
        val layerRules = rules.filterIsInstance<LayerConventionRule>()
        // A rule with an `andShould` leaf is violated only by accesses in several places of one class, so its warnings
        // are registered while the class is visited (#287); any other rule's warning depends only on its own access.
        val (aggregateCodeAccessRules, accessLocalCodeAccessRules) = classRulesByEvidence[ConditionEvidence.CODE_ACCESS]
            .orEmpty()
            .partition { it.condition.combinesCodeAccesses() }
        val accessLocalCodeAccess = CodeAccessMatcher(accessLocalCodeAccessRules, removedCode)
        val aggregateCodeAccess = CodeAccessMatcher(aggregateCodeAccessRules, removedCode)
        val classSelection = ClassSelection { rule, aClass ->
            ClassSubjectEvaluator.selection(rule, aClass, packageName, hierarchySession, importsOf(rule))
        }

        /**
         * Whether the dependency [rule] selects [origin], the class whose class file holds a dependency, or for `null`
         * the `package-info` class of the file; `null` when its selector cannot be decided.
         */
        fun dependencySelection(rule: ClassConventionRule, origin: PsiClass?): Boolean? = if (origin != null) {
            classSelection.selection(rule) { origin }
        } else {
            javaFile.packageStatement?.let { PackageInfoFacts.selection(rule, it, packageName) } ?: false
        }

        /**
         * The violations of the declaration [rule] on [aClass]: none when the rule does not select the class, none when
         * javac writes no class file for it ([removedCode]), and none, collected as withheld, when the selector or
         * the condition cannot be decided.
         */
        fun classViolations(rule: ClassConventionRule, aClass: PsiClass): List<ClassConditionViolation> {
            val imports = importsOf(rule)
            val violations = when (ClassSubjectEvaluator.selection(rule, aClass, packageName, hierarchySession, imports)) {
                false -> emptyList()
                true -> ClassSubjectEvaluator.conditionViolations(rule, aClass, packageName, hierarchySession, imports)
                null -> null
            }
            if (violations?.isEmpty() == true || removedCode.isClassRemoved(aClass)) return emptyList()
            return violations ?: emptyList<ClassConditionViolation>().also { withheld?.withhold(rule, aClass) }
        }
        val reporter = ViolationReporter(holder)
        // Only a file in a package that a dependency or layer rule applies to collects dependencies, so no other file resolves
        // for them.
        val typeCountingRules = dependencyRules.filter { it.dependencyKind?.countsTypeReferences == true } + layerRules
        val catchCountingRules = typeCountingRules.filterTo(HashSet()) {
            fileRules.archUnitHas(VersionBehaviorTable.ArchUnitBehavior.CATCH_CLAUSE_DEPENDENCY, it)
        }

        /** Whether each ArchUnit that checks this file against [rule] is known to take every array type as `public`. */
        fun isArrayPublic(rule: ClassConventionRule): Boolean = fileRules.archUnitLacks(VersionBehaviorTable.ArchUnitBehavior.ARRAY_HAS_ELEMENT_VISIBILITY, rule)

        val dependencies = if (dependencyRules.isEmpty() && layerRules.isEmpty()) {
            null
        } else {
            val dependencyReporter = DependencyReporter(reporter, dependencyRules, removedCode, catchCountingRules, ::isArrayPublic, hierarchySession, ::dependencySelection, ::importsOf, withheld)
            val layerReporter = LayerDependencyReporter(reporter, layerRules, packageName, removedCode, catchCountingRules, hierarchySession, ::importsOf, withheld)
            // Without a rule that counts types, such as with access rules only, no declaration is read for dependencies, and
            // without one that counts the accesses javac generates, such as with dependency rules only, none is looked for.
            DependencyEvidenceCollector(
                { evidence ->
                    dependencyReporter.report(evidence)
                    layerReporter.report(evidence)
                },
                removedCode::isRemoved,
                isOriginSelected = { origin -> layerRules.isNotEmpty() || dependencyRules.any { dependencySelection(it, origin) != false } },
                typeReferences = typeCountingRules.isNotEmpty(),
                generatedAccesses = dependencyRules.any { it.dependencyKind?.countsGeneratedAccesses == true },
            )
        }
        // Without a rule whose ArchUnit reads catch clauses, as with ArchUnit 1.4, no catch clause is read or resolved.
        val catchDependencies = dependencies?.takeIf { catchCountingRules.isNotEmpty() }
        val memberClassPredicateCache = ClassPredicateEvaluationCache { aClass, classPackageName, predicate ->
            ClassSubjectEvaluator.matchesPredicate(aClass, classPackageName, predicate, hierarchySession)
        }
        // The member rules and the warnings of one declaration resolve its annotations once (#328).
        val declarationAnnotations = DeclarationAnnotationCache()

        /**
         * The violations of the member [rule] on [member], visited as [owner]: none when the rule does not select the
         * member, none when javac removes its class for a constant condition ([removedCode]), and none, collected as
         * withheld, when the selector or the condition cannot be decided.
         */
        fun memberViolations(rule: MemberConventionRule, member: PsiMember, owner: PsiElement): List<MemberConditionViolation> {
            val violations = when (MemberSubjectEvaluator.selection(rule, member, packageName, memberClassPredicateCache::evaluate, declarationAnnotations)) {
                false -> emptyList()
                true -> MemberSubjectEvaluator.conditionViolations(rule, member, declarationAnnotations)
                null -> null
            }
            if (violations?.isEmpty() == true || member.containingClass?.let(removedCode::isClassRemoved) == true) return emptyList()
            return violations ?: emptyList<MemberConditionViolation>().also { withheld?.withhold(rule, owner) }
        }

        return object : JavaElementVisitor() {
            override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                reporter.collect { reportFieldAccess(expression) }
            }

            override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                reporter.collect { reportMethodCall(expression) }
            }

            override fun visitNewExpression(expression: PsiNewExpression) {
                reporter.collect { reportNewExpression(expression) }
            }

            private fun reportFieldAccess(expression: PsiReferenceExpression) {
                if (expression !is PsiMethodReferenceExpression) dependencies?.visitReferenceExpression(expression)
                reportAccessLocalCodeAccess(expression, accessLocalCodeAccess.fieldAccess(expression))
            }

            private fun reportMethodCall(expression: PsiMethodCallExpression) {
                dependencies?.visitMethodCallExpression(expression)
                reportAccessLocalCodeAccess(expression, accessLocalCodeAccess.methodCall(expression))
            }

            private fun reportNewExpression(expression: PsiNewExpression) {
                dependencies?.visitNewExpression(expression)
                reportAccessLocalCodeAccess(expression, accessLocalCodeAccess.newExpression(expression))
            }

            /** Registers the [matches] of [access] whose rule selects the class whose code holds [access]. */
            private fun reportAccessLocalCodeAccess(access: PsiElement, matches: List<CodeAccessMatch>) {
                if (matches.isEmpty()) return
                val accessingClass by lazy(LazyThreadSafetyMode.NONE) { access.codeOrigin() }
                matches
                    .filter { selects(it.rule, access) { accessingClass } }
                    .forEach(::reportCodeAccess)
            }

            /**
             * Registers the [matches] of the accesses that javac generates into [aClass] whose rule selects [aClass],
             * found while visiting [owner].
             */
            private fun reportAccessLocalCodeAccess(aClass: PsiClass, owner: PsiElement, matches: List<CodeAccessMatch>) {
                matches
                    .filter { selects(it.rule, owner) { aClass } }
                    .forEach(::reportCodeAccess)
            }

            /** Whether [rule] selects the class whose code holds an access found while visiting [owner]. */
            private fun selects(rule: ClassConventionRule, owner: PsiElement, accessingClass: () -> PsiClass?): Boolean {
                val selected = classSelection.selection(rule, accessingClass)
                if (selected == null) withheld?.withhold(rule, owner)
                return selected == true
            }

            private fun reportCodeAccess(match: CodeAccessMatch) {
                reporter.report(match.anchor, match.violation)
            }

            /**
             * Registers the warnings of the aggregate code access rules that select [aClass] and that its own code
             * violates, on the accesses that contribute to the violation. A pass re-inspects every class around the code
             * it re-inspects, so these warnings never depend on which other elements of [aClass] the pass visits (#287).
             */
            private fun reportAggregateCodeAccess(aClass: PsiClass) {
                if (aggregateCodeAccess.isEmpty) return
                val matches = aggregateCodeAccess.ownCodeMatches(aClass)
                    .filter { selects(it.rule, aClass) { aClass } }
                if (matches.isEmpty()) return
                val contributingByRule = matches.groupBy(CodeAccessMatch::rule).mapValues { (rule, ruleMatches) ->
                    rule.condition.contributingCodeAccessConditions(ruleMatches.mapTo(HashSet(), CodeAccessMatch::condition)).orEmpty()
                }
                matches
                    .filter { it.condition in contributingByRule.getValue(it.rule) }
                    .forEach(::reportCodeAccess)
            }

            override fun visitMethodReferenceExpression(expression: PsiMethodReferenceExpression) {
                reporter.collect {
                    dependencies?.visitMethodReferenceExpression(expression)
                    reportFieldAccess(expression)
                }
            }

            override fun visitInstanceOfExpression(expression: PsiInstanceOfExpression) {
                reporter.collect { dependencies?.visitInstanceOfExpression(expression) }
            }

            override fun visitClassObjectAccessExpression(expression: PsiClassObjectAccessExpression) {
                reporter.collect { dependencies?.visitClassObjectAccessExpression(expression) }
            }

            override fun visitResourceList(resourceList: PsiResourceList) {
                reporter.collect {
                    dependencies?.visitResourceList(resourceList)
                    reportAccessLocalCodeAccess(resourceList, accessLocalCodeAccess.resourceCloses(resourceList))
                }
            }

            override fun visitCatchSection(section: PsiCatchSection) {
                reporter.collect { catchDependencies?.visitCatchSection(section) }
            }

            override fun visitForeachStatement(statement: PsiForeachStatement) {
                reporter.collect { dependencies?.visitForeachStatement(statement) }
            }

            override fun visitSwitchStatement(statement: PsiSwitchStatement) {
                reporter.collect { dependencies?.visitSwitchStatement(statement) }
            }

            override fun visitSwitchExpression(expression: PsiSwitchExpression) {
                reporter.collect { dependencies?.visitSwitchExpression(expression) }
            }

            override fun visitPattern(pattern: PsiPattern) {
                reporter.collect { dependencies?.visitPattern(pattern) }
            }

            override fun visitTypeTestPattern(pattern: PsiTypeTestPattern) {
                reporter.collect { dependencies?.visitTypeTestPattern(pattern) }
            }

            override fun visitRecordComponent(recordComponent: PsiRecordComponent) {
                reporter.collect { dependencies?.visitRecordComponent(recordComponent) }
            }

            override fun visitClass(aClass: PsiClass) {
                reporter.collect { reportClass(aClass) }
            }

            override fun visitPackageStatement(statement: PsiPackageStatement) {
                reporter.collect { reportPackageInfo(statement) }
            }

            override fun visitMethod(method: PsiMethod) {
                reporter.collect { reportMethod(method) }
            }

            override fun visitField(field: PsiField) {
                reporter.collect { reportField(field) }
            }

            private fun reportClass(aClass: PsiClass) {
                if (aClass is PsiTypeParameter) return
                dependencies?.visitClass(aClass)
                reportAccessLocalCodeAccess(aClass, aClass, accessLocalCodeAccess.implicitSuperCall(aClass))
                reportAggregateCodeAccess(aClass)
                if (aClass is PsiAnonymousClass) {
                    reportAnonymousClass(aClass)
                    reportImplicitMembers(aClass)
                    return
                }
                val nameIdentifier = aClass.nameIdentifier ?: return
                classConventionRules.forEach { rule ->
                    classViolations(rule, aClass).forEach { detail ->
                        reportClassConvention(aClass, nameIdentifier, rule, detail)
                    }
                }
                reportImplicitMembers(aClass)
            }

            private fun reportPackageInfo(statement: PsiPackageStatement) {
                dependencies?.visitPackageStatement(statement)
                if (classConventionRules.isEmpty()) return
                if (!PackageInfoFacts.isCompiledToClass(statement)) return
                val anchor = statement.packageReference ?: return
                val target = ViolationTarget.PackageInfo(packageName)
                classConventionRules.forEach { rule ->
                    packageInfoViolations(rule, statement).forEach { detail ->
                        reportUndeclared(anchor, ArchUnitViolation.ClassConvention(rule, detail), target)
                    }
                }
            }

            /** [classViolations] of `package-info`, which [statement] declares. */
            private fun packageInfoViolations(rule: ClassConventionRule, statement: PsiPackageStatement): List<ClassConditionViolation> {
                val selected = PackageInfoFacts.selection(rule, statement, packageName)
                if (selected != true) {
                    if (selected == null) withheld?.withhold(rule, statement)
                    return emptyList()
                }
                return PackageInfoFacts.conditionViolations(rule, statement, packageName)
                    ?: emptyList<ClassConditionViolation>().also { withheld?.withhold(rule, statement) }
            }

            /** ArchUnit checks an anonymous class like a named one; its simple name is empty. */
            private fun reportAnonymousClass(aClass: PsiAnonymousClass) {
                if (classConventionRules.isEmpty()) return
                val violations = buildList<ArchUnitViolation> {
                    classConventionRules.forEach { rule ->
                        classViolations(rule, aClass).mapTo(this) { detail -> ArchUnitViolation.ClassConvention(rule, detail) }
                    }
                }
                if (violations.isEmpty()) return
                val anchor = ImplicitMembers.anonymousClassAnchor(aClass) ?: return
                val target = ViolationTarget.AnonymousClass(aClass.baseClassType.presentableText, anonymousClassEnclosingName(aClass))
                violations.forEach { reportUndeclared(anchor, it, target) }
            }

            private fun anonymousClassEnclosingName(aClass: PsiAnonymousClass): String {
                val enclosingClass = generateSequence(PsiTreeUtil.getParentOfType(aClass, PsiClass::class.java)) {
                    PsiTreeUtil.getParentOfType(it, PsiClass::class.java)
                }.firstOrNull { it !is PsiAnonymousClass }
                return enclosingClass?.jvmBinaryName ?: enclosingClass?.name ?: packageName
            }

            /** Evaluates member rules on the members and the static initializer that [aClass] has without a declaration. */
            private fun reportImplicitMembers(aClass: PsiClass) {
                if (memberConventionRules.isEmpty()) return
                // An anonymous class has only a constructor and a static initializer, which these subjects do not select.
                val declaredMembersOnly = memberConventionRules.all { it.subject == MemberSubjectKind.Fields || it.subject == MemberSubjectKind.Methods }
                if (aClass is PsiAnonymousClass && declaredMembersOnly) return
                val implicitMembers = ImplicitMembers.of(aClass)
                if (implicitMembers.isEmpty()) return
                val anonymousTarget = (aClass as? PsiAnonymousClass)?.let {
                    ViolationTarget.AnonymousClassConstructor(it.baseClassType.presentableText, anonymousClassEnclosingName(it))
                }
                implicitMembers.forEach { implicit ->
                    val target = when {
                        (implicit.member as? PsiMethod)?.isStaticInitializer == true -> ViolationTarget.StaticInitializer
                        else -> anonymousTarget ?: ViolationTarget.ImplicitMember(implicit.signature)
                    }
                    memberConventionRules.forEach { rule ->
                        memberViolations(rule, implicit.member, aClass).forEach { detail ->
                            reportUndeclared(implicit.anchor, ArchUnitViolation.MemberConvention(rule, detail), target)
                        }
                    }
                }
            }

            /**
             * A forbidden annotation is reported on each annotation written on [aClass] that is certain to carry it, so
             * the removal quick fix can delete it; without such an annotation, on [nameIdentifier] with navigation only.
             */
            private fun reportClassConvention(
                aClass: PsiClass,
                nameIdentifier: PsiElement,
                rule: ClassConventionRule,
                detail: ClassConditionViolation,
            ) {
                val offending = when (detail) {
                    is ClassConditionViolation.ForbiddenAnnotation -> offendingAnnotations(aClass, detail.qualifiedName, metaAnnotated = false, declarationAnnotations)
                    is ClassConditionViolation.ForbiddenMetaAnnotation -> offendingAnnotations(aClass, detail.qualifiedName, metaAnnotated = true, declarationAnnotations)
                    else -> emptyList()
                }
                if (offending.isEmpty()) {
                    val canAppendSuffix = detail is ClassConditionViolation.MissingSuffix && aClass.acceptsAppendedSuffix(detail.suffix)
                    reporter.report(nameIdentifier, ArchUnitViolation.ClassConvention(rule, detail, canAppendSuffix = canAppendSuffix))
                    return
                }
                // With more conditions, removing one of several such annotations leaves the reported violation in place.
                val removalResolves = offending.size == 1 || (rule.condition !is ConditionExpr.And && rule.condition !is ConditionExpr.Or)
                offending.forEach { (annotation, annotationName) ->
                    reporter.report(
                        annotation,
                        ArchUnitViolation.ClassConvention(rule, detail, annotationName.takeIf { removalResolves }),
                    )
                }
            }

            /**
             * An annotation that a rule forbids is reported on each annotation of [member] that is certain to carry it, so the
             * removal quick fix can delete it: the only condition of a negative rule, or a leaf such as
             * `notBeAnnotatedWith(...)` of a positive rule. Any other violation is reported on [nameAnchor] with navigation
             * only.
             */
            private fun reportMemberConvention(
                member: PsiModifierListOwner,
                nameAnchor: PsiElement,
                rule: MemberConventionRule,
                detail: MemberConditionViolation,
            ) {
                val condition = rule.condition
                val offending = when {
                    rule.polarity == RulePolarity.NEGATIVE &&
                        condition is MemberConditionExpr.BeAnnotatedWith &&
                        condition.required &&
                        detail is MemberConditionViolation.ForbiddenCondition ->
                        offendingAnnotations(member, condition.qualifiedName, condition.metaAnnotated, declarationAnnotations)
                    detail is MemberConditionViolation.ForbiddenAnnotation ->
                        offendingAnnotations(member, detail.qualifiedName, metaAnnotated = false, declarationAnnotations)
                    detail is MemberConditionViolation.ForbiddenMetaAnnotation ->
                        offendingAnnotations(member, detail.qualifiedName, metaAnnotated = true, declarationAnnotations)
                    else -> emptyList()
                }
                if (offending.isEmpty()) {
                    reporter.report(nameAnchor, ArchUnitViolation.MemberConvention(rule, detail))
                    return
                }
                // With more conditions, removing one of several such annotations leaves the reported violation in place.
                val removalResolves = offending.size == 1 ||
                    (condition !is MemberConditionExpr.And && condition !is MemberConditionExpr.Or)
                offending.forEach { (annotation, annotationName) ->
                    reporter.report(
                        annotation,
                        ArchUnitViolation.MemberConvention(rule, detail, annotationName.takeIf { removalResolves }),
                    )
                }
            }

            private fun reportUndeclared(anchor: PsiElement, violation: ArchUnitViolation, target: ViolationTarget) {
                reporter.report(anchor, ArchUnitViolation.UndeclaredTarget(violation, target))
            }

            private fun reportMethod(method: PsiMethod) {
                dependencies?.visitMethod(method)
                if (method.isConstructor) {
                    method.containingClass?.let { aClass ->
                        reportAccessLocalCodeAccess(aClass, method, accessLocalCodeAccess.implicitSuperCall(method))
                    }
                }
                memberConventionRules
                    .filter { it.subject.includes(method) }
                    .forEach { rule ->
                        memberViolations(rule, method, method).forEach { detail ->
                            reportMemberConvention(method, method.nameIdentifier ?: method, rule, detail)
                        }
                    }
            }

            private fun reportField(field: PsiField) {
                dependencies?.visitField(field)
                memberConventionRules
                    .filter { it.subject.includes(field) }
                    .forEach { rule ->
                        memberViolations(rule, field, field).forEach { detail ->
                            reportMemberConvention(field, field.nameIdentifier ?: field, rule, detail)
                        }
                    }
            }
        }
    }
}

/**
 * Reports each dependency on every rule whose [ConditionExpr.Dependency] leaf forbids its target, one that the target
 * leaf selects for [DependencyMode.ANY] and one that it does not select for [DependencyMode.ONLY], and whose selector
 * selects the class whose class file holds it ([selection]), at most once per element and rule, through [reporter], so
 * rules that report the same dependency on one element share a warning. The [rules] have [ConditionEvidence.DEPENDENCY].
 * All rules share one collection, so each element is resolved once however many rules apply. The kind of a leaf decides
 * which evidence it counts ([isCountedBy]): an access rule counts only access targets, an access of a class to itself
 * and one that javac generates included, and a dependency rule every dependency except such an access, but an access
 * whose owner is not proven only for [DependencyMode.ONLY].
 *
 * A target leaf that the package decides ([ClassSubjectEvaluator.packageValue]) reads only the package of the target.
 * Any other is evaluated on the class that the dependency resolved, or else on the class of its name in the resolve
 * scope of the element, looked up once per name through [session], with the classes that the rule imports together with
 * this file ([imports]), which decide `areAssignableFrom`; a target whose class is not found leaves such a leaf
 * undecided. An array type is evaluated on the facts that ArchUnit stubs for it ([ArrayTypeFacts]), where only a leaf
 * on the visibility looks up its element class. Each target is decided once per rule, and its class is looked up only for
 * a rule that selects the class holding the dependency. A selector or a target leaf that
 * is not decided reports nothing and is collected in [withheld], and so is a target without a name that the leaf forbids:
 * a warning names the class, and javac numbers a local or anonymous class. An access whose owner is not proven
 * ([DependencyEvidence.isOwnerProven]) is withheld when the leaf does not permit each of the classes that may be the
 * owner, and always when none of them is known. A dependency that a rule counts is dropped when javac removes its
 * element for a constant condition ([removedCode]). A `catch` clause type counts only for the [catchCountingRules], whose
 * ArchUnit reads it, and an array type is `public` whatever its element is for a rule with [isArrayPublic].
 */
private class DependencyReporter(
    private val reporter: ViolationReporter,
    rules: List<ClassConventionRule>,
    private val removedCode: ConstantConditionBranches,
    private val catchCountingRules: Set<LiveArchRule>,
    private val isArrayPublic: (ClassConventionRule) -> Boolean,
    private val session: ClassHierarchySession,
    private val selection: (ClassConventionRule, PsiClass?) -> Boolean?,
    private val imports: (LiveArchRule) -> ImportedClasses,
    private val withheld: WithheldVerdictCollector?,
) {
    private val conditions = rules.mapNotNull { rule -> (rule.condition as? ConditionExpr.Dependency)?.let { rule to it } }

    private val verdictsByTarget = HashMap<DependencyTarget, TargetVerdicts>()
    private val reported = HashSet<Pair<PsiElement, ClassConventionRule>>()

    fun report(evidence: DependencyEvidence) {
        val verdicts = evidence.target?.let { target -> verdictsByTarget.getOrPut(target) { TargetVerdicts(target, evidence.anchor) } }
        val removed by lazy(LazyThreadSafetyMode.NONE) { removedCode.isRemoved(evidence.anchor) }
        conditions.forEach { (rule, condition) ->
            if (!evidence.isCountedBy(condition)) return@forEach
            if (evidence.category == DependencyCategory.CATCH_CLAUSE && rule !in catchCountingRules) return@forEach
            // From the cheapest question to the dearest: a class that the rule does not select looks up no target, and an
            // element that the rule permits reads no condition.
            if (verdicts?.isPermittedByPackage(rule) == true) return@forEach
            val selected = selection(rule, evidence.origin)
            if (selected == false) return@forEach
            val verdict = verdicts?.verdict(rule, condition) ?: TargetVerdict.Undecided
            if (verdict == TargetVerdict.Permitted || removed) return@forEach
            val site = evidence.anchor to rule
            val targetName = evidence.target?.name?.takeIf { evidence.isOwnerProven }
            if (selected == null || verdict !is TargetVerdict.Forbidden || targetName == null) {
                // An element that already warns for the rule, such as the element class of an array, has its verdict.
                if (site !in reported) withheld?.withhold(rule, evidence.anchor)
                return@forEach
            }
            if (!reported.add(site)) return@forEach
            reporter.report(evidence.anchor, ArchUnitViolation.ForbiddenDependency(rule, targetName, verdict.match, evidence.category, condition.kind))
        }
    }

    /** What the rules say about [target], decided at most once per rule, with [context] as the element that names it. */
    private inner class TargetVerdicts(
        private val target: DependencyTarget,
        private val context: PsiElement,
    ) {
        /** The verdict that the package of the target decides, without its class, or `null`. */
        private val packageVerdicts = conditions.associateTo(IdentityHashMap()) { (rule, condition) ->
            rule to packageValue(condition.target)?.let { verdictOf(condition, it, ::packageValue) }
        }
        private val classVerdicts = IdentityHashMap<ClassConventionRule, TargetVerdict>()

        /** The class of the target, or the element class of an array. */
        private val targetClass by lazy(LazyThreadSafetyMode.NONE) {
            target.declaration ?: ArrayTypeFacts.elementName(target)?.let { session.target(context, it) }
        }
        private val elementVisibility by lazy(LazyThreadSafetyMode.NONE) { targetClass?.let(ArrayTypeFacts::visibilityOf) }

        fun isPermittedByPackage(rule: ClassConventionRule): Boolean = packageVerdicts[rule] == TargetVerdict.Permitted

        fun verdict(
            rule: ClassConventionRule,
            condition: ConditionExpr.Dependency,
        ): TargetVerdict = packageVerdicts[rule] ?: classVerdicts.getOrPut(rule) {
            val valueOf = { predicate: PredicateExpr -> packageValue(predicate) ?: classValue(rule, predicate) }
            valueOf(condition.target)?.let { verdictOf(condition, it, valueOf) } ?: TargetVerdict.Undecided
        }

        /** [valueOf] tells which part of the target predicate of [condition] selects the target, for the warning. */
        private fun verdictOf(
            condition: ConditionExpr.Dependency,
            selects: Boolean,
            valueOf: (PredicateExpr) -> Boolean?,
        ): TargetVerdict = when (condition.mode) {
            DependencyMode.ANY ->
                if (selects) TargetVerdict.Forbidden(condition.target.selectingPart(valueOf).matchOf(target.packageName)) else TargetVerdict.Permitted
            DependencyMode.ONLY -> if (selects) TargetVerdict.Permitted else TargetVerdict.Forbidden(DependencyTargetMatch.NotAllowed(condition.target))
        }

        private fun packageValue(predicate: PredicateExpr): Boolean? = ClassSubjectEvaluator.packageValue(predicate, target.packageName)

        private fun classValue(
            rule: ClassConventionRule,
            predicate: PredicateExpr,
        ): Boolean? = if (target.arrayDimensions > 0) {
            ArrayTypeFacts.matches(target, predicate) { if (isArrayPublic(rule)) ClassVisibility.PUBLIC else elementVisibility }
        } else {
            targetClass?.let { ClassSubjectEvaluator.matchesPredicate(it, target.packageName, predicate, session, imports = imports(rule), typeContext = context) }
        }
    }

    /** Whether a rule lets a class depend on a target. */
    private sealed interface TargetVerdict {
        data object Permitted : TargetVerdict

        /** The target leaf cannot be decided on the target. */
        data object Undecided : TargetVerdict

        data class Forbidden(val match: DependencyTargetMatch) : TargetVerdict
    }
}

/** The kind of the dependency condition of this rule, or `null` for a rule without one. */
private val ClassConventionRule.dependencyKind: DependencyKind?
    get() = (condition as? ConditionExpr.Dependency)?.kind

/** The first side of an `or` target that selects a class by itself, down to a leaf, or this predicate when it is none. */
private fun PredicateExpr.selectingPart(valueOf: (PredicateExpr) -> Boolean?): PredicateExpr = when (this) {
    is PredicateExpr.Or -> listOf(left, right).firstOrNull { valueOf(it) == true }?.selectingPart(valueOf) ?: this
    else -> this
}

/** Why this target leaf forbids a class in [packageName] that it selects: the pattern that the package matches, or itself. */
private fun PredicateExpr.matchOf(packageName: String): DependencyTargetMatch = (this as? PredicateExpr.ResideInPackages)
    ?.compiledPatterns
    ?.firstOrNull { it.matches(packageName) }
    ?.let { DependencyTargetMatch.Package(it.identifier) }
    ?: DependencyTargetMatch.Classes(this)

/**
 * The annotations written on [owner], with their qualified names, that are certain to make it annotated with
 * [qualifiedName], directly or, when [metaAnnotated], through retained meta-annotations. Only annotations inside [owner]
 * count: `b` in `@A int a, b;` shares the modifier list of `a`, and a problem must lie inside the element it is reported for.
 */
private fun offendingAnnotations(
    owner: PsiModifierListOwner,
    qualifiedName: String,
    metaAnnotated: Boolean,
    annotations: DeclarationAnnotationCache,
): List<Pair<PsiAnnotation, String>> = owner.modifierList?.annotations.orEmpty().mapNotNull { annotation ->
    if (!PsiTreeUtil.isAncestor(owner, annotation, false)) return@mapNotNull null
    val declared = annotations.of(owner, annotation)
    val matches = if (metaAnnotated) {
        declared?.let { MetaAnnotationFacts.matches(it, qualifiedName) }
    } else {
        declared?.matches(qualifiedName)
    }
    annotation.qualifiedName?.takeIf { matches == true }?.let { annotation to it }
}

/** A suffix such as `-Impl` would rename the class to a name that is not a Java identifier at the file's language level. */
private fun PsiClass.acceptsAppendedSuffix(suffix: String): Boolean {
    val currentName = name ?: return false
    return PsiNameHelper.getInstance(project).isIdentifier(currentName + suffix, PsiUtil.getLanguageLevel(this))
}

/**
 * Matches accesses against the code access leaves of [rules], whose [conditionEvidence] is [ConditionEvidence.CODE_ACCESS].
 * Only an access whose name a leaf names is resolved, and an access that javac removes for a constant condition
 * ([removedCode]) matches nothing.
 */
private class CodeAccessMatcher(
    rules: List<ClassConventionRule>,
    private val removedCode: ConstantConditionBranches,
) {
    private val leaves = rules.flatMap { rule -> rule.condition.leaves().distinct().map { rule to it } }
    private val fieldAccessesByName = leaves
        .mapNotNull { (rule, leaf) -> (leaf as? ConditionExpr.AccessField)?.let { rule to it } }
        .groupBy { it.second.fieldName }
    private val methodCallsByName = leaves
        .mapNotNull { (rule, leaf) -> (leaf as? ConditionExpr.CallMethod)?.let { rule to it } }
        .groupBy { it.second.methodName }
    private val constructorCalls = leaves.mapNotNull { (rule, leaf) -> (leaf as? ConditionExpr.CallConstructor)?.let { rule to it } }
    private val constructorCallsByClassName = constructorCalls.groupBy { (_, condition) ->
        condition.ownerQualifiedName.substringAfterLast('.').substringAfterLast('$')
    }

    val isEmpty: Boolean get() = leaves.isEmpty()

    fun fieldAccess(expression: PsiReferenceExpression): List<CodeAccessMatch> {
        if (expression.parent is PsiMethodCallExpression) return emptyList()
        val candidates = fieldAccessesByName[expression.referenceName] ?: return emptyList()
        if (PsiTreeUtil.getParentOfType(expression, PsiImportStatement::class.java) != null) return emptyList()
        val access = ExactCodeAccessEvaluator.resolveFieldAccess(expression) ?: return emptyList()
        val matched = candidates.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, access) }
        if (matched.isEmpty() || removedCode.isRemoved(expression)) return emptyList()
        val anchor = expression.referenceNameElement ?: expression
        return matched.map { (rule, condition) ->
            CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenFieldAccess(rule, condition))
        }
    }

    fun methodCall(expression: PsiMethodCallExpression): List<CodeAccessMatch> {
        val anchor = expression.methodExpression.referenceNameElement ?: expression.methodExpression
        val referenceName = expression.methodExpression.referenceName
        if (referenceName == "this" || referenceName == "super") {
            if (constructorCalls.isEmpty()) return emptyList()
            val call = ExactCodeAccessEvaluator.resolveExplicitConstructorCall(expression) ?: return emptyList()
            val matched = constructorCalls.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
            if (matched.isEmpty() || removedCode.isRemoved(expression)) return emptyList()
            return matched.map { (rule, condition) ->
                CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenConstructorCall(rule, condition))
            }
        }
        val candidates = methodCallsByName[referenceName] ?: return emptyList()
        val call = ExactCodeAccessEvaluator.resolveMethodCall(expression) ?: return emptyList()
        val matched = candidates.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
        if (matched.isEmpty() || removedCode.isRemoved(expression)) return emptyList()
        return matched.map { (rule, condition) ->
            CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenMethodCall(rule, condition))
        }
    }

    fun newExpression(expression: PsiNewExpression): List<CodeAccessMatch> {
        if (expression.anonymousClass != null) return emptyList()
        val classReference = expression.classReference ?: return emptyList()
        val candidates = constructorCallsByClassName[classReference.referenceName] ?: return emptyList()
        val call = ExactCodeAccessEvaluator.resolveNewExpression(expression) ?: return emptyList()
        val matched = candidates.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
        if (matched.isEmpty() || removedCode.isRemoved(expression)) return emptyList()
        val anchor = classReference.referenceNameElement ?: classReference
        return matched.map { (rule, condition) ->
            CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenConstructorCall(rule, condition))
        }
    }

    /**
     * The superclass constructor call of the constructor that javac generates for [aClass]: for a class that declares
     * no constructor, or a record without an explicit canonical constructor, on its name, and for an anonymous class on
     * its base type reference. Only a leaf that names a class of the simple name of the superclass, or `Object` for an
     * anonymous class, resolves anything.
     */
    fun implicitSuperCall(aClass: PsiClass): List<CodeAccessMatch> {
        val candidates = implicitSuperCandidates(aClass)
        if (candidates.isEmpty()) return emptyList()
        val (call, anchor) = if (aClass is PsiAnonymousClass) {
            (ExactCodeAccessEvaluator.resolveAnonymousSuperCall(aClass) ?: return emptyList()) to
                (ImplicitMembers.anonymousClassAnchor(aClass) ?: return emptyList())
        } else {
            (ExactCodeAccessEvaluator.resolveGeneratedConstructorSuperCall(aClass) ?: return emptyList()) to
                (aClass.nameIdentifier ?: return emptyList())
        }
        return constructorCallMatches(candidates, call, anchor)
    }

    /** The `super()` call that javac inserts into [constructor] when it calls no other constructor, on its name. */
    fun implicitSuperCall(constructor: PsiMethod): List<CodeAccessMatch> {
        val candidates = constructor.containingClass?.let(::implicitSuperCandidates).orEmpty()
        if (candidates.isEmpty()) return emptyList()
        val call = ExactCodeAccessEvaluator.resolveImplicitSuperCall(constructor) ?: return emptyList()
        return constructorCallMatches(candidates, call, constructor.nameIdentifier ?: constructor)
    }

    /** The `close()` calls that javac generates for the resources of [resourceList], each on its resource. */
    fun resourceCloses(resourceList: PsiResourceList): List<CodeAccessMatch> {
        val candidates = methodCallsByName["close"] ?: return emptyList()
        return resourceList.flatMap { resource ->
            val anchor = when (resource) {
                is PsiResourceVariable -> resource.nameIdentifier ?: resource
                is PsiResourceExpression -> resource.expression
                else -> return@flatMap emptyList()
            }
            val call = ExactCodeAccessEvaluator.resolveResourceClose(resource) ?: return@flatMap emptyList()
            val matched = candidates.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
            if (matched.isEmpty() || removedCode.isRemoved(anchor)) return@flatMap emptyList()
            matched.map { (rule, condition) ->
                CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenMethodCall(rule, condition))
            }
        }
    }

    private fun implicitSuperCandidates(aClass: PsiClass): List<Pair<ClassConventionRule, ConditionExpr.CallConstructor>> {
        if (constructorCalls.isEmpty()) return emptyList()
        val name = ExactCodeAccessEvaluator.implicitSuperClassName(aClass) ?: return emptyList()
        val candidates = constructorCallsByClassName[name].orEmpty()
        // The constructor of an anonymous class of an interface calls Object().
        if (aClass !is PsiAnonymousClass) return candidates
        return candidates + constructorCallsByClassName[OBJECT_SIMPLE_NAME].orEmpty()
    }

    private fun constructorCallMatches(
        candidates: List<Pair<ClassConventionRule, ConditionExpr.CallConstructor>>,
        call: ResolvedConstructorCall,
        anchor: PsiElement,
    ): List<CodeAccessMatch> {
        val matched = candidates.filter { (_, condition) -> ExactCodeAccessEvaluator.matches(condition, call) }
        if (matched.isEmpty() || removedCode.isRemoved(anchor)) return emptyList()
        return matched.map { (rule, condition) ->
            CodeAccessMatch(rule, condition, anchor, ArchUnitViolation.ForbiddenConstructorCall(rule, condition))
        }
    }

    /**
     * The matches of the accesses in the own code of [aClass], in source order: the calls javac generates into its
     * constructors, and its members, initializers, and lambdas, but not nested, local, or anonymous classes, each of
     * which is a class of its own, as in ArchUnit. The arguments of `new Base(args) { }` belong to the code around the
     * anonymous class, so they count for [aClass] where it creates the anonymous class, and not for the anonymous class.
     */
    fun ownCodeMatches(aClass: PsiClass): List<CodeAccessMatch> {
        val matches = implicitSuperCall(aClass).toMutableList()
        collectOwnCodeMatches(aClass, aClass, matches)
        return matches
    }

    /**
     * Adds the matches in [root] that belong to the own code of [owner]. Each argument list of an anonymous class that
     * [owner] creates is walked by a walker of its own, because a walking visitor cannot walk a subtree it skips.
     */
    private fun collectOwnCodeMatches(root: PsiElement, owner: PsiClass, matches: MutableList<CodeAccessMatch>) {
        val ownArguments = (owner as? PsiAnonymousClass)?.takeUnless { it is PsiEnumConstantInitializer }?.argumentList
        root.accept(
            object : JavaRecursiveElementWalkingVisitor() {
                override fun visitClass(visited: PsiClass) {
                    if (visited === owner) {
                        super.visitClass(visited)
                    } else if (visited is PsiAnonymousClass && visited !is PsiEnumConstantInitializer) {
                        visited.argumentList?.let { collectOwnCodeMatches(it, owner, matches) }
                    }
                }

                override fun visitExpressionList(list: PsiExpressionList) {
                    if (list !== ownArguments) super.visitExpressionList(list)
                }

                override fun visitMethod(method: PsiMethod) {
                    if (method.isConstructor && method.containingClass === owner) matches += implicitSuperCall(method)
                    super.visitMethod(method)
                }

                override fun visitResourceList(resourceList: PsiResourceList) {
                    matches += resourceCloses(resourceList)
                    super.visitResourceList(resourceList)
                }

                override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                    matches += fieldAccess(expression)
                    super.visitReferenceExpression(expression)
                }

                override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                    matches += methodCall(expression)
                    super.visitMethodCallExpression(expression)
                }

                override fun visitNewExpression(expression: PsiNewExpression) {
                    matches += newExpression(expression)
                    super.visitNewExpression(expression)
                }
            },
        )
    }
}

private const val OBJECT_SIMPLE_NAME = "Object"

/** The verdicts that an editor pass withholds, from [ArchUnitLensInspection.buildVisitor] to its `inspectionFinished`. */
private val WITHHELD_VERDICTS = Key.create<WithheldVerdictCollector>("ArchUnitLens.withheldVerdicts")

/** An access that matches the code access leaf [condition] of [rule], with the warning to register on [anchor]. */
private data class CodeAccessMatch(
    val rule: ClassConventionRule,
    val condition: ConditionExpr,
    val anchor: PsiElement,
    val violation: ArchUnitViolation,
)

/**
 * Decides, once per class and rule, whether the selector of a code access or dependency rule selects the class whose
 * code or class file holds an access or a dependency that already matched a leaf of the rule. A selector that
 * [evaluate] cannot decide selects nothing; the caller collects it as withheld. Without a selector, the class is not
 * looked up. Keys are raw PSI, so an instance must not outlive its inspection visitor.
 */
private class ClassSelection(
    private val evaluate: (ClassConventionRule, PsiClass) -> Boolean?,
) {
    private val results = IdentityHashMap<PsiClass, IdentityHashMap<ClassConventionRule, Boolean?>>()

    /** Whether [rule] selects the class; `null` when its selector cannot be decided, which selects nothing. */
    fun selection(rule: ClassConventionRule, accessingClass: () -> PsiClass?): Boolean? {
        if (rule.predicate == PredicateExpr.All) return true
        val aClass = accessingClass() ?: return false
        val byRule = results.getOrPut(aClass, ::IdentityHashMap)
        if (byRule.containsKey(rule)) return byRule[rule]
        return evaluate(rule, aClass).also { byRule[rule] = it }
    }
}

/** Whether the settings let the inspection evaluate [this] rule: the switch of its rule family is on. */
internal fun LiveArchRule.isEnabledBy(
    settings: ArchUnitLensSettingsState,
): Boolean = when (this) {
    // The selector only narrows which classes are checked; the conditions decide which family a rule belongs to.
    is ClassConventionRule -> condition.isEnabledBy(settings)
    is MemberConventionRule -> settings.memberDeclarationRulesEnabled
    is LayerConventionRule -> settings.dependencyRulesEnabled
}

/** True when [this] is violated only by several accesses together, which an `andShould` leaf anywhere in it requires. */
private fun ConditionExpr.combinesCodeAccesses(): Boolean = when (this) {
    is ConditionExpr.And -> true
    is ConditionExpr.Or -> left.combinesCodeAccesses() || right.combinesCodeAccesses()
    else -> false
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

internal fun ConditionExpr.isEnabledBy(settings: ArchUnitLensSettingsState): Boolean = when (this) {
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
    is ConditionExpr.Dependency,
    -> settings.dependencyRulesEnabled
    is ConditionExpr.Or -> left.isEnabledBy(settings) && right.isEnabledBy(settings)
}

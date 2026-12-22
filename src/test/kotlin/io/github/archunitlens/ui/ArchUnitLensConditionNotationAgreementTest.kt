package io.github.archunitlens.ui

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.inspections.ArchUnitViolation
import io.github.archunitlens.inspections.DependencyTargetMatch
import io.github.archunitlens.inspections.detailMessage
import io.github.archunitlens.inspections.lensRequirementMessage
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleDescriptor
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.dslText
import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator
import io.github.archunitlens.rules.evaluator.DependencyCategory
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.unresolvedSourcePointer

/**
 * The Rule Overview, its search, and the warning detail name a rule node with the text of the generator in
 * `RuleDslText.kt`, for every node of the four rule IR types. The samples are checked against the sealed hierarchies,
 * so a new node fails here until it has a sample, and through it a notation.
 *
 * - The Overview shows the predicate and the condition of a rule as their `dslText()`, and a search for that text finds
 *   the rule. A member rule is shown through the descriptor that the parser builds for it.
 * - The first line of every warning states what the rule requires with the predicate and the condition in that same
 *   text, each in single quotes.
 * - The warning detail of a member rule whose forbidden condition holds, and of a class rule whose joined condition is
 *   forbidden or whose `orShould()` condition is not met, shows that same text.
 * - Every other warning detail names the violated fact in words and the arguments of the leaf as the Overview shows
 *   them: the text in the parentheses of the notation, or, for a call that selects classes for the next call, in the
 *   parentheses of that next call. A leaf without arguments, such as `beInterfaces`, is named in words only.
 */
class ArchUnitLensConditionNotationAgreementTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject("com/example/Marker.java", "package com.example; public @interface Marker {}")
        myFixture.addFileToProject("com/example/Annot.java", "package com.example; @Marker public @interface Annot {}")
        myFixture.addFileToProject("com/example/Iface.java", "package com.example; public interface Iface {}")
        myFixture.addFileToProject("com/example/Dto.java", "package com.example; public class Dto {}")
        myFixture.addFileToProject("com/example/Plain.java", "package com.example; public class Plain {}")
        myFixture.addFileToProject(
            "com/example/Subjects.java",
            """
            package com.example;
            public class Subjects {
                public void m() {}
                @Marker private static final Dto x() { return null; }
                @Annot void p() {}
            }
            """.trimIndent(),
        )
    }

    fun testTheOverviewAndItsSearchShowTheGeneratorText() {
        assertSamplesCoverSealedLeaves(PredicateExpr::class.java, PREDICATES)
        assertSamplesCoverSealedLeaves(ConditionExpr::class.java, CONDITIONS)
        assertSamplesCoverSealedLeaves(MemberPredicateExpr::class.java, MEMBER_PREDICATES)
        assertSamplesCoverSealedLeaves(MemberConditionExpr::class.java, MEMBER_CONDITIONS)

        val cases = PREDICATES.map { it to classDescriptor(predicate = it) } +
            CONDITIONS.map { it to classDescriptor(condition = it) } +
            MEMBER_PREDICATES.map { it to memberDescriptor(predicate = it) } +
            MEMBER_CONDITIONS.map { it to memberDescriptor(condition = it) }
        val problems = cases.mapNotNull { (node, descriptor) ->
            val expected = dslTextOf(node)
            val shown = if (node is PredicateExpr || node is MemberPredicateExpr) overviewLine(descriptor, "overview.predicate") else overviewLine(descriptor, "overview.condition")
            val found = ArchUnitLensRuleOverviewFormatter.filteredDiscoveries(listOf(item(descriptor)), RuleOverviewFilter(searchQuery = expected))
            when {
                shown != expected -> "$node: the Overview shows '$shown', the generator '$expected'"
                found.isEmpty() -> "$node: a search for '$expected' does not find the rule"
                else -> null
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** The requirement of ArchUnit Lens: the rule line without ArchUnit wording, and the second line in Korean. */
    fun testTheLensRequirementShowsThePredicateAndTheConditionAsTheOverview() {
        val cases = PREDICATES.filterNot { it == PredicateExpr.All }.map { classDescriptor(predicate = it) to classRule(ConditionExpr.BeInterfaces(true), it) } +
            CONDITIONS.map { classDescriptor(condition = it) to classRule(it) } +
            CONDITIONS.map { classDescriptor(condition = it) to classRule(it).copy(polarity = RulePolarity.NEGATIVE) } +
            MEMBER_PREDICATES.filterNot { it == MemberPredicateExpr.All }.map {
                memberDescriptor(predicate = it) to memberRule(MemberConditionExpr.BeStatic, RulePolarity.POSITIVE, it)
            } +
            MEMBER_CONDITIONS.map { memberDescriptor(condition = it) to memberRule(it, RulePolarity.POSITIVE) }
        val problems = cases.mapNotNull { (descriptor, rule) ->
            val requirement = rule.lensRequirementMessage()
            val shown = listOfNotNull(
                overviewLine(descriptor, "overview.predicate").takeUnless { it == PredicateExpr.All.dslText() },
                overviewLine(descriptor, "overview.condition"),
            )
            "$rule: the requirement '$requirement' does not quote $shown".takeUnless { shown.all { "'$it'" in requirement } }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    fun testEveryWarningDetailNamesTheConditionAsTheOverviewShowsIt() {
        val problems = CONDITIONS.filterNot { it is ConditionExpr.Leaf || it is ConditionExpr.And || it is ConditionExpr.Or }.mapNotNull { leaf ->
            val rule = classRule(leaf)
            val shown = overviewLine(classDescriptor(condition = leaf), "overview.condition")
            val detail = classWarningDetail(rule, leaf) ?: return@mapNotNull "$leaf: no fixture class violates it, so its warning was not checked"
            argumentsOf(shown)?.let { arguments -> "$leaf: the warning '$detail' does not name '$arguments' of '$shown'".takeUnless { arguments in detail } }
        } + MEMBER_CONDITIONS.flatMap { condition ->
            val shown = overviewLine(memberDescriptor(condition = condition), "overview.condition")
            listOfNotNull(forbiddenMemberConditionProblem(condition, shown), requiredMemberConditionProblem(condition, shown))
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** A joined condition that a class rule forbids, and an `orShould()` condition that a class does not meet, is named as a whole. */
    fun testWarningDetailsOfJoinedClassConditionsShowTheConditionAsTheOverview() {
        val interfaceNotFinal = ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.HaveModifier(ClassModifier.FINAL, false))
        val interfaceOrEnum = ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true))
        listOf(
            Triple(classRule(interfaceOrEnum), "com.example.Plain", "inspection.problem.class.unmetAlternatives"),
            Triple(classRule(interfaceOrEnum).copy(polarity = RulePolarity.NEGATIVE), "com.example.Iface", "inspection.problem.class.forbiddenCondition"),
            Triple(classRule(interfaceNotFinal).copy(polarity = RulePolarity.NEGATIVE), "com.example.Iface", "inspection.problem.class.forbiddenCondition"),
        ).forEach { (rule, className, key) ->
            val shown = overviewLine(classDescriptor(condition = rule.condition), "overview.condition")
            val violation = ClassSubjectEvaluator.violations(rule, fixtureClass(className), "com.example").single()
            assertEquals(ArchUnitLensBundle.message(key, shown), ArchUnitViolation.ClassConvention(rule, violation).detailMessage())
        }
    }

    /** The requirement of a `theClass(...)` or `noClass(...)` rule quotes the name of the class and the condition. */
    fun testTheLensRequirementOfARuleOfOneClassNamesTheClass() {
        val name = "com.example.Plain"
        val rule = classRule(ConditionExpr.BeInterfaces(true), PredicateExpr.HaveFullyQualifiedName(name, true)).copy(singleClassName = name)
        val condition = rule.condition.dslText()
        assertEquals(ArchUnitLensBundle.message("inspection.problem.requirement.theClass", name, condition), rule.lensRequirementMessage())
        assertEquals(
            ArchUnitLensBundle.message("inspection.problem.requirement.noClass", name, condition),
            rule.copy(polarity = RulePolarity.NEGATIVE).lensRequirementMessage(),
        )
    }

    /** A `noMethods()` rule whose condition holds for a member names the whole condition. */
    private fun forbiddenMemberConditionProblem(condition: MemberConditionExpr, shown: String): String? {
        val rule = memberRule(condition, RulePolarity.NEGATIVE)
        val violation = memberViolations(rule).filterIsInstance<MemberConditionViolation.ForbiddenCondition>().firstOrNull()
            ?: return "$condition: no member of Subjects satisfies it, so its noMethods() warning was not checked"
        val detail = ArchUnitViolation.MemberConvention(rule, violation).detailMessage()
        return "$condition: the noMethods() warning '$detail' does not show '$shown'"
            .takeUnless { detail == ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", shown) }
    }

    /** A `methods()` rule that a member violates names the arguments of the violated leaf, or the whole `orShould()` condition. */
    private fun requiredMemberConditionProblem(condition: MemberConditionExpr, shown: String): String? {
        if (condition is MemberConditionExpr.And) return null
        val rule = memberRule(condition, RulePolarity.POSITIVE)
        val violation = memberViolations(rule).firstOrNull() ?: return "$condition: no member of Subjects violates it, so its methods() warning was not checked"
        val detail = ArchUnitViolation.MemberConvention(rule, violation).detailMessage()
        if (condition is MemberConditionExpr.Or) {
            return "$condition: the methods() warning '$detail' does not show '$shown'"
                .takeUnless { detail == ArchUnitLensBundle.message("inspection.problem.member.unmetAlternatives", shown) }
        }
        val arguments = argumentsOf(shown) ?: return null
        return "$condition: the methods() warning '$detail' does not name '$arguments' of '$shown'".takeUnless { arguments in detail }
    }

    /** The detail of the warning for [leaf], from the first fixture class that violates it, or `null` when none does. */
    private fun classWarningDetail(rule: ClassConventionRule, leaf: ConditionExpr): String? = when (leaf) {
        is ConditionExpr.AccessField -> ArchUnitViolation.ForbiddenFieldAccess(rule, leaf).detailMessage()
        is ConditionExpr.CallMethod -> ArchUnitViolation.ForbiddenMethodCall(rule, leaf).detailMessage()
        is ConditionExpr.CallConstructor -> ArchUnitViolation.ForbiddenConstructorCall(rule, leaf).detailMessage()
        // The inspection names the target package pattern that the dependency matched, or else the target leaf.
        is ConditionExpr.Dependency -> {
            val target = (leaf.target as? PredicateExpr.ResideInPackages)?.let { DependencyTargetMatch.Package(it.patterns.single()) }
                ?: DependencyTargetMatch.Classes(leaf.target)
            ArchUnitViolation.ForbiddenDependency(rule, "com.other.Target", target, DependencyCategory.METHOD_CALL, leaf.kind).detailMessage()
        }
        else -> FIXTURE_CLASSES.asSequence()
            .flatMap { ClassSubjectEvaluator.violations(rule, fixtureClass(it), "com.example") }
            .firstOrNull()
            ?.let { ArchUnitViolation.ClassConvention(rule, it).detailMessage() }
    }

    private fun memberViolations(rule: MemberConventionRule): List<MemberConditionViolation> = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass("com.example.Subjects", GlobalSearchScope.projectScope(project)),
    ).methods.flatMap { MemberSubjectEvaluator.violations(rule, it) }

    private fun fixtureClass(qualifiedName: String): PsiClass = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass(qualifiedName, GlobalSearchScope.projectScope(project)),
    ) { "$qualifiedName not found" }

    /**
     * The arguments of a leaf notation, or `null` when it has none: the text in its parentheses, or in those of the call
     * it takes, such as `..p..` of `dependOnClassesThat(resideInPackages(..p..))`.
     */
    private fun argumentsOf(notation: String): String? {
        val arguments = CALL.matchEntire(notation)?.groupValues?.get(1) ?: return null
        return CALL.matchEntire(arguments)?.groupValues?.get(1) ?: arguments
    }

    private fun dslTextOf(node: Any): String = when (node) {
        is PredicateExpr -> node.dslText()
        is ConditionExpr -> node.dslText()
        is MemberPredicateExpr -> node.dslText()
        is MemberConditionExpr -> node.dslText()
        else -> error("Not a rule IR node: $node")
    }

    private fun classRule(
        condition: ConditionExpr,
        predicate: PredicateExpr = PredicateExpr.All,
    ): ClassConventionRule = ClassConventionRule(ID, predicate, condition, unresolvedSourcePointer())

    private fun memberRule(
        condition: MemberConditionExpr,
        polarity: RulePolarity,
        predicate: MemberPredicateExpr = MemberPredicateExpr.All,
    ): MemberConventionRule = MemberConventionRule(ID, MemberSubjectKind.Methods, predicate, condition, polarity, unresolvedSourcePointer())

    private fun classDescriptor(
        predicate: PredicateExpr = PredicateExpr.All,
        condition: ConditionExpr = ConditionExpr.BeInterfaces(true),
    ): RuleDescriptor = with(ArchRuleParser) { ClassConventionRule(ID, predicate, condition, unresolvedSourcePointer()).toDescriptor() }

    private fun memberDescriptor(
        predicate: MemberPredicateExpr = MemberPredicateExpr.All,
        condition: MemberConditionExpr = MemberConditionExpr.BeStatic,
    ): RuleDescriptor = with(ArchRuleParser) { memberRule(condition, RulePolarity.POSITIVE, predicate).toDescriptor() }

    private fun item(descriptor: RuleDescriptor): RuleOverviewItem = RuleOverviewItem(DiscoveredArchRule(ID, descriptor, liveRule = null), "Rules.java")

    private fun overviewLine(
        descriptor: RuleDescriptor,
        key: String,
    ): String {
        check(descriptor.subject != SubjectKind.NotDetermined && descriptor.supportStatus == SupportStatus.Supported && descriptor.scope == AnalyzeScope.All)
        val output = ArchUnitLensRuleOverviewFormatter.render(listOf(item(descriptor)), ArchRuleScanMetrics())
        val prefix = ArchUnitLensBundle.message(key, "").trim()
        return output.lines().map(String::trim).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()
            ?: error("No '$prefix' line in:\n$output")
    }

    private companion object {
        val ID = RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule")

        /** A call whose name has no dot, with the text in its parentheses; a qualified name with a parameter list is no call. */
        val CALL = Regex("""[a-z]\w*\((.*)\)""")

        /** Classes of the fixture, tried in this order for a class that violates a condition. */
        val FIXTURE_CLASSES = listOf("com.example.Plain", "com.example.Iface", "com.example.Annot")

        val PREDICATES: List<PredicateExpr> = listOf(
            PredicateExpr.All,
            PredicateExpr.Leaf("resideInAPackage(..a..)"),
            PredicateExpr.AreAnnotatedWith("com.example.Marker"),
            PredicateExpr.AreNotAnnotatedWith("com.example.Marker"),
            PredicateExpr.AreMetaAnnotatedWith("com.example.Marker", false),
            PredicateExpr.AreAssignableTo("com.example.Iface", false),
            PredicateExpr.Implement("com.example.Iface", false),
            PredicateExpr.ResideInPackages(listOf("..a..", "..b..")),
            PredicateExpr.ResideOutsideOfPackages(listOf("..a..")),
            PredicateExpr.HaveSimpleNameEndingWith("Impl"),
            PredicateExpr.HaveSimpleNameNotEndingWith("Impl"),
            PredicateExpr.HaveSimpleName("Name", false),
            PredicateExpr.HaveSimpleNameStartingWith("Prefix", false),
            PredicateExpr.HaveSimpleNameContaining("Infix", false),
            PredicateExpr.HaveFullyQualifiedName("a.B", false),
            PredicateExpr.HaveNameMatching(".*B", false),
            PredicateExpr.HavePosition(ClassPosition.LOCAL, false),
            PredicateExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, false),
            PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, false),
            PredicateExpr.AreAnnotations(false),
            PredicateExpr.AreAssignableFrom("com.example.Dto", false),
            PredicateExpr.AreInterfaces(false),
            PredicateExpr.AreEnums(false),
            PredicateExpr.AreRecords(false),
            PredicateExpr.And(PredicateExpr.AreInterfaces(true), PredicateExpr.Or(PredicateExpr.AreEnums(true), PredicateExpr.AreRecords(true))),
            PredicateExpr.Or(PredicateExpr.HaveSimpleNameEndingWith("A"), PredicateExpr.HaveSimpleNameEndingWith("B")),
        )

        /** Each leaf is violated by a class of [FIXTURE_CLASSES], so its warning is checked. */
        val CONDITIONS: List<ConditionExpr> = listOf(
            ConditionExpr.Leaf("someCondition"),
            ConditionExpr.BeAnnotatedWith("com.example.Marker", true),
            ConditionExpr.ResideInPackages(listOf("..p..", "..q..")),
            ConditionExpr.ResideOutsideOfPackages(listOf("..example..", "..q..")),
            ConditionExpr.HaveSimpleNameEndingWith("Impl", true),
            ConditionExpr.HaveSimpleName("Name", true),
            ConditionExpr.HaveSimpleNameStartingWith("Prefix", true),
            ConditionExpr.HaveSimpleNameContaining("Infix", true),
            ConditionExpr.HaveFullyQualifiedName("a.B", true),
            ConditionExpr.HaveNameMatching(".*B", true),
            ConditionExpr.HavePosition(ClassPosition.NESTED, true),
            ConditionExpr.HaveVisibility(ClassVisibility.PRIVATE, true),
            ConditionExpr.BeInterfaces(true),
            ConditionExpr.BeEnums(true),
            ConditionExpr.BeRecords(true),
            ConditionExpr.HaveModifier(ClassModifier.FINAL, true),
            ConditionExpr.BeMetaAnnotatedWith("com.example.Marker", false),
            ConditionExpr.BeAssignableTo("com.example.Iface", required = true),
            ConditionExpr.BeAssignableFrom("com.example.Plain", false),
            ConditionExpr.Implement("com.example.Iface", true),
            ConditionExpr.AccessField("com.example.Dto", "field"),
            ConditionExpr.CallMethod("com.example.Dto", "method", listOf("int", "java.lang.String")),
            ConditionExpr.CallConstructor("com.example.Dto", emptyList()),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.HaveSimpleNameEndingWith("Adapter")),
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ANY, PredicateExpr.HaveSimpleNameEndingWith("Adapter")),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.HaveModifier(ClassModifier.FINAL, false)),
            ConditionExpr.Or(ConditionExpr.BeEnums(true), ConditionExpr.BeRecords(false)),
        )

        val MEMBER_PREDICATES: List<MemberPredicateExpr> = listOf(
            MemberPredicateExpr.All,
            MemberPredicateExpr.IsAnnotatedWith("com.example.Marker", metaAnnotated = false),
            MemberPredicateExpr.IsAnnotatedWith("com.example.Marker", metaAnnotated = true),
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..a.."))),
            MemberPredicateExpr.And(MemberPredicateExpr.All, MemberPredicateExpr.IsAnnotatedWith("com.example.Marker", metaAnnotated = false)),
            MemberPredicateExpr.Or(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(true)), MemberPredicateExpr.All),
            MemberPredicateExpr.IsAnnotatedWith("com.example.Marker", metaAnnotated = true, required = false),
            MemberPredicateExpr.DeclaredIn("com.example.Dto", required = true),
            MemberPredicateExpr.HaveModifier("package-private", required = false),
            MemberPredicateExpr.HaveName("x", required = false),
            MemberPredicateExpr.HaveNameMatching("x.*", required = true),
            MemberPredicateExpr.HaveNameStartingWith("x", required = false),
            MemberPredicateExpr.HaveNameContaining("x", required = true),
            MemberPredicateExpr.HaveNameEndingWith("x", required = false),
            MemberPredicateExpr.HaveRawReturnType("com.example.Dto", required = true),
            MemberPredicateExpr.HaveRawParameterTypes(listOf("int", "java.lang.String[]"), required = false),
            MemberPredicateExpr.HaveRawType("com.example.Dto", required = true),
        )

        /**
         * Each condition holds for a member of `Subjects` and, apart from `And` and `Or`, is violated by another, so both
         * of its warnings are checked.
         */
        val MEMBER_CONDITIONS: List<MemberConditionExpr> = listOf(
            MemberConditionExpr.BePrivate,
            MemberConditionExpr.BeStatic,
            MemberConditionExpr.HaveRawReturnType("com.example.Dto"),
            MemberConditionExpr.BeAnnotatedWith("com.example.Marker", metaAnnotated = false, required = true),
            MemberConditionExpr.BeAnnotatedWith("com.example.Marker", metaAnnotated = true, required = false),
            MemberConditionExpr.HaveModifier("final", required = true),
            MemberConditionExpr.HaveModifier("package-private", required = false),
            MemberConditionExpr.HaveName("x", required = true),
            MemberConditionExpr.HaveNameMatching("x.*", required = false),
            MemberConditionExpr.And(MemberConditionExpr.BePrivate, MemberConditionExpr.BeStatic),
            MemberConditionExpr.Or(MemberConditionExpr.HaveName("x", required = true), MemberConditionExpr.BeStatic),
        )
    }
}

package io.github.archunitlens.ui

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMember
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleDescriptor
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.unresolvedSourcePointer

/**
 * The same condition or predicate gets a display string in three places: `ArchRuleParser` (member rule
 * descriptors), `ArchUnitLensRuleOverviewFormatter` (class rules) and `MemberSubjectEvaluator` (the warning for
 * a satisfied forbidden member condition). This test drives real rules through discovery and compares the three
 * strings with the DSL notation: the method name plus its arguments, with class literals qualified. The only
 * accepted deviations are the documented [NORMALIZED_NOTATIONS] and the pinned known differences. A known
 * difference carries its actual value, so it fails once it is fixed and the entry must be deleted.
 */
class ArchUnitLensDisplayStringAgreementTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("src/com/example/Marker.java", "package com.example; public @interface Marker {}")
        myFixture.addFileToProject("src/com/example/Annot.java", "package com.example; @com.example.Marker public @interface Annot {}")
        myFixture.addFileToProject("src/com/example/Base.java", "package com.example; public class Base {}")
        myFixture.addFileToProject("src/com/example/Iface.java", "package com.example; public interface Iface {}")
        myFixture.addFileToProject("src/com/example/Dto.java", "package com.example; public class Dto {}")
    }

    fun testMemberConditionDisplayMatchesDslNotationInParserAndEvaluator() {
        val failures = mutableListOf<String>()
        var agreements = 0
        var tracked = 0
        memberConditionCases().forEachIndexed { index, case ->
            val rule = discoverMemberRule(case.entryPoint, "should().${case.leaf}")
            val parserDisplay = ((rule.descriptor.condition) as ConditionExpr.Leaf).condition
            val live = rule.liveRule as MemberConventionRule
            val member = memberOf(index, case.memberSource)
            val violation = MemberSubjectEvaluator.violations(live, member).singleOrNull()
                as? MemberConditionViolation.ForbiddenCondition
                ?: error("Fixture member does not satisfy ${case.leaf}; the evaluator display is not reached")
            val expected = case.expected
            listOf(
                Source.PARSER to parserDisplay,
                Source.EVALUATOR to violation.description,
            ).forEach { (source, actual) ->
                val known = KNOWN_DIFFERENCES[source to case.key]
                when {
                    known == null && actual == expected -> agreements++
                    known == null -> failures += "${source.name} shows '$actual' for ${case.key}, expected '$expected'"
                    known.actual != actual ->
                        failures += "Stale known difference for ${source.name}/${case.key} (${known.issue}): " +
                            "recorded '${known.actual}', actual '$actual'; update or delete the entry"
                    actual == expected ->
                        failures += "Known difference for ${source.name}/${case.key} (${known.issue}) no longer differs; delete it"
                    else -> tracked++
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertTrue("No member condition display agreed with the DSL notation", agreements > 0)
        assertEquals("Every known difference must be exercised", KNOWN_DIFFERENCES.size, tracked)
    }

    /**
     * No DSL method builds `HaveNameMatching(required = false)` yet; ArchUnit names that condition
     * `haveNameNotMatching`, so the evaluator display already uses that name.
     */
    fun testNegatedNameMatchingConditionDisplaysTheArchUnitMethodName() {
        val member = memberOf(0, "void m() {}")

        fun forbiddenConditions(pattern: String): List<String> {
            val rule = MemberConventionRule(
                ruleName = "rule",
                subject = MemberSubjectKind.Methods,
                predicate = MemberPredicateExpr.All,
                condition = MemberConditionExpr.HaveNameMatching(pattern, required = false),
                polarity = RulePolarity.NEGATIVE,
                sourcePointer = unresolvedSourcePointer(),
            )
            return MemberSubjectEvaluator.violations(rule, member)
                .filterIsInstance<MemberConditionViolation.ForbiddenCondition>()
                .map { it.description }
        }

        assertEquals(listOf("haveNameNotMatching(x.*)"), forbiddenConditions("x.*"))
        assertEquals(emptyList<String>(), forbiddenConditions("m.*"))
    }

    fun testDeclaringClassPredicateDisplayMatchesBetweenParserAndOverviewFormatter() {
        val failures = mutableListOf<String>()
        declaringClassPredicateCases().forEach { (leaf, dslNotation) ->
            val expected = NORMALIZED_NOTATIONS[leaf]?.also {
                assertFalse("Normalization for $leaf equals the DSL notation; delete it", dslNotation == it)
            } ?: dslNotation
            val rule = discoverMemberRule("methods", "that().areDeclaredInClassesThat().$leaf.should().beStatic()")
            val live = rule.liveRule as MemberConventionRule
            val declaring = (live.predicate as MemberPredicateExpr.DeclaredInClasses).predicate
            val parserDisplay = (rule.descriptor.predicate as PredicateExpr.Leaf).predicate
                .removePrefix("areDeclaredInClassesThat(").removeSuffix(")")
            val formatterDisplay = formatterPredicateLine(declaring)
            if (parserDisplay != expected) failures += "Parser shows '$parserDisplay' for $leaf, expected '$expected'"
            if (formatterDisplay != expected) failures += "Formatter shows '$formatterDisplay' for $leaf, expected '$expected'"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun discoverMemberRule(entryPoint: String, chain: String): DiscoveredArchRule {
        val code = """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.$entryPoint;
            import com.example.Marker;
            import com.example.Base;
            import com.example.Iface;
            import com.example.Dto;
            class ArchitectureRules {
                @ArchTest static final ArchRule rule = $entryPoint().$chain;
            }
        """.trimIndent()
        val file = myFixture.configureByText("ArchitectureRules.java", code)
        val source = ArchRuleSourceFinder.findInFile(file).single()
        val discovered = ArchRuleParser.discover(source) ?: error("Rule not discovered: $chain")
        check(discovered.liveRule is MemberConventionRule) { "Rule is not a live member rule: $chain (${discovered.descriptor})" }
        return discovered
    }

    private fun memberOf(index: Int, memberSource: String): PsiMember {
        myFixture.addFileToProject(
            "src/com/example/Subject$index.java",
            "package com.example; public class Subject$index { $memberSource }",
        )
        val aClass: PsiClass = JavaPsiFacade.getInstance(project)
            .findClass("com.example.Subject$index", com.intellij.psi.search.GlobalSearchScope.projectScope(project))
            ?: error("Subject$index not found")
        return (aClass.methods.firstOrNull() ?: aClass.fields.firstOrNull()) as PsiMember
    }

    private fun formatterPredicateLine(predicate: PredicateExpr): String {
        val descriptor = RuleDescriptor(
            subject = io.github.archunitlens.rules.SubjectKind.Classes,
            sourcePointer = unresolvedSourcePointer(),
            scope = io.github.archunitlens.rules.AnalyzeScope.All,
            predicate = predicate,
            condition = ConditionExpr.Leaf("condition"),
            reason = null,
            supportStatus = io.github.archunitlens.rules.SupportStatus.Supported,
        )
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = listOf(RuleOverviewItem(DiscoveredArchRule("rule", descriptor, liveRule = null), "Rules.java")),
            metrics = ArchRuleScanMetrics(),
        )
        val prefix = ArchUnitLensBundle.message("overview.predicate", "").trim()
        val line = output.lines().map { it.trim() }.firstOrNull { it.startsWith(prefix) }
            ?: error("Rule overview has no '$prefix' line:\n$output")
        return line.removePrefix(prefix).trim()
    }

    private enum class Source { PARSER, EVALUATOR }

    private data class KnownDifference(val actual: String, val issue: String)

    private data class ConditionCase(
        val entryPoint: String,
        val leaf: String,
        val memberSource: String,
        val expected: String,
    ) {
        val key: String get() = "$entryPoint.$leaf"
    }

    private fun memberConditionCases(): List<ConditionCase> {
        fun method(leaf: String, member: String, expected: String) = ConditionCase("noMethods", leaf, member, expected)
        return listOf(
            method("bePrivate()", "private void m() {}", "bePrivate"),
            method("notBePrivate()", "void m() {}", "notBePrivate"),
            method("bePublic()", "public void m() {}", "bePublic"),
            method("notBePublic()", "void m() {}", "notBePublic"),
            method("beProtected()", "protected void m() {}", "beProtected"),
            method("notBeProtected()", "void m() {}", "notBeProtected"),
            method("bePackagePrivate()", "void m() {}", "bePackagePrivate"),
            method("notBePackagePrivate()", "public void m() {}", "notBePackagePrivate"),
            method("beStatic()", "static void m() {}", "beStatic"),
            method("notBeStatic()", "void m() {}", "notBeStatic"),
            method("beFinal()", "final void m() {}", "beFinal"),
            method("notBeFinal()", "void m() {}", "notBeFinal"),
            ConditionCase("noFields", "beStatic()", "static int f;", "beStatic"),
            method("haveName(\"m\")", "void m() {}", "haveName(m)"),
            method("notHaveName(\"x\")", "void m() {}", "notHaveName(x)"),
            method("haveNameMatching(\"m.*\")", "void m() {}", "haveNameMatching(m.*)"),
            method("beAnnotatedWith(Marker.class)", "@com.example.Marker void m() {}", "beAnnotatedWith(com.example.Marker)"),
            method("notBeAnnotatedWith(Marker.class)", "void m() {}", "notBeAnnotatedWith(com.example.Marker)"),
            method("beMetaAnnotatedWith(Marker.class)", "@com.example.Annot void m() {}", "beMetaAnnotatedWith(com.example.Marker)"),
            method("notBeMetaAnnotatedWith(Marker.class)", "void m() {}", "notBeMetaAnnotatedWith(com.example.Marker)"),
            method("haveRawReturnType(Dto.class)", "com.example.Dto m() { return null; }", "haveRawReturnType(com.example.Dto)"),
        )
    }

    private fun declaringClassPredicateCases(): List<Pair<String, String>> = listOf(
        "areAnnotatedWith(Marker.class)" to "areAnnotatedWith(com.example.Marker)",
        "areNotAnnotatedWith(Marker.class)" to "areNotAnnotatedWith(com.example.Marker)",
        "areMetaAnnotatedWith(Marker.class)" to "areMetaAnnotatedWith(com.example.Marker)",
        "areAssignableTo(Base.class)" to "areAssignableTo(com.example.Base)",
        "implement(Iface.class)" to "implement(com.example.Iface)",
        "resideInAPackage(\"..x..\")" to "resideInAPackage(..x..)",
        "resideInAnyPackage(\"..x..\", \"..y..\")" to "resideInAnyPackage(..x.., ..y..)",
        "haveSimpleNameEndingWith(\"Impl\")" to "haveSimpleNameEndingWith(Impl)",
        "haveSimpleNameNotEndingWith(\"Impl\")" to "haveSimpleNameNotEndingWith(Impl)",
        "areInterfaces()" to "areInterfaces",
        "areNotInterfaces()" to "areNotInterfaces",
        "areEnums()" to "areEnums",
        "areNotEnums()" to "areNotEnums",
    )

    private companion object {
        /** `PredicateExpr.ResideInPackages` merges both DSL methods, so every generator prints `resideInPackages(...)`. */
        val NORMALIZED_NOTATIONS = mapOf(
            "resideInAPackage(\"..x..\")" to "resideInPackages(..x..)",
            "resideInAnyPackage(\"..x..\", \"..y..\")" to "resideInPackages(..x.., ..y..)",
        )

        const val MODIFIER_DISPLAY_ISSUE = "#179 (unified generator: #180)"

        fun String.withMethodsEntryPoint(): String = if (contains('.')) this else "noMethods.$this"

        val KNOWN_DIFFERENCES: Map<Pair<Source, String>, KnownDifference> = buildMap {
            put(Source.PARSER to "noMethods.bePackagePrivate()", KnownDifference("bePackage-private", MODIFIER_DISPLAY_ISSUE))
            put(Source.PARSER to "noMethods.notBePackagePrivate()", KnownDifference("notBePackage-private", MODIFIER_DISPLAY_ISSUE))
            mapOf(
                "bePrivate()" to "be private",
                "notBePrivate()" to "notBe private",
                "bePublic()" to "be public",
                "notBePublic()" to "notBe public",
                "beProtected()" to "be protected",
                "notBeProtected()" to "notBe protected",
                "bePackagePrivate()" to "be package-private",
                "notBePackagePrivate()" to "notBe package-private",
                "notBeStatic()" to "notBe static",
                "beFinal()" to "be final",
                "notBeFinal()" to "notBe final",
                "noFields.beStatic()" to "be static",
            ).forEach { (key, actual) -> put(Source.EVALUATOR to key.withMethodsEntryPoint(), KnownDifference(actual, MODIFIER_DISPLAY_ISSUE)) }
        }
    }
}

package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * A field assigned a predefined rule of ArchUnit (#169) is discovered: a rule of [PredefinedRuleCatalog] is evaluated
 * through the rule model, any other is listed as an ArchUnit predefined rule that is not evaluated. The class is told by
 * its resolved qualified name, so a project class with the same names is a plain reference.
 */
class PredefinedRuleDiscoveryTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitPredefinedRuleDeclarations()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addFileToProject("com/tngtech/archunit/junit/$name", Path.of(SUPPORT, name).toFile().readText())
        }
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", testData("ProjectGeneralCodingRules.java"))
        myFixture.addJavaFileAtPackagePath("PredefinedRules.java", testData("PredefinedRules.java"))
    }

    fun testMappedPredefinedRuleIsSupportedAndOthersAreListedWithTheirOwnReason() {
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }

        assertEquals(
            mapOf(
                "no_field_injection" to SupportStatus.Supported,
                "no_field_injection_static_import" to SupportStatus.Supported,
                "no_jodatime" to SupportStatus.Unsupported(UnsupportedReason.PredefinedRule("$LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME")),
                "no_upper_packages" to SupportStatus.Unsupported(UnsupportedReason.PredefinedRule("$LIBRARY.DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES")),
                "same_names_in_project" to SupportStatus.Unsupported(
                    UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER),
                ),
            ),
            discoveries.mapValues { it.value.descriptor.supportStatus },
        )
        assertEquals(
            setOf("no_field_injection", "no_field_injection_static_import"),
            discoveries.values.filter { it.liveRule != null }.map { it.ruleName }.toSet(),
        )
        listOf("no_jodatime", "no_upper_packages", "same_names_in_project").forEach { name ->
            assertEquals(name, SubjectKind.NotDetermined, discoveries.getValue(name).descriptor.subject)
        }
    }

    fun testFieldInjectionIsTheNoFieldsRuleOfArchUnitWithItsRuleText() {
        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "no_field_injection" }
        val rule = discovery.liveRule as MemberConventionRule
        val annotations = listOf(
            "org.springframework.beans.factory.annotation.Autowired",
            "org.springframework.beans.factory.annotation.Value",
            "com.google.inject.Inject",
            "javax.inject.Inject",
            "javax.annotation.Resource",
            "jakarta.inject.Inject",
            "jakarta.annotation.Resource",
        )

        assertEquals(MemberSubjectKind.Fields, rule.subject)
        assertEquals(MemberPredicateExpr.All, rule.predicate)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertEquals(annotations, rule.condition.orLeaves().map { (it as MemberConditionExpr.BeAnnotatedWith).qualifiedName })
        assertTrue(rule.condition.orLeaves().all { it is MemberConditionExpr.BeAnnotatedWith && it.required && !it.metaAnnotated })
        assertEquals(AnalyzeScope.Packages(listOf("com.example")), rule.analyzeScope)
        val reason = "field injection is considered harmful; use constructor injection or setter injection instead; " +
            "see https://stackoverflow.com/q/39890849 for detailed explanations"
        assertEquals(reason, rule.reason)
        assertEquals(reason, discovery.descriptor.reason)
        assertEquals(
            listOf(RuleModifier.As("no classes should use field injection"), RuleModifier.Because(reason)),
            discovery.descriptor.ruleModifiers,
        )
        assertEquals(SubjectKind.Fields, discovery.descriptor.subject)
        assertEquals(RulePolarity.NEGATIVE, discovery.descriptor.polarity)
    }

    fun testOverviewShowsTheDedicatedReasonForAPredefinedRuleThatIsNotEvaluated() {
        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveries()
        val text = ArchUnitLensRuleOverviewFormatter.render(discoveries.map { RuleOverviewItem(it, "PredefinedRules.java") }, service.scanMetrics())
        val label = ArchUnitLensBundle.message("overview.unsupported.predefinedRule")

        assertEquals(label, UnsupportedReason.PredefinedRule("any").label())
        assertTrue(text, text.contains(ArchUnitLensBundle.message("overview.group.unsupported", label)))
        val details = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "no_jodatime" }, "PredefinedRules.java"),
            currentPackage = null,
        )
        assertTrue(details, details.contains(ArchUnitLensBundle.message("overview.status.unsupported", label)))
        // Positive control: the evaluated predefined rule is listed as supported.
        val supported = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(discoveries.single { it.ruleName == "no_field_injection" }, "PredefinedRules.java"),
            currentPackage = null,
        )
        assertTrue(supported, supported.contains(ArchUnitLensBundle.message("overview.status.supported")))
        assertFalse(supported, supported.contains(label))
    }

    fun testLookupEvaluatesOnlyTheArchUnitReleasesWithTheDefinitionOfTheTable() {
        fun lookup(version: ArchUnitVersion?) = PredefinedRuleCatalog.lookup(PredefinedRuleReference("$LIBRARY.GeneralCodingRules", "NO_CLASSES_SHOULD_USE_FIELD_INJECTION", version))
        val definition = PredefinedRuleCatalog.definitions.single()

        // An unknown release is taken to be the reference version, as everywhere else.
        listOf(null, ArchUnitVersion(1, 3, 0), ArchUnitVersion(1, 4, 1), ArchUnitVersion(1, 5, 1)).forEach { version ->
            assertEquals(version.toString(), PredefinedRuleLookup.Evaluated(definition), lookup(version))
        }
        // 1.2.x does not list the jakarta annotations; a release after the newest known one is not known.
        listOf(ArchUnitVersion(1, 2, 2), ArchUnitVersion(0, 23, 0), ArchUnitVersion(1, 5, 2), ArchUnitVersion(2, 0, 0)).forEach { version ->
            assertEquals(
                version.toString(),
                PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule("$LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION", version)),
                lookup(version),
            )
        }
        assertEquals(
            PredefinedRuleLookup.NotEvaluated(UnsupportedReason.PredefinedRule("$LIBRARY.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME")),
            PredefinedRuleCatalog.lookup(PredefinedRuleReference("$LIBRARY.GeneralCodingRules", "NO_CLASSES_SHOULD_USE_JODATIME", ArchUnitVersion(1, 4, 1))),
        )
    }

    /** Raising the newest known ArchUnit means checking every definition against that release first. */
    fun testEveryDefinitionIsCheckedThroughTheNewestKnownArchUnit() {
        PredefinedRuleCatalog.definitions.forEach { definition ->
            assertEquals(definition.fieldName, VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT, definition.until)
            assertTrue(definition.fieldName, definition.since <= ArchUnitVersion(1, 4, 1))
        }
    }

    private fun MemberConditionExpr.orLeaves(): List<MemberConditionExpr> = when (this) {
        is MemberConditionExpr.Or -> left.orLeaves() + right.orLeaves()
        else -> listOf(this)
    }

    private fun testData(name: String): String = Path.of("src/test/testData/predefinedRules", name).toFile().readText()

    private companion object {
        const val LIBRARY = "com.tngtech.archunit.library"
        const val SUPPORT = "src/test/testData/archunitOracle/support/com/tngtech/archunit/junit"
    }
}

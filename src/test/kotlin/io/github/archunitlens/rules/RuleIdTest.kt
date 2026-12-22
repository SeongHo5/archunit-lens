package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.testData
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * Every discovered rule is identified by the binary name of its declaring class, the kind of its member, and the
 * member name, and is shown as `Class.member`.
 */
class RuleIdTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        // An @ArchTest method is listed only when its annotation resolves to ArchUnit's.
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("realLibrary/junit/ArchTest.java"))
    }

    fun testLabelNamesTheClassWithoutItsPackageAndNestedClassesAsInSource() {
        assertEquals("Rules.rule", RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule").label)
        assertEquals("Rules.rule", RuleId("Rules", RuleMemberKind.FIELD, "rule").label)
        assertEquals("Outer.Inner.rule", RuleId("com.example.Outer\$Inner", RuleMemberKind.FIELD, "rule").label)
        assertEquals("Rules.check()", RuleId("com.example.Rules", RuleMemberKind.METHOD, "check").label)
        assertEquals("rule", RuleId(null, RuleMemberKind.FIELD, "rule").label)
        assertEquals("check", RuleId(null, RuleMemberKind.METHOD, "check").label)
    }

    /** The label cannot tell a `$` of a class's own name from a nesting separator; the id keeps the exact name. */
    fun testDollarInAClassNameIsShownAsANestingSeparatorButKeptInTheId() {
        val id = RuleId("com.example.My\$Rules", RuleMemberKind.FIELD, "rule")

        assertEquals("My.Rules.rule", id.label)
        assertEquals("com.example.My\$Rules", id.declaringClass)
    }

    fun testSameMemberNameInTwoRuleClassesGivesTwoIds() {
        addRules("com/example/rules/AlphaRules.java", ruleClass("AlphaRules", "services_are_enums"))
        addRules("com/example/rules/ZetaRules.java", ruleClass("ZetaRules", "services_are_enums"))

        val ids = project.service<ArchRuleProjectService>().discoveries().map { it.id }

        assertSameElements(
            ids,
            RuleId("com.example.rules.AlphaRules", RuleMemberKind.FIELD, "services_are_enums"),
            RuleId("com.example.rules.ZetaRules", RuleMemberKind.FIELD, "services_are_enums"),
        )
        assertSameElements(ids.map { it.label }, "AlphaRules.services_are_enums", "ZetaRules.services_are_enums")
    }

    fun testFieldAndMethodOfOneNameInOneClassGiveTwoIds() {
        addRules("com/example/rules/Rules.java", testData("javaSources/ruleIds/Rules.java"))

        val discoveries = project.service<ArchRuleProjectService>().discoveries()

        assertSameElements(
            discoveries.map { it.id },
            RuleId("com.example.rules.Rules", RuleMemberKind.FIELD, "rule"),
            RuleId("com.example.rules.Rules", RuleMemberKind.METHOD, "rule"),
        )
        assertSameElements(discoveries.map { it.id.label }, "Rules.rule", "Rules.rule()")
        assertEquals(RuleMemberKind.FIELD, discoveries.single { it.liveRule != null }.id.kind)
    }

    fun testRuleOfANestedClassIsIdentifiedByTheBinaryName() {
        addRules("com/example/rules/Outer.java", testData("javaSources/ruleIds/Outer.java"))

        val id = project.service<ArchRuleProjectService>().discoveries().single().id

        assertEquals(RuleId("com.example.rules.Outer\$Inner", RuleMemberKind.FIELD, "nested_rule"), id)
        assertEquals("Outer.Inner.nested_rule", id.label)
        assertEquals("com.example.rules.Outer\$Inner", id.declaringClass)
    }

    fun testIdStaysTheSameWhenTheRuleFileIsEditedAndDiscoveredAgain() {
        val file = addRules("com/example/rules/ZetaRules.java", ruleClass("ZetaRules", "services_are_enums"))
        val service = project.service<ArchRuleProjectService>()
        val before = service.discoveries().single()

        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(file) ?: error("Expected rule document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(
                document.text
                    .replace("public class ZetaRules {", "public class ZetaRules {\n    static final String UNRELATED = \"x\";\n")
                    .replace("beEnums()", "beInterfaces()"),
            )
            documentManager.commitDocument(document)
        }
        val after = service.discoveries().single()

        assertFalse("The rule was not discovered again", before.descriptor.condition == after.descriptor.condition)
        assertEquals(before.id, after.id)
        assertEquals(RuleId("com.example.rules.ZetaRules", RuleMemberKind.FIELD, "services_are_enums"), after.id)
    }

    private fun addRules(
        path: String,
        source: String,
    ) = myFixture.addFileToProject(path, source)

    private fun ruleClass(
        className: String,
        ruleName: String,
    ): String = """
        package com.example.rules;

        import com.tngtech.archunit.junit.AnalyzeClasses;
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        @AnalyzeClasses(packages = "")
        public class $className {
            @ArchTest
            static final ArchRule $ruleName = classes().that().resideInAPackage("..service..").should().beEnums();
        }
    """.trimIndent()
}

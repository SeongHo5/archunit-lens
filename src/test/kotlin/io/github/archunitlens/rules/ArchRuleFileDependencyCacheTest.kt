package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.roots.LanguageLevelModuleExtension
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.java.LanguageLevel
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path

/**
 * Discovery reuses a rule file until its content or an input it was resolved from changes (#198).
 *
 * Every fixture resolves `@ArchTest`, `ArchRule`, and the ArchUnit entry points, so a rule file depends on
 * Java-wide changes only where a test says so. Each test asserts both the reparse count and the rules that
 * a stale cache would get wrong.
 */
class ArchRuleFileDependencyCacheTest : BasePlatformTestCase() {
    private lateinit var archTestFile: PsiFile

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        archTestFile = myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("ArchTest.java"))
        // The rule classes of the fixtures carry @AnalyzeClasses(packages = ""), so a test class runs their rules.
        addAnalyzeClassesDeclaration()
    }

    fun testUnrelatedJavaAndNonJavaEditsReuseAllThirtyRuleFiles() {
        val fixture = addThirtyRuleFiles()
        val service = project.service<ArchRuleProjectService>()
        val initial = service.discoveries()
        assertEquals(RULE_FILES * RULES_PER_FILE, initial.size)
        assertEquals("every generated rule must resolve", initial.size, initial.count { it.liveRule != null })
        assertEquals(RULE_FILES, service.scanMetrics().parsedRuleCandidateFiles)

        fixture.unrelated.edit { "// class-level comment\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        fixture.unrelated.edit { it.replace("void run() {}", "void run() { int changed = 1; }") }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        myFixture.addFileToProject("com/example/app/AnotherUnrelated.java", "package com.example.app; public class AnotherUnrelated {}")
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        fixture.notes.edit { "$it\nmore notes" }
        val metrics = service.recollect()

        assertEquals(0, metrics.parsedRuleCandidateFiles)
        assertEquals(RULE_FILES, metrics.archRuleCandidateFiles)
        assertEquals(RULE_FILES * RULES_PER_FILE, metrics.archRuleSources)
        assertEquals(initial, service.discoveries())

        // Positive control in the same fixture: a rule file whose own content changed is parsed again.
        fixture.firstRuleFile.edit { "// touched\n$it" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
    }

    fun testRuleFileEditReparsesOnlyThatRuleFile() {
        val fixture = addThirtyRuleFiles()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("Service", service.discovery("rule_0_0").liveRule.requiredSuffix)

        fixture.firstRuleFile.edit { it.replace("haveSimpleNameEndingWith(\"Service\")", "haveSimpleNameEndingWith(\"Handler\")") }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("Handler", service.discovery("rule_0_0").liveRule.requiredSuffix)
        assertEquals("Service", service.discovery("rule_1_0").liveRule.requiredSuffix)
    }

    fun testClassLiteralTargetEditReparsesOnlyItsRuleFile() {
        val fixture = addThirtyRuleFiles()
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discovery("rule_3_2").liveRule is ClassConventionRule)

        fixture.uniqueTarget.edit { "$it\n// touched" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discovery("rule_3_2").liveRule is ClassConventionRule)

        fixture.uniqueTarget.edit { it.replace("class OnlyInRules3", "class RenamedTarget") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discovery("rule_3_2").liveRule)
        assertEquals(listOf("rule_3_2"), service.metadataOnlyRuleNames())
    }

    fun testEntryPointOwnershipInputEditsReparseOnlyTheirRuleFiles() {
        val fixture = addThirtyRuleFiles()
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.metadataOnlyRuleNames().isEmpty())

        // Rules5 extends OwnershipBase: an inherited classes() takes precedence over the static import.
        fixture.ownershipBase.edit { it.replace("{}", "{ public static Object classes() { return null; } }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(rulesWithRoot(5, "classes"), service.metadataOnlyRuleNames())

        // Rules7 imports ArchRuleDefinition.* and Helpers.* on demand: a second noClasses() is ambiguous.
        fixture.helpers.edit { it.replace("{}", "{ public static Object noClasses() { return null; } }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(rulesWithRoot(5, "classes") + rulesWithRoot(7, "noClasses"), service.metadataOnlyRuleNames())

        fixture.ownershipBase.edit { it.replace("{ public static Object classes() { return null; } }", "{}") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(rulesWithRoot(7, "noClasses"), service.metadataOnlyRuleNames())
    }

    /** The prefix `priority(...)` is the root of its chain, so a second `priority` it may resolve to is an ownership input too. */
    fun testPriorityRootOwnershipEditReparsesItsRuleFile() {
        val helpers = myFixture.addFileToProject("com/example/helpers/PriorityHelpers.java", "package com.example.helpers;\n\npublic class PriorityHelpers {}\n")
        myFixture.addFileToProject(
            "com/example/rules/PriorityRules.java",
            """
                package com.example.rules;

                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import com.tngtech.archunit.lang.Priority;
                import static com.example.helpers.PriorityHelpers.*;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class PriorityRules {
                    @ArchTest
                    static final ArchRule prioritized = priority(Priority.HIGH).classes().should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        assertNotNull(service.discovery("prioritized").liveRule)
        assertEquals(RulePriority.HIGH, service.discovery("prioritized").descriptor.priority)

        // A second priority(...) imported on demand makes the root ambiguous.
        helpers.edit { it.replace("{}", "{ public static Object priority(Priority priority) { return null; } }").replace("helpers;", "helpers;\nimport com.tngtech.archunit.lang.Priority;") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(listOf("prioritized"), service.metadataOnlyRuleNames())
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("priority")),
            service.discovery("prioritized").descriptor.supportStatus,
        )
    }

    /** The root of a layer rule is an ownership input like the ones of `ArchRuleDefinition`, and its constants are value inputs (#168). */
    fun testLayerRuleRootOwnershipAndConstantEditsReparseItsRuleFile() {
        myFixture.addArchUnitArchitecturesDeclaration()
        // Without java.lang.String in the fixture, a String constant has no value.
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        val helpers = myFixture.addFileToProject("com/example/helpers/LayerHelpers.java", "package com.example.helpers;\n\npublic class LayerHelpers {}\n")
        val names = myFixture.addFileToProject(
            "com/example/helpers/LayerNames.java",
            "package com.example.helpers; public class LayerNames { public static final String PACKAGE = \"..service..\"; }",
        )
        myFixture.addFileToProject(
            "com/example/rules/LayerRules.java",
            """
                package com.example.rules;

                import com.example.helpers.LayerNames;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.example.helpers.LayerHelpers.*;
                import static com.tngtech.archunit.library.Architectures.*;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LayerRules {
                    @ArchTest
                    static final ArchRule layers = layeredArchitecture().consideringAllDependencies()
                            .layer("Service").definedBy(LayerNames.PACKAGE)
                            .whereLayer("Service").mayNotBeAccessedByAnyLayer();
                }
            """.trimIndent(),
        )
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()

        fun layerPatterns() = service.discovery("layers").descriptor.layerRule?.layers?.single()?.patterns

        assertEquals(listOf("..service.."), layerPatterns())

        names.edit { it.replace("..service..", "..application..") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(listOf("..application.."), layerPatterns())

        // A second layeredArchitecture() imported on demand makes the root ambiguous.
        helpers.edit { it.replace("{}", "{ public static Object layeredArchitecture() { return null; } }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(layerPatterns())
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("layeredArchitecture")),
            service.discovery("layers").descriptor.supportStatus,
        )

        // Positive control of the reparse counts: an edit that the rule was not read from reparses nothing.
        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
    }

    fun testDeclaredTypeSupertypeEditReparsesRuleFileAndChangesTheUnsupportedShape() {
        val base = myFixture.addFileToProject(
            "com/example/types/RuleBase.java",
            "package com.example.types;\n\npublic interface RuleBase extends com.tngtech.archunit.lang.ArchRule {}\n",
        )
        myFixture.addFileToProject("com/example/types/CustomRule.java", "package com.example.types; public interface CustomRule extends RuleBase {}")
        myFixture.addFileToProject(
            "com/example/rules/CustomTypeRules.java",
            """
                package com.example.rules;

                import com.example.types.CustomRule;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class CustomTypeRules {
                    @ArchTest
                    static final CustomRule custom = classes().should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    static final ArchRule live = classes().that().resideInAPackage("..service..")
                            .should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE, service.declarationShape("custom"))
        assertNotNull(service.discovery("live").liveRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        // The declared type stays the same; only a supertype two levels up changes.
        base.edit { it.replace(" extends com.tngtech.archunit.lang.ArchRule", "") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE, service.declarationShape("custom"))

        base.edit { it.replace("interface RuleBase", "interface RuleBase extends com.tngtech.archunit.lang.ArchRule") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE, service.declarationShape("custom"))
        assertNotNull(service.discovery("live").liveRule)
    }

    fun testSamePackageClassRenamedToShadowOnDemandImportReparsesRuleFile() {
        myFixture.addFileToProject("com/example/lib/Base.java", "package com.example.lib; public class Base {}")
        myFixture.addFileToProject("com/example/rules/ShadowedTargetRules.java", testData("ShadowedTargetRules.java"))
        val samePackageClass = myFixture.addFileToProject(
            "com/example/rules/Helper.java",
            "package com.example.rules;\n\nclass Helper {}\n",
        )
        val service = project.service<ArchRuleProjectService>()
        assertEquals("com.example.lib.Base", service.assignableTarget())

        samePackageClass.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        samePackageClass.edit { it.replace("class Helper", "class Base") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("com.example.rules.Base", service.assignableTarget())
    }

    fun testClassInAnotherOnDemandPackageMakesRuleTargetAmbiguous() {
        myFixture.addFileToProject("com/example/lib/Base.java", "package com.example.lib; public class Base {}")
        myFixture.addFileToProject(
            "com/example/rules/AmbiguousTargetRules.java",
            testData("ShadowedTargetRules.java")
                .replace("import com.example.lib.*;", "import com.example.lib.*;\nimport com.example.other.*;")
                .replace("class ShadowedTargetRules", "class AmbiguousTargetRules"),
        )
        myFixture.addFileToProject("com/example/other/Other.java", "package com.example.other; public class Other {}")
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("com.example.lib.Base", service.assignableTarget())

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        myFixture.addFileToProject("com/example/other/Base.java", "package com.example.other; public class Base {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testNewSamePackageClassShadowingJavaLangReparsesPackageListRule() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("com/example/rules/PackageListRules.java", testData("PackageListRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        myFixture.addFileToProject("com/example/rules/String.java", "package com.example.rules; public class String {}")

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testStringTypeTargetsReparseWhenTheyAppearAndChange() {
        myFixture.addFileToProject("com/example/rules/StringTargetRules.java", testData("StringTargetRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)

        val target = myFixture.addFileToProject("com/example/targets/StringTarget.java", "package com.example.targets; public class StringTarget {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        target.edit { it.replace("class StringTarget", "class RenamedStringTarget") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    /** The class inheritance leaves look up a String type argument while parsing, like `beAssignableTo`. */
    fun testStringTypeTargetsOfClassInheritanceLeavesReparseWhenTheyAppearAndChange() {
        myFixture.addFileToProject("com/example/rules/InheritanceStringTargetRules.java", testData("InheritanceStringTargetRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(5, service.discoveries().size)
        assertTrue(service.discoveries().all { it.liveRule == null })

        val target = myFixture.addFileToProject("com/example/targets/StringTarget.java", "package com.example.targets; public interface StringTarget {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().all { it.liveRule is ClassConventionRule })

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        target.edit { it.replace("interface StringTarget", "interface RenamedStringTarget") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().all { it.liveRule == null })
    }

    fun testDefaultPackageInterfaceTargetReparsesWhenItAppearsAndChanges() {
        myFixture.addFileToProject("InterfaceTargetRules.java", testData("InterfaceTargetRules.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)

        val target = myFixture.addFileToProject("Target.java", "public interface Target {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNotNull(service.discoveries().single().liveRule)

        target.edit { it.replace("interface Target", "interface RenamedTarget") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testNestedBinaryTargetTracksTheOuterFileWithoutReparsingOnUnrelatedEdits() {
        myFixture.addFileToProject(
            "com/example/rules/StringTargetRules.java",
            testData("StringTargetRules.java").replace("targets.StringTarget", "targets.Outer\$Nested"),
        )
        val outer = myFixture.addFileToProject("com/example/targets/Outer.java", testData("Outer.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertNotNull(service.discoveries().single().liveRule)
        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        outer.edit { it.replace("class Nested", "class Renamed") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testBinaryLookupPreservesDollarIdentifiersAndIgnoresNumberedClasses() {
        val file = myFixture.addFileToProject("com/example/targets/Outer.java", testData("Outer.java"))
        fun lookup(name: String) = findClassByBinaryName(project, "com.example.targets.$name", file.resolveScope)?.jvmBinaryName
        assertEquals("com.example.targets.Outer\$Part\$42", lookup("Outer\$Part\$42"))
        assertEquals("com.example.targets.Outer\$Nested", lookup("Outer\$Nested"))
        assertNull(lookup("Outer.Nested"))
        assertNull(lookup("Outer\$9999999999999"))
    }

    fun testExternalConstantEditsReparseAnalyzeClassesScope() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        // ScopeConstants.ROOT = Prefixes.ROOT + ".allowed"; Prefixes.ROOT = Roots.BASE; Roots.BASE = "com".
        val roots = myFixture.addFileToProject("com/rules/Roots.java", testData("Roots.java"))
        myFixture.addFileToProject("com/rules/Prefixes.java", testData("Prefixes.java"))
        val constants = myFixture.addFileToProject("com/rules/ScopeConstants.java", testData("ScopeConstants.java"))
        myFixture.addFileToProject("com/rules/ConstantScopeRules.java", testData("ConstantScopeRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage("com.allowed").size)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        roots.edit { it.replace("\"com\"", "\"org\"") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.rulesForPackage("com.allowed").isEmpty())
        assertEquals(1, service.rulesForPackage("org.allowed").size)

        constants.edit { it.replace("\".allowed\"", "\".changed\"") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.rulesForPackage("org.allowed").isEmpty())
        assertEquals(1, service.rulesForPackage("org.changed").size)
    }

    fun testConcatenatedBecauseConstantEditReparsesRuleFile() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        val reasons = myFixture.addFileToProject("com/example/rules/Reasons.java", testData("Reasons.java"))
        myFixture.addFileToProject("com/example/rules/ReasonRules.java", testData("ReasonRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("Why: Services stay explicit.", service.discoveries().single().liveRule?.reason)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        reasons.edit { it.replace("Services stay explicit.", "Services keep their suffix.") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("Why: Services keep their suffix.", service.discoveries().single().liveRule?.reason)
        assertEquals("Why: Services keep their suffix.", service.discoveries().single().descriptor.reason)
    }

    /** Issue #156: a DSL argument read from a constant of another file is parsed again with the edited value. */
    fun testOtherFileConstantArgumentEditReparsesRuleFileWithTheNewValue() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/example/rules/SuffixConstants.java", testData("SuffixConstants.java"))
        myFixture.addFileToProject("com/example/rules/ConstantSuffixRules.java", testData("ConstantSuffixRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("Controller", service.requiredSuffix())

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        constants.edit { it.replace("\"Controller\"", "\"Handler\"") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("Handler", service.requiredSuffix())
    }

    /** Issue #156: a type named by a constant String is looked up by its value, so its class is tracked like a literal's. */
    fun testConstantStringTypeTargetReparsesWhenItAppearsAndChanges() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("com/example/rules/ConstantStringTargetRules.java", testData("ConstantStringTargetRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.targets.StringTarget")),
            service.discoveries().single().descriptor.supportStatus,
        )

        val target = myFixture.addFileToProject("com/example/targets/StringTarget.java", "package com.example.targets; public class StringTarget {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("com.example.targets.StringTarget", service.assignableTarget())

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        target.edit { it.replace("class StringTarget", "class RenamedStringTarget") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testNewSamePackageClassShadowingCastTypeReparsesRuleFile() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("com/example/reasons/CastReasons.java", testData("CastReasons.java"))
        myFixture.addFileToProject("com/example/rules/CastReasonRules.java", testData("CastReasonRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("Services stay explicit.", service.discoveries().single().liveRule?.reason)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        myFixture.addFileToProject("com/example/rules/String.java", "package com.example.rules; public class String {}")

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule?.reason)
    }

    fun testRuleFileWithModuleImportRefreshesAfterAnyJavaEditAndShadowingClass() {
        val original = ModuleRootManager.getInstance(module).getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel
        setModuleLanguageLevel(LanguageLevel.JDK_25)
        try {
            myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
            myFixture.addFileToProject("com/example/rules/ModuleImportRules.java", testData("ModuleImportRules.java"))
            myFixture.addFileToProject("com/example/rules/PackageListRules.java", testData("PackageListRules.java"))
            val unrelated = addUnrelatedJavaFile()
            val service = project.service<ArchRuleProjectService>()
            assertEquals(listOf("util_records", "util_records"), service.discoveries().map { it.ruleName })
            assertTrue(service.discoveries().all { it.liveRule is ClassConventionRule })

            // A module import makes every package of the module visible on demand, and those packages are not
            // enumerated, so only the file with the module import follows Java-wide changes (and every other PSI change).
            unrelated.edit { "// touched\n$it" }
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)

            myFixture.addFileToProject("com/example/rules/String.java", "package com.example.rules; public class String {}")

            assertEquals(2, service.recollect().parsedRuleCandidateFiles)
            assertTrue(service.discoveries().all { it.liveRule == null })
        } finally {
            setModuleLanguageLevel(original)
        }
    }

    fun testMovingClassLiteralTargetOutOfTheResolveScopeReparsesRuleFile() {
        val parked = myFixture.tempDirFixture.findOrCreateDir("parked")
        PsiTestUtil.addExcludedRoot(module, parked)
        try {
            val target = myFixture.addFileToProject(
                "com/example/movable/MovableTarget.java",
                "package com.example.movable; public class MovableTarget {}",
            ).virtualFile
            val targetDirectory = target.parent
            val examplePackage = targetDirectory.parent
            myFixture.addFileToProject("com/example/rules/MovableTargetRules.java", testData("MovableTargetRules.java"))
            val unrelated = addUnrelatedJavaFile()
            val service = project.service<ArchRuleProjectService>()
            assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

            unrelated.edit { "// touched\n$it" }
            assertEquals(0, service.recollect().parsedRuleCandidateFiles)

            // A VFS move keeps the file identity and content stamp; only its location leaves the resolve scope.
            moveTo(targetDirectory, parked)
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertNull(service.discoveries().single().liveRule)

            moveTo(targetDirectory, examplePackage)
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

            moveTo(target, parked)
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertNull(service.discoveries().single().liveRule)

            moveTo(target, targetDirectory)
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
        } finally {
            PsiTestUtil.removeExcludedRoot(module, parked)
        }
    }

    fun testNestedClassInheritingPackageListFieldNameReparsesRuleFile() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        val listBase = myFixture.addFileToProject("com/example/lib/ListBase.java", testData("ListBase.java"))
        myFixture.addFileToProject("com/example/rules/MutatedPackageListRules.java", testData("MutatedPackageListRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        // Mutator writes ListBase.PACKAGES, not the rule's package list.
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        listBase.edit { it.replace("    public static String[] PACKAGES = {\"..other..\"};\n", "") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    /**
     * Whether other code uses the `private` field of an architecture depends on what the references with its name resolve to:
     * the nested class reads the field that it inherits until that one is gone.
     */
    fun testNestedClassInheritingArchitectureFieldNameReparsesRuleFile() {
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        val inherited = "protected static com.tngtech.archunit.library.Architectures.OnionArchitecture onion;"
        val base = myFixture.addFileToProject("com/example/lib/OnionBase.java", "package com.example.lib; public class OnionBase { $inherited }")
        myFixture.addFileToProject(
            "com/example/rules/OnionRules.java",
            """
                package com.example.rules;

                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.library.Architectures;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class OnionRules {
                    @ArchTest
                    private static final Architectures.OnionArchitecture onion = Architectures.onionArchitecture().domainModels("..model..");

                    static class Relaxed extends com.example.lib.OnionBase {
                        static { onion.withOptionalLayers(true); }
                    }
                }
            """.trimIndent(),
        )
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        val shared = SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE))
        assertTrue(service.discoveries().single().liveRule is LayerConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        base.edit { it.replace(inherited, "") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(shared, service.discoveries().single().descriptor.supportStatus)

        base.edit { it.replace("{  }", "{ $inherited }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is LayerConventionRule)
    }

    /**
     * Whether an annotation of an architecture field may generate code depends on the class it resolves to: `@ArchTag` is
     * unknown until its class appears, and a class of the package takes the name `@Deprecated` from the one of `java.lang`.
     */
    fun testAnnotationOfArchitectureFieldThatResolvesDifferentlyReparsesRuleFile() {
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("java/lang/Deprecated.java", "package java.lang; public @interface Deprecated {}")
        myFixture.addFileToProject(
            "com/example/rules/OnionRules.java",
            """
                package com.example.rules;

                import com.tngtech.archunit.junit.ArchTag;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.library.Architectures;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class OnionRules {
                    @ArchTest @ArchTag("onion") @Deprecated
                    private static final Architectures.OnionArchitecture onion = Architectures.onionArchitecture().domainModels("..model..");
                }
            """.trimIndent(),
        )
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        val shared = SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE))
        assertEquals(shared, service.discoveries().single().descriptor.supportStatus)

        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTag.java", "package com.tngtech.archunit.junit; public @interface ArchTag { String value(); }")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is LayerConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        myFixture.addFileToProject("com/example/rules/Deprecated.java", "package com.example.rules; public @interface Deprecated {}")
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(shared, service.discoveries().single().descriptor.supportStatus)
    }

    fun testNewSamePackageSuperclassDeclaringEntryPointReparsesRuleFile() {
        myFixture.addFileToProject("com/example/lib/Base.java", "package com.example.lib; public class Base {}")
        myFixture.addFileToProject("com/example/rules/InheritedRootRules.java", testData("InheritedRootRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        // The same-package Base shadows the on-demand import in the extends clause and brings its own classes().
        myFixture.addFileToProject(
            "com/example/rules/Base.java",
            "package com.example.rules; public class Base { public static Object classes() { return null; } }",
        )
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testFieldInheritedByEnclosingClassOfConstantShadowedInMiddleClassReparsesRuleFile() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("com/example/reasons/Top.java", "package com.example.reasons; public class Top { public static final String BASE = \"top\"; }")
        val middle = myFixture.addFileToProject("com/example/reasons/Mid.java", "package com.example.reasons; public class Mid extends Top {}")
        myFixture.addFileToProject(
            "com/example/reasons/Outer.java",
            "package com.example.reasons; public class Outer extends Mid { public static class Inner { public static final java.lang.String REASON = BASE + \" reason\"; } }",
        )
        myFixture.addFileToProject("com/example/rules/NestedReasonRules.java", testData("NestedReasonRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("top reason", service.discoveries().single().liveRule?.reason)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        middle.edit { it.replace("extends Top {}", "extends Top { public static final String BASE = \"mid\"; }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("mid reason", service.discoveries().single().liveRule?.reason)
    }

    fun testQualifiedConstantShadowedInQualifierHierarchyReparsesRuleFile() {
        myFixture.addFileToProject("java/lang/String.java", archRulesData("analyzeScopeString.java"))
        myFixture.addFileToProject("com/example/reasons/Top.java", "package com.example.reasons; public class Top { public static final String REASON = \"top\"; }")
        val middle = myFixture.addFileToProject("com/example/reasons/Mid.java", "package com.example.reasons; public class Mid extends Top {}")
        myFixture.addFileToProject("com/example/reasons/Reasons.java", "package com.example.reasons; public class Reasons extends Mid {}")
        myFixture.addFileToProject("com/example/rules/QualifiedReasonRules.java", testData("QualifiedReasonRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals("top", service.discoveries().single().liveRule?.reason)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        middle.edit { it.replace("extends Top {}", "extends Top { public static final String REASON = \"mid\"; }") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("mid", service.discoveries().single().liveRule?.reason)
    }

    fun testPackagesOfTargetEditReparsesAnalyzeClassesScope() {
        val anchor = myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", archRulesData("analyzeScopeAnchor.java"))
        myFixture.addFileToProject("com/rules/PackagesOfScopeRules.java", testData("PackagesOfScopeRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage("com.allowed.domain").size)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        anchor.edit { it.replace("package com.allowed.domain;", "package com.changed;") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.rulesForPackage("com.allowed.domain").isEmpty())
        assertEquals(AnalyzeScope.Unknown, service.discoveries().single().descriptor.scope)
    }

    fun testArchIgnoreDeclarationEditReparsesIgnoringRuleFile() {
        val archIgnore = myFixture.addFileToProject(
            "com/tngtech/archunit/junit/ArchIgnore.java",
            Path.of("src/test/testData/archIgnore/ArchIgnore.java").toFile().readText(),
        )
        myFixture.addFileToProject("com/example/rules/IgnoredRules.java", testData("IgnoredRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("active_rule"), service.discoveries().map { it.ruleName })

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        val annotationSource = archIgnore.text
        archIgnore.edit { "package com.tngtech.archunit.junit;\n\npublic class ArchIgnore {}\n" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(listOf("ignored_rule", "active_rule"), service.discoveries().map { it.ruleName })

        archIgnore.edit { annotationSource }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(listOf("active_rule"), service.discoveries().map { it.ruleName })
    }

    fun testCountsOfLeftOutMembersSurviveEveryReuseOfTheRuleFile() {
        val fixture = addMixedRules()
        val service = project.service<ArchRuleProjectService>()
        service.discoveries()
        fixture.archTest.edit { ARCH_TEST_AS_CLASS }

        val initial = service.recollect()

        assertEquals(1, initial.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 1, listed = 1), initial.leftOut())

        fixture.unrelated.edit { "// touched\n$it" }
        val afterUnrelatedEdit = service.recollect()
        assertEquals(0, afterUnrelatedEdit.parsedRuleCandidateFiles)
        assertEquals(initial.leftOut(), afterUnrelatedEdit.leftOut())

        // A new Java file re-stamps the dependencies of the reused entry, which copies it.
        myFixture.addFileToProject("com/example/app/AnotherUnrelated.java", "package com.example.app; public class AnotherUnrelated {}")
        val afterNewFile = service.recollect()
        assertEquals(0, afterNewFile.parsedRuleCandidateFiles)
        assertEquals(initial.leftOut(), afterNewFile.leftOut())

        // Positive control: a member added to the rule file is counted once the file is parsed again.
        fixture.mixedRules.edit { it.replace("    @ArchTest\n    void method_rule", "    @ArchTest\n    void another_method(Object classes) {}\n\n    @ArchTest\n    void method_rule") }
        val afterRuleFileEdit = service.recollect()
        assertEquals(1, afterRuleFileEdit.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 2, listed = 1), afterRuleFileEdit.leftOut())
    }

    fun testArchTestAnnotationEditMovesMembersBetweenTheListAndTheUnresolvedCount() {
        val fixture = addMixedRules()
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("evaluated", "method_rule"), service.discoveries().map { it.ruleName })
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 0, listed = 2), service.scanMetrics().leftOut())
        fixture.unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        fixture.archTest.edit { ARCH_TEST_AS_CLASS }
        val unresolved = service.recollect()
        assertEquals(1, unresolved.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 1, listed = 1), unresolved.leftOut())
        assertEquals(listOf("evaluated"), service.discoveries().map { it.ruleName })

        fixture.archTest.edit { ARCH_TEST_AS_ANNOTATION }
        val resolved = service.recollect()
        assertEquals(1, resolved.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 0, listed = 2), resolved.leftOut())
        assertEquals(listOf("evaluated", "method_rule"), service.discoveries().map { it.ruleName })
    }

    fun testArchIgnoreAnnotationEditMovesMembersBetweenTheListAndTheIgnoredCount() {
        val fixture = addMixedRules()
        val service = project.service<ArchRuleProjectService>()
        service.discoveries()
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 0, listed = 2), service.scanMetrics().leftOut())
        fixture.unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        fixture.archIgnore.edit { "package com.tngtech.archunit.junit;\n\npublic class ArchIgnore {}\n" }
        val notIgnored = service.recollect()
        assertEquals(1, notIgnored.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 0, unresolvedAnnotation = 0, listed = 3), notIgnored.leftOut())
        assertEquals(listOf("evaluated", "method_rule", "ignored_rule"), service.discoveries().map { it.ruleName })

        fixture.archIgnore.edit { ARCH_IGNORE_AS_ANNOTATION }
        val ignored = service.recollect()
        assertEquals(1, ignored.parsedRuleCandidateFiles)
        assertEquals(LeftOut(archIgnored = 1, unresolvedAnnotation = 0, listed = 2), ignored.leftOut())
    }

    fun testExcludingClassLiteralTargetRootReparsesRuleFile() {
        myFixture.addFileToProject(
            "extra-source/com/example/extra/ExtraTarget.java",
            "package com.example.extra; public class ExtraTarget {}",
        )
        val extraDirectory = myFixture.tempDirFixture.getFile("extra-source") ?: error("Expected extra-source directory")
        myFixture.addFileToProject("com/example/rules/RootTargetRules.java", testData("RootTargetRules.java"))
        val unrelated = addUnrelatedJavaFile()
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        unrelated.edit { "// touched\n$it" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        PsiTestUtil.addExcludedRoot(module, extraDirectory)
        try {
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertNull(service.discoveries().single().liveRule)
        } finally {
            PsiTestUtil.removeExcludedRoot(module, extraDirectory)
        }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    fun testDumbModeRoundTripRevalidatesRuleFilesAndPicksUpDependencyEdits() {
        val target = myFixture.addFileToProject(
            "com/example/targets/DumbTarget.java",
            "package com.example.targets; public class DumbTarget {}",
        )
        myFixture.addFileToProject("com/example/rules/Rules0.java", ruleFile(0))
        myFixture.addFileToProject("com/example/rules/DumbRules.java", dumbTargetRules())
        repeat(SHARED_TARGETS) { addSharedTarget(it) }
        myFixture.addFileToProject("com/example/targets/Marker.java", "package com.example.targets; public @interface Marker {}")
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discovery("assignable_to_dumb_target").liveRule is ClassConventionRule)
        assertTrue(service.metadataOnlyRuleNames().isEmpty())

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            target.edit { it.replace("class DumbTarget", "class RenamedDumbTarget") }
        }

        val metrics = service.recollect()
        assertEquals("every rule file is revalidated after indexing", 2, metrics.parsedRuleCandidateFiles)
        assertEquals(listOf("assignable_to_dumb_target"), service.metadataOnlyRuleNames())
    }

    fun testScanExclusionRoundTripReflectsEditsMadeWhileExcluded() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = ""
            val rules = myFixture.addFileToProject("excluded-rules/com/example/rules/SuffixRules.java", suffixRules("Controller"))
            val service = project.service<ArchRuleProjectService>()
            assertEquals("Controller", service.requiredSuffix())

            state.excludedPathFragments = "excluded-rules"
            assertTrue(service.discoveries().isEmpty())
            rules.edit { it.replace("\"Controller\"", "\"Handler\"") }
            assertTrue(service.discoveries().isEmpty())

            state.excludedPathFragments = ""
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertEquals("Handler", service.requiredSuffix())
        } finally {
            state.excludedPathFragments = original
        }
    }

    private fun setModuleLanguageLevel(level: LanguageLevel?) {
        ModuleRootModificationUtil.updateModel(module) {
            it.getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel = level
        }
    }

    private fun addThirtyRuleFiles(): ThirtyRuleFiles {
        repeat(SHARED_TARGETS) { addSharedTarget(it) }
        myFixture.addFileToProject("com/example/targets/Marker.java", "package com.example.targets; public @interface Marker {}")
        val uniqueTarget = myFixture.addFileToProject(
            "com/example/targets/OnlyInRules3.java",
            "package com.example.targets;\n\npublic class OnlyInRules3 {}\n",
        )
        val ownershipBase = myFixture.addFileToProject(
            "com/example/rules/OwnershipBase.java",
            "package com.example.rules;\n\npublic class OwnershipBase {}\n",
        )
        val helpers = myFixture.addFileToProject(
            "com/example/helpers/Helpers.java",
            "package com.example.helpers;\n\npublic class Helpers {}\n",
        )
        val ruleFiles = (0 until RULE_FILES).map { index ->
            myFixture.addFileToProject("com/example/rules/Rules$index.java", ruleFile(index))
        }
        return ThirtyRuleFiles(
            firstRuleFile = ruleFiles.first(),
            unrelated = addUnrelatedJavaFile(),
            notes = myFixture.addFileToProject("notes/notes.txt", "notes\n"),
            uniqueTarget = uniqueTarget,
            ownershipBase = ownershipBase,
            helpers = helpers,
        )
    }

    /**
     * Adds `MixedRules`: one evaluated rule, an `@ArchTest` method that is listed only while `@ArchTest` resolves to an
     * annotation, and an evaluated rule that `@ArchIgnore` leaves out only while it resolves to an annotation.
     */
    private fun addMixedRules(): MixedRules {
        val archIgnore = myFixture.addFileToProject("com/tngtech/archunit/junit/ArchIgnore.java", ARCH_IGNORE_AS_ANNOTATION)
        val mixedRules = myFixture.addFileToProject("com/example/rules/MixedRules.java", testData("MixedRules.java"))
        return MixedRules(mixedRules, addUnrelatedJavaFile(), archTestFile, archIgnore)
    }

    private fun addSharedTarget(index: Int) {
        myFixture.addFileToProject("com/example/targets/Target$index.java", "package com.example.targets; public class Target$index {}")
    }

    private fun addUnrelatedJavaFile(): PsiFile = myFixture.addFileToProject(
        "com/example/app/Unrelated.java",
        "package com.example.app;\n\npublic class Unrelated {\n    void run() {}\n}\n",
    )

    private fun addAnalyzeClassesDeclaration() {
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("AnalyzeClasses.java"))
    }

    /**
     * Rule file [index] declares [RULES_PER_FILE] supported rules. Rules3 is the only user of OnlyInRules3,
     * Rules5 extends OwnershipBase, and Rules7 imports its entry points on demand next to Helpers.
     */
    private fun ruleFile(index: Int): String = buildString {
        appendLine("package com.example.rules;")
        appendLine()
        appendLine("import com.example.targets.Marker;")
        repeat(SHARED_TARGETS) { appendLine("import com.example.targets.Target$it;") }
        if (index == UNIQUE_TARGET_RULE_FILE) appendLine("import com.example.targets.OnlyInRules3;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        if (index == ON_DEMAND_ROOTS_RULE_FILE) {
            appendLine("import static com.example.helpers.Helpers.*;")
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
        } else {
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;")
        }
        appendLine()
        val superclass = if (index == INHERITED_ROOTS_RULE_FILE) " extends OwnershipBase" else ""
        appendLine("@com.tngtech.archunit.junit.AnalyzeClasses(packages = \"\")")
        appendLine("class Rules$index$superclass {")
        repeat(RULES_PER_FILE) { rule ->
            val target = if (index == UNIQUE_TARGET_RULE_FILE && rule == 2) "OnlyInRules3" else "Target${rule % SHARED_TARGETS}"
            val body = when (rule % 5) {
                0 -> "classes().that().resideInAPackage(\"..service$rule..\").should().haveSimpleNameEndingWith(\"Service\")"
                1 -> "noClasses().that().resideInAPackage(\"..domain$rule..\").should().dependOnClassesThat().resideInAPackage(\"..infra$rule..\")"
                2 -> "classes().that().areNotEnums().should().beAssignableTo($target.class)"
                3 -> "noClasses().that().resideInAPackage(\"..web$rule..\").should().beAnnotatedWith(Marker.class)"
                else -> "classes().that().areAnnotatedWith(Marker.class).should().notBeAnnotatedWith(\"com.example.targets.Marker\")"
            }
            appendLine("    @ArchTest static final ArchRule rule_${index}_$rule = $body;")
        }
        appendLine("}")
    }

    private fun rulesWithRoot(
        index: Int,
        root: String,
    ): List<String> = (0 until RULES_PER_FILE)
        .filter { rule -> (if (rule % 5 in setOf(1, 3)) "noClasses" else "classes") == root }
        .map { rule -> "rule_${index}_$rule" }

    private fun dumbTargetRules(): String =
        """
            package com.example.rules;

            import com.example.targets.DumbTarget;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DumbRules {
                @ArchTest
                static final ArchRule assignable_to_dumb_target = classes().that().areNotEnums()
                        .should().beAssignableTo(DumbTarget.class);
            }
        """.trimIndent()

    private fun suffixRules(suffix: String): String =
        """
            package com.example.rules;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SuffixRules {
                @ArchTest
                static final ArchRule controllers = classes().that().resideInAPackage("..controller..")
                        .should().haveSimpleNameEndingWith("$suffix");
            }
        """.trimIndent()

    private fun moveTo(
        file: VirtualFile,
        directory: VirtualFile,
    ) {
        WriteCommandAction.runWriteCommandAction(project) { file.move(this, directory) }
    }

    private fun PsiFile.edit(transform: (String) -> String) {
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(this) ?: error("Expected document for $name")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            documentManager.commitDocument(document)
        }
    }

    /** Runs discovery and asserts that it collected again instead of returning the previous snapshot. */
    private fun ArchRuleProjectService.recollect(): ArchRuleScanMetrics {
        val previous = scanMetrics()
        discoveries()
        return scanMetrics().also { assertNotSame("Expected a new discovery collection", previous, it) }
    }

    private fun ArchRuleProjectService.discovery(ruleName: String): DiscoveredArchRule = discoveries().single { it.ruleName == ruleName }

    private fun ArchRuleProjectService.declarationShape(ruleName: String): UnsupportedDeclarationShape? {
        val status = discovery(ruleName).descriptor.supportStatus as? SupportStatus.Unsupported ?: return null
        return (status.reason as UnsupportedReason.UnsupportedDeclaration).shape
    }

    private fun ArchRuleProjectService.metadataOnlyRuleNames(): List<String> = discoveries()
        .filter { it.liveRule == null }
        .map { it.ruleName }

    private fun ArchRuleProjectService.assignableTarget(): String {
        val rule = discoveries().single().liveRule as ClassConventionRule
        return (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName
    }

    private fun ArchRuleProjectService.requiredSuffix(): String? = discoveries().single().liveRule.requiredSuffix

    private fun testData(fileName: String): String = Path.of("src/test/testData/ruleFileDependencies", fileName).toFile().readText()

    private fun archRulesData(fileName: String): String = Path.of("src/test/testData/archrules", fileName).toFile().readText()

    private class MixedRules(
        val mixedRules: PsiFile,
        val unrelated: PsiFile,
        val archTest: PsiFile,
        val archIgnore: PsiFile,
    )

    /** The members of one scan that the Rule Overview lists, leaves out for `@ArchIgnore`, or leaves out for an unresolved annotation. */
    private data class LeftOut(
        val archIgnored: Int,
        val unresolvedAnnotation: Int,
        val listed: Int,
    )

    private fun ArchRuleScanMetrics.leftOut() = LeftOut(archIgnoredMembers, unresolvedAnnotationMembers, archRuleSources)

    private class ThirtyRuleFiles(
        val firstRuleFile: PsiFile,
        val unrelated: PsiFile,
        val notes: PsiFile,
        val uniqueTarget: PsiFile,
        val ownershipBase: PsiFile,
        val helpers: PsiFile,
    )

    private companion object {
        const val ARCH_TEST_AS_CLASS = "package com.tngtech.archunit.junit;\n\npublic class ArchTest {}\n"
        val ARCH_TEST_AS_ANNOTATION: String = Path.of("src/test/testData/ruleFileDependencies/ArchTest.java").toFile().readText()
        val ARCH_IGNORE_AS_ANNOTATION: String = Path.of("src/test/testData/archIgnore/ArchIgnore.java").toFile().readText()
        const val RULE_FILES = 30
        const val RULES_PER_FILE = 15
        const val SHARED_TARGETS = 5
        const val UNIQUE_TARGET_RULE_FILE = 3
        const val INHERITED_ROOTS_RULE_FILE = 5
        const val ON_DEMAND_ROOTS_RULE_FILE = 7
    }
}

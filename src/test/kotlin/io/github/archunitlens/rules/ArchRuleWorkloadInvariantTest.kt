package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.inspections.countInspectionResolutions
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * Asserts how much work discovery and inspection do on a generated project, never how long they take.
 *
 * Each test builds the same shape of project with [addSyntheticArchProject]: 30 rule files of 15 rules, every rule
 * live. The tests read these counters; a count that grows without a matching input change is a workload regression.
 *
 * - `parsedRuleCandidateFiles` ([ArchRuleScanMetrics]): rule files whose source the last collection parsed again
 *   instead of reusing the previous result. A collection with nothing to re-read must report 0.
 * - `archRuleCandidateFiles`, `archRuleSources`, `supportedRules`, `unsupportedRules` ([ArchRuleScanMetrics]): rule
 *   files, rule fields, and live and metadata-only rules the last collection reported. They prove the project was
 *   discovered completely, so a low parse count cannot come from rules that were never found.
 * - `fieldResolves`, `methodResolves`, `constructorResolves` (`ResolutionCounts`): resolution calls one inspection
 *   pass over one target file made on field references, method calls, and constructor calls. In a package without a
 *   dependency rule their sum is bounded by the number of references that can match a rule, not by the size of the
 *   file or of the rule set. In a package with dependency rules every element is resolved at most once, and the
 *   counts do not grow with the number of dependency rules that apply.
 *
 * A low reparse count is only correct if reuse was safe, so after each re-collection the tests also compare the cached
 * discoveries with those of a freshly constructed service (`assertCachedDiscoveriesMatchFreshCollection`).
 *
 * "Re-collection" means a discovery run that the service did not answer from its snapshot. Each test checks that the
 * run happened, so a count of 0 cannot come from a skipped run.
 */
class ArchRuleWorkloadInvariantTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
    }

    fun testThirtyRuleFilesWithFifteenRulesEachAreDiscoveredAsLiveRules() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()

        synthetic.assertEveryRuleIsLive(service)

        assertEquals(RULE_FILES * RULES_PER_FILE, synthetic.ruleNames.size)
        SyntheticRuleKind.entries.forEach { kind ->
            assertEquals("rules of kind $kind", RULE_FILES * RULES_PER_FILE / SyntheticRuleKind.entries.size, synthetic.ruleCount(kind))
        }
        assertEquals(RULE_FILES, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testRecollectionWithoutChangeParsesNoRuleFiles() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)

        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = "$original,$UNRELATED_DIRECTORY"
            assertEquals(0, service.recollect().parsedRuleCandidateFiles)
            synthetic.assertEveryRuleIsLive(service)
            assertCachedDiscoveriesMatchFreshCollection(project)
        } finally {
            state.excludedPathFragments = original
        }

        synthetic.nonJavaFile.editText { "$it\nmore notes" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        synthetic.assertEveryRuleIsLive(service)
        assertCachedDiscoveriesMatchFreshCollection(project)

        synthetic.ruleFiles.first().editText { "// touched\n$it" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        synthetic.assertEveryRuleIsLive(service)
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    fun testUnrelatedJavaEditParsedRuleCandidateFiles() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN.copy(targetFiles = 1, referencesPerTarget = 3))
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)

        synthetic.nonJavaFile.editText { "$it\nmore notes" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        assertCachedDiscoveriesMatchFreshCollection(project)

        synthetic.unrelatedJavaFile.editText { "// class-level comment\n$it" }
        assertEquals(PARSED_RULE_FILES_AFTER_UNRELATED_JAVA_EDIT, service.recollect().parsedRuleCandidateFiles)
        synthetic.assertEveryRuleIsLive(service)
        assertCachedDiscoveriesMatchFreshCollection(project)

        synthetic.targetFiles.single().editText { it.replace("counter++;", "counter += 2;") }
        assertEquals(PARSED_RULE_FILES_AFTER_UNRELATED_JAVA_EDIT, service.recollect().parsedRuleCandidateFiles)
        synthetic.assertEveryRuleIsLive(service)
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    fun testEditOfAClassLiteralTargetReparsesItsRuleFilesAndMatchesFreshCollection() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)
        val classConventionRules = synthetic.ruleCount(SyntheticRuleKind.CLASS_CONVENTION)

        synthetic.baseTypeFile.editText { it.replace("class BaseType", "class RenamedBaseType") }

        val metrics = service.recollect()
        assertEquals("every rule file refers to BaseType", RULE_FILES, metrics.parsedRuleCandidateFiles)
        assertEquals(classConventionRules, metrics.unsupportedRules)
        assertEquals(synthetic.spec.totalRules - classConventionRules, metrics.supportedRules)
        assertCachedDiscoveriesMatchFreshCollection(project)

        synthetic.baseTypeFile.editText { it.replace("class RenamedBaseType", "class BaseType") }

        assertEquals(RULE_FILES, service.recollect().parsedRuleCandidateFiles)
        synthetic.assertEveryRuleIsLive(service)
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    fun testResolutionCallsPerTargetFileAreBoundedByMatchingReferences() {
        val synthetic = myFixture.addSyntheticArchProject(
            THIRTY_BY_FIFTEEN.copy(
                targetFiles = 1,
                referencesPerTarget = SMALL_TARGET_REFERENCES,
                matchingReferencesPerTarget = MATCHING_REFERENCES,
            ),
        )
        val largeTarget = myFixture.addSyntheticTargetFile(1, LARGE_TARGET_REFERENCES, MATCHING_REFERENCES)
        synthetic.assertEveryRuleIsLive(project.service<ArchRuleProjectService>())

        listOf(synthetic.targetFiles.single(), largeTarget).forEach { target ->
            val counts = countInspectionResolutions(target as PsiJavaFile)

            assertEquals("${target.name} method calls that can match a rule", MATCHING_REFERENCES, counts.methodResolves)
            assertEquals(
                "${target.name} violations from the resolved calls",
                MATCHING_REFERENCES * synthetic.ruleCount(SyntheticRuleKind.CODE_ACCESS),
                counts.methodCallProblems,
            )
            assertTrue("${target.name} resolved $counts, expected at most $MATCHING_REFERENCES", counts.total <= MATCHING_REFERENCES)
        }
    }

    fun testDependencyRulesResolveEachElementOnceHoweverManyRulesApply() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)
        // Rules 1 and 6 of file 0 and rule 1 of file 1 are dependency bans; this package is a target of all three.
        val targetPackage = "com.example.infra0x1.infra0x6.infra1x1"
        myFixture.addFileToProject(
            "${targetPackage.replace('.', '/')}/Dependency.java",
            "package $targetPackage; public class Dependency { public static int value; public static void run() {} }",
        )
        val oneRule = addDependencyTarget("com.example.domain0x1")
        val threeRules = addDependencyTarget("com.example.domain0x1.domain0x6.domain1x1")
        assertEquals(1, service.rulesForPackage(oneRule.packageName).count { it is PackageDependencyBanRule })
        assertEquals(3, service.rulesForPackage(threeRules.packageName).count { it is PackageDependencyBanRule })

        val countsOfOneRule = countInspectionResolutions(oneRule)
        val countsOfThreeRules = countInspectionResolutions(threeRules)

        assertEquals(countsOfOneRule.copy(methodCallProblems = 0, problems = 0), countsOfThreeRules.copy(methodCallProblems = 0, problems = 0))
        assertEquals(DEPENDENCY_REFERENCES * 3, countsOfOneRule.problems)
        assertEquals(DEPENDENCY_REFERENCES * 3 * 3, countsOfThreeRules.problems)
        val calls = PsiTreeUtil.findChildrenOfType(threeRules, PsiMethodCallExpression::class.java)
        val constructions = PsiTreeUtil.findChildrenOfType(threeRules, PsiNewExpression::class.java)
        val references = PsiTreeUtil.findChildrenOfType(threeRules, PsiReferenceExpression::class.java)
            .filter { it.parent !is PsiMethodCallExpression }
        assertEquals(calls.size, countsOfThreeRules.methodResolves)
        assertEquals(constructions.size, countsOfThreeRules.constructorResolves)
        assertEquals(references.size, countsOfThreeRules.fieldResolves)
    }

    /** A class that calls, constructs, and reads [DEPENDENCY_REFERENCES] times from `Dependency`, among unrelated code. */
    private fun addDependencyTarget(packageName: String): PsiJavaFile = myFixture.addFileToProject(
        "${packageName.replace('.', '/')}/Target.java",
        buildString {
            appendLine("package $packageName;")
            appendLine()
            appendLine("import com.example.infra0x1.infra0x6.infra1x1.Dependency;")
            appendLine()
            appendLine("class Target {")
            appendLine("    int counter;")
            appendLine()
            appendLine("    void run() {")
            repeat(DEPENDENCY_REFERENCES) {
                appendLine("        Dependency.run();")
                appendLine("        new Dependency();")
                appendLine("        counter += Dependency.value;")
            }
            repeat(SMALL_TARGET_REFERENCES) {
                appendLine("        helper();")
                appendLine("        new java.lang.Object();")
                appendLine("        counter++;")
            }
            appendLine("    }")
            appendLine()
            appendLine("    void helper() {}")
            appendLine("}")
        },
    ) as PsiJavaFile

    private companion object {
        const val RULE_FILES = 30
        const val RULES_PER_FILE = 15
        const val UNRELATED_DIRECTORY = "unrelated-directory-without-java-files"
        const val SMALL_TARGET_REFERENCES = 20
        const val LARGE_TARGET_REFERENCES = 1_000
        const val MATCHING_REFERENCES = 2
        const val DEPENDENCY_REFERENCES = 4

        val THIRTY_BY_FIFTEEN = SyntheticArchProjectSpec(ruleFiles = RULE_FILES, rulesPerFile = RULES_PER_FILE)

        /** Rule files an unrelated Java edit parses again: none, because no rule file derives anything from it. */
        const val PARSED_RULE_FILES_AFTER_UNRELATED_JAVA_EDIT = 0
    }
}

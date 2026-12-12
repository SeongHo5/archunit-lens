package io.github.archunitlens.rules

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.countInspectionResolutions
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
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
 *   pass over one target file made on field references, method calls, and constructor calls. Their sum is bounded by
 *   the number of references that can match a rule, not by the size of the file or of the rule set.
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
            // Every code-access rule forbids the same call, so each call gets one warning that names all of them.
            assertEquals("${target.name} warnings on the resolved calls", MATCHING_REFERENCES, counts.methodCallWarnings)
            assertTrue("${target.name} resolved $counts, expected at most $MATCHING_REFERENCES", counts.total <= MATCHING_REFERENCES)
        }
    }

    /**
     * The inheritance leaves look up the class their type argument names. One inspection pass looks each name up once,
     * however many classes the file holds: with N classes and M rules that name M types, M lookups, not N times M.
     */
    fun testOneInspectionPassLooksUpEachInheritanceTargetOnce() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        INHERITANCE_TARGETS.forEach { name ->
            myFixture.addFileToProject("com/example/targets/$name.java", "package com.example.targets; public interface $name {}")
        }
        myFixture.addFileToProject(
            "com/example/rules/InheritanceRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InheritanceRules {
                    @ArchTest static final ArchRule a = classes().that().areAssignableTo("com.example.targets.T1").should().haveSimpleNameEndingWith("X");
                    @ArchTest static final ArchRule b = classes().that().resideInAPackage("..work..").should().notBeAssignableTo("com.example.targets.T2");
                    @ArchTest static final ArchRule c = classes().that().resideInAPackage("..work..").should().beAssignableFrom("com.example.targets.T3");
                    @ArchTest static final ArchRule d = classes().that().resideInAPackage("..work..").should().implement("com.example.targets.T4");
                }
            """.trimIndent(),
        )
        val work = myFixture.addFileToProject(
            "com/example/work/Work.java",
            "package com.example.work;\n" + (1..WORK_CLASSES).joinToString("\n") { "class Work$it {}" },
        ) as PsiJavaFile
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(INHERITANCE_TARGETS.size, discoveries.count { it.liveRule != null })

        var lookups = 0
        val session = ClassHierarchySession { project, binaryName, scope ->
            lookups++
            findClassByBinaryName(project, binaryName, scope)
        }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), work, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, session) as JavaElementVisitor
        work.classes.forEach(visitor::visitClass)

        assertEquals("every class misses implement(T4) and beAssignableFrom(T3)", 2 * WORK_CLASSES, holder.resultCount)
        assertEquals("one lookup per named type", INHERITANCE_TARGETS.size, lookups)
    }

    /**
     * Issue #263: the constructors of anonymous and local classes are evaluated where the implicit members of named
     * classes are, with the same declaring-class predicate cache, so one pass still looks each named type up once.
     */
    fun testImplicitConstructorsOfAnonymousAndLocalClassesShareOneLookupPerNamedType() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject("com/example/targets/T1.java", "package com.example.targets; public interface T1 {}")
        myFixture.addFileToProject(
            "com/example/rules/ConstructorRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ConstructorRules {
                    @ArchTest static final ArchRule a = constructors().that().areDeclaredInClassesThat().areAssignableTo("com.example.targets.T1").should().bePrivate();
                }
            """.trimIndent(),
        )
        val work = myFixture.addFileToProject(
            "com/example/work/Work.java",
            "package com.example.work;\nimport com.example.targets.T1;\n" + (1..WORK_CLASSES).joinToString("\n") {
                "class Work$it implements T1 { Object make() { class Step implements T1 {} new Step(); return new T1() {}; } }"
            },
        ) as PsiJavaFile
        assertEquals(1, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule != null })

        var lookups = 0
        val session = ClassHierarchySession { project, binaryName, scope ->
            lookups++
            findClassByBinaryName(project, binaryName, scope)
        }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), work, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, session) as JavaElementVisitor
        PsiTreeUtil.findChildrenOfType(work, PsiClass::class.java).forEach(visitor::visitClass)

        assertEquals("the class, its local class, and its anonymous class have a package-private constructor", 3 * WORK_CLASSES, holder.resultCount)
        assertEquals("one lookup per named type", 1, lookups)
    }

    private companion object {
        const val WORK_CLASSES = 12
        val INHERITANCE_TARGETS = listOf("T1", "T2", "T3", "T4")

        const val RULE_FILES = 30
        const val RULES_PER_FILE = 15
        const val UNRELATED_DIRECTORY = "unrelated-directory-without-java-files"
        const val SMALL_TARGET_REFERENCES = 20
        const val LARGE_TARGET_REFERENCES = 1_000
        const val MATCHING_REFERENCES = 2

        val THIRTY_BY_FIFTEEN = SyntheticArchProjectSpec(ruleFiles = RULE_FILES, rulesPerFile = RULES_PER_FILE)

        /** Rule files an unrelated Java edit parses again: none, because no rule file derives anything from it. */
        const val PARSED_RULE_FILES_AFTER_UNRELATED_JAVA_EDIT = 0
    }
}

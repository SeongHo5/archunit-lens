package io.github.archunitlens.rules

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiAnnotationOwner
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiModifierList
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiReferenceList
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.DependencyPath
import io.github.archunitlens.inspections.ResolutionCounts
import io.github.archunitlens.inspections.WithheldVerdictCollector
import io.github.archunitlens.inspections.countDependencyPathQueries
import io.github.archunitlens.inspections.countGeneratedAccessReads
import io.github.archunitlens.inspections.countInspectionResolutions
import io.github.archunitlens.inspections.violatedRuleNames
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.evaluator.ConstantConditionBranches
import io.github.archunitlens.rules.evaluator.EvaluationTrace
import io.github.archunitlens.rules.evaluator.IntersectionCastWalks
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
 * - `DependencyPath` reads (`countDependencyPathQueries`): reads of class headers, field types, method signatures,
 *   annotations, enhanced `for` values, resources, `switch` selectors, and patterns that one inspection pass made
 *   before resolving them. A dependency rule adds reads on every path, and more dependency rules add none.
 * - `walkedQualifiers`, `walkedSources` ([IntersectionCastWalks]): receivers whose type javac may infer and sources of
 *   implicitly typed variables that were walked for casts to an intersection type. A file without such a cast has no
 *   walks; in a file with one, each receiver and each source is walked once, however many callers ask.
 * - Constant condition evaluations ([ConstantConditionBranches]): conditions evaluated to tell whether javac removes a
 *   reported element. Only elements that a rule reports are walked, each condition is evaluated once per pass, and
 *   more dependency rules add none.
 * - `annotationResolves` (`countMemberAnnotationWork`): resolutions of the annotation types written on the fields,
 *   constructors, and methods of one file during one inspection pass, the first step of every annotation fact of a
 *   member. Each annotation is resolved once per pass, however many member rules read it and however many of them
 *   report it. A file outside the scope of the rules resolves none.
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
        assertEquals(1, service.rulesForPackage(oneRule.packageName).count { it.asDependencyRule != null })
        assertEquals(3, service.rulesForPackage(threeRules.packageName).count { it.asDependencyRule != null })

        val countsOfOneRule = countInspectionResolutions(oneRule)
        val countsOfThreeRules = countInspectionResolutions(threeRules)

        val withoutProblems = { counts: ResolutionCounts -> counts.copy(methodCallProblems = 0, methodCallWarnings = 0, problems = 0) }
        assertEquals(withoutProblems(countsOfOneRule), withoutProblems(countsOfThreeRules))
        assertEquals(DEPENDENCY_REFERENCES * 3, countsOfOneRule.problems)
        assertEquals(DEPENDENCY_REFERENCES * 3 * 3, countsOfThreeRules.problems)
        val calls = PsiTreeUtil.findChildrenOfType(threeRules, PsiMethodCallExpression::class.java)
        val constructions = PsiTreeUtil.findChildrenOfType(threeRules, PsiNewExpression::class.java)
        val references = PsiTreeUtil.findChildrenOfType(threeRules, PsiReferenceExpression::class.java)
            .filter { it.parent !is PsiMethodCallExpression }
        assertEquals(calls.size, countsOfThreeRules.methodResolves)
        assertEquals(constructions.size, countsOfThreeRules.constructorResolves)
        assertEquals(references.size, countsOfThreeRules.fieldResolves)

        addDeclarationDependencies(targetPackage)
        val noRule = "com.example.nodependency"
        assertEquals(0, service.rulesForPackage(noRule).count { it.asDependencyRule != null })
        val readsWithoutRule = countDependencyPathQueries(addDeclarationTarget(noRule))
        val readsOfOneRule = countDependencyPathQueries(addDeclarationTarget(oneRule.packageName))
        val readsOfThreeRules = countDependencyPathQueries(addDeclarationTarget(threeRules.packageName))

        DependencyPath.entries.forEach { path ->
            assertTrue(
                "$path is not read for a dependency rule: $readsOfOneRule without a rule $readsWithoutRule",
                readsOfOneRule.getValue(path) > readsWithoutRule.getValue(path),
            )
        }
        assertEquals(readsOfOneRule, readsOfThreeRules)
    }

    /**
     * Issue #182: collecting the withheld verdicts of an editor pass adds no resolve and no evaluation, and a pass that
     * withholds nothing records nothing. Both targets get warnings, so the rules ran on them.
     */
    fun testCollectingWithheldVerdictsAddsNoWork() {
        val synthetic = myFixture.addSyntheticArchProject(
            THIRTY_BY_FIFTEEN.copy(targetFiles = 1, referencesPerTarget = SMALL_TARGET_REFERENCES, matchingReferencesPerTarget = MATCHING_REFERENCES),
        )
        synthetic.assertEveryRuleIsLive(project.service<ArchRuleProjectService>())
        val targetPackage = "com.example.infra0x1.infra0x6.infra1x1"
        myFixture.addFileToProject(
            "${targetPackage.replace('.', '/')}/Dependency.java",
            "package $targetPackage; public class Dependency { public static int value; public static void run() {} }",
        )
        val targets = listOf(synthetic.targetFiles.single() as PsiJavaFile, addDependencyTarget("com.example.domain0x1.domain0x6.domain1x1"))

        targets.forEach { target ->
            val withoutCollector = countInspectionResolutions(target)
            val tracesBefore = EvaluationTrace.createdCount()
            val collector = WithheldVerdictCollector()
            val withCollector = countInspectionResolutions(target, collector)

            assertTrue("${target.name} gets warnings", withoutCollector.problems > 0)
            assertEquals(target.name, withoutCollector, withCollector)
            assertEquals(target.name, tracesBefore, EvaluationTrace.createdCount())
            assertSame(target.name, emptyList<Any>(), collector.found)
            assertNotNull(collector.appliedRules)

            // Every element, the classes and members included, as an editor pass visits them.
            val wholeFile = WithheldVerdictCollector()
            val holder = ProblemsHolder(InspectionManager.getInstance(project), target, true)
            val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = wholeFile)
            PsiTreeUtil.processElements(target) { element ->
                element.accept(visitor)
                true
            }
            assertTrue(target.name, holder.results.isNotEmpty())
            assertSame(target.name, emptyList<Any>(), wholeFile.found)
            assertEquals(target.name, tracesBefore, EvaluationTrace.createdCount())
        }
    }

    /**
     * Issue #284: an element that a dependency rule reports walks up to its enclosing member for a constant condition
     * that removes it. The walk adds no resolve of the reported elements, evaluates each condition once per pass however
     * many rules apply, and evaluates no condition around an element that no rule reports.
     */
    fun testConstantConditionsAreEvaluatedOncePerPassOnlyForReportedElements() {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)
        val targetPackage = "com.example.infra0x1.infra0x6.infra1x1"
        myFixture.addFileToProject(
            "${targetPackage.replace('.', '/')}/Dependency.java",
            "package $targetPackage; public class Dependency { public static int value; public static void run() {} }",
        )
        val oneRule = addConstantConditionTarget("com.example.domain0x1")
        val threeRules = addConstantConditionTarget("com.example.domain0x1.domain0x6.domain1x1")
        val noRule = addConstantConditionTarget("com.example.nodependency")
        assertEquals(0, service.rulesForPackage("com.example.nodependency").count { it.asDependencyRule != null })

        val withoutProblems = { counts: ResolutionCounts -> counts.copy(methodCallProblems = 0, methodCallWarnings = 0, problems = 0) }
        assertEquals(withoutProblems(countInspectionResolutions(oneRule)), withoutProblems(countInspectionResolutions(threeRules)))

        val ofOneRule = countConstantConditionWork(oneRule)
        val ofThreeRules = countConstantConditionWork(threeRules)
        // Only the selected else branch is reported: a call, a construction, and a field read per repetition.
        assertEquals(DEPENDENCY_REFERENCES * 3, ofOneRule.problems)
        assertEquals(DEPENDENCY_REFERENCES * 3 * 3, ofThreeRules.problems)
        assertEquals("DEBUG is evaluated once, VERBOSE around unreported calls never", 1, ofOneRule.evaluations)
        assertEquals(ofOneRule.evaluations, ofThreeRules.evaluations)
        assertEquals(0, countConstantConditionWork(noRule).evaluations)
    }

    /**
     * A class whose removed and selected branches of one constant condition each call, construct, and read
     * `Dependency` [DEPENDENCY_REFERENCES] times, and whose unrelated calls sit under another constant condition.
     */
    private fun addConstantConditionTarget(packageName: String): PsiJavaFile = myFixture.addFileToProject(
        "${packageName.replace('.', '/')}/Guarded.java",
        buildString {
            appendLine("package $packageName;")
            appendLine()
            appendLine("import com.example.infra0x1.infra0x6.infra1x1.Dependency;")
            appendLine()
            appendLine("class Guarded {")
            appendLine("    static final boolean DEBUG = false;")
            appendLine("    static final boolean VERBOSE = true;")
            appendLine("    int counter;")
            appendLine()
            appendLine("    void run() {")
            appendLine("        if (DEBUG) {")
            repeat(DEPENDENCY_REFERENCES) { appendDependencyReferences() }
            appendLine("        } else {")
            repeat(DEPENDENCY_REFERENCES) { appendDependencyReferences() }
            appendLine("        }")
            appendLine("        if (VERBOSE) {")
            repeat(SMALL_TARGET_REFERENCES) { appendLine("            helper();") }
            appendLine("        }")
            appendLine("    }")
            appendLine()
            appendLine("    void helper() {}")
            appendLine("}")
        },
    ) as PsiJavaFile

    private fun StringBuilder.appendDependencyReferences() {
        appendLine("            Dependency.run();")
        appendLine("            new Dependency();")
        appendLine("            counter += Dependency.value;")
    }

    /**
     * Runs one inspection pass over every reference, call, and construction of [file] and counts the problems and the
     * evaluated conditions.
     */
    private fun countConstantConditionWork(file: PsiJavaFile): ConstantConditionWork {
        var evaluations = 0
        val removedCode = ConstantConditionBranches { expression ->
            evaluations++
            JavaPsiFacade.getInstance(project).constantEvaluationHelper.computeConstantExpression(expression)
        }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), removedCode) as JavaElementVisitor
        PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).forEach(visitor::visitReferenceExpression)
        PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).forEach(visitor::visitMethodCallExpression)
        PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).forEach(visitor::visitNewExpression)
        val problems = holder.results.sumOf { violatedRuleNames(it.descriptionTemplate).orEmpty().size }
        return ConstantConditionWork(problems, evaluations)
    }

    private data class ConstantConditionWork(val problems: Int, val evaluations: Int)

    /**
     * Adds to [packageName] the types that `Declarations` depends on through its header, members, annotations with a
     * default, and generated calls, and the `java.lang` and `java.util` types those calls need without a JDK.
     */
    private fun addDeclarationDependencies(packageName: String) {
        val directory = packageName.replace('.', '/')
        mapOf(
            "java/lang/AutoCloseable.java" to "package java.lang; public interface AutoCloseable { void close() throws Exception; }",
            "java/lang/Iterable.java" to "package java.lang; public interface Iterable<T> { java.util.Iterator<T> iterator(); }",
            "java/util/Iterator.java" to "package java.util; public interface Iterator<E> { boolean hasNext(); E next(); }",
            "$directory/DependencyBase.java" to "package $packageName; public class DependencyBase {}",
            "$directory/DependencyContract.java" to "package $packageName; public interface DependencyContract {}",
            "$directory/DependencyFailure.java" to "package $packageName; public class DependencyFailure extends Throwable {}",
            "$directory/DependencyMark.java" to "package $packageName; public @interface DependencyMark { Class<?> origin() default Dependency.class; }",
            "$directory/DependencyKind.java" to "package $packageName; public enum DependencyKind { FIRST }",
            "$directory/DependencyItems.java" to
                "package $packageName; public class DependencyItems implements Iterable<String> { public java.util.Iterator<String> iterator() { return null; } }",
            "$directory/DependencyResource.java" to "package $packageName; public class DependencyResource implements AutoCloseable { public void close() {} }",
            "$directory/DependencyRecord.java" to "package $packageName; public record DependencyRecord(Object value) {}",
        ).forEach { (path, text) -> myFixture.addFileToProject(path, text) }
    }

    /** A class that depends on the types of [addDeclarationDependencies] through every path of `DependencyPath`. */
    private fun addDeclarationTarget(packageName: String): PsiJavaFile = myFixture.addFileToProject(
        "${packageName.replace('.', '/')}/Declarations.java",
        """
        package $packageName;

        import com.example.infra0x1.infra0x6.infra1x1.Dependency;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyBase;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyContract;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyFailure;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyItems;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyKind;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyMark;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyRecord;
        import com.example.infra0x1.infra0x6.infra1x1.DependencyResource;

        @DependencyMark
        class Declarations<T extends Dependency> extends DependencyBase implements DependencyContract {
            @DependencyMark
            DependencyKind kind;

            @DependencyMark
            Dependency convert(DependencyItems items, Object value) throws DependencyFailure {
                for (String item : items) {
                }
                try (DependencyResource resource = new DependencyResource()) {
                }
                switch (kind) {
                    case FIRST:
                        break;
                }
                if (value instanceof DependencyRecord(Dependency inner)) {
                    return inner;
                }
                return null;
            }
        }
        """.trimIndent(),
    ) as PsiJavaFile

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

    fun testInferredReceiversWalkNothingInAFileWithoutAnIntersectionCast() {
        val target = addInferredReceiverTarget(intersectionCast = false)

        countInspectionResolutions(target)

        assertNull(IntersectionCastWalks.of(target))
    }

    fun testAnIntersectionCastWalksEachInferredReceiverAndSourceOnce() {
        val target = addInferredReceiverTarget(intersectionCast = true)

        countInspectionResolutions(target)
        val walks = requireNotNull(IntersectionCastWalks.of(target))
        val receivers = 2 * LAMBDA_STATEMENTS + 2 * VAR_STATEMENTS + 1
        val sources = LAMBDA_STATEMENTS + VAR_STATEMENTS + 1
        assertEquals("receivers walked", receivers, walks.walkedQualifiers)
        assertEquals("sources walked", sources, walks.walkedSources)

        countInspectionResolutions(target)
        assertSame(walks, IntersectionCastWalks.of(target))
        assertEquals("receivers walked after a second pass", receivers, walks.walkedQualifiers)
        assertEquals("sources walked after a second pass", sources, walks.walkedSources)
    }

    /**
     * A class in a package that a dependency rule and the code-access rules for `printStackTrace` apply to, so both ask
     * for the owner of every `printStackTrace()` call. The receivers are lambda parameters, `var` variables, and, with
     * [intersectionCast], one `var` that a cast to an intersection type initializes.
     */
    private fun addInferredReceiverTarget(intersectionCast: Boolean): PsiJavaFile {
        val synthetic = myFixture.addSyntheticArchProject(THIRTY_BY_FIFTEEN)
        val service = project.service<ArchRuleProjectService>()
        synthetic.assertEveryRuleIsLive(service)
        val packageName = "com.example.domain0x1"
        assertEquals(1, service.rulesForPackage(packageName).count { it.asDependencyRule != null })
        assertTrue(service.rulesForPackage(packageName).any { it.asCodeAccessRule != null })
        return myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/InferredReceivers.java",
            buildString {
                appendLine("package $packageName;")
                appendLine()
                appendLine("class InferredReceivers {")
                appendLine("    interface Item { void printStackTrace(); }")
                appendLine("    interface Marker {}")
                appendLine("    interface Action<T> { void run(T value); }")
                appendLine("    interface Items<T> { void forEach(Action<T> action); }")
                appendLine()
                appendLine("    void run(Items<Item> items, Item item, Object value) {")
                repeat(LAMBDA_STATEMENTS) {
                    appendLine("        items.forEach(each -> {")
                    appendLine("            each.printStackTrace();")
                    appendLine("            each.printStackTrace();")
                    appendLine("        });")
                }
                repeat(VAR_STATEMENTS) { index ->
                    appendLine("        var item$index = item;")
                    appendLine("        item$index.printStackTrace();")
                    appendLine("        item$index.printStackTrace();")
                }
                if (intersectionCast) {
                    appendLine("        var cast = (Item & Marker) value;")
                    appendLine("        cast.printStackTrace();")
                }
                appendLine("    }")
                appendLine("}")
            },
        ) as PsiJavaFile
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
     * Issue #159: a joined class condition is evaluated until one side decides the verdict, in both polarities, so the
     * type of a side that cannot change the verdict is never looked up. A type that is needed is looked up once per pass,
     * and nothing is looked up for a class outside the scope of the rules.
     */
    fun testJoinedClassConditionsLookUpOnlyTheTypesThatDecideTheirVerdict() {
        listOf("AfterFalseAnd", "AfterTrueOr", "AfterSatisfiedAlternative").forEach { name ->
            myFixture.addFileToProject("com/example/targets/$name.java", "package com.example.targets; public interface $name {}")
        }
        addClassPolarityRules(
            "JoinedRules",
            packages = "com.example.work",
            rules = listOf(
                "noClasses().should().beInterfaces().andShould().beAssignableTo(\"com.example.targets.AfterFalseAnd\")",
                "noClasses().should().haveSimpleNameStartingWith(\"Work\").orShould().beAssignableTo(\"com.example.targets.AfterTrueOr\")",
                "classes().should().notBeInterfaces().orShould().beAssignableTo(\"com.example.targets.AfterSatisfiedAlternative\")",
                "noClasses().should().beAssignableTo(\"com.example.targets.T1\").orShould().haveSimpleNameStartingWith(\"Work\")",
                "classes().should().beInterfaces().orShould().beAssignableTo(\"com.example.targets.T2\")",
                "noClasses().should().beAssignableTo(\"com.example.targets.T3\")",
            ),
        )
        val inScope = addWorkClasses("com.example.work")
        val outOfScope = addWorkClasses("org.elsewhere")

        val work = countClassLookups(inScope, liveRules = 6)
        assertEquals(listOf("com.example.targets.T1", "com.example.targets.T2", "com.example.targets.T3"), work.lookups.sorted())
        assertEquals(
            "each violated rule warns once per class",
            listOf("rule1", "rule3", "rule4").associateWith { WORK_CLASSES },
            work.problems.groupingBy { it }.eachCount(),
        )
        val outside = countClassLookups(outOfScope, liveRules = 6)
        assertEquals(emptyList<String>(), outside.lookups + outside.problems)
    }

    /**
     * Issue #159: a rule of `theClass(...)` or `noClass(...)` is evaluated for the class it names only, and a file of
     * another package in the scope of its test class looks nothing up for it.
     */
    fun testSingleClassRulesLookUpNothingForOtherClassesAndPackages() {
        addClassPolarityRules(
            "SingleClassRules",
            packages = "com.example",
            rules = listOf(
                "theClass(\"com.example.work.Work1\").should().beAssignableTo(\"com.example.targets.T1\")",
                "noClass(\"com.example.work.Work2\").should().notBeAssignableTo(\"com.example.targets.T2\")",
            ),
        )
        val namedPackage = addWorkClasses("com.example.work")
        val otherPackage = addWorkClasses("com.example.other")

        val work = countClassLookups(namedPackage, liveRules = 2)
        assertEquals(listOf("com.example.targets.T1", "com.example.targets.T2"), work.lookups.sorted())
        assertEquals(listOf("rule0", "rule1"), work.problems.sorted())
        val other = countClassLookups(otherPackage, liveRules = 2)
        assertEquals(emptyList<String>(), other.lookups + other.problems)
    }

    private fun addClassPolarityRules(className: String, packages: String, rules: List<String>) {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        INHERITANCE_TARGETS.forEach { name ->
            myFixture.addFileToProject("com/example/targets/$name.java", "package com.example.targets; public interface $name {}")
        }
        myFixture.addFileToProject(
            "com/example/rules/$className.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "$packages") class $className {
            """.trimIndent() + rules.withIndex().joinToString("") { (index, rule) -> "\n    @ArchTest static final ArchRule rule$index = $rule;" } + "\n}",
        )
    }

    private fun addWorkClasses(packageName: String): PsiJavaFile = myFixture.addFileToProject(
        "${packageName.replace('.', '/')}/Work.java",
        "package $packageName;\n" + (1..WORK_CLASSES).joinToString("\n") { "class Work$it {}" },
    ) as PsiJavaFile

    /** Runs the inspection visitor over each class of [file] and records the type names it looks up and the rules it reports. */
    private fun countClassLookups(file: PsiJavaFile, liveRules: Int): ClassLookups {
        assertEquals(liveRules, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule != null })
        val lookups = mutableListOf<String>()
        val session = ClassHierarchySession { project, binaryName, scope ->
            lookups += binaryName
            findClassByBinaryName(project, binaryName, scope)
        }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, session) as JavaElementVisitor
        file.classes.forEach(visitor::visitClass)
        return ClassLookups(lookups, holder.results.flatMap { violatedRuleNames(it.descriptionTemplate).orEmpty() })
    }

    private class ClassLookups(val lookups: List<String>, val problems: List<String>)

    /**
     * Issue #167: a dependency rule whose target is a class leaf looks up the class of each target name that a dependency
     * gives without its class once per pass, however many classes and references name it, and looks up nothing in a
     * file that the rule does not apply to.
     */
    fun testClassTargetOfADependencyRuleLooksUpEachTargetNameOncePerPass() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject(
            "com/example/targets/FooAdapter.java",
            "package com.example.targets; public class FooAdapter { public static int value; public static void run() {} }",
        )
        myFixture.addFileToProject(
            "com/example/rules/DependencyRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DependencyRules {
                    @ArchTest static final ArchRule no_adapters = noClasses().that().resideInAPackage("..work..").should()
                            .dependOnClassesThat().haveSimpleNameEndingWith("Adapter");
                }
            """.trimIndent(),
        )
        // The call of helper() is an access of the class to itself, which a dependency rule does not count, so its
        // target is not looked up (#167).
        fun adapterUsers(packageName: String) = myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/Users.java",
            "package $packageName;\nimport com.example.targets.FooAdapter;\n" + (1..WORK_CLASSES).joinToString("\n") {
                "class Work$it { void run() { FooAdapter.run(); new FooAdapter(); int value = FooAdapter.value; helper(); } void helper() {} }"
            },
        ) as PsiJavaFile
        val work = adapterUsers("com.example.work")
        val other = adapterUsers("com.example.other")
        assertEquals(1, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule.asDependencyRule != null })

        fun countTargetLookups(file: PsiJavaFile): Pair<Int, Int> {
            var lookups = 0
            val session = ClassHierarchySession { project, binaryName, scope ->
                lookups++
                findClassByBinaryName(project, binaryName, scope)
            }
            val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
            val visitor = ArchUnitLensInspection().buildVisitor(holder, session)
            PsiTreeUtil.processElements(file) { element ->
                element.accept(visitor)
                true
            }
            return holder.resultCount to lookups
        }

        assertEquals("a call, a construction, and a field read per class, each looked up once", 3 * WORK_CLASSES to 1, countTargetLookups(work))
        assertEquals("no rule applies", 0 to 0, countTargetLookups(other))
    }

    /**
     * Issue #167: a selector without a package leaf excludes no package, so the dependency rule applies to every file in
     * the scope of its test class. Each element of the class that the selector selects is resolved once, and none of the
     * other classes of the file. A file outside that scope resolves nothing.
     */
    fun testSelectorWithoutAPackageLeafResolvesEachElementOfTheSelectedClassOnce() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject(
            "com/example/infra/Dependency.java",
            "package com.example.infra; public class Dependency { public static int value; public static void run() {} }",
        )
        myFixture.addFileToProject(
            "com/example/rules/DependencyRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class DependencyRules {
                    @ArchTest static final ArchRule services = noClasses().that().haveSimpleNameEndingWith("Service").should()
                            .dependOnClassesThat().resideInAPackage("..infra..");
                }
            """.trimIndent(),
        )
        val uses = "{ void run() { Dependency.run(); new Dependency(); int value = Dependency.value; } }"
        fun users(packageName: String) = myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/Users.java",
            "package $packageName;\nimport com.example.infra.Dependency;\n" +
                (1..WORK_CLASSES).joinToString("\n") { "class Work$it $uses" } + "\nclass OrderService $uses",
        ) as PsiJavaFile
        val inScope = users("com.example.anywhere")
        val outOfScope = users("org.elsewhere")
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage(inScope.packageName).count { it.asDependencyRule != null })
        assertEquals(0, service.rulesForPackage(outOfScope.packageName).count { it.asDependencyRule != null })

        val withheld = WithheldVerdictCollector()
        val counts = countInspectionResolutions(inScope, withheld)

        val selected = inScope.classes.single { it.name == "OrderService" }
        val references = PsiTreeUtil.findChildrenOfType(selected, PsiReferenceExpression::class.java).filter { it.parent !is PsiMethodCallExpression }
        assertEquals(PsiTreeUtil.findChildrenOfType(selected, PsiMethodCallExpression::class.java).size, counts.methodResolves)
        assertEquals(PsiTreeUtil.findChildrenOfType(selected, PsiNewExpression::class.java).size, counts.constructorResolves)
        assertEquals(references.size, counts.fieldResolves)
        assertEquals("a call, a construction, and a field read of the selected class", 3, counts.problems)
        assertSame("the selector decides every class", emptyList<Any>(), withheld.found)
        assertEquals(ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(outOfScope))
    }

    /**
     * Issue #167: an `only` rule evaluates every dependency of the classes that it selects, most of which it allows. A file
     * that the selector or the scope of the test class excludes resolves nothing, each element of any other file is
     * resolved once, and the class of a target name is looked up once per pass, whatever number of dependencies names it.
     */
    fun testOnlyRuleReadsEachDependencyOfTheFilesItAppliesToOnce() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject(
            "com/example/infra/Dependency.java",
            "package com.example.infra; public class Dependency { public static int value; public static void run() {} }",
        )
        myFixture.addFileToProject("com/example/app/Allowed.java", "package com.example.app; public class Allowed { public static void run() {} }")
        myFixture.addFileToProject(
            "com/example/rules/OnlyRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class OnlyRules {
                    @ArchTest static final ArchRule packages = classes().that().resideInAPackage("..app..").should()
                            .onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..");
                    @ArchTest static final ArchRule names = classes().that().resideInAPackage("..app..").should()
                            .onlyDependOnClassesThat().haveSimpleNameNotStartingWith("Dep");
                }
            """.trimIndent(),
        )
        val uses = "{ void run() { Allowed.run(); Dependency.run(); new Dependency(); int value = Dependency.value; helper(); } void helper() {} }"
        fun users(packageName: String) = myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/Users.java",
            "package $packageName;\nimport com.example.app.Allowed;\nimport com.example.infra.Dependency;\n" +
                (1..WORK_CLASSES).joinToString("\n") { "class Work$it $uses" },
        ) as PsiJavaFile
        val selected = users("com.example.app.work")
        val notSelected = users("com.example.other")
        val outOfScope = users("org.elsewhere.app")
        val service = project.service<ArchRuleProjectService>()
        assertEquals(
            listOf(2, 0, 0),
            listOf(selected, notSelected, outOfScope).map { file -> service.rulesForPackage(file.packageName).count { it.asDependencyRule != null } },
        )

        val withheld = WithheldVerdictCollector()
        val counts = countInspectionResolutions(selected, withheld)

        val references = PsiTreeUtil.findChildrenOfType(selected, PsiReferenceExpression::class.java).filter { it.parent !is PsiMethodCallExpression }
        assertEquals(PsiTreeUtil.findChildrenOfType(selected, PsiMethodCallExpression::class.java).size, counts.methodResolves)
        assertEquals(PsiTreeUtil.findChildrenOfType(selected, PsiNewExpression::class.java).size, counts.constructorResolves)
        assertEquals(references.size, counts.fieldResolves)
        assertEquals("a call, a construction, and a field read per class and rule", 2 * 3 * WORK_CLASSES, counts.problems)
        assertSame("every target is decided", emptyList<Any>(), withheld.found)
        listOf(notSelected, outOfScope).forEach { assertEquals(it.packageName, ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(it)) }

        var lookups = 0
        val session = ClassHierarchySession { project, binaryName, scope ->
            lookups++
            findClassByBinaryName(project, binaryName, scope)
        }
        val visitor = ArchUnitLensInspection().buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), selected, false), session)
        PsiTreeUtil.processElements(selected) { element ->
            element.accept(visitor)
            true
        }
        assertEquals("the name rule looks up Allowed and Dependency once each, the package rule nothing", 2, lookups)
    }

    /**
     * Issue #168: the packages of the layers tell which files a layer rule concerns. A file outside of the test scope, and
     * one whose classes are in no layer under a rule that considers dependencies in the layers only, or that restricts only
     * what a layer accesses, resolve nothing. In a file that a rule concerns, also one of no layer when the rule considers
     * every dependency and restricts who accesses a layer, each element is resolved once, for however many rules, and no
     * class is looked up for a dependency that every constraint allows.
     */
    fun testLayerRuleReadsEachDependencyOfTheFilesItConcernsOnce() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject(
            "com/example/infra/Dependency.java",
            "package com.example.infra; public class Dependency { public static int value; public static void run() {} }",
        )
        myFixture.addFileToProject("com/example/other/Allowed.java", "package com.example.other; public class Allowed { public static void run() {} }")
        fun rules(name: String, vararg rules: Pair<String, String>) = myFixture.addFileToProject(
            "com/example/rules/$name.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class $name {
            """.trimIndent() + rules.withIndex().joinToString("") { (index, rule) ->
                "\n    @ArchTest static final ArchRule rule$index = layeredArchitecture().${rule.first}" +
                    ".layer(\"App\").definedBy(\"..app..\").layer(\"Infra\").definedBy(\"..infra..\")${rule.second};"
            } + "\n}",
        )
        val notAccessed = ".whereLayer(\"Infra\").mayNotBeAccessedByAnyLayer()"
        val accessesNothing = ".whereLayer(\"App\").mayNotAccessAnyLayer()"
        val accessesInfra = ".whereLayer(\"App\").mayOnlyAccessLayers(\"Infra\")"
        rules(
            "InLayers",
            "consideringOnlyDependenciesInLayers()" to notAccessed + accessesNothing,
            "consideringAllDependencies()" to accessesInfra,
            "consideringOnlyDependenciesInAnyPackage(\"com.example.app..\", \"com.example.infra..\")" to notAccessed,
        )
        val uses = "{ void run() { Allowed.run(); Dependency.run(); new Dependency(); int value = Dependency.value; helper(); } void helper() {} }"
        fun users(packageName: String) = myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/Users.java",
            "package $packageName;\nimport com.example.other.Allowed;\nimport com.example.infra.Dependency;\n" +
                (1..WORK_CLASSES).joinToString("\n") { "class Work$it $uses" },
        ) as PsiJavaFile
        val inLayer = users("com.example.app.work")
        val inNoLayer = users("com.example.other.work")
        val outOfScope = users("org.elsewhere.app")
        val service = project.service<ArchRuleProjectService>()
        fun rulesOf(file: PsiJavaFile) = service.rulesForPackage(file.packageName).count { it is LayerConventionRule }
        assertEquals(listOf(3, 0, 0), listOf(inLayer, inNoLayer, outOfScope).map(::rulesOf))
        listOf(inNoLayer, outOfScope).forEach { assertEquals(it.packageName, ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(it)) }

        fun assertEachElementIsResolvedOnce(file: PsiJavaFile, problems: Int) {
            val withheld = WithheldVerdictCollector()
            val counts = countInspectionResolutions(file, withheld)
            val references = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).filter { it.parent !is PsiMethodCallExpression }
            assertEquals(PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).size, counts.methodResolves)
            assertEquals(PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).size, counts.constructorResolves)
            assertEquals(references.size, counts.fieldResolves)
            assertEquals(file.packageName, problems, counts.problems)
            assertSame("every dependency is decided", emptyList<Any>(), withheld.found)
        }

        fun targetLookups(file: PsiJavaFile): Int {
            var lookups = 0
            val session = ClassHierarchySession { project, binaryName, scope ->
                lookups++
                findClassByBinaryName(project, binaryName, scope)
            }
            val visitor = ArchUnitLensInspection().buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), file, false), session)
            PsiTreeUtil.processElements(file) { element ->
                element.accept(visitor)
                true
            }
            return lookups
        }

        // The call, the construction, and the field read of Dependency violate the first and the third rule, and the call of
        // Allowed the second.
        assertEachElementIsResolvedOnce(inLayer, problems = (2 * 3 + 1) * WORK_CLASSES)
        assertEquals("only the class of the restricted layer is looked up, once for both rules", 1, targetLookups(inLayer))

        rules("AllDependencies", "consideringAllDependencies()" to notAccessed)
        assertEquals(listOf(4, 1, 0), listOf(inLayer, inNoLayer, outOfScope).map(::rulesOf))
        assertEachElementIsResolvedOnce(inNoLayer, problems = 3 * WORK_CLASSES)
        assertEquals("only the class of the restricted layer is looked up", 1, targetLookups(inNoLayer))
        assertEquals(ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(outOfScope))

        // An onion rule restricts who accesses a part and considers every dependency, so it concerns the files of no part.
        // The only adapter may access every other part, so no constraint concerns its files.
        myFixture.addFileToProject(
            "com/example/rules/Onion.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.library.Architectures.onionArchitecture;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class Onion {
                    @ArchTest static final ArchRule onion = onionArchitecture().domainModels("..infra..").adapter("app", "..app..");
                }
            """.trimIndent(),
        )
        assertEquals(listOf(4, 2, 0), listOf(inLayer, inNoLayer, outOfScope).map(::rulesOf))
        assertEachElementIsResolvedOnce(inNoLayer, problems = 2 * 3 * WORK_CLASSES)
        assertEquals("the class of the restricted part is looked up once for both rules", 1, targetLookups(inNoLayer))
        assertEquals(ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(outOfScope))
    }

    /**
     * Issue #167: a selector on the name or an annotation says nothing about a package, so its rule applies to every file
     * in scope. The class is selected before anything that its code names is resolved, so the dependencies of a class that
     * no rule selects resolve nothing and look up no target, while those of a selected class in the same file do.
     */
    fun testDependenciesOfAClassThatNoSelectorSelectsAreNotResolved() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject("com/example/infra/Marker.java", "package com.example.infra; public @interface Marker {}")
        myFixture.addFileToProject(
            "com/example/infra/Dependency.java",
            "package com.example.infra; public class Dependency { public static int value; public static void run() {} }",
        )
        myFixture.addFileToProject(
            "com/example/rules/SelectorRules.java",
            """
                package com.example.rules;
                import com.example.infra.Marker;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class SelectorRules {
                    @ArchTest static final ArchRule names = classes().that().haveSimpleNameEndingWith("Service").should()
                            .onlyDependOnClassesThat().haveSimpleNameNotStartingWith("Dep");
                    @ArchTest static final ArchRule annotations = noClasses().that().areAnnotatedWith(Marker.class).should()
                            .dependOnClassesThat().haveSimpleNameStartingWith("Dep");
                }
            """.trimIndent(),
        )
        val uses = "{ Dependency field; void run(Dependency parameter) { Dependency.run(); new Dependency(); int value = Dependency.value; helper(); } void helper() {} }"
        fun file(name: String, vararg classes: String) = myFixture.addFileToProject(
            "com/example/app/$name.java",
            "package com.example.app;\nimport com.example.infra.*;\n" + classes.joinToString("\n") { "$it $uses" },
        ) as PsiJavaFile
        val unselected = file("Unselected", "class Plain", "@Deprecated class Other")
        val mixed = file("Mixed", "class Unused", "class OrderService", "@Marker class Marked")
        assertEquals(2, project.service<ArchRuleProjectService>().rulesForPackage("com.example.app").count { it.asDependencyRule != null })

        fun lookupsOfDependency(file: PsiJavaFile): Int {
            var lookups = 0
            val session = ClassHierarchySession { project, binaryName, scope ->
                if (binaryName == "com.example.infra.Dependency") lookups++
                findClassByBinaryName(project, binaryName, scope)
            }
            val visitor = ArchUnitLensInspection().buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), file, false), session)
            PsiTreeUtil.processElements(file) { element ->
                element.accept(visitor)
                true
            }
            return lookups
        }
        assertEquals(ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(unselected))
        assertEquals(0, lookupsOfDependency(unselected))

        val counts = countInspectionResolutions(mixed)
        val calls = PsiTreeUtil.findChildrenOfType(mixed.classes[1], PsiMethodCallExpression::class.java).size
        assertEquals("the calls of the two selected classes", 2 * calls, counts.methodResolves)
        assertEquals("a call, a construction, and a field read per selected class", 2 * 3, counts.problems)
        assertEquals("both rules share the lookup", 1, lookupsOfDependency(mixed))
        val paths = countDependencyPathQueries(unselected)
        assertEquals(paths.toString(), 0, paths.getValue(DependencyPath.FIELD) + paths.getValue(DependencyPath.METHOD_SIGNATURE))
    }

    /**
     * Issue #167: an access rule counts no type that a declaration names, so a file in a package that only access rules
     * apply to reads no field type, method signature, or annotation for them, and of the class header only what the call of
     * the superclass constructor needs, while the paths that hold accesses, the enhanced `for`, the resources, the
     * `switch` selector, and the record pattern, are read. A dependency rule reads every path, but looks for none of the
     * accesses that javac generates, which only an access rule counts.
     */
    fun testAccessRuleReadsOnlyThePathsThatHoldAccesses() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        val targetPackage = "com.example.infra0x1.infra0x6.infra1x1"
        myFixture.addFileToProject(
            "${targetPackage.replace('.', '/')}/Dependency.java",
            "package $targetPackage; public class Dependency { public static int value; public static void run() {} }",
        )
        addDeclarationDependencies(targetPackage)
        myFixture.addFileToProject(
            "com/example/rules/AccessRules.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class AccessRules {
                    @ArchTest static final ArchRule accesses = noClasses().that().resideInAPackage("..access..").should()
                            .accessClassesThat().resideInAPackage("..infra1x1..");
                    @ArchTest static final ArchRule dependencies = noClasses().that().resideInAPackage("..depend..").should()
                            .dependOnClassesThat().resideInAPackage("..infra1x1..");
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage("com.example.access").count { it.asDependencyRule != null })
        assertEquals(1, service.rulesForPackage("com.example.depend").count { it.asDependencyRule != null })
        assertEquals(0, service.rulesForPackage("com.example.nothing").count { it.asDependencyRule != null })

        val readsWithoutRule = countDependencyPathQueries(addDeclarationTarget("com.example.nothing"))
        val accessTarget = addDeclarationTarget("com.example.access")
        val readsOfAccessRule = countDependencyPathQueries(accessTarget)
        val dependencyTarget = addDeclarationTarget("com.example.depend")
        val readsOfDependencyRule = countDependencyPathQueries(dependencyTarget)

        val declarationPaths = listOf(DependencyPath.FIELD, DependencyPath.METHOD_SIGNATURE, DependencyPath.ANNOTATIONS)
        DependencyPath.entries.forEach { path ->
            val reads = "$path: access rule $readsOfAccessRule, dependency rule $readsOfDependencyRule, without a rule $readsWithoutRule"
            assertTrue(reads, readsOfDependencyRule.getValue(path) > readsWithoutRule.getValue(path))
            if (path in declarationPaths) {
                assertEquals(reads, readsWithoutRule.getValue(path), readsOfAccessRule.getValue(path))
            } else {
                assertTrue(reads, readsOfAccessRule.getValue(path) > readsWithoutRule.getValue(path))
            }
        }
        assertTrue(
            "class header: access rule $readsOfAccessRule, dependency rule $readsOfDependencyRule",
            readsOfAccessRule.getValue(DependencyPath.CLASS_HEADER) < readsOfDependencyRule.getValue(DependencyPath.CLASS_HEADER),
        )
        assertEquals("generated accesses for a dependency rule", 0, countGeneratedAccessReads(dependencyTarget))
        assertTrue("generated accesses for an access rule", countGeneratedAccessReads(accessTarget) > 0)
        assertTrue("the access rule reports the construction of the resource", countInspectionResolutions(accessTarget).problems > 0)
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

    /**
     * Interface naming checks assignability on every class its suffix selects, interface or not. A class that does not
     * inherit the type asks `isInheritor` once per rule, and its `extends`/`implements` hierarchy is walked once per
     * pass however many rules ask: three rules triple the `isInheritor` calls and leave the walks at one per class.
     */
    fun testInterfaceNamingWalksEachClassHierarchyOncePerPass() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        INHERITANCE_TARGETS.forEach { name ->
            myFixture.addFileToProject("com/example/targets/$name.java", "package com.example.targets; public interface $name {}")
        }
        val work = myFixture.addFileToProject(
            "com/example/work/Mappers.java",
            "package com.example.work;\n" + (1..WORK_CLASSES).joinToString("\n") { "class Work${it}Mapper {}" },
        ) as PsiJavaFile

        addInterfaceNamingRules("FirstMapperRules", listOf("T1"))
        val oneRule = countHierarchyWork(work, liveRules = 1)
        addInterfaceNamingRules("MoreMapperRules", listOf("T2", "T3"))
        val threeRules = countHierarchyWork(work, liveRules = 3)

        // Every class misses beInterfaces(), which the rules share as one warning, and the type of each rule.
        assertEquals(2 * WORK_CLASSES, oneRule.problems)
        assertEquals(4 * WORK_CLASSES, threeRules.problems)
        assertEquals("one isInheritor call per class and rule", WORK_CLASSES, oneRule.inheritorChecks)
        assertEquals("one isInheritor call per class and rule", 3 * WORK_CLASSES, threeRules.inheritorChecks)
        assertEquals("one hierarchy walk per class", WORK_CLASSES, oneRule.hierarchyWalks)
        assertEquals("one hierarchy walk per class", WORK_CLASSES, threeRules.hierarchyWalks)
    }

    private fun addInterfaceNamingRules(className: String, targets: List<String>) {
        myFixture.addFileToProject(
            "com/example/rules/$className.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
            """.trimIndent() + targets.joinToString("") { target ->
                "\n    @ArchTest static final ArchRule mappers_are_$target = classes().that().haveSimpleNameEndingWith(\"Mapper\")" +
                    ".should().beInterfaces().andShould().beAssignableTo(\"com.example.targets.$target\");"
            } + "\n}",
        )
    }

    private fun countHierarchyWork(work: PsiJavaFile, liveRules: Int): HierarchyWork {
        assertEquals(liveRules, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule != null })
        val counts = HierarchyWork()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), work, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession()) as JavaElementVisitor
        work.classes.forEach { aClass ->
            visitor.visitClass(
                object : PsiClass by aClass {
                    override fun isInheritor(baseClass: PsiClass, checkDeep: Boolean): Boolean {
                        counts.inheritorChecks++
                        return aClass.isInheritor(baseClass, checkDeep)
                    }

                    override fun getExtendsList(): PsiReferenceList? {
                        counts.hierarchyWalks++
                        return aClass.extendsList
                    }
                },
            )
        }
        counts.problems = holder.resultCount
        return counts
    }

    private class HierarchyWork(var problems: Int = 0, var inheritorChecks: Int = 0, var hierarchyWalks: Int = 0)

    fun testMethodMetaAnnotationRulesResolveTheAnnotationsOfAMethodOncePerVisitor() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject(
            "com/example/meta/Internal.java",
            "package com.example.meta; public @interface Internal {}",
        )
        myFixture.addFileToProject(
            "com/example/meta/Legacy.java",
            "package com.example.meta; @Internal public @interface Legacy {}",
        )
        val work = myFixture.addFileToProject(
            "com/example/work/Methods.java",
            "package com.example.work;\nclass Methods {\n" +
                (1..WORK_METHODS).joinToString("\n") { "    ${if (it % 2 == 0) "@com.example.meta.Legacy " else ""}void m$it() {}" } +
                "\n}",
        ) as PsiJavaFile

        addMethodMetaAnnotationRules("FirstMethodRules", listOf("a"))
        val oneRule = countMemberAnnotationWork(work, liveRules = 1)
        addMethodMetaAnnotationRules("MoreMethodRules", listOf("b", "c"))
        val threeRules = countMemberAnnotationWork(work, liveRules = 3)

        val violating = WORK_METHODS / 2
        // Every rule reports each @Legacy method; the rules share one warning on the annotation.
        assertEquals(violating, oneRule.problems)
        assertEquals(3 * violating, threeRules.problems)
        // The conditions of every rule and their warnings share the annotations of a method, resolved once per visitor.
        assertEquals(violating, oneRule.annotationResolves)
        assertEquals(violating, threeRules.annotationResolves)
    }

    private fun addMethodMetaAnnotationRules(className: String, names: List<String>) {
        myFixture.addFileToProject(
            "com/example/rules/$className.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
            """.trimIndent() + names.joinToString("") { name ->
                "\n    @ArchTest static final ArchRule methods_are_not_Internal_$name = methods()" +
                    ".should().notBeMetaAnnotatedWith(com.example.meta.Internal.class);"
            } + "\n}",
        )
    }

    /**
     * Issue #159: a rule of `members()` or `codeUnits()` judges members of several kinds, and rules of every subject share
     * the annotations of a member, resolved once per pass. A file outside the scope of their test class resolves nothing.
     */
    fun testMemberSubjectRulesResolveEachAnnotationOncePerPassAndNothingOutsideTheirScope() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
        myFixture.addFileToProject("com/example/meta/Internal.java", "package com.example.meta; public @interface Internal {}")
        myFixture.addFileToProject("com/example/meta/Legacy.java", "package com.example.meta; @Internal public @interface Legacy {}")
        fun members(packageName: String) = myFixture.addFileToProject(
            "${packageName.replace('.', '/')}/Members.java",
            "package $packageName;\nimport com.example.meta.Legacy;\n" + (1..WORK_CLASSES).joinToString("\n") {
                "class Work$it { @Legacy int field; @Legacy Work$it() { run(); } @Legacy void run() { new Work$it().field = 1; } }"
            },
        ) as PsiJavaFile
        val inScope = members("com.example.work")
        val outOfScope = members("org.elsewhere")
        val condition = "beMetaAnnotatedWith(com.example.meta.Internal.class)"
        val negatedCondition = "notBeMetaAnnotatedWith(com.example.meta.Internal.class)"

        addMemberSubjectRules("FirstMemberRules", listOf("members().should().$negatedCondition"))
        val oneRule = countMemberAnnotationWork(inScope, liveRules = 1)
        addMemberSubjectRules(
            "MoreMemberRules",
            listOf(
                "noMembers().should().$condition",
                "codeUnits().should().$negatedCondition",
                "noFields().should().$condition",
                "constructors().should().$negatedCondition",
            ),
        )
        val fiveRules = countMemberAnnotationWork(inScope, liveRules = 5)

        val annotations = 3 * WORK_CLASSES
        assertEquals(annotations, oneRule.problems)
        assertEquals("members, no members, code units, no fields, constructors", (3 + 3 + 2 + 1 + 1) * WORK_CLASSES, fiveRules.problems)
        assertEquals(annotations, oneRule.annotationResolves)
        assertEquals(annotations, fiveRules.annotationResolves)
        val outside = countMemberAnnotationWork(outOfScope, liveRules = 5)
        assertEquals(0, outside.problems)
        assertEquals(0, outside.annotationResolves)
        // A member rule reads declarations only, so the calls, constructions, and field reads resolve in neither file.
        listOf(inScope, outOfScope).forEach { file ->
            assertEquals(file.packageName, ResolutionCounts(0, 0, 0, 0, 0, 0), countInspectionResolutions(file))
        }
    }

    private fun addMemberSubjectRules(className: String, rules: List<String>) {
        myFixture.addFileToProject(
            "com/example/rules/$className.java",
            """
                package com.example.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example.work") class $className {
            """.trimIndent() + rules.withIndex().joinToString("") { (index, rule) -> "\n    @ArchTest static final ArchRule rule$index = $rule;" } + "\n}",
        )
    }

    /**
     * Runs the inspection visitor over each field, constructor, and method of [work] through wrappers of the member, its
     * modifier list, and its annotations, whose parents lead back to the wrappers, and counts how often the annotation
     * types are resolved.
     */
    private fun countMemberAnnotationWork(work: PsiJavaFile, liveRules: Int): MemberAnnotationWork {
        assertEquals(liveRules, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule != null })
        val counts = MemberAnnotationWork()
        val holder = ProblemsHolder(InspectionManager.getInstance(project), work, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        work.classes.forEach { aClass ->
            aClass.fields.forEach { visitor.visitField(CountingField(it, counts)) }
            aClass.methods.forEach { visitor.visitMethod(CountingMethod(it, counts)) }
        }
        counts.problems = holder.results.sumOf { violatedRuleNames(it.descriptionTemplate).orEmpty().size }
        return counts
    }

    private class MemberAnnotationWork(var problems: Int = 0, var annotationResolves: Int = 0)

    private class CountingField(field: PsiField, counts: MemberAnnotationWork) : PsiField by field {
        private val modifiers = field.modifierList?.let { CountingModifierList(it, this, counts) }

        override fun getModifierList(): PsiModifierList? = modifiers

        override fun getAnnotations(): Array<PsiAnnotation> = modifiers?.annotations ?: PsiAnnotation.EMPTY_ARRAY
    }

    private class CountingMethod(method: PsiMethod, counts: MemberAnnotationWork) : PsiMethod by method {
        private val modifiers = CountingModifierList(method.modifierList, this, counts)

        override fun getModifierList(): PsiModifierList = modifiers

        override fun getAnnotations(): Array<PsiAnnotation> = modifiers.annotations
    }

    private class CountingModifierList(
        modifierList: PsiModifierList,
        private val owner: PsiElement,
        counts: MemberAnnotationWork,
    ) : PsiModifierList by modifierList {
        private val wrapped: Array<PsiAnnotation> = modifierList.annotations
            .map<PsiAnnotation, PsiAnnotation> { CountingAnnotation(it, this, counts) }
            .toTypedArray()

        override fun getAnnotations(): Array<PsiAnnotation> = wrapped

        override fun getParent(): PsiElement = owner
    }

    private class CountingAnnotation(
        private val annotation: PsiAnnotation,
        private val modifierList: PsiModifierList,
        private val counts: MemberAnnotationWork,
    ) : PsiAnnotation by annotation {
        override fun resolveAnnotationType(): PsiClass? {
            counts.annotationResolves++
            return annotation.resolveAnnotationType()
        }

        override fun getOwner(): PsiAnnotationOwner = modifierList

        override fun getParent(): PsiElement = modifierList
    }

    private companion object {
        const val WORK_CLASSES = 12
        const val WORK_METHODS = 8
        val INHERITANCE_TARGETS = listOf("T1", "T2", "T3", "T4")

        const val RULE_FILES = 30
        const val RULES_PER_FILE = 15
        const val UNRELATED_DIRECTORY = "unrelated-directory-without-java-files"
        const val SMALL_TARGET_REFERENCES = 20
        const val LARGE_TARGET_REFERENCES = 1_000
        const val MATCHING_REFERENCES = 2
        const val DEPENDENCY_REFERENCES = 4
        const val LAMBDA_STATEMENTS = 20
        const val VAR_STATEMENTS = 20

        val THIRTY_BY_FIFTEEN = SyntheticArchProjectSpec(ruleFiles = RULE_FILES, rulesPerFile = RULES_PER_FILE)

        /** Rule files an unrelated Java edit parses again: none, because no rule file derives anything from it. */
        const val PARSED_RULE_FILES_AFTER_UNRELATED_JAVA_EDIT = 0
    }
}

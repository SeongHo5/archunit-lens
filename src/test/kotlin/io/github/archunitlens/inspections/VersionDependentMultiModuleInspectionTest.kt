package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.oracleArchUnitJar
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.jdkStubPath
import io.github.archunitlens.testing.jdkStubSource
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.renameModules
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.RuleOverviewSelectionKey
import io.github.archunitlens.ui.ruleViolationsIn
import java.io.File
import java.nio.file.Path

/**
 * The version-dependent verdicts (#142) in the Gradle shape of one module per source set: the rules are in the test
 * module `app.test`, the checked classes in the main module `app.main`, which has no ArchUnit. The javac of the module
 * that compiles the checked file decides the owner of an `Object` method on an interface receiver, and the ArchUnit on
 * the classpath of the test module decides whether a `catch` clause type is a dependency. The call of `Runnable.run()`
 * and the call of `InfraGateway.report()` are the positive controls.
 */
class VersionDependentMultiModuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = MultiModuleProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        project.addArchUnitStubs()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    override fun tearDown() {
        try {
            project.cleanMultiModuleFiles()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun testModuleSdkOfTheCheckedFileDecidesTheOwnerOfObjectMethod() {
        addRules("OwnerRules.java")
        val receiver = addMainFile("com/example/access", "InterfaceReceiver.java")

        withSdks(main = "17.0.2", test = "21.0.2") {
            assertEquals(listOf("no_Object_toString", "no_Runnable_run"), warnedRules(receiver))
        }
        withSdks(main = "21.0.2", test = "17.0.2") {
            assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
        }
    }

    fun testArchUnitOfTheTestModuleDecidesTheCatchClauseVerdictInTheMainModule() {
        addRules("DependencyRules.java")
        addMainFile("com/example/infrastructure", "InfraException.java")
        addMainFile("com/example/infrastructure", "InfraGateway.java")
        addMainFile("com/example/shared", "Holder.java")
        val service = addMainFile("com/example/domain", "CatchingService.java")
        val comparedJar = oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)

        withSdks(main = "21.0.2", test = "21.0.2") {
            FixtureModule.APP_TEST.module(project).withJarLibrary(testRootDisposable, "ArchUnit", comparedJar) {
                assertEquals(listOf("catch clause", "method call"), dependencyCategories(service))
            }
            // ArchUnit in a module that the test module does not depend on is not the ArchUnit that runs the rule.
            FixtureModule.B.module(project).withJarLibrary(testRootDisposable, "ArchUnit", comparedJar) {
                assertEquals(listOf("method call"), dependencyCategories(service))
            }
        }
    }

    /**
     * Modules a and b, each with a test class that runs the rule, exchange their names. Their ArchUnit JARs, 1.5.1 in a
     * and 1.4.1 in b, stay with them, and a rename changes no project root, so a version kept under the module name would
     * hand each module the ArchUnit of the other. The catch clause verdict and the Rule Overview baseline follow the
     * module instead.
     */
    fun testSwappingModuleNamesKeepsTheArchUnitOfEachModule() {
        addThrowableStubs()
        addFile(FixtureModule.ARCHUNIT, "com/example/infrastructure", "InfraException.java")
        addFile(FixtureModule.ARCHUNIT, "com/example/infrastructure", "InfraGateway.java")
        addFile(FixtureModule.ARCHUNIT, "com/example/shared", "Holder.java")
        addFile(FixtureModule.A, "com/example/rules", "DependencyRules.java", "RulesOfA", test = true)
        addFile(FixtureModule.B, "com/example/rules", "DependencyRules.java", "RulesOfB", test = true)
        val inA = addFile(FixtureModule.A, "com/example/domain", "CatchingService.java", "ServiceOfA")
        val inB = addFile(FixtureModule.B, "com/example/domain", "CatchingService.java", "ServiceOfB")
        val moduleA = FixtureModule.A.module(project)
        val moduleB = FixtureModule.B.module(project)

        moduleA.withJarLibrary(testRootDisposable, "ArchUnit of a", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            moduleB.withJarLibrary(testRootDisposable, "ArchUnit of b", oracleArchUnitJar(ARCHUNIT_JAR_PROPERTY)) {
                assertEquals(listOf("catch clause", "method call"), dependencyCategories(inA))
                assertEquals(listOf("method call"), dependencyCategories(inB))
                val baselineOfA = overviewBaselineLine("RulesOfA")
                val baselineOfB = overviewBaselineLine("RulesOfB")
                assertTrue(baselineOfA, baselineOfA.startsWith(ArchUnitLensBundle.message("overview.baseline", "1.5.1", "")))
                assertTrue(baselineOfB, baselineOfB.startsWith(ArchUnitLensBundle.message("overview.baseline", "1.4.1", "")))
                try {
                    project.renameModules(moduleA to "swap", moduleB to FixtureModule.A.moduleName, moduleA to FixtureModule.B.moduleName)
                    assertEquals(listOf("catch clause", "method call"), dependencyCategories(inA))
                    assertEquals(listOf("method call"), dependencyCategories(inB))
                    assertEquals(baselineOfA, overviewBaselineLine("RulesOfA"))
                    assertEquals(baselineOfB, overviewBaselineLine("RulesOfB"))
                } finally {
                    project.renameModules(moduleA to "swap", moduleB to FixtureModule.B.moduleName, moduleA to FixtureModule.A.moduleName)
                }
            }
        }
    }

    /**
     * One rule that a test class of module a, with ArchUnit 1.0.0, and one of module b, with 1.4.1, both run. Only the
     * latter reads the dependencies that the rule is evaluated with, so the rule is live, but not evaluated on a file
     * that module b does not see: the explanation of that file lists it once, with the reason, the editor banner counts
     * it as not evaluated, and the search for its violations skips the file. The verdict baseline names 1.4.1 only.
     */
    fun testDependencyRuleIsEvaluatedOnlyOnTheFilesOfAnArchUnitThatReadsItsDependencies() {
        addThrowableStubs()
        addFile(FixtureModule.ARCHUNIT, "com/example/infrastructure", "InfraException.java")
        addFile(FixtureModule.ARCHUNIT, "com/example/infrastructure", "InfraGateway.java")
        addFile(FixtureModule.ARCHUNIT, "com/example/shared", "Holder.java")
        val rules = fixtures.resolve("DependencyRules.java").readText()
            .replace("@AnalyzeClasses(packages = \"com.example\")\nclass DependencyRules", "public abstract class SharedRules")
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/rules/SharedRules.java", rules)
        listOf(FixtureModule.A to "RunOfA", FixtureModule.B to "RunOfB").forEach { (module, name) ->
            project.addModuleFile(module, "com/example/rules/$name.java", testClass(name), test = true)
        }
        val inA = addFile(FixtureModule.A, "com/example/domain", "CatchingService.java", "ServiceOfA")
        val inB = addFile(FixtureModule.B, "com/example/domain", "CatchingService.java", "ServiceOfB")
        val inBoth = addFile(FixtureModule.ARCHUNIT, "com/example/domain", "CatchingService.java", "ServiceOfBoth")
        val moduleB = FixtureModule.B.module(project)
        val service = project.service<ArchRuleProjectService>()

        FixtureModule.A.module(project).withJarLibrary(testRootDisposable, "ArchUnit of a", archUnitLookalikeJar("1.0.0")) {
            val older = SupportStatus.Unsupported(UnsupportedReason.DependenciesOfOlderArchUnit(ArchUnitVersion(1, 0, 0)))
            moduleB.withJarLibrary(testRootDisposable, "ArchUnit of b", archUnitLookalikeJar("1.4.1")) {
                val rule = service.discoveries().single()
                val key = RuleOverviewSelectionKey(rule.descriptor.sourcePointer.virtualFile?.url, rule.id)
                assertEquals(SupportStatus.Supported, rule.descriptor.supportStatus)
                val baseline = overviewBaselineLine("SharedRules")
                assertTrue(baseline, baseline.startsWith(ArchUnitLensBundle.message("overview.baseline", "1.4.1", "")))
                assertEquals(emptyList<String>(), dependencyCategories(inA))
                assertEquals(listOf(RuleApplicability.NotEvaluated(older)), applicability(inA))
                assertEquals(EvaluationStatus(EvaluationStatusKind.ONLY_METADATA_ONLY, applicableRules = 1, notEvaluatedRules = 1), EvaluationStatusResolver.statusOf(project, inA))
                assertNull(ruleViolationsIn(project, inA, key))
                listOf(inB, inBoth).forEach { file ->
                    assertEquals(file.name, listOf("method call"), dependencyCategories(file))
                    assertInstanceOf(applicability(file).single(), RuleApplicability.Evaluated::class.java)
                    assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 1), EvaluationStatusResolver.statusOf(project, file))
                    assertEquals(file.name, 1, ruleViolationsIn(project, file, key)?.violations?.size)
                }
            }
            moduleB.withJarLibrary(testRootDisposable, "ArchUnit of b", archUnitLookalikeJar("0.23.1")) {
                assertEquals(older, service.discoveries().single().descriptor.supportStatus)
                listOf(inA, inB, inBoth).forEach { assertEquals(it.name, emptyList<String>(), dependencyCategories(it)) }
            }
        }
    }

    /**
     * The same for a layer rule (#168). The test class of module b imports every class, that of module a only `com.example`:
     * the Rule Overview lists the classes that a test does not import only when the ArchUnit of module a evaluates the rule.
     */
    fun testLayerRuleIsEvaluatedOnlyOnTheFilesOfAnArchUnitThatReadsItsDependencies() {
        project.addModuleFile(
            FixtureModule.ARCHUNIT,
            "com/tngtech/archunit/library/Architectures.java",
            Path.of("src/test/testData/archunitEntryPoints/library/Architectures.java").toFile().readText(),
        )
        addThrowableStubs()
        listOf("InfraException.java", "InfraGateway.java").forEach { addFile(FixtureModule.ARCHUNIT, "com/example/infrastructure", it) }
        addFile(FixtureModule.ARCHUNIT, "com/example/shared", "Holder.java")
        val rules = fixtures.resolve("LayerRules.java").readText()
            .replace("@AnalyzeClasses(packages = \"com.example\")\nclass LayerRules", "public abstract class SharedRules")
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/rules/SharedRules.java", rules)
        project.addModuleFile(FixtureModule.A, "com/example/rules/RunOfA.java", testClass("RunOfA"), test = true)
        project.addModuleFile(FixtureModule.B, "com/example/rules/RunOfB.java", testClass("RunOfB", packages = ""), test = true)
        val inA = addFile(FixtureModule.A, "com/example/domain", "CatchingService.java", "ServiceOfA")
        val inB = addFile(FixtureModule.B, "com/example/domain", "CatchingService.java", "ServiceOfB")
        val inBoth = addFile(FixtureModule.ARCHUNIT, "com/example/domain", "CatchingService.java", "ServiceOfBoth")
        val service = project.service<ArchRuleProjectService>()
        val unimportedOrigin = ArchUnitLensBundle.message("blindSpot.unimportedOrigin")
        fun layerRule() = service.discoveries().single { it.id.name == "layers" }
        fun overview() = ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(layerRule(), "SharedRules.java")), service.scanMetrics())
        fun withArchUnits(
            ofA: String,
            ofB: String,
            action: () -> Unit,
        ) = FixtureModule.A.module(project).withJarLibrary(testRootDisposable, "ArchUnit of a", archUnitLookalikeJar(ofA)) {
            FixtureModule.B.module(project).withJarLibrary(testRootDisposable, "ArchUnit of b", archUnitLookalikeJar(ofB), action)
        }
        fun assertEvaluatedOn(file: VirtualFile) {
            assertEquals(file.name, listOf("layers", "named_Service"), warnedRules(file))
            assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 2), EvaluationStatusResolver.statusOf(project, file))
            assertEquals(file.name, 1, ruleViolationsIn(project, file, selectionKey(layerRule()))?.violations?.size)
        }
        val older = SupportStatus.Unsupported(UnsupportedReason.DependenciesOfOlderArchUnit(ArchUnitVersion(1, 0, 0)))

        withArchUnits(ofA = "1.0.0", ofB = "1.4.1") {
            assertEquals(SupportStatus.Supported, layerRule().descriptor.supportStatus)
            assertTrue(overview(), overview().contains(ArchUnitLensBundle.message("overview.baseline", "1.4.1", "")))
            assertFalse(overview(), unimportedOrigin in overview())
            assertEquals(listOf("named_Service"), warnedRules(inA))
            assertEquals(1, applicability(inA).count { it == RuleApplicability.NotEvaluated(older) })
            assertEquals(EvaluationStatus(EvaluationStatusKind.PARTLY_METADATA_ONLY, applicableRules = 2, notEvaluatedRules = 1), EvaluationStatusResolver.statusOf(project, inA))
            assertNull(ruleViolationsIn(project, inA, selectionKey(layerRule())))
            listOf(inB, inBoth).forEach(::assertEvaluatedOn)
        }
        withArchUnits(ofA = "1.0.1", ofB = "1.4.1") {
            assertTrue(overview(), unimportedOrigin in overview())
            listOf(inA, inB, inBoth).forEach(::assertEvaluatedOn)
        }
        withArchUnits(ofA = "1.0.0", ofB = "0.23.1") {
            assertEquals(older, layerRule().descriptor.supportStatus)
            listOf(inA, inB, inBoth).forEach { assertEquals(it.name, listOf("named_Service"), warnedRules(it)) }
        }
    }

    /**
     * Modules a and b both run the rules on a file that both see. An array type is `public` only when the ArchUnit of
     * each of them is older than 1.3.0; one that reads the visibility of the element is enough to follow it.
     */
    fun testArrayTypeIsPublicOnlyWhenEveryArchUnitThatRunsTheRuleIsOlderThan130() {
        val rules = fixtures.resolve("ArrayVisibilityRules.java").readText()
            .replace("@AnalyzeClasses(packages = \"com.example\")\nclass ArrayVisibilityRules", "public abstract class SharedRules")
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/rules/SharedRules.java", rules)
        listOf(FixtureModule.A to "RunOfA", FixtureModule.B to "RunOfB").forEach { (module, name) ->
            project.addModuleFile(module, "com/example/rules/$name.java", testClass(name), test = true)
        }
        val client = addFile(FixtureModule.ARCHUNIT, "com/example/clients", "PartsClient.java")
        val jdk = registerTestJdk(testRootDisposable, "JDK 21 (test)", "java version \"21.0.2\"")
        fun warningsWith(
            archUnitOfA: String,
            archUnitOfB: String,
        ): List<String> = FixtureModule.A.module(project).withJarLibrary(testRootDisposable, "ArchUnit of a", archUnitLookalikeJar(archUnitOfA)) {
            FixtureModule.B.module(project).withJarLibrary(testRootDisposable, "ArchUnit of b", archUnitLookalikeJar(archUnitOfB)) {
                myFixture.configureFromExistingVirtualFile(client)
                myFixture.checkedHighlighting().archUnitLensWarningsByRule()
                    .map { (rule, info) -> "$rule on ${PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiMethod::class.java)?.name}" }
                    .sorted()
            }
        }

        FixtureModule.ARCHUNIT.module(project).withSdk(jdk) {
            val ofElement = listOf("no_access_to_package_private on copyOfPackagePrivate", "no_access_to_public on copyOfPublic")
            assertEquals(ofElement, warningsWith("1.2.2", "1.4.1").filter { "on copy" in it })
            assertEquals(ofElement, warningsWith("1.4.1", "1.2.2").filter { "on copy" in it })
            // Control: without an ArchUnit that follows the element, both arrays are public.
            assertEquals(listOf("no_access_to_public on copyOfPackagePrivate", "no_access_to_public on copyOfPublic"), warningsWith("1.2.2", "1.0.1").filter { "on copy" in it })
        }
    }

    private fun selectionKey(rule: DiscoveredArchRule) = RuleOverviewSelectionKey(rule.descriptor.sourcePointer.virtualFile?.url, rule.id)

    private fun testClass(
        name: String,
        packages: String = "com.example",
    ): String = """
        package com.example.rules;

        @com.tngtech.archunit.junit.AnalyzeClasses(packages = "$packages")
        class $name extends SharedRules {
        }
    """.trimIndent()

    /** Whether each rule of the project applies to [file], as the explanation of the file lists it. */
    private fun applicability(file: VirtualFile): List<RuleApplicability> = EvaluationExplainer
        .fileApplicability(project, checkNotNull(psiManager.findFile(file)) as PsiJavaFile)
        .rules
        .map { it.applicability }

    /** The modules a and b have no SDK, and a `catch` clause compiles only for a type that extends `Throwable`. */
    private fun addThrowableStubs() {
        listOf("java.lang.Throwable", "java.lang.Exception", "java.lang.RuntimeException").forEach {
            project.addModuleFile(FixtureModule.ARCHUNIT, jdkStubPath(it), jdkStubSource(it))
        }
    }

    private fun addRules(name: String) {
        project.addModuleFile(FixtureModule.APP_TEST, "com/example/rules/$name", fixtures.resolve(name).readText(), test = true)
    }

    private fun addMainFile(
        directory: String,
        name: String,
    ): VirtualFile = project.addModuleFile(FixtureModule.APP_MAIN, "$directory/$name", fixtures.resolve(name).readText())

    /** Adds the fixture [name] to [directory] of [module], as class [className] when it is given. */
    private fun addFile(
        module: FixtureModule,
        directory: String,
        name: String,
        className: String? = null,
        test: Boolean = false,
    ): VirtualFile {
        val text = fixtures.resolve(name).readText()
        val originalClassName = name.removeSuffix(".java")
        val renamed = className?.let { text.replace("class $originalClassName ", "class $it ") } ?: text
        return project.addModuleFile(module, "$directory/${className ?: originalClassName}.java", renamed, test)
    }

    /** The verdict baseline line that the Rule Overview shows for the rules of [ruleClass]. */
    private fun overviewBaselineLine(ruleClass: String): String {
        val prefix = ArchUnitLensBundle.message("overview.baseline", "", "").substringBefore(":")
        val service = project.service<ArchRuleProjectService>()
        val items = service.discoveries()
            .filter { it.id.label.contains(ruleClass) }
            .map { RuleOverviewItem(it, "$ruleClass.java") }
        return ArchUnitLensRuleOverviewFormatter.render(items, service.scanMetrics())
            .lines()
            .map { it.trim() }
            .filter { it.startsWith(prefix) }
            .distinct()
            .single()
    }

    /** Runs [action] with a JDK of version [main] in `app.main` and of version [test] in `app.test`. */
    private fun withSdks(
        main: String,
        test: String,
        action: () -> Unit,
    ) {
        val mainJdk = registerTestJdk(testRootDisposable, "JDK $main (main)", "java version \"$main\"")
        val testJdk = registerTestJdk(testRootDisposable, "JDK $test (test)", "java version \"$test\"")
        FixtureModule.APP_MAIN.module(project).withSdk(mainJdk) {
            FixtureModule.APP_TEST.module(project).withSdk(testJdk, action)
        }
    }

    private fun warnedRules(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.checkedHighlighting().flatMap { violatedRuleNames(it.description).orEmpty() }.distinct().sorted()
    }

    /** The dependency category of each warning of the dependency rule, sorted. */
    private fun dependencyCategories(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.checkedHighlighting()
            .filter { violatedRuleNames(it.description)?.contains("domain_must_not_depend_on_infrastructure") == true }
            .map { info -> DEPENDENCY_CATEGORY_LABELS.single { it in info.description.orEmpty() } }
            .sorted()
    }
}

private val DEPENDENCY_CATEGORY_LABELS = listOf("catch clause", "method call")
private val fixtures: File = Path.of("src/test/testData/versionDependent").toFile()

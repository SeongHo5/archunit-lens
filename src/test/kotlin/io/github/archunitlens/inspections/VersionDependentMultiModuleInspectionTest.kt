package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.oracleArchUnitJar
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.renameModules
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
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
        return myFixture.doHighlighting().flatMap { violatedRuleNames(it.description).orEmpty() }.distinct().sorted()
    }

    /** The dependency category of each warning of the dependency rule, sorted. */
    private fun dependencyCategories(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting()
            .filter { violatedRuleNames(it.description)?.contains("domain_must_not_depend_on_infrastructure") == true }
            .map { info -> DEPENDENCY_CATEGORY_LABELS.single { it in info.description.orEmpty() } }
            .sorted()
    }
}

private val DEPENDENCY_CATEGORY_LABELS = listOf("catch clause", "method call")
private val fixtures: File = Path.of("src/test/testData/versionDependent").toFile()

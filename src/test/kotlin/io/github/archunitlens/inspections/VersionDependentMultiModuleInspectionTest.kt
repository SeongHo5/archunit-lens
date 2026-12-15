package io.github.archunitlens.inspections

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.oracleArchUnitJar
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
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

    private fun addRules(name: String) {
        project.addModuleFile(FixtureModule.APP_TEST, "com/example/rules/$name", fixtures.resolve(name).readText(), test = true)
    }

    private fun addMainFile(
        directory: String,
        name: String,
    ): VirtualFile = project.addModuleFile(FixtureModule.APP_MAIN, "$directory/$name", fixtures.resolve(name).readText())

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

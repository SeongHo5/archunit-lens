package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.oracleArchUnitJar
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.VerdictBaseline
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
import java.io.File
import java.nio.file.Path

/**
 * The verdicts that follow the javac and ArchUnit versions of the project (#142): the javac of the module SDK decides
 * the owner of an `Object` method called on an interface receiver, and the ArchUnit JAR on the classpath of the test
 * class's module decides whether a `catch` clause type is a dependency. An unknown version gives no warning for the
 * affected verdict only; the call of `Runnable.run()` and the call of `InfraGateway.report()` are the positive controls.
 *
 * The JDK of the test run stands in for every JDK version: only the version string that the project model reports
 * changes, which is all that ArchUnit Lens reads.
 */
class VersionDependentVerdictInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addFileToProject("com/tngtech/archunit/junit/$name", support.resolve(name).readText())
        }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testInterfaceOwnsObjectMethodWithJdk21() {
        val receiver = addOwnerFixture()

        assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
        assertEquals(VerdictBaseline(archUnit = null, javac = listOf(21)), ownerRulesBaseline())
    }

    fun testObjectOwnsObjectMethodWithJdk17() {
        val receiver = addOwnerFixture()

        module.withSdk(registerTestJdk(testRootDisposable, "JDK 17 (test)", "java version \"17.0.2\"")) {
            assertEquals(listOf("no_Object_toString", "no_Runnable_run"), warnedRules(receiver))
            assertEquals(listOf(17), ownerRulesBaseline().javac)
        }
    }

    fun testUnknownJdkLeavesTheOwnerOfObjectMethodUnknown() {
        val receiver = addOwnerFixture()

        module.withSdk(registerTestJdk(testRootDisposable, "JDK unknown (test)", "unknown")) {
            assertEquals(listOf("no_Runnable_run"), warnedRules(receiver))
            assertEquals(listOf(null), ownerRulesBaseline().javac)
        }
    }

    fun testJdkNewerThanTheVersionTableLeavesTheOwnerOfObjectMethodUnknown() {
        val receiver = addOwnerFixture()

        module.withSdk(registerTestJdk(testRootDisposable, "JDK 26 (test)", "java version \"26.0.1\"")) {
            assertEquals(listOf("no_Runnable_run"), warnedRules(receiver))
            assertEquals(listOf(26), ownerRulesBaseline().javac)
        }
    }

    fun testModuleSdkChangeRefreshesTheOwnerOfObjectMethod() {
        val receiver = addOwnerFixture()
        val jdk17 = registerTestJdk(testRootDisposable, "JDK 17 (test)", "java version \"17.0.2\"")

        module.withSdk(jdk17) { assertEquals(listOf("no_Object_toString", "no_Runnable_run"), warnedRules(receiver)) }

        assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
        assertEquals(listOf(21), ownerRulesBaseline().javac)
    }

    fun testCatchClauseIsADependencyWithArchUnit150AndLater() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
            assertEquals(ArchUnitVersion(1, 5, 1), dependencyRuleBaseline().archUnit)
        }
    }

    fun testCatchClauseIsNoDependencyWithArchUnit141() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(ARCHUNIT_JAR_PROPERTY)) {
            assertEquals(listOf("report: method call"), dependencyWarnings(service))
            assertEquals(ArchUnitVersion(1, 4, 1), dependencyRuleBaseline().archUnit)
        }
    }

    fun testUnknownArchUnitCountsNoCatchClause() {
        val service = addCatchFixture()

        assertEquals(listOf("report: method call"), dependencyWarnings(service))
        assertNull(dependencyRuleBaseline().archUnit)
    }

    fun testArchUnitNewerThanTheVersionTableCountsNoCatchClause() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", archUnitLookalikeJar("1.6.0")) {
            assertEquals(listOf("report: method call"), dependencyWarnings(service))
            assertEquals(ArchUnitVersion(1, 6, 0), dependencyRuleBaseline().archUnit)
        }
    }

    fun testTwoArchUnitVersionsCountNoCatchClause() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            module.withJarLibrary(testRootDisposable, "Other ArchUnit", archUnitLookalikeJar("1.5.0")) {
                assertEquals(listOf("report: method call"), dependencyWarnings(service))
                assertNull(dependencyRuleBaseline().archUnit)
            }
        }
    }

    fun testArchUnitLibraryChangeRefreshesTheCatchClauseVerdict() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(ARCHUNIT_JAR_PROPERTY)) {
            assertEquals(listOf("report: method call"), dependencyWarnings(service))
        }
        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
        }
    }

    private fun addOwnerFixture(): VirtualFile {
        addFixture("OwnerRules.java")
        return addFixture("InterfaceReceiver.java")
    }

    private fun addCatchFixture(): VirtualFile {
        listOf("DependencyRules.java", "InfraException.java", "InfraGateway.java", "Holder.java").forEach(::addFixture)
        return addFixture("CatchingService.java")
    }

    private fun addFixture(name: String): VirtualFile = myFixture.addJavaFileAtPackagePath(name, fixtures.resolve(name).readText()).virtualFile

    private fun warnedRules(file: VirtualFile): List<String> = highlights(file).flatMap { violatedRuleNames(it.description).orEmpty() }.distinct().sorted()

    /** Each warning of the dependency rule as `anchor: category`, sorted. */
    private fun dependencyWarnings(file: VirtualFile): List<String> = highlights(file)
        .filter { violatedRuleNames(it.description)?.contains("domain_must_not_depend_on_infrastructure") == true }
        .map { info ->
            val category = DEPENDENCY_CATEGORY_LABELS.single { it in info.description.orEmpty() }
            "${info.text}: $category"
        }
        .sorted()

    private fun highlights(file: VirtualFile): List<HighlightInfo> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting().filter { violatedRuleNames(it.description) != null }
    }

    private fun ownerRulesBaseline(): VerdictBaseline = baselineOf("OwnerRules")

    private fun dependencyRuleBaseline(): VerdictBaseline = baselineOf("DependencyRules")

    private fun baselineOf(ruleClass: String): VerdictBaseline = project.service<ArchRuleProjectService>().discoveries()
        .filter { it.id.label.contains(ruleClass) }
        .flatMap { it.executionPaths }
        .map { it.baseline }
        .distinct()
        .single()
}

private val DEPENDENCY_CATEGORY_LABELS = listOf("catch clause", "method call")
private val fixtures: File = Path.of("src/test/testData/versionDependent").toFile()
private val support: File = Path.of("src/test/testData/archunitOracle/support/com/tngtech/archunit/junit").toFile()

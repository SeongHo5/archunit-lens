package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.SimpleJavaSdkType
import com.intellij.openapi.roots.OrderRootType
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.oracleArchUnitJar
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.VerdictBaseline
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.archUnitManifest
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
import io.github.archunitlens.testing.writeArchUnitLookalikeJar
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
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

        module.withSdk(registerTestJdk(testRootDisposable, "JDK 21 (test)", "java version \"21.0.2\"")) {
            assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
            assertEquals(VerdictBaseline(archUnit = null, javac = listOf(21)), ownerRulesBaseline())
        }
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

    /** A JDK newer than the version table behaves as the newest JDK it lists, and the Rule Overview marks it unverified. */
    fun testJdkNewerThanTheVersionTableTakesTheOwnerOfTheNewestListedJdk() {
        val receiver = addOwnerFixture()

        module.withSdk(registerTestJdk(testRootDisposable, "JDK 26 (test)", "java version \"26.0.1\"")) {
            assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
            assertEquals(listOf(26), ownerRulesBaseline().javac)
            val unknown = ArchUnitLensBundle.message("overview.baseline.unknown")
            val javac26 = ArchUnitLensBundle.message("overview.baseline.unverified", "26")
            assertEquals(listOf(ArchUnitLensBundle.message("overview.baseline", unknown, javac26)), overviewBaselineLines("OwnerRules"))
        }
        module.withSdk(registerTestJdk(testRootDisposable, "JDK 25 (test)", "java version \"25.0.1\"")) {
            assertEquals(listOf(ArchUnitLensBundle.message("overview.baseline", ArchUnitLensBundle.message("overview.baseline.unknown"), "25")), overviewBaselineLines("OwnerRules"))
        }
    }

    /** An SDK that runs Java but is no JDK, such as an Android SDK, says nothing about javac, whatever its version string. */
    fun testJavaBasedSdkThatIsNoJdkLeavesTheOwnerOfObjectMethodUnknown() {
        val receiver = addOwnerFixture()
        val notAJdk = registerTestJdk(testRootDisposable, "Java-based SDK (test)", "java version \"21.0.2\"") { name, home ->
            // The classes of the JDK, so that the receiver and the positive control resolve as with a JDK.
            val jdkClasses = JavaSdk.getInstance().createJdk("classes", home, false).rootProvider.getFiles(OrderRootType.CLASSES)
            SimpleJavaSdkType.getInstance().createJdk(name, home).also { sdk ->
                val modificator = sdk.sdkModificator
                jdkClasses.forEach { modificator.addRoot(it, OrderRootType.CLASSES) }
                runWriteAction { modificator.commitChanges() }
            }
        }

        module.withSdk(notAJdk) {
            assertEquals(listOf("no_Runnable_run"), warnedRules(receiver))
            assertEquals(listOf(null), ownerRulesBaseline().javac)
        }
    }

    /**
     * The module goes back to the JDK of the test run, whose version string no test sets: the JetBrains Runtime of the
     * IDE under test, 21 in IntelliJ IDEA 2025.3 and 25 from 2026.1 on. Both give the same owner.
     */
    fun testModuleSdkChangeRefreshesTheOwnerOfObjectMethod() {
        val receiver = addOwnerFixture()
        val jdk17 = registerTestJdk(testRootDisposable, "JDK 17 (test)", "java version \"17.0.2\"")

        module.withSdk(jdk17) { assertEquals(listOf("no_Object_toString", "no_Runnable_run"), warnedRules(receiver)) }

        assertEquals(listOf("no_Runnable_run", "no_Runnable_toString"), warnedRules(receiver))
        assertEquals(listOf(Runtime.version().feature()), ownerRulesBaseline().javac)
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

    /** A version with a qualifier counts as the release that it precedes, on either side of the first release with the behavior. */
    fun testCatchClauseFollowsTheReleaseThatAQualifiedArchUnitVersionPrecedes() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", archUnitLookalikeJar("1.5.1-SNAPSHOT")) {
            assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
            assertEquals("1.5.1-SNAPSHOT", dependencyRuleBaseline().archUnit.toString())
        }
        listOf("1.4.2-SNAPSHOT", "1.6.0-SNAPSHOT").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit", archUnitLookalikeJar(version)) {
                assertEquals(version, listOf("report: method call"), dependencyWarnings(service))
            }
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

    /** Two JARs leave the version unknown only when it matters which of them runs the rule. */
    fun testTwoArchUnitVersionsCountTheCatchClauseOnlyWhenBothReadIt() {
        val service = addCatchFixture()

        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            module.withJarLibrary(testRootDisposable, "Other ArchUnit", archUnitLookalikeJar("1.4.2")) {
                assertEquals(listOf("report: method call"), dependencyWarnings(service))
                assertNull(dependencyRuleBaseline().archUnit)
            }
            module.withJarLibrary(testRootDisposable, "Other ArchUnit", archUnitLookalikeJar("1.5.0")) {
                assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
                assertEquals(ArchUnitVersion(1, 5, 1), dependencyRuleBaseline().archUnit)
            }
        }
    }

    /**
     * A manifest that cannot be read leaves the ArchUnit version unknown without being kept: once the same JAR can be
     * read, without any change of the project roots, the version is read again.
     */
    fun testUnreadableArchUnitManifestCountsNoCatchClauseUntilItCanBeRead() {
        val service = addCatchFixture()
        val jar = archUnitLookalikeJar("1.5.1")
        writeArchUnitLookalikeJar(jar, "Implementation-Title com.tngtech.archunit\r\n\r\n")

        module.withJarLibrary(testRootDisposable, "ArchUnit", jar) {
            assertEquals(listOf("report: method call"), dependencyWarnings(service))
            assertNull(dependencyRuleBaseline().archUnit)

            writeArchUnitLookalikeJar(jar, archUnitManifest("1.5.1"))
            VfsUtil.markDirtyAndRefresh(false, true, true, checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(jar)))
            assertEquals(ArchUnitVersion(1, 5, 1), dependencyRuleBaseline().archUnit)
            assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
        }
    }

    /**
     * A JAR overwritten in place with another ArchUnit release keeps its URL and, here, its length; its new modification
     * stamp makes the version be read again.
     */
    fun testArchUnitJarOverwrittenInPlaceIsReadAgain() {
        val service = addCatchFixture()
        val jar = archUnitLookalikeJar("1.4.1")

        module.withJarLibrary(testRootDisposable, "ArchUnit", jar) {
            assertEquals(ArchUnitVersion(1, 4, 1), dependencyRuleBaseline().archUnit)
            assertEquals(listOf("report: method call"), dependencyWarnings(service))

            val length = jar.length()
            writeArchUnitLookalikeJar(jar, archUnitManifest("1.5.1"))
            assertEquals(length, jar.length())
            VfsUtil.markDirtyAndRefresh(false, true, true, checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(jar)))
            assertEquals(ArchUnitVersion(1, 5, 1), dependencyRuleBaseline().archUnit)
            assertEquals(listOf("InfraException: catch clause", "report: method call"), dependencyWarnings(service))
        }
    }

    /** ArchUnit 1.4 reads no catch clause, so the inspection does not read one either; ArchUnit 1.5 makes it read them. */
    fun testCatchClausesAreReadOnlyForAnArchUnitThatReadsThem() {
        val service = addCatchFixture()
        val file = psiManager.findFile(service) as PsiJavaFile

        assertEquals(0, countCatchSectionReads(file))
        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(ARCHUNIT_JAR_PROPERTY)) {
            assertEquals(0, countCatchSectionReads(file))
            assertEquals(listOf("report: method call"), dependencyWarnings(service))
        }
        module.withJarLibrary(testRootDisposable, "ArchUnit", oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)) {
            assertTrue(countCatchSectionReads(file) > 0)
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
        return myFixture.checkedHighlighting().filter { violatedRuleNames(it.description) != null }
    }

    private fun ownerRulesBaseline(): VerdictBaseline = baselineOf("OwnerRules")

    private fun dependencyRuleBaseline(): VerdictBaseline = baselineOf("DependencyRules")

    /** The verdict baseline lines that the Rule Overview shows for the rules of [ruleClass]. */
    private fun overviewBaselineLines(ruleClass: String): List<String> {
        val prefix = ArchUnitLensBundle.message("overview.baseline", "", "").substringBefore(":")
        val items = project.service<ArchRuleProjectService>().discoveries()
            .filter { it.id.label.contains(ruleClass) }
            .map { RuleOverviewItem(it, "$ruleClass.java") }
        return ArchUnitLensRuleOverviewFormatter.render(items, project.service<ArchRuleProjectService>().scanMetrics())
            .lines()
            .map { it.trim() }
            .filter { it.startsWith(prefix) }
            .distinct()
    }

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

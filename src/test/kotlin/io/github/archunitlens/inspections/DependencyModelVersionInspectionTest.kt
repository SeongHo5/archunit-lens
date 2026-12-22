package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiMember
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addJarLibrary
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.archUnitManifest
import io.github.archunitlens.testing.removeCompiledLibrary
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.writeArchUnitLookalikeJar
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import java.io.File
import java.nio.file.Path

/**
 * A dependency or access rule is evaluated only for an ArchUnit release that reads the dependencies ArchUnit Lens
 * evaluates it with, 1.0.1 and later (#167): an older one is known to miss some, such as the type argument of a field or
 * a class literal in a lambda body, and the rule is listed with that reason. The class rule and the exact call rule next
 * to them are the controls.
 */
class DependencyModelVersionInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addFileToProject("com/tngtech/archunit/junit/$name", support.resolve(name).readText())
        }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testDependencyAndAccessRulesAreEvaluatedFromArchUnit101On() {
        val client = addClientFixture()

        listOf("0.14.1", "0.23.1", "1.0.0-rc1", "1.0.0").forEach { version ->
            withArchUnit(version) {
                assertEquals(version, DEPENDENCY_RULES.associateWith { olderThanTheModel(version) } + OTHER_RULES.associateWith { SupportStatus.Supported }, statuses())
                assertEquals(version, WARNINGS_OF_OTHER_RULES, warnings(client))
            }
        }
        listOf("1.0.1", "1.2.2", "1.4.1", "1.5.1", "1.4.2-SNAPSHOT").forEach { version ->
            withArchUnit(version) { assertEveryRuleIsEvaluated(version, client) }
        }
    }

    /** A version that is unknown, or newer than every release ArchUnit Lens knows, is taken to be the reference version. */
    fun testUnknownArchUnitEvaluatesDependencyAndAccessRules() {
        val client = addClientFixture()

        assertEveryRuleIsEvaluated("no ArchUnit JAR", client)
        listOf("1.6.0", "1.6.0-SNAPSHOT").forEach { version -> withArchUnit(version) { assertEveryRuleIsEvaluated(version, client) } }
        withArchUnit("1.0.0") { withArchUnit("1.4.1") { assertEveryRuleIsEvaluated("1.0.0 and 1.4.1", client) } }
        // Control: ArchUnit 1.0.0 alone is known.
        withArchUnit("1.0.0") { assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client)) }
    }

    fun testCachedRulesFollowTheArchUnitLibrary() {
        val client = addClientFixture()

        val older = module.addJarLibrary(testRootDisposable, "ArchUnit 1.0.0", archUnitLookalikeJar("1.0.0"))
        assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client))

        val known = module.addJarLibrary(testRootDisposable, "ArchUnit 1.4.1", archUnitLookalikeJar("1.4.1"))
        module.removeCompiledLibrary(older)
        assertEveryRuleIsEvaluated("1.0.0 replaced by 1.4.1", client)

        val olderAgain = module.addJarLibrary(testRootDisposable, "ArchUnit 0.23.1", archUnitLookalikeJar("0.23.1"))
        module.removeCompiledLibrary(known)
        assertEquals(olderThanTheModel("0.23.1"), statuses()["no_dependency"])
        assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client))
        module.removeCompiledLibrary(olderAgain)
    }

    /**
     * A JAR overwritten in place changes no project root, so the rule file is not parsed again: its cached entry must have
     * kept the rules that the older ArchUnit does not let ArchUnit Lens evaluate.
     */
    fun testCachedRulesFollowAnArchUnitJarOverwrittenInPlace() {
        val client = addClientFixture()
        val jar = archUnitLookalikeJar("1.0.0")

        module.withJarLibrary(testRootDisposable, "ArchUnit", jar) {
            assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client))

            overwrite(jar, "1.0.1")
            assertEveryRuleIsEvaluated("1.0.0 overwritten by 1.0.1", client)
            assertEquals(0, project.service<ArchRuleProjectService>().scanMetrics().parsedRuleCandidateFiles)

            overwrite(jar, "1.0.0")
            assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client))
        }
    }

    fun testRuleOverviewNamesTheArchUnitReleaseAndTheFirstEvaluatedOne() {
        addClientFixture()

        withArchUnit("1.0.0") {
            val service = project.service<ArchRuleProjectService>()
            val rule = service.discoveries().single { it.ruleName == "only_access" }
            val overview = ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(rule, "DependencyFormRules.java")), service.scanMetrics())

            val reason = ArchUnitLensBundle.message("overview.unsupported.dependenciesOfOlderArchUnit", "1.0.0", "1.0.1")
            assertTrue(overview, overview.contains(reason))
        }
    }

    /** Before 1.3.0 ArchUnit takes the array of a package-private class as `public`; the array of a public class always is. */
    fun testArrayTypeHasTheVisibilityOfItsElementFromArchUnit130On() {
        addFixture("ArrayVisibilityRules.java")
        val client = addFixture("PartsClient.java")
        fun clones() = warnings(client).filter { "on copy" in it }

        listOf("1.0.1", "1.2.2").forEach { version ->
            withArchUnit(version) {
                assertEquals(version, listOf("no_access_to_public on copyOfPackagePrivate", "no_access_to_public on copyOfPublic"), clones())
            }
        }
        val ofElement = listOf("no_access_to_package_private on copyOfPackagePrivate", "no_access_to_public on copyOfPublic")
        listOf("1.3.0", "1.4.1", "1.6.0").forEach { version ->
            withArchUnit(version) { assertEquals(version, ofElement, clones()) }
        }
        assertEquals("no ArchUnit JAR", ofElement, clones())
    }

    private fun assertEveryRuleIsEvaluated(
        message: String,
        client: VirtualFile,
    ) {
        assertEquals(message, (DEPENDENCY_RULES + OTHER_RULES).associateWith { SupportStatus.Supported }, statuses())
        val expected = WARNINGS_OF_OTHER_RULES +
            listOf("no_dependency", "only_dependency").flatMap { rule -> listOf("gateways", "isGateway", "run", "type").map { "$rule on $it" } } +
            listOf("no_access on run", "only_access on run")
        assertEquals(message, expected.sorted(), warnings(client))
    }

    private fun olderThanTheModel(version: String): SupportStatus = SupportStatus.Unsupported(UnsupportedReason.DependenciesOfOlderArchUnit(checkNotNull(ArchUnitVersion.parse(version))))

    private fun statuses(): Map<String, SupportStatus> = project.service<ArchRuleProjectService>().discoveries().associate { discovery ->
        assertEquals(discovery.ruleName, discovery.descriptor.supportStatus == SupportStatus.Supported, discovery.liveRule != null)
        discovery.ruleName to discovery.descriptor.supportStatus
    }

    private fun withArchUnit(
        version: String,
        action: () -> Unit,
    ) = module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitLookalikeJar(version), action)

    private fun overwrite(
        jar: File,
        version: String,
    ) {
        writeArchUnitLookalikeJar(jar, archUnitManifest(version))
        VfsUtil.markDirtyAndRefresh(false, true, true, checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(jar)))
    }

    private fun addClientFixture(): VirtualFile {
        listOf("DependencyFormRules.java", "InfraGateway.java").forEach(::addFixture)
        return addFixture("GatewayClient.java")
    }

    private fun addFixture(name: String): VirtualFile = myFixture.addJavaFileAtPackagePath(name, fixtures.resolve(name).readText()).virtualFile

    /** Each warning as `rule on field, method, or class`, sorted. */
    private fun warnings(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, info) -> "$rule on ${PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiMember::class.java)?.name}" }
            .sorted()
    }

    private companion object {
        val DEPENDENCY_RULES = listOf("no_dependency", "no_access", "only_dependency", "only_access")
        val OTHER_RULES = listOf("named_Service", "no_report")
        val WARNINGS_OF_OTHER_RULES = listOf("named_Service on GatewayClient", "no_report on run")
        val fixtures: File = Path.of("src/test/testData/versionDependent").toFile()
        val support: File = Path.of("src/test/testData/archunitOracle/support/com/tngtech/archunit/junit").toFile()
    }
}

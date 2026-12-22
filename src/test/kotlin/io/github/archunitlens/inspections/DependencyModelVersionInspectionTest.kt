package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiJavaFile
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
import io.github.archunitlens.rules.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addJarLibrary
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.archUnitManifest
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.removeCompiledLibrary
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.writeArchUnitLookalikeJar
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.RuleOverviewSelectionKey
import io.github.archunitlens.ui.ruleViolationsIn
import java.io.File
import java.nio.file.Path

/**
 * A dependency, access, or layer rule, also one with exact access conditions, is evaluated only for an ArchUnit release that
 * reads the dependencies and accesses ArchUnit Lens evaluates it with, 1.0.1 and later (#167): an older one is known to
 * read others, such as no type argument of a field or no class literal in a lambda body, and the rule is listed with that
 * reason. The class rule and the method rule next to them are the controls.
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

    /** Whichever of two older JARs the class loader takes, ArchUnit reads other dependencies; the reason names the newer one. */
    fun testTwoOlderArchUnitVersionsDoNotEvaluateDependencyAndAccessRules() {
        val client = addClientFixture()

        withArchUnit("0.23.1") {
            withArchUnit("1.0.0") {
                assertEquals(DEPENDENCY_RULES.associateWith { olderThanTheModel("1.0.0") } + OTHER_RULES.associateWith { SupportStatus.Supported }, statuses())
                assertEquals(WARNINGS_OF_OTHER_RULES, warnings(client))
                // Control: with a JAR that reads the dependencies next to them, the version is unknown.
                withArchUnit("1.4.1") { assertEveryRuleIsEvaluated("0.23.1, 1.0.0, and 1.4.1", client) }
            }
        }
    }

    /**
     * Below bytecode target 11, javac compiles an access to a private member of the enclosing class into a synthetic
     * method of that class, and ArchUnit before 1.0.0 blames the enclosing class for it, not the class whose code has it.
     */
    fun testExactAccessRulesAreEvaluatedFromArchUnit101On() {
        addFixture("ExactAccessRules.java")
        val vault = addFixture("Vault.java")
        val exactRules = listOf("no_field", "no_method", "no_constructor", "no_field_or_method")
        val classRuleWarning = "top_level on Inner"

        listOf("0.23.1", "1.0.0-rc1", "1.0.0").forEach { version ->
            withArchUnit(version) {
                assertEquals(version, exactRules.associateWith { olderThanTheModel(version) } + ("top_level" to SupportStatus.Supported), statuses())
                assertEquals(version, listOf(classRuleWarning), warnings(vault))
            }
        }
        val warned = listOf(
            "no_constructor on create",
            "no_field on readField",
            "no_field_or_method on callMethod",
            "no_field_or_method on readField",
            "no_method on callMethod",
            classRuleWarning,
        )
        listOf("1.0.1", "1.4.1").forEach { version ->
            withArchUnit(version) {
                assertEquals(version, (exactRules + "top_level").associateWith { SupportStatus.Supported }, statuses())
                assertEquals(version, warned, warnings(vault))
            }
        }
        assertEquals("no ArchUnit JAR", warned, warnings(vault))
    }

    /**
     * A constraint of a layer rule judges the dependencies that a dependency rule counts (#168). ArchUnit 1.0.0 passes the
     * class literal in the lambda body of the field `type`, which 1.0.1 reports. Every view of the rule follows the release.
     */
    fun testLayerRulesAreEvaluatedFromArchUnit101On() {
        myFixture.addArchUnitArchitecturesDeclaration()
        listOf("LayerRules.java", "InfraGateway.java").forEach(::addFixture)
        val client = addFixture("GatewayClient.java")
        val classRuleWarning = "named_Service on GatewayClient"

        listOf("0.23.1", "1.0.0-rc1", "1.0.0").forEach { version ->
            withArchUnit(version) {
                val older = olderThanTheModel(version)
                assertEquals(version, mapOf("layers" to older, "named_Service" to SupportStatus.Supported), statuses())
                assertEquals(version, listOf(classRuleWarning), warnings(client))
                assertEquals(version, RuleApplicability.NotEvaluated(older), applicability(client).getValue("layers"))
                assertEquals(version, EvaluationStatus(EvaluationStatusKind.PARTLY_METADATA_ONLY, applicableRules = 2, notEvaluatedRules = 1), EvaluationStatusResolver.statusOf(project, client))
                assertEquals(version, mapOf("layers" to null, "named_Service" to 1), violationCounts(client))
                val overview = overviewOf("layers", "LayerRules.java")
                assertTrue(overview, overview.contains(ArchUnitLensBundle.message("overview.unsupported.dependenciesOfOlderArchUnit", version, "1.0.1")))
            }
        }
        fun assertIsEvaluated(message: String) {
            assertEquals(message, mapOf("layers" to SupportStatus.Supported, "named_Service" to SupportStatus.Supported), statuses())
            assertEquals(message, listOf("gateways", "isGateway", "run", "type").map { "layers on $it" } + classRuleWarning, warnings(client))
            assertInstanceOf(applicability(client).getValue("layers"), RuleApplicability.Evaluated::class.java)
            assertEquals(message, EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 2), EvaluationStatusResolver.statusOf(project, client))
            assertEquals(message, mapOf("layers" to 4, "named_Service" to 1), violationCounts(client))
        }
        listOf("1.0.1", "1.4.1", "1.5.1").forEach { version -> withArchUnit(version) { assertIsEvaluated(version) } }
        assertIsEvaluated("no ArchUnit JAR")
    }

    /**
     * An onion rule is a layer rule, so it is evaluated for the same releases. Up to ArchUnit 1.2.2, `because(...)` loses
     * `withOptionalLayers(true)`, which changes no warning, but the Rule Overview tells that an empty layer fails the rule, and
     * so it does when the ArchUnit is unknown. For the domain services, which the rule does not define, it names the release
     * that accepts them instead of saying that ArchUnit fails the rule.
     */
    fun testOnionRulesAreEvaluatedFromArchUnit101On() {
        myFixture.addArchUnitArchitecturesDeclaration()
        listOf("OnionRules.java", "InfraGateway.java").forEach(::addFixture)
        val client = addFixture("GatewayClient.java")
        val classRuleWarning = "named_Service on GatewayClient"
        val emptyLayer = ArchUnitLensBundle.message("blindSpot.emptyLayer")
        val undefinedPart = ArchUnitLensBundle.message("blindSpot.partWithoutPackages")
        val undefinedPartBefore13 = ArchUnitLensBundle.message("blindSpot.partWithoutPackagesBefore13")

        listOf("0.23.1", "1.0.0").forEach { version ->
            withArchUnit(version) {
                val older = olderThanTheModel(version)
                assertEquals(version, mapOf("onion" to older, "named_Service" to SupportStatus.Supported), statuses())
                assertEquals(version, listOf(classRuleWarning), warnings(client))
                assertEquals(version, RuleApplicability.NotEvaluated(older), applicability(client).getValue("onion"))
            }
        }
        fun assertIsEvaluated(message: String, emptyLayerFails: Boolean) {
            assertEquals(message, mapOf("onion" to SupportStatus.Supported, "named_Service" to SupportStatus.Supported), statuses())
            assertEquals(message, listOf(classRuleWarning) + listOf("gateways", "isGateway", "run", "type").map { "onion on $it" }, warnings(client))
            val overview = overviewOf("onion", "OnionRules.java")
            assertEquals("$message\n$overview", emptyLayerFails, emptyLayer in overview)
            assertEquals("$message\n$overview", emptyLayerFails, undefinedPartBefore13 in overview)
            assertFalse("$message\n$overview", undefinedPart in overview)
        }
        listOf("1.0.1", "1.2.2").forEach { version -> withArchUnit(version) { assertIsEvaluated(version, emptyLayerFails = true) } }
        listOf("1.3.0", "1.5.1").forEach { version -> withArchUnit(version) { assertIsEvaluated(version, emptyLayerFails = false) } }
        assertIsEvaluated("no ArchUnit JAR", emptyLayerFails = true)
    }

    /** The editor banner counts a rule that the ArchUnit does not let ArchUnit Lens evaluate as not evaluated, and the search finds nothing for it. */
    fun testEditorStatusAndViolationSearchFollowTheArchUnitRelease() {
        val client = addClientFixture()
        val rules = DEPENDENCY_RULES.size + OTHER_RULES.size

        withArchUnit("1.0.0") {
            assertEquals(EvaluationStatus(EvaluationStatusKind.PARTLY_METADATA_ONLY, rules, notEvaluatedRules = DEPENDENCY_RULES.size), EvaluationStatusResolver.statusOf(project, client))
            assertEquals(DEPENDENCY_RULES.associateWith { null } + OTHER_RULES.associateWith { 1 }, violationCounts(client))
        }
        withArchUnit("1.0.1") {
            assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, rules), EvaluationStatusResolver.statusOf(project, client))
            val found = mapOf("no_dependency" to 4, "no_access" to 1, "only_dependency" to 4, "only_access" to 1, "no_report" to 1)
            assertEquals(found + OTHER_RULES.associateWith { 1 }, violationCounts(client))
        }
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

        listOf("1.0.0", "1.0.0-rc1").forEach { version ->
            withArchUnit(version) {
                val overview = overviewOf("only_access", "DependencyFormRules.java")

                val reason = ArchUnitLensBundle.message("overview.unsupported.dependenciesOfOlderArchUnit", version, "1.0.1")
                assertTrue(overview, overview.contains(reason))
            }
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
            listOf("no_access on run", "only_access on run", "no_report on run")
        assertEquals(message, expected.sorted(), warnings(client))
    }

    private fun olderThanTheModel(version: String): SupportStatus = SupportStatus.Unsupported(UnsupportedReason.DependenciesOfOlderArchUnit(checkNotNull(ArchUnitVersion.parse(version))))

    private fun statuses(): Map<String, SupportStatus> = project.service<ArchRuleProjectService>().discoveries().associate { discovery ->
        assertEquals(discovery.ruleName, discovery.descriptor.supportStatus == SupportStatus.Supported, discovery.liveRule != null)
        discovery.ruleName to discovery.descriptor.supportStatus
    }

    /** The number of violations that the search of the Rule Overview finds in [file] for each rule; `null` for one it does not search. */
    private fun violationCounts(file: VirtualFile): Map<String, Int?> = project.service<ArchRuleProjectService>().discoveries().associate { discovery ->
        val key = RuleOverviewSelectionKey(discovery.descriptor.sourcePointer.virtualFile?.url, discovery.id)
        discovery.ruleName to ruleViolationsIn(project, file, key)?.violations?.size
    }

    /** Whether each rule applies to [file], as the explanation of the file lists it. */
    private fun applicability(file: VirtualFile): Map<String, RuleApplicability> = EvaluationExplainer
        .fileApplicability(project, checkNotNull(psiManager.findFile(file)) as PsiJavaFile)
        .rules
        .associate { it.discovery.ruleName to it.applicability }

    private fun overviewOf(
        rule: String,
        sourceFileName: String,
    ): String {
        val service = project.service<ArchRuleProjectService>()
        val discovery = service.discoveries().single { it.ruleName == rule }
        return ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(discovery, sourceFileName)), service.scanMetrics())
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
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, info) -> "$rule on ${PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiMember::class.java)?.name}" }
            .sorted()
    }

    private companion object {
        val DEPENDENCY_RULES = listOf("no_dependency", "no_access", "only_dependency", "only_access", "no_report")
        val OTHER_RULES = listOf("named_Service", "static_run")
        val WARNINGS_OF_OTHER_RULES = listOf("named_Service on GatewayClient", "static_run on run")
        val fixtures: File = Path.of("src/test/testData/versionDependent").toFile()
        val support: File = Path.of("src/test/testData/archunitOracle/support/com/tngtech/archunit/junit").toFile()
    }
}

package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMember
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitPredefinedRuleDeclarations
import io.github.archunitlens.testing.addJarLibrary
import io.github.archunitlens.testing.archUnitManifest
import io.github.archunitlens.testing.removeCompiledLibrary
import io.github.archunitlens.testing.withJarLibrary
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/**
 * `GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION` (#169) warns on a field annotated with one of the injection
 * annotations of ArchUnit's definition, never on constructor or setter injection, and only for an ArchUnit release whose
 * definition ArchUnit Lens knows.
 */
class PredefinedRuleInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addFileToProject("com/tngtech/archunit/junit/$name", Path.of(SUPPORT, name).toFile().readText())
        }
        listOf("Autowired.java", "Inject.java", "Resource.java").forEach(::addFixture)
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testFieldInjectionWarnsOnInjectedFieldsAndNotOnConstructorInjection() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        addFixture("PredefinedRules.java")
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java"))
        val targets = addFixture("InjectionTargets.java")

        // The injected fields are the positive control for the plain field, the constructor, and the setter.
        assertEquals(
            listOf(
                "no_field_injection on clock",
                "no_field_injection on dataSource",
                "no_field_injection on repository",
                "no_field_injection_static_import on clock",
                "no_field_injection_static_import on dataSource",
                "no_field_injection_static_import on repository",
            ),
            warnings(targets),
        )
    }

    fun testFieldInjectionIsEvaluatedForArchUnitReleasesWithTheKnownDefinition() {
        addFixture("PredefinedRules.java")
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java"))
        val targets = addFixture("InjectionTargets.java")
        val service = project.service<ArchRuleProjectService>()

        listOf("1.3.0", "1.5.1").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitJarWithPredefinedRules(version)) {
                assertEquals(version, SupportStatus.Supported, service.statusOf("no_field_injection"))
                assertEquals(version, listOf("no_field_injection on clock", "no_field_injection on dataSource", "no_field_injection on repository"), warnings(targets).filter { it.startsWith("no_field_injection on") })
            }
        }
        // ArchUnit 1.2.2 lists no jakarta annotation, and 1.6.0 is newer than every release ArchUnit Lens knows.
        listOf("1.2.2", "1.6.0").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitJarWithPredefinedRules(version)) {
                assertEquals(
                    version,
                    SupportStatus.Unsupported(UnsupportedReason.PredefinedRule(FIELD_INJECTION, ArchUnitVersion.parse(version))),
                    service.statusOf("no_field_injection"),
                )
                assertEquals(version, emptyList<String>(), warnings(targets))
            }
        }
    }

    /**
     * The cached discovery of a rule file depends on the library the constant resolves into: attaching ArchUnit makes
     * the unresolved reference a live rule, swapping it for a release outside the table takes the rule back, and swapping
     * back makes it live again. With ArchUnit attached every name of the rule file resolves, so only the root change
     * tells the cache that the constant now resolves into another JAR. Each swap attaches the next release before it
     * detaches the previous one, so no collection sees the reference unresolved in between.
     */
    fun testCachedRuleFileFollowsTheArchUnitLibraryOfTheConstant() {
        addFixture("FieldInjectionRules.java")
        val notes = myFixture.addFileToProject("notes.txt", "notes")
        val service = project.service<ArchRuleProjectService>()
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER)),
            service.statusOf("no_field_injection"),
        )

        val known = module.addJarLibrary(testRootDisposable, "ArchUnit 1.5.1", archUnitJarWithPredefinedRules("1.5.1"))
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(SupportStatus.Supported, service.statusOf("no_field_injection"))
        // Control: the entry is reused while nothing it depends on changes.
        notes.editText { "$it, more notes" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        val older = module.addJarLibrary(testRootDisposable, "ArchUnit 1.2.2", archUnitJarWithPredefinedRules("1.2.2"))
        module.removeCompiledLibrary(known)
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.PredefinedRule(FIELD_INJECTION, ArchUnitVersion(1, 2, 2))),
            service.statusOf("no_field_injection"),
        )

        val knownAgain = module.addJarLibrary(testRootDisposable, "ArchUnit 1.5.1 again", archUnitJarWithPredefinedRules("1.5.1"))
        module.removeCompiledLibrary(older)
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(SupportStatus.Supported, service.statusOf("no_field_injection"))
        module.removeCompiledLibrary(knownAgain)
    }

    /**
     * A class of the rule file's package shadows a class of an on-demand import, so it changes what the reference
     * resolves to; the cached entry follows it appearing and disappearing. A single-type import cannot be shadowed this
     * way (JLS 6.4.1), and a qualified name is not looked up in the package.
     */
    fun testCachedRuleFileFollowsAPackageClassThatShadowsAnOnDemandImport() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        addFixture("OnDemandImportRules.java")
        val service = project.service<ArchRuleProjectService>()
        assertEquals(SupportStatus.Supported, service.statusOf("on_demand_field_injection"))

        val shadow = myFixture.addFileToProject("com/example/rules/GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java").replace("package com.example.shared;", "package com.example.rules;"))
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER)),
            service.statusOf("on_demand_field_injection"),
        )

        WriteCommandAction.runWriteCommandAction(project) { shadow.delete() }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(SupportStatus.Supported, service.statusOf("on_demand_field_injection"))
    }

    private fun ArchRuleProjectService.statusOf(ruleName: String): SupportStatus = discoveries().single { it.ruleName == ruleName }.descriptor.supportStatus

    /** Runs discovery and asserts that it collected again instead of returning the previous snapshot. */
    private fun ArchRuleProjectService.recollect(): ArchRuleScanMetrics {
        val previous = scanMetrics()
        discoveries()
        return scanMetrics().also { assertNotSame("Expected a new discovery collection", previous, it) }
    }

    private fun PsiFile.editText(transform: (String) -> String) {
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(this) ?: error("Expected document for $name")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            documentManager.commitDocument(document)
        }
    }

    /**
     * A JAR that ArchUnit Lens takes for ArchUnit [version], with a compiled `GeneralCodingRules` that declares the
     * constants of the rule fixture, so that they resolve into this JAR.
     */
    private fun archUnitJarWithPredefinedRules(version: String): File {
        val jar = FileUtil.createTempDirectory("archunitlens-predefined", null, true).resolve("archunit-$version.jar")
        JarOutputStream(Files.newOutputStream(jar.toPath())).use { output ->
            output.putNextEntry(JarEntry(JarFile.MANIFEST_NAME))
            output.write(archUnitManifest(version).toByteArray(Charsets.UTF_8))
            output.closeEntry()
            output.writeClass("com/tngtech/archunit/core/importer/ClassFileImporter") {}
            listOf(
                "com/tngtech/archunit/library/GeneralCodingRules" to listOf("NO_CLASSES_SHOULD_USE_FIELD_INJECTION", "NO_CLASSES_SHOULD_USE_JODATIME"),
                "com/tngtech/archunit/library/DependencyRules" to listOf("NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES"),
            ).forEach { (className, constants) ->
                output.writeClass(className) { writer ->
                    constants.forEach { name ->
                        writer.visitField(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, name, "Lcom/tngtech/archunit/lang/ArchRule;", null, null).visitEnd()
                    }
                }
            }
        }
        return jar
    }

    private fun JarOutputStream.writeClass(
        className: String,
        members: (ClassWriter) -> Unit,
    ) {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, className, null, "java/lang/Object", null)
        members(writer)
        writer.visitEnd()
        putNextEntry(JarEntry("$className.class"))
        write(writer.toByteArray())
        closeEntry()
    }

    private fun addFixture(name: String): VirtualFile = myFixture.addJavaFileAtPackagePath(name, fixtureText(name)).virtualFile

    private fun fixtureText(name: String): String = Path.of("src/test/testData/predefinedRules", name).toFile().readText()

    /** Each warning as `rule on field, method, or class`, sorted. */
    private fun warnings(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, info) -> "$rule on ${PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiMember::class.java)?.name}" }
            .sorted()
    }

    private companion object {
        const val FIELD_INJECTION = "com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION"
        const val SUPPORT = "src/test/testData/archunitOracle/support/com/tngtech/archunit/junit"
    }
}

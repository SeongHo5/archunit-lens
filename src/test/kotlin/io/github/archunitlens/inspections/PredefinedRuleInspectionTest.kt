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
import io.github.archunitlens.testing.archUnitLookalikeJar
import io.github.archunitlens.testing.archUnitManifest
import io.github.archunitlens.testing.checkedHighlighting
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
 * A predefined rule of ArchUnit that ArchUnit Lens evaluates (#169, #167) warns as the rule its definition stands for:
 * `GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION` on a field annotated with one of the injection annotations
 * of the definition, never on constructor or setter injection, and the rules on Joda-Time and on the legacy date and time
 * classes on each dependency. It does so only for an ArchUnit release whose definition ArchUnit Lens knows.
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

    /** The fields without a warning are the controls: a subpackage of Joda-Time, a subclass of a named class, and `java.time`. */
    fun testDateRulesWarnOnEachDependencyAndNameTheClassThatForbidsIt() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        addFixture("PredefinedRules.java")
        listOf("DateTime.java", "DateTimeFormatter.java").forEach(::addFixture)
        val targets = addFixture("DateTargets.java")

        assertEquals(
            listOf("no_jodatime on jodaTime", "no_old_date_and_time on sqlDates", "no_old_date_and_time on utilDate"),
            warnings(targets),
        )
        assertEquals(
            listOf(
                "Dependency on 'java.sql.Date' (field type), which is one of the forbidden classes 'haveFullyQualifiedName(java.sql.Date)'",
                "Dependency on 'java.util.Date' (field type), which is one of the forbidden classes 'haveFullyQualifiedName(java.util.Date)'",
                "Dependency on 'org.joda.time.DateTime' (field type), whose package matches 'org.joda.time'",
            ),
            myFixture.checkedHighlighting().archUnitLensWarningsByRule().map { (_, info) -> info.description.lines()[1] }.sorted(),
        )
    }

    /** The modifiers of a constant change what the warning says, never where it is. */
    fun testRuleModifiersOnAPredefinedRuleKeepItsWarnings() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java"))
        addFixture("ModifiedPredefinedRules.java")
        listOf("DateTime.java", "DateTimeFormatter.java").forEach(::addFixture)
        val targets = addFixture("DateTargets.java")

        assertEquals(
            listOf("another_description on sqlDates", "another_description on utilDate", "another_reason on jodaTime", "every_modifier on sqlDates", "every_modifier on utilDate"),
            warnings(targets),
        )
        val descriptions = myFixture.checkedHighlighting().archUnitLensWarningsByRule().map { it.second.description }
        assertTrue(descriptions.toString(), descriptions.any { "modern Java projects use the [java.time] API instead, because the platform has a better API" in it })
        assertTrue(descriptions.toString(), descriptions.any { "java.time replaces them" in it })
        assertFalse(descriptions.toString(), descriptions.any { "dropped" in it })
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
        listOf("1.2.2", "1.6.0", "1.6.0-SNAPSHOT").forEach { version ->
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
     * ArchUnit 0.14.1 reads neither the type argument of a field nor an `instanceof` check, and only from 1.0.1 on does it
     * read every dependency that ArchUnit Lens evaluates the rule with, although the definition is that of 0.10.0.
     */
    fun testJodaTimeIsEvaluatedFromTheArchUnitReleaseThatReadsTheSameDependencies() {
        addFixture("PredefinedRules.java")
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java"))
        addFixture("DateTime.java")
        val references = addFixture("JodaTimeTypeReferences.java")
        val service = project.service<ArchRuleProjectService>()

        listOf("0.14.1", "1.0.0-rc1", "1.0.0").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitJarWithPredefinedRules(version)) {
                assertEquals(version, SupportStatus.Unsupported(UnsupportedReason.PredefinedRule(JODATIME, ArchUnitVersion.parse(version))), service.statusOf("no_jodatime"))
                assertEquals(version, emptyList<String>(), warnings(references))
            }
        }
        listOf("1.0.1", "1.4.1", "1.5.1").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitJarWithPredefinedRules(version)) {
                assertEquals(version, SupportStatus.Supported, service.statusOf("no_jodatime"))
                assertEquals(version, listOf("no_jodatime on isTime", "no_jodatime on times"), warnings(references))
            }
        }
    }

    /**
     * The definition of a constant and the dependencies that ArchUnit reads for it can come from different releases: here
     * the constants resolve into declarations of an unknown version, taken as 1.4.1, and the test class runs with an older
     * JAR. The rules on dependencies are then not evaluated; the member rule on field injection reads none and stays live.
     */
    fun testArchUnitThatRunsAKnownDefinitionDecidesWhetherItsDependenciesAreEvaluated() {
        myFixture.addArchUnitPredefinedRuleDeclarations()
        addFixture("PredefinedRules.java")
        addFixture("DateTime.java")
        val references = addFixture("JodaTimeTypeReferences.java")
        val service = project.service<ArchRuleProjectService>()
        val rules = listOf("no_jodatime", "no_old_date_and_time", "no_field_injection")

        listOf("0.23.1", "1.0.0-rc1", "1.0.0").forEach { version ->
            module.withJarLibrary(testRootDisposable, "ArchUnit $version", archUnitLookalikeJar(version)) {
                val older = SupportStatus.Unsupported(UnsupportedReason.DependenciesOfOlderArchUnit(checkNotNull(ArchUnitVersion.parse(version))))
                assertEquals(version, listOf(older, older, SupportStatus.Supported), rules.map { service.statusOf(it) })
                assertEquals(version, emptyList<String>(), warnings(references))
            }
        }
        module.withJarLibrary(testRootDisposable, "ArchUnit 1.0.1", archUnitLookalikeJar("1.0.1")) {
            assertEquals(List(3) { SupportStatus.Supported }, rules.map { service.statusOf(it) })
            assertEquals(listOf("no_jodatime on isTime", "no_jodatime on times"), warnings(references))
        }
    }

    /**
     * The constant resolves into ArchUnit 1.4.1, and an older JAR is on the same classpath, as when a module of shared
     * rules and the module that runs them declare different releases. Which of them runs the rule is unknown, so it is
     * evaluated as for 1.4.1. The older JAR alone is the control.
     */
    fun testJodaTimeOfAKnownReleaseIsEvaluatedNextToAnOlderArchUnit() {
        addFixture("PredefinedRules.java")
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", fixtureText("ProjectGeneralCodingRules.java"))
        addFixture("DateTime.java")
        val references = addFixture("JodaTimeTypeReferences.java")
        val service = project.service<ArchRuleProjectService>()

        module.withJarLibrary(testRootDisposable, "ArchUnit 1.4.1", archUnitJarWithPredefinedRules("1.4.1")) {
            module.withJarLibrary(testRootDisposable, "ArchUnit 1.0.0", archUnitLookalikeJar("1.0.0")) {
                assertEquals(SupportStatus.Supported, service.statusOf("no_jodatime"))
                assertEquals(listOf("no_jodatime on isTime", "no_jodatime on times"), warnings(references))
            }
        }
        module.withJarLibrary(testRootDisposable, "ArchUnit 1.0.0", archUnitJarWithPredefinedRules("1.0.0")) {
            assertEquals(SupportStatus.Unsupported(UnsupportedReason.PredefinedRule(JODATIME, ArchUnitVersion(1, 0, 0))), service.statusOf("no_jodatime"))
            assertEquals(emptyList<String>(), warnings(references))
        }
    }

    /**
     * The cached discovery of a rule file depends on the library the constant resolves into: attaching ArchUnit makes
     * the unresolved reference a live rule, swapping it for a release outside the table takes the rule back, and swapping
     * back makes it live again. With ArchUnit attached every name of the rule file resolves, so only the root change
     * tells the cache that the constant now resolves into another JAR. Each swap attaches the next release before it
     * detaches the previous one, so no collection sees the reference unresolved in between.
     */
    fun testCachedRuleFileFollowsTheArchUnitLibraryOfTheConstant() = assertFollowsTheArchUnitLibrary(
        "FieldInjectionRules.java",
        unresolved = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER),
    )

    /** The same for a constant with a rule modifier, which without ArchUnit is a chain that begins with an unknown call. */
    fun testCachedRuleFileFollowsTheArchUnitLibraryOfAModifiedConstant() = assertFollowsTheArchUnitLibrary(
        "ModifiedFieldInjectionRules.java",
        unresolved = UnsupportedReason.UnsupportedEntryPoint("because"),
    )

    private fun assertFollowsTheArchUnitLibrary(
        fixture: String,
        unresolved: UnsupportedReason,
    ) {
        addFixture(fixture)
        val notes = myFixture.addFileToProject("notes.txt", "notes")
        val service = project.service<ArchRuleProjectService>()
        assertEquals(SupportStatus.Unsupported(unresolved), service.statusOf("no_field_injection"))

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
                "com/tngtech/archunit/library/GeneralCodingRules" to
                    listOf("NO_CLASSES_SHOULD_USE_FIELD_INJECTION", "NO_CLASSES_SHOULD_USE_JODATIME", "OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED"),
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
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, info) -> "$rule on ${PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiMember::class.java)?.name}" }
            .sorted()
    }

    private companion object {
        const val FIELD_INJECTION = "com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION"
        const val JODATIME = "com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME"
        const val SUPPORT = "src/test/testData/archunitOracle/support/com/tngtech/archunit/junit"
    }
}

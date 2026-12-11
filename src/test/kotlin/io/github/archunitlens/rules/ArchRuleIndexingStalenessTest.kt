package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElementFinder
import com.intellij.psi.PsiFile
import com.intellij.psi.impl.light.LightPsiClassBuilder
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.indexing.UnindexedFilesScanner
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * Whether a cached rule file reflects resolution results that change without an edit to any Java file (#199).
 *
 * Question 1: a class added with a library root resolves only once its files are indexed. Every test collects
 * in smart mode after the root change but before the library is indexed, lets the scanner index it, and
 * collects again through [ArchRuleProjectService.discoverySnapshot], the call the Rule Overview refresh makes.
 *
 * Question 2: a declaration in another PSI language, simulated with a [PsiElementFinder] that serves light
 * classes declared in a plain-text file, the way Kotlin light classes are served to Java resolution.
 */
class ArchRuleIndexingStalenessTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("ArchTest.java"))
    }

    fun testClassLiteralTargetIndexedAfterRootChangeRevivesRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/rules/LibraryTargetRules.java", testData("LibraryTargetRules.java"))
        val service = project.service<ArchRuleProjectService>()

        addLibraryIndexedAfter(mapOf(LIBRARY_TARGET to classFile(LIBRARY_TARGET))) {
            assertNull(service.discoverySnapshot().discoveries.single().liveRule)
        }

        val metrics = service.recollect()
        assertEquals(1, metrics.parsedRuleCandidateFiles)
        val rule = service.discoveries().single().liveRule as ClassConventionRule
        assertEquals("com.example.lib.LibraryTarget", (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName)
    }

    fun testEntryPointOwnerIndexedAfterRootChangeRevivesRule() {
        listOf("lang/ArchRule.java", "lang/syntax/elements/GivenClasses.java").forEach { relativePath ->
            myFixture.addFileToProject("com/tngtech/archunit/$relativePath", entryPointData(relativePath))
        }
        myFixture.addFileToProject("com/example/rules/LibraryEntryPointRules.java", testData("LibraryEntryPointRules.java"))
        val service = project.service<ArchRuleProjectService>()

        addLibraryIndexedAfter(mapOf(ARCH_RULE_DEFINITION to classFile(ARCH_RULE_DEFINITION, ::addClassesEntryPoint))) {
            assertNull(service.discoverySnapshot().discoveries.single().liveRule)
        }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("Service", (service.discoveries().single().liveRule as ClassNameSuffixRule).requiredSuffix)
    }

    fun testPackagesOfAnchorIndexedAfterRootChangeResolvesAnalyzeScope() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("AnalyzeClasses.java"))
        myFixture.addFileToProject("com/example/rules/LibraryPackagesOfRules.java", testData("LibraryPackagesOfRules.java"))
        val service = project.service<ArchRuleProjectService>()

        addLibraryIndexedAfter(mapOf(LIBRARY_ANCHOR to classFile(LIBRARY_ANCHOR))) {
            assertEquals(AnalyzeScope.Unknown, service.discoverySnapshot().discoveries.single().descriptor.scope)
        }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(1, service.rulesForPackage("com.example.lib").size)
        assertTrue(service.rulesForPackage("com.example.other").isEmpty())
    }

    fun testForeignLanguageDeclarationRenameReparsesJavaRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations(FOREIGN_MARKER)
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>()
        val rule = service.discoveries().single().liveRule as ClassConventionRule
        assertEquals(FOREIGN_MARKER, (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName)

        declarations.edit { it.replace(FOREIGN_MARKER, "com.example.foreign.RenamedMarker") }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testForeignLanguageDeclarationInNewFileRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)

        myFixture.addFileToProject("foreign/more-declarations.txt", FOREIGN_MARKER)

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    /**
     * Disabled until #257: a name that did not resolve is revalidated after a Java PSI change or a VFS file
     * creation, deletion, move, or rename, so a declaration that appears through an edit of an existing file in
     * another language leaves the rule metadata-only. Restore the `test` prefix with the fix.
     *
     * #257: `@Ignore` and `Assume` do not apply here, because the JUnit 3-style `BasePlatformTestCase` runs
     * only `test*` methods and the Gradle JUnit 4 runner reports `Assume` as a failure.
     */
    fun disabledTestForeignLanguageDeclarationAddedToExistingFileRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)

        declarations.edit { "$it\n$FOREIGN_MARKER" }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    /**
     * Adds a library whose classes stay unindexed while [whileUnindexed] collects in smart mode, then lets a
     * scanning pass index them. The scanner's test mode stands in for the window between a root change and
     * the end of the indexing it starts; no Java file or project root changes after [whileUnindexed].
     */
    private fun addLibraryIndexedAfter(
        classes: Map<String, ByteArray>,
        whileUnindexed: () -> Unit,
    ) {
        val directory = FileUtil.createTempDirectory("archunitlens-indexing-staleness", null, true).toPath()
        writeJar(directory.resolve(LIBRARY_JAR), classes)
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        val previousMode = UnindexedFilesScanner.ourTestMode
        UnindexedFilesScanner.ourTestMode = UnindexedFilesScanner.TestMode.PUSHING
        try {
            PsiTestUtil.addLibrary(testRootDisposable, module, "indexing-staleness", directory.toString(), LIBRARY_JAR)
            IndexingTestUtil.waitUntilIndexesAreReady(project)
        } finally {
            UnindexedFilesScanner.ourTestMode = previousMode
        }
        val firstClass = classes.keys.first().replace('/', '.')
        assertNull("$firstClass must not resolve before it is indexed", findClass(firstClass))
        assertFalse(DumbService.isDumb(project))
        whileUnindexed()

        UnindexedFilesScanner(project, "index the library added by ${javaClass.simpleName}").queue()
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        assertNotNull("$firstClass must resolve after indexing", findClass(firstClass))
    }

    private fun findClass(qualifiedName: String): PsiClass? = JavaPsiFacade.getInstance(project).findClass(qualifiedName, GlobalSearchScope.allScope(project))

    private fun addForeignDeclarations(vararg qualifiedNames: String): PsiFile {
        val declarations = myFixture.addFileToProject("foreign/declarations.txt", qualifiedNames.joinToString("\n"))
        val finder = PlainTextDeclarationFinder(declarations.containingDirectory)
        PsiElementFinder.EP.getPoint(project).registerExtension(finder, testRootDisposable)
        return declarations
    }

    private fun PsiFile.edit(transform: (String) -> String) {
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(this) ?: error("Expected document for $name")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            documentManager.commitDocument(document)
        }
    }

    /** Runs discovery and asserts that it collected again instead of returning the previous snapshot. */
    private fun ArchRuleProjectService.recollect(): ArchRuleScanMetrics {
        val previous = scanMetrics()
        return discoverySnapshot().scanMetrics.also { assertNotSame("Expected a new discovery collection", previous, it) }
    }

    private fun testData(fileName: String): String = Path.of("src/test/testData/indexingStaleness", fileName).toFile().readText()

    private fun entryPointData(relativePath: String): String = Path.of("src/test/testData/archunitEntryPoints", relativePath).toFile().readText()

    /**
     * Serves a light class for every qualified name listed in a `.txt` file of [declarations]. Like a Kotlin
     * light class, the class is declared outside Java sources and class files, so its changes do not move the
     * Java PSI count.
     */
    private class PlainTextDeclarationFinder(declarations: PsiDirectory) : PsiElementFinder() {
        private val directory = declarations.virtualFile
        private val psiManager = declarations.manager

        override fun findClass(
            qualifiedName: String,
            scope: GlobalSearchScope,
        ): PsiClass? = findClasses(qualifiedName, scope).firstOrNull()

        override fun findClasses(
            qualifiedName: String,
            scope: GlobalSearchScope,
        ): Array<PsiClass> {
            if (!directory.isValid) return PsiClass.EMPTY_ARRAY
            return directory.children
                .filter { it.extension == "txt" }
                .mapNotNull(psiManager::findFile)
                .filter { file -> file.text.lineSequence().any { it.trim() == qualifiedName } }
                .map { ForeignLightClass(it, qualifiedName) }
                .toTypedArray()
        }
    }

    private class ForeignLightClass(
        private val declaringFile: PsiFile,
        private val fqName: String,
    ) : LightPsiClassBuilder(declaringFile, fqName.substringAfterLast('.')) {
        override fun getQualifiedName(): String = fqName

        override fun getContainingFile(): PsiFile = declaringFile
    }

    private companion object {
        const val LIBRARY_JAR = "indexing-staleness.jar"
        const val LIBRARY_TARGET = "com/example/lib/LibraryTarget"
        const val LIBRARY_ANCHOR = "com/example/lib/LibraryAnchor"
        const val ARCH_RULE_DEFINITION = "com/tngtech/archunit/lang/syntax/ArchRuleDefinition"
        const val FOREIGN_MARKER = "com.example.foreign.ForeignMarker"

        fun classFile(
            internalName: String,
            members: (ClassWriter) -> Unit = {},
        ): ByteArray {
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null)
            members(writer)
            writer.visitEnd()
            return writer.toByteArray()
        }

        fun addClassesEntryPoint(writer: ClassWriter) {
            val method = writer.visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "classes",
                "()Lcom/tngtech/archunit/lang/syntax/elements/GivenClasses;",
                null,
                null,
            )
            method.visitCode()
            method.visitInsn(Opcodes.ACONST_NULL)
            method.visitInsn(Opcodes.ARETURN)
            method.visitMaxs(0, 0)
            method.visitEnd()
        }

        fun writeJar(
            jar: Path,
            classes: Map<String, ByteArray>,
        ) {
            JarOutputStream(Files.newOutputStream(jar)).use { output ->
                classes.forEach { (internalName, bytes) ->
                    output.putNextEntry(JarEntry("$internalName.class"))
                    output.write(bytes)
                    output.closeEntry()
                }
            }
        }
    }
}

package io.github.archunitlens.inspections

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.io.File
import java.nio.file.Path
import java.util.Locale

/**
 * Pins what the ArchUnit oracle cannot see for the rule families that exact handlers make live: where each
 * warning is anchored, its full description, its quick fixes, and how many warnings an element gets.
 *
 * Every scenario under `archunitOracle/scenarios/exactHandler` is compared with a golden file in
 * `inspectionGolden/exactHandler`. Rewrite the goldens with `-Darchunitlens.updateGolden=true` or, because
 * Gradle does not forward system properties to the test JVM, the environment variable
 * `ARCHUNITLENS_UPDATE_GOLDEN=true ./gradlew test --rerun --no-build-cache --tests *ExactHandlerFamilyGolden*`, then review the diff.
 */
class ExactHandlerFamilyGoldenTest : BasePlatformTestCase() {
    private var defaultLocale: Locale? = null

    override fun getProjectDescriptor(): LightProjectDescriptor = goldenProjectDescriptor

    override fun setUp() {
        defaultLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        javaSources(corpus.resolve("support")).forEach(::addToFixture)
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    override fun tearDown() {
        try {
            super.tearDown()
        } finally {
            defaultLocale?.let(Locale::setDefault)
        }
    }

    fun testWarningsOfEveryExactHandlerScenarioMatchTheirGoldenFiles() {
        assertEquals(
            "The golden files are rendered with the English bundle",
            "ArchUnit rule violation: x",
            ArchUnitLensBundle.message("inspection.problem.message", "x"),
        )
        val scenarios = scenarioDirectories()
        assertFalse("No exact handler scenario found in $scenariosRoot", scenarios.isEmpty())

        val update = updateRequested()
        val failures = mutableListOf<String>()
        scenarios.forEach { scenario ->
            val actual = render(scenario)
            val golden = goldenRoot.resolve("${scenario.name}.txt")
            if (update) {
                golden.parentFile.mkdirs()
                golden.writeText(actual)
            } else if (!golden.isFile) {
                failures += "Scenario ${scenario.name}: golden file $golden is missing. Actual warnings:\n$actual"
            } else {
                val expected = golden.readText().replace("\r\n", "\n")
                if (expected != actual) failures += "Scenario ${scenario.name}:\n${diff(expected, actual)}"
            }
        }
        val orphans = goldenRoot.listFiles { file -> file.extension == "txt" }.orEmpty()
            .map { it.nameWithoutExtension }
            .filter { name -> scenarios.none { it.name == name } }
        if (update) {
            orphans.forEach { goldenRoot.resolve("$it.txt").delete() }
            fail("Golden files rewritten in $goldenRoot; review the diff and rerun without ARCHUNITLENS_UPDATE_GOLDEN")
        }
        orphans.forEach { failures += "Golden file $it.txt belongs to no scenario under $scenariosRoot" }
        if (failures.isNotEmpty()) {
            fail(
                "Exact handler warnings differ from the golden files in $goldenRoot. " +
                    "Regenerate them with ARCHUNITLENS_UPDATE_GOLDEN=true ./gradlew test --rerun --no-build-cache " +
                    "--tests '*ExactHandlerFamilyGolden*' when the change is intended.\n\n" +
                    failures.joinToString("\n\n"),
            )
        }
    }

    /**
     * Renders one line per warning, sorted by file and offset:
     * `file:line | anchor text | description | quick fixes`.
     */
    private fun render(scenario: File): String {
        val added = mutableListOf<VirtualFile>()
        try {
            val sources = javaSources(scenario)
            val (ruleSources, targetSources) = sources.partition { it.name == RULES_FILE_NAME }
            ruleSources.forEach { added += addToFixture(it) }
            val targets = targetSources.map { addToFixture(it).also(added::add) }
            val problemPrefix = ArchUnitLensBundle.message("inspection.problem.message", "")
            return targets.sortedBy { it.name }.flatMap { target ->
                myFixture.configureFromExistingVirtualFile(target)
                val text = myFixture.file.text
                val document = myFixture.editor.document
                myFixture.doHighlighting()
                    .filter { it.description.orEmpty().startsWith(problemPrefix) }
                    .sortedWith(compareBy({ it.startOffset }, { it.endOffset }, { it.description }))
                    .map { info ->
                        val fixes = mutableListOf<String>()
                        info.findRegisteredQuickFix { descriptor, _ ->
                            fixes += descriptor.action.text
                            null
                        }
                        listOf(
                            "${target.name}:${document.getLineNumber(info.startOffset) + 1}",
                            text.substring(info.startOffset, info.endOffset).escaped(),
                            info.description.orEmpty().escaped(),
                            fixes.sorted().joinToString("; ").ifEmpty { "-" },
                        ).joinToString(" | ")
                    }
            }.joinToString(separator = "") { "$it\n" }
        } finally {
            runWriteAction { added.forEach { it.delete(this) } }
        }
    }

    private fun String.escaped(): String = replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n")

    private fun diff(expected: String, actual: String): String {
        val expectedLines = expected.lines().filter { it.isNotEmpty() }
        val actualLines = actual.lines().filter { it.isNotEmpty() }
        val removed = expectedLines.toMutableList().also { remaining -> actualLines.forEach(remaining::remove) }
        val added = actualLines.toMutableList().also { remaining -> expectedLines.forEach(remaining::remove) }
        return buildString {
            removed.forEach { appendLine("  golden only: $it") }
            added.forEach { appendLine("  actual only: $it") }
            if (removed.isEmpty() && added.isEmpty()) appendLine("  same lines in a different order")
        }.trimEnd()
    }

    private fun scenarioDirectories(): List<File> = scenariosRoot.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }

    private fun updateRequested(): Boolean = System.getProperty(UPDATE_PROPERTY) == "true" || System.getenv(UPDATE_VARIABLE) == "true"

    /** Adds [source] to the fixture at the path its package declaration implies, as javac sees it. */
    private fun addToFixture(source: File): VirtualFile {
        val text = source.readText()
        val packageName = (PsiFileFactory.getInstance(project).createFileFromText(source.name, JavaFileType.INSTANCE, text) as PsiJavaFile)
            .packageName
        val directory = if (packageName.isEmpty()) "" else packageName.replace('.', '/') + "/"
        return myFixture.addFileToProject(directory + source.name, text).virtualFile
    }

    private fun javaSources(directory: File): List<File> = directory.walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .sortedBy { it.path }
        .toList()
}

private const val UPDATE_PROPERTY = "archunitlens.updateGolden"
private const val UPDATE_VARIABLE = "ARCHUNITLENS_UPDATE_GOLDEN"
private const val RULES_FILE_NAME = "ArchitectureRules.java"

private val corpus: File = Path.of("src/test/testData/archunitOracle").toFile()
private val scenariosRoot: File = corpus.resolve("scenarios/exactHandler")
private val goldenRoot: File = Path.of("src/test/testData/inspectionGolden/exactHandler").toFile()

private val goldenProjectDescriptor = object : LightProjectDescriptor() {
    override fun getSdk(): Sdk = JavaSdk.getInstance().createJdk("Golden test JDK", System.getProperty("java.home"), false)
}

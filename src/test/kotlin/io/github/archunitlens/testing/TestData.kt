package io.github.archunitlens.testing

import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.walk

private val TEST_DATA_ROOT: Path = Path.of("src/test/testData")

/** The text of the fixture file at [path] below `src/test/testData`. */
fun testData(path: String): String = TEST_DATA_ROOT.resolve(path).toFile().readText()

/**
 * Adds every Java file below [directory] of `src/test/testData` at its relative path below [sourceRoot], so that the
 * directory layout of a stub set gives the packages of its types.
 */
fun CodeInsightTestFixture.addTestDataSources(directory: String, sourceRoot: String = "src/test/java") {
    val root = TEST_DATA_ROOT.resolve(directory)
    val sources = root.walk().filter { it.extension == "java" }.map { root.relativize(it).invariantSeparatorsPathString }.sorted().toList()
    check(sources.isNotEmpty()) { "$directory has no Java files" }
    sources.forEach { addFileToProject("$sourceRoot/$it", testData("$directory/$it")) }
}

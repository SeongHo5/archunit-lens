package io.github.archunitlens

import junit.framework.TestCase
import java.nio.file.Files
import java.nio.file.Path

/** Fails when two fixture paths differ only in case, because they merge on case-insensitive checkouts. */
class TestDataCaseCollisionTest : TestCase() {
    fun testNoFixturePathsDifferOnlyInCase() {
        val root = Path.of("src/test/testData")
        val paths =
            Files.walk(root).use { stream ->
                stream.map { root.relativize(it).toString() }.filter { it.isNotEmpty() }.toList()
            }

        assertTrue("fixture directory must contain files", paths.isNotEmpty())
        val collisions = paths.groupBy { it.lowercase() }.filterValues { it.size > 1 }.values
        assertTrue("Case-colliding fixture paths: $collisions", collisions.isEmpty())
    }
}

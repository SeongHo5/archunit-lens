package io.github.archunitlens.rules

import io.github.archunitlens.rules.VersionBehaviorTable.ArchUnitBehavior.ARRAY_HAS_ELEMENT_VISIBILITY
import io.github.archunitlens.rules.VersionBehaviorTable.ArchUnitBehavior.CATCH_CLAUSE_DEPENDENCY
import io.github.archunitlens.rules.VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED
import io.github.archunitlens.rules.VersionBehaviorTable.ArchUnitBehavior.ONION_COPY_KEEPS_OPTIONAL_LAYERS
import io.github.archunitlens.rules.VersionBehaviorTable.ArchUnitBehavior.TEST_LOCATION_PATTERNS_BY_SOURCE_SET
import io.github.archunitlens.rules.VersionBehaviorTable.JavacBehavior.INTERFACE_OWNS_OBJECT_METHOD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionBehaviorTableTest {
    @Test
    fun interfaceOwnsObjectMethodFromJavac18OnWithinTheKnownVersions() {
        val present = listOf(8, 11, 17, 18, 21, 25).associateWith(INTERFACE_OWNS_OBJECT_METHOD::isPresentIn)

        assertEquals(mapOf(8 to false, 11 to false, 17 to false, 18 to true, 21 to true, 25 to true), present)
    }

    @Test
    fun unreadableOrOlderJavacIsUnknown() {
        assertNull(INTERFACE_OWNS_OBJECT_METHOD.isPresentIn(null))
        assertNull(INTERFACE_OWNS_OBJECT_METHOD.isPresentIn(7))
        assertEquals(false, INTERFACE_OWNS_OBJECT_METHOD.isPresentIn(VersionBehaviorTable.OLDEST_KNOWN_JAVAC))
    }

    @Test
    fun javacNewerThanTheKnownVersionsTakesTheBehaviorsOfTheNewestUnverified() {
        val newest = VersionBehaviorTable.NEWEST_KNOWN_JAVAC

        assertEquals(listOf(true, true, true), listOf(newest, newest + 1, newest + 2).map(INTERFACE_OWNS_OBJECT_METHOD::isPresentIn))
        assertTrue(VersionBehaviorTable.isKnownJavac(newest))
        assertFalse(VersionBehaviorTable.isKnownJavac(newest + 1))
    }

    @Test
    fun catchClauseDependencyFromArchUnit150OnUpToTheNewestKnownArchUnit() {
        val present = listOf("0.23.1", "1.4.1", "1.4.2", "1.5.0", "1.5.1").associateWith { CATCH_CLAUSE_DEPENDENCY.isPresentIn(ArchUnitVersion.parse(it)) }

        assertEquals(mapOf("0.23.1" to false, "1.4.1" to false, "1.4.2" to false, "1.5.0" to true, "1.5.1" to true), present)
    }

    @Test
    fun testLocationPatternsBySourceSetFromArchUnit150OnUpToTheNewestKnownArchUnit() {
        val present = listOf("0.23.1", "1.4.1", "1.4.2", "1.5.0", "1.5.1").associateWith { TEST_LOCATION_PATTERNS_BY_SOURCE_SET.isPresentIn(ArchUnitVersion.parse(it)) }

        assertEquals(mapOf("0.23.1" to false, "1.4.1" to false, "1.4.2" to false, "1.5.0" to true, "1.5.1" to true), present)
        assertNull(TEST_LOCATION_PATTERNS_BY_SOURCE_SET.isPresentIn(null))
        assertNull(TEST_LOCATION_PATTERNS_BY_SOURCE_SET.isPresentIn(ArchUnitVersion(1, 5, 2)))
    }

    @Test
    fun dependenciesAsEvaluatedFromArchUnit101OnAndTheOthersFrom130On() {
        fun firstPresent(behavior: VersionBehaviorTable.ArchUnitBehavior) = listOf("0.8.0", "0.21.0", "0.23.1", "1.0.0", "1.0.1", "1.2.2", "1.3.0", "1.4.1", "1.5.1")
            .dropWhile { behavior.isPresentIn(ArchUnitVersion.parse(it)) == false }
            .onEach { assertEquals(it, true, behavior.isPresentIn(ArchUnitVersion.parse(it))) }
            .first()

        assertEquals("1.0.1", firstPresent(DEPENDENCIES_AS_EVALUATED))
        assertEquals("1.3.0", firstPresent(ARRAY_HAS_ELEMENT_VISIBILITY))
        assertEquals("1.3.0", firstPresent(ONION_COPY_KEEPS_OPTIONAL_LAYERS))
        listOf(DEPENDENCIES_AS_EVALUATED, ARRAY_HAS_ELEMENT_VISIBILITY, ONION_COPY_KEEPS_OPTIONAL_LAYERS).forEach { behavior ->
            assertNull(behavior.isPresentIn(null))
            assertNull(behavior.isPresentIn(ArchUnitVersion(1, 5, 2)))
        }
    }

    @Test
    fun archUnitNewerThanTheNewestKnownOrUnreadableIsUnknown() {
        assertNull(CATCH_CLAUSE_DEPENDENCY.isPresentIn(null))
        assertNull(CATCH_CLAUSE_DEPENDENCY.isPresentIn(ArchUnitVersion(1, 5, 2)))
        assertNull(CATCH_CLAUSE_DEPENDENCY.isPresentIn(ArchUnitVersion(2, 0, 0)))
    }

    @Test
    fun aVersionWithAQualifierCountsAsTheReleaseItPrecedes() {
        assertEquals(ArchUnitVersion(1, 5, 1), ArchUnitVersion.parse("1.5.1"))
        assertEquals(ArchUnitVersion(1, 4, 1), ArchUnitVersion.parse(" 1.4.1 "))
        listOf("1.6.0-SNAPSHOT" to ArchUnitVersion(1, 6, 0), "1.0.0-rc1" to ArchUnitVersion(1, 0, 0)).forEach { (text, release) ->
            val version = checkNotNull(ArchUnitVersion.parse(text))
            assertEquals(text, 0, version.compareTo(release))
            assertEquals(text, version.toString())
        }
        assertEquals(false, DEPENDENCIES_AS_EVALUATED.isPresentIn(ArchUnitVersion.parse("1.0.0-rc1")))
        assertTrue(VersionBehaviorTable.isKnownArchUnit(checkNotNull(ArchUnitVersion.parse("1.5.1-SNAPSHOT"))))
        assertNull(ArchUnitVersion.parse("1.5.1-"))
        assertNull(ArchUnitVersion.parse("1.5-SNAPSHOT"))
        assertNull(ArchUnitVersion.parse("1.5"))
        assertNull(ArchUnitVersion.parse("1.5.0.RC1"))
        assertNull(ArchUnitVersion.parse(""))
        assertNull(ArchUnitVersion.parse(null))
    }

    @Test
    fun severalArchUnitVersionsCountAsTheNewestWhenNoBehaviorTellsThemApart() {
        fun shared(vararg versions: String?) = VersionBehaviorTable.sharedVersion(versions.map(ArchUnitVersion::parse))?.toString()

        assertEquals("1.0.0", shared("0.23.1", "1.0.0"))
        assertEquals("1.4.1", shared("1.4.1", "1.3.0"))
        assertEquals("1.5.1", shared("1.5.0", "1.5.1"))
        assertEquals("1.6.0", shared("1.6.0"))
        // The pairs differ in the dependencies, the visibility of an array, the catch clause, and what the table knows.
        listOf("1.0.0" to "1.0.1", "1.2.2" to "1.3.0", "1.4.1" to "1.5.0", "1.5.1" to "1.6.0").forEach { (older, newer) ->
            assertNull("$older and $newer", shared(older, newer))
        }
        assertNull(shared("1.0.0", null))
        assertNull(shared())
    }

    @Test
    fun archUnitVersionsCompareByNumberNotByText() {
        assertTrue(ArchUnitVersion(1, 10, 0) > ArchUnitVersion(1, 9, 9))
        assertEquals("1.10.0", ArchUnitVersion(1, 10, 0).toString())
    }

    @Test
    fun javacFeatureIsReadFromTheSdkVersionString() {
        val features = listOf(
            "java version \"17.0.2\"",
            "java version \"21.0.8\"",
            "java version \"1.8.0_292\"",
            "openjdk version \"25\" 2025-09-16",
            "unknown",
        ).associateWith(ProjectToolVersions::javacFeatureOf)

        assertEquals(
            mapOf(
                "java version \"17.0.2\"" to 17,
                "java version \"21.0.8\"" to 21,
                "java version \"1.8.0_292\"" to 8,
                "openjdk version \"25\" 2025-09-16" to 25,
                "unknown" to null,
            ),
            features,
        )
        assertNull(ProjectToolVersions.javacFeatureOf(null))
    }
}

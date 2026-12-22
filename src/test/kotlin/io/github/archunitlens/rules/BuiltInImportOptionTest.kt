package io.github.archunitlens.rules

import io.github.archunitlens.inspections.ArchUnitOracleComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The static verdicts of the built-in `ImportOption` classes: the copies of ArchUnit's regular expressions decide as
 * ArchUnit 1.4.1 does for every location of `import-option-locations.txt`, those locations cover every location a
 * file of the layouts below can have, and the mapping table of `docs/rule-support-matrix.md` holds.
 */
class BuiltInImportOptionTest {
    @Test
    fun copiedPatternsDecideAsArchUnitDoesForEveryRecordedLocation() {
        val locations = File(LOCATIONS_FILE).readLines()
            .filterNot { it.isBlank() || it.startsWith("#") }
            .map { line ->
                require(line.length >= 2 && line.startsWith('"') && line.endsWith('"')) { "$LOCATIONS_FILE: expected a quoted location, got: $line" }
                line.substring(1, line.length - 1)
            }
        assertEquals("The oracle verdicts do not cover $LOCATIONS_FILE in order; run ./gradlew generateArchUnitOracleVerdicts", locations, oracle.keys.toList())
        val differences = oracle.flatMap { (uri, verdicts) ->
            assertEquals(uri, BuiltInImportOption.entries.map { it.simpleName }.toSet(), verdicts.keys)
            BuiltInImportOption.entries.mapNotNull { option ->
                val lens = option.includes(ClassLocation(uri, jar = uri.startsWith("jar:")), TestLocationPatterns.ARCHUNIT_1_4)
                "$uri ${option.simpleName}: ArchUnit ${verdicts[option.simpleName]}, Lens $lens".takeIf { lens != verdicts[option.simpleName] }
            }
        }
        assertEquals(emptyList<String>(), differences)
    }

    @Test
    fun recordedLocationsCoverEveryLocationOfTheMappedLayouts() {
        val layouts = LAYOUTS.map { (rootPath, test) -> SourceRootLayout.of(rootPath, test, MODULE) } + CUSTOM_OUTPUT_LAYOUTS
        val missing = layouts.flatMap { layout ->
            CLASS_FILES.flatMap { (packageName, classFileName) ->
                val file = FileContext(packageName, "temp://${layout.base}", layout, classFileName)
                RUNNABLES.flatMap { runnable -> file.classLocations(runnable).orEmpty() }
            }
        }.map { it.uri }.distinct().filterNot(oracle::containsKey)
        assertEquals("Add these lines to $LOCATIONS_FILE:\n${missing.joinToString("\n") { "\"$it\"" }}", emptyList<String>(), missing)
    }

    @Test
    fun laterArchUnitVersionsCountMoreGradleSourceSetsAsTests() {
        val integrationTest = "file:/w/build/classes/java/integrationTest/A.class"
        assertFalse(TestLocationPatterns.ARCHUNIT_1_4.isTestLocation(integrationTest))
        assertTrue(TestLocationPatterns.ARCHUNIT_1_5.isTestLocation(integrationTest))
        assertTrue(TestLocationPatterns.ARCHUNIT_1_5.isTestLocation("file:/w/build/classes/java/tests/A.class"))
        assertFalse(TestLocationPatterns.ARCHUNIT_1_5.isTestLocation("file:/w/build/classes/java/testFixtures/A.class"))
        assertFalse(TestLocationPatterns.ARCHUNIT_1_5.isTestLocation("file:/w/build/classes/java/main/A.class"))
    }

    @Test
    fun theArchUnitVersionPicksTheGenerationOfTheTestLocationPatterns() {
        val generations = listOf("0.23.1", "1.4.1", "1.4.2", "1.5.0", "1.5.1", "1.5.2", "2.0.0", null).associateWith {
            TestLocationPatterns.forArchUnit(ArchUnitVersion.parse(it))
        }

        val both = TestLocationPatterns.entries
        assertEquals(
            mapOf(
                "0.23.1" to listOf(TestLocationPatterns.ARCHUNIT_1_4),
                "1.4.1" to listOf(TestLocationPatterns.ARCHUNIT_1_4),
                "1.4.2" to listOf(TestLocationPatterns.ARCHUNIT_1_4),
                "1.5.0" to listOf(TestLocationPatterns.ARCHUNIT_1_5),
                "1.5.1" to listOf(TestLocationPatterns.ARCHUNIT_1_5),
                "1.5.2" to both,
                "2.0.0" to both,
                null to both,
            ),
            generations,
        )
    }

    /**
     * The verdicts of `DoNotIncludeTests` and `OnlyIncludeTests` for the source roots on which the generation of the test
     * location patterns matters, for a test class in `src/test/java`, per ArchUnit version. A test root gets no warning
     * under either option whatever the version, because the IntelliJ IDEA and Maven locations of a test root are test
     * locations in every version and a JAR or `out/<set>/classes` location is none. `true` means the file is imported.
     */
    @Test
    fun testOptionsFollowTheArchUnitVersionWhereTheGenerationsDiffer() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val options = listOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS, BuiltInImportOption.ONLY_INCLUDE_TESTS)
        val table = mapOf(
            ("/work/shop/src/integrationTest/java" to true) to mapOf("1.4.1" to listOf(false, false), "1.5.1" to listOf(false, false), null to listOf(false, false)),
            ("/work/shop/src/integrationTest/java" to false) to mapOf("1.4.1" to listOf(true, false), "1.5.1" to listOf(false, false), null to listOf(false, false)),
            ("/work/shop/src/performanceTest/java" to false) to mapOf("1.4.1" to listOf(true, false), "1.5.1" to listOf(false, false), null to listOf(false, false)),
            ("/work/shop/src/jmh/java" to false) to mapOf("1.4.1" to listOf(true, false), "1.5.1" to listOf(true, false), null to listOf(true, false)),
            ("/work/shop/src/main/java" to false) to mapOf("1.4.1" to listOf(true, false), "1.5.1" to listOf(true, false), null to listOf(true, false)),
            ("/work/shop/src/test/java" to true) to mapOf("1.4.1" to listOf(false, true), "1.5.1" to listOf(false, true), null to listOf(false, true)),
            ("/work/shop/src" to false) to mapOf("1.4.1" to listOf(true, false), "1.5.1" to listOf(false, false), null to listOf(false, false)),
        )
        table.forEach { (root, byVersion) ->
            val file = FileContext("com.example", "temp://${root.first}", SourceRootLayout.of(root.first, root.second, MODULE), "Order")
            byVersion.forEach { (version, expected) ->
                val actual = options.map { file.isIncludedBy(setOf(it), runnable, ArchUnitVersion.parse(version)) }
                assertEquals("${root.first} (test root: ${root.second}), ArchUnit $version", expected, actual)
            }
        }
    }

    @Test
    fun recognizesOnlyTheBuiltInOptionClassesByQualifiedName() {
        assertEquals(
            BuiltInImportOption.DO_NOT_INCLUDE_TESTS,
            BuiltInImportOption.ofQualifiedName("com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests"),
        )
        listOf(
            "com.tngtech.archunit.core.importer.ImportOption",
            "com.tngtech.archunit.core.importer.ImportOption.Predefined",
            "com.example.DoNotIncludeTests",
            null,
        ).forEach { assertEquals(it, null, BuiltInImportOption.ofQualifiedName(it)) }
    }

    /**
     * The mapping table of `docs/rule-support-matrix.md`: whether a file of each layout gets warnings under each option,
     * for a test class in `src/test/java` of the same build project. `true` means the file is imported in every build
     * and ArchUnit generation; `false` means it is left out or undetermined, and gets no warning.
     */
    @Test
    fun mappingTableForATestClassOfTheSameBuildProject() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val table = mapOf(
            ("/work/shop/src/main/java" to false) to listOf(true, false, true, true, true),
            ("/work/shop/src/test/java" to true) to listOf(false, true, true, true, true),
            ("/work/shop/src/integrationTest/java" to true) to listOf(false, false, true, false, true),
            ("/work/shop/src/integrationTest/java" to false) to listOf(false, false, true, false, true),
            ("/work/shop/src/jmh/java" to false) to listOf(true, false, true, false, true),
            ("/work/shop/src/performanceTest/java" to false) to listOf(false, false, true, false, true),
            ("/work/shop/src/testFixtures/java" to false) to listOf(true, false, false, false, true),
            ("/work/shop/src/testFixtures/java" to true) to listOf(false, false, false, false, true),
            ("/work/shop/src" to false) to listOf(false, false, false, true, true),
            ("/work/shop/test" to true) to listOf(false, false, false, true, true),
        )
        val options = listOf(
            BuiltInImportOption.DO_NOT_INCLUDE_TESTS,
            BuiltInImportOption.ONLY_INCLUDE_TESTS,
            BuiltInImportOption.DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES,
            BuiltInImportOption.DO_NOT_INCLUDE_JARS,
            BuiltInImportOption.DO_NOT_INCLUDE_PACKAGE_INFOS,
        )
        table.forEach { (root, expected) ->
            val file = FileContext("com.example", "temp://${root.first}", SourceRootLayout.of(root.first, root.second, MODULE), "Order")
            val actual = options.map { file.isIncludedBy(setOf(it), runnable, archUnit = null) }
            assertEquals("${root.first} (test root: ${root.second})", expected, actual)
        }
    }

    /**
     * A file is proven to be left out only when no location includes it: not for a source set whose name is not known, and not
     * for another build project, whose classes come from a directory or a JAR.
     */
    @Test
    fun fileIsLeftOutOnlyWhenEveryLocationIs() {
        val main = FileContext("com.example", "temp:///work/shop/src/main/java", SourceRootLayout.of("/work/shop/src/main/java", false, MODULE), "Order")
        val test = FileContext("com.example", "temp:///work/shop/src/test/java", SourceRootLayout.of("/work/shop/src/test/java", true, MODULE), "OrderTest")
        val unknown = FileContext("com.example", "temp:///work/shop/src", SourceRootLayout.of("/work/shop/src", false, MODULE), "Order")
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val otherProject = SourceRootLayout.of("/work/billing/src/test/java", test = true, module = "billing")
        val noTests = setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS)
        val onlyTests = setOf(BuiltInImportOption.ONLY_INCLUDE_TESTS)
        val noJars = setOf(BuiltInImportOption.DO_NOT_INCLUDE_JARS)

        assertTrue(test.isLeftOutBy(noTests, runnable, archUnit = null))
        assertTrue(main.isLeftOutBy(onlyTests, runnable, archUnit = null))
        assertFalse(main.isLeftOutBy(noTests, runnable, archUnit = null))
        assertFalse(unknown.isLeftOutBy(noTests, runnable, archUnit = null))
        assertFalse(main.isLeftOutBy(noJars, runnable, archUnit = null))
        assertFalse(main.isLeftOutBy(noJars, otherProject, archUnit = null))
        assertTrue(main.isLeftOutBy(noJars + onlyTests, runnable, archUnit = null))
        assertFalse(main.isLeftOutBy(emptySet(), runnable, archUnit = null))
        assertFalse(main.copy(layout = null).isLeftOutBy(onlyTests, runnable, archUnit = null))
    }

    /**
     * A custom build directory or Maven `testOutputDirectory` moves the classes to a directory that ArchUnit's test
     * patterns may not match: the project model's output directory only takes warnings away.
     */
    @Test
    fun outputDirectoryOfTheProjectModelIsOneMoreLocation() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val (main, test) = CUSTOM_OUTPUT_LAYOUTS.map { FileContext("com.example", "temp://${it.base}", it, "Order") }
        val onlyTests = setOf(BuiltInImportOption.ONLY_INCLUDE_TESTS)
        val noTests = setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS)

        assertFalse(test.isIncludedBy(onlyTests, runnable, archUnit = null))
        assertTrue(test.copy(layout = test.layout?.copy(outputDirectory = null)).isIncludedBy(onlyTests, runnable, archUnit = null))
        assertTrue(main.isIncludedBy(noTests, runnable, archUnit = null))
        assertFalse(main.copy(layout = main.layout?.copy(outputDirectory = "/work/shop/build/classes/java/test")).isIncludedBy(noTests, runnable, archUnit = null))
    }

    @Test
    fun packageInfoIsLeftOutOnlyByDoNotIncludePackageInfos() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val packageInfo = FileContext("com.example", "temp:///work/shop/src/main/java", SourceRootLayout.of("/work/shop/src/main/java", false, MODULE), "package-info")

        assertFalse(packageInfo.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_PACKAGE_INFOS), runnable, archUnit = null))
        assertTrue(packageInfo.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS), runnable, archUnit = null))
    }

    /** Another build project can be on the test classpath as a JAR, so the JAR options and the test-only option prove nothing there. */
    @Test
    fun fileOfAnotherBuildProjectIsNotProvenOutsideAJar() {
        val otherProject = SourceRootLayout.of("/work/billing/src/test/java", test = true, module = "billing")
        val main = FileContext("com.example", "temp:///work/shop/src/main/java", SourceRootLayout.of("/work/shop/src/main/java", false, MODULE), "Order")
        val test = FileContext("com.example", "temp:///work/shop/src/test/java", SourceRootLayout.of("/work/shop/src/test/java", true, MODULE), "OrderTest")

        assertTrue(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS), otherProject, archUnit = null))
        assertTrue(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES), otherProject, archUnit = null))
        assertFalse(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_JARS), otherProject, archUnit = null))
        assertFalse(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_ARCHIVES), otherProject, archUnit = null))
        assertFalse(test.isIncludedBy(setOf(BuiltInImportOption.ONLY_INCLUDE_TESTS), otherProject, archUnit = null))
        assertFalse(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_JARS), runnable = null, archUnit = null))
    }

    @Test
    fun packageNamesThatSpellATestLocationAreNotProvenToBeProduction() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val layout = SourceRootLayout.of("/work/shop/src/main/java", false, MODULE)

        assertFalse(FileContext("com.out.test", "", layout, "Order").isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS), runnable, archUnit = null))
        assertFalse(FileContext("com.example.testFixtures", "", layout, "Order").isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES), runnable, archUnit = null))
        assertTrue(FileContext("com.example", "", layout, "Order").isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES), runnable, archUnit = null))
    }

    @Test
    fun combinedOptionsIncludeOnlyWhatEveryOneIncludes() {
        val runnable = SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE)
        val main = FileContext("com.example", "", SourceRootLayout.of("/work/shop/src/main/java", false, MODULE), "Order")
        val packageInfo = main.copy(classFileName = "package-info")
        val options = setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS, BuiltInImportOption.DO_NOT_INCLUDE_JARS, BuiltInImportOption.DO_NOT_INCLUDE_PACKAGE_INFOS)

        assertTrue(main.isIncludedBy(options, runnable, archUnit = null))
        assertFalse(packageInfo.isIncludedBy(options, runnable, archUnit = null))
        assertFalse(main.isIncludedBy(setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS, BuiltInImportOption.ONLY_INCLUDE_TESTS), runnable, archUnit = null))
        assertFalse(main.copy(layout = null).isIncludedBy(options, runnable, archUnit = null))
        assertTrue(main.copy(layout = null).isIncludedBy(emptySet(), runnable, archUnit = null))
    }

    private companion object {
        const val LOCATIONS_FILE = "src/test/testData/archunitOracle/import-option-locations.txt"
        const val VERDICTS_PROPERTY = "archunitlens.oracle.verdicts"
        const val MODULE = "shop"

        val oracle: Map<String, Map<String, Boolean>> by lazy {
            val path = checkNotNull(System.getProperty(VERDICTS_PROPERTY)) {
                "System property $VERDICTS_PROPERTY is not set. Run this test through Gradle: ./gradlew test"
            }
            ArchUnitOracleComparison.parseVerdicts(File(path).readLines()).importOptions
        }

        val LAYOUTS = listOf(
            "/work/shop/src/main/java" to false,
            "/work/shop/src/test/java" to true,
            "/work/shop/src/integrationTest/java" to true,
            "/work/shop/src/integrationTest/java" to false,
            "/work/shop/src/jmh/java" to false,
            "/work/shop/src/performanceTest/java" to false,
            "/work/shop/src/testFixtures/java" to false,
            "/work/shop/src/testFixtures/java" to true,
            "/work/shop/src" to false,
            "/work/shop/test" to true,
        )

        /** Roots whose module has an output directory of its own in the project model, as a custom build directory gives. */
        val CUSTOM_OUTPUT_LAYOUTS = listOf(
            SourceRootLayout.of("/work/shop/src/main/java", test = false, module = MODULE, outputDirectory = "/work/shop/custom-build/main"),
            SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE, outputDirectory = "/work/shop/custom-build/test"),
        )

        val CLASS_FILES = listOf("com.example" to "Order", "com.example" to "package-info", "" to "Order")

        val RUNNABLES = listOf(
            SourceRootLayout.of("/work/shop/src/test/java", test = true, module = MODULE),
            SourceRootLayout.of("/work/billing/src/test/java", test = true, module = "billing"),
        )
    }
}

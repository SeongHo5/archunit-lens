package io.github.archunitlens.rules

/**
 * The `ImportOption` classes of ArchUnit that `@AnalyzeClasses(importOptions = ...)` can name and that ArchUnit Lens
 * applies statically. Each one decides from the URI of a class file location alone (`ImportOption.includes(Location)`
 * of ArchUnit 1.4.1), so its verdict for a source file follows from where a build writes the file's classes; see
 * [ClassLocation] and `FileContext.isIncludedBy`. Any other class keeps the scope of its `@AnalyzeClasses` unknown.
 *
 * The regular expressions below are copies of the ones in `com.tngtech.archunit.core.importer.ImportOption` of the
 * reference version; `BuiltInImportOptionTest` compares them with the verdicts the ArchUnit oracle records for the
 * locations of `src/test/testData/archunitOracle/import-option-locations.txt`.
 */
enum class BuiltInImportOption(
    /** The name of the nested class of `ImportOption`, as the Rule Overview shows it. */
    val simpleName: String,
) {
    DO_NOT_INCLUDE_TESTS("DoNotIncludeTests"),
    ONLY_INCLUDE_TESTS("OnlyIncludeTests"),
    DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES("DoNotIncludeGradleTestFixtures"),
    DO_NOT_INCLUDE_JARS("DoNotIncludeJars"),
    DO_NOT_INCLUDE_ARCHIVES("DoNotIncludeArchives"),
    DO_NOT_INCLUDE_PACKAGE_INFOS("DoNotIncludePackageInfos"),
    ;

    /** The fully qualified name a class literal of `importOptions` must resolve to. */
    val qualifiedName: String
        get() = "$IMPORT_OPTION_FQN.$simpleName"

    /**
     * Whether this option imports a class from [location] when ArchUnit tells test locations apart with [patterns].
     * Only the test options depend on [patterns]. `DoNotIncludeArchives` also leaves out JRT locations, which hold no
     * project sources, so for them it decides as `DoNotIncludeJars` does.
     */
    internal fun includes(
        location: ClassLocation,
        patterns: TestLocationPatterns,
    ): Boolean = when (this) {
        DO_NOT_INCLUDE_TESTS -> !patterns.isTestLocation(location.uri)
        ONLY_INCLUDE_TESTS -> patterns.isTestLocation(location.uri)
        DO_NOT_INCLUDE_GRADLE_TEST_FIXTURES -> !TEST_FIXTURES_FILE_PATH_PATTERN.matches(location.uri) &&
            !TEST_FIXTURES_JAR_PATH_PATTERN.matches(location.uri)
        DO_NOT_INCLUDE_JARS, DO_NOT_INCLUDE_ARCHIVES -> !location.jar
        DO_NOT_INCLUDE_PACKAGE_INFOS -> !PACKAGE_INFO_PATTERN.matches(location.uri)
    }

    companion object {
        /** The option whose class has [qualifiedName], or `null` for any other class. */
        fun ofQualifiedName(qualifiedName: String?): BuiltInImportOption? = entries.firstOrNull { it.qualifiedName == qualifiedName }
    }
}

/**
 * One place ArchUnit can read a class file from: [uri] as `Location.toString()` gives it, such as
 * `file:/p/build/classes/java/main/com/example/A.class` or `jar:file:/p/build/libs/p.jar!/com/example/A.class`, and
 * whether it lies in a JAR.
 */
internal data class ClassLocation(
    val uri: String,
    val jar: Boolean,
)

/**
 * The test location patterns of `ImportOption.Predefined` in two generations of ArchUnit. [forArchUnit] picks the
 * generation of the ArchUnit of the project. When that version is unknown, a file counts as imported only when both
 * generations import it, so a source set that one of them counts as test and the other does not gets no warning under
 * `DoNotIncludeTests` or `OnlyIncludeTests`.
 */
internal enum class TestLocationPatterns(
    private val patterns: List<Regex>,
) {
    /** ArchUnit 1.4.1, the reference version: the Gradle source set named `test` only. */
    ARCHUNIT_1_4(listOf(MAVEN_TEST_PATTERN, Regex(".*/build/classes/([^/]+/)?test/.*"), INTELLIJ_TEST_PATTERN)),

    /**
     * ArchUnit 1.5.0 and later (ArchUnit#1660), read from the class file of 1.5.1: also the Gradle source sets named
     * `tests`, `<name>Test`, and `<name>Tests`, such as `integrationTest`.
     */
    ARCHUNIT_1_5(listOf(MAVEN_TEST_PATTERN, Regex(".*/build/classes/([^/]+/)?(test|[^/]+Test)s?/.*"), INTELLIJ_TEST_PATTERN)),
    ;

    fun isTestLocation(uri: String): Boolean = patterns.any { it.matches(uri) }

    companion object {
        /**
         * The generations that decide for [archUnit]: its own when [archUnit] is known, which includes every version
         * older than 1.4.1 (they behave as 1.4.1, as the version table assumes), and both when it is unknown.
         */
        fun forArchUnit(archUnit: ArchUnitVersion?): List<TestLocationPatterns> = when (VersionBehaviorTable.ArchUnitBehavior.TEST_LOCATION_PATTERNS_BY_SOURCE_SET.isPresentIn(archUnit)) {
            true -> listOf(ARCHUNIT_1_5)
            false -> listOf(ARCHUNIT_1_4)
            null -> entries
        }
    }
}

private const val IMPORT_OPTION_FQN = "com.tngtech.archunit.core.importer.ImportOption"

private val MAVEN_TEST_PATTERN = Regex(".*/target/test-classes/.*")
private val INTELLIJ_TEST_PATTERN = Regex(".*/out/test/.*")
private val TEST_FIXTURES_FILE_PATH_PATTERN = Regex(".*/build/classes/.*/testFixtures/.*")
private val TEST_FIXTURES_JAR_PATH_PATTERN = Regex(".*/build/libs/.*-test-fixtures.jar!.*")
private val PACKAGE_INFO_PATTERN = Regex(".*package-info\\.class$")

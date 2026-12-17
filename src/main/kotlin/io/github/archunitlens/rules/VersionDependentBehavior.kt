package io.github.archunitlens.rules

/**
 * A plain ArchUnit release version, such as `1.5.1`, as the `Implementation-Version` of the ArchUnit JAR manifest names
 * it. A version with a qualifier, such as a snapshot or a release candidate, has no [ArchUnitVersion].
 */
data class ArchUnitVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<ArchUnitVersion> {
    override fun compareTo(other: ArchUnitVersion): Int = compareValuesBy(this, other, ArchUnitVersion::major, ArchUnitVersion::minor, ArchUnitVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val RELEASE = Regex("""(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")

        /** The version that [text] names, or `null` when it is no plain release version. */
        fun parse(text: String?): ArchUnitVersion? {
            val (major, minor, patch) = text?.trim()?.let(RELEASE::matchEntire)?.destructured ?: return null
            return ArchUnitVersion(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}

/**
 * The versions of the tools that decide the version-dependent verdicts of the rules that one test class runs: the
 * ArchUnit on the test runtime classpath of the test class's module, and the javac of each module whose sources that
 * classpath holds. [archUnit] is `null` when it is unknown; [javac] holds the feature versions sorted, with `null` for a
 * module whose JDK is unknown, and is empty when the module itself is unknown.
 *
 * The inspection reads the javac of the file it checks from that file's module; [javac] is what the Rule Overview shows.
 */
data class VerdictBaseline(
    val archUnit: ArchUnitVersion?,
    val javac: List<Int?>,
) {
    companion object {
        /** The baseline of a path whose module is not known. */
        val UNKNOWN = VerdictBaseline(archUnit = null, javac = emptyList())
    }
}

/**
 * The verdicts that change with the ArchUnit or javac version of the user's project (#142), and the versions for which
 * ArchUnit Lens knows them. The evaluators ask this table instead of assuming one version.
 *
 * A behavior is present from its `since` version on. A version that cannot be read makes only the verdicts of the
 * behaviors on that axis unknown, and an unknown verdict produces no warning. The known range ends at the newest version
 * whose verdicts the ArchUnit oracle pins: javac in `version-dependent.txt`, ArchUnit in `archunit-version-dependent.txt`.
 * Raising it means adding that version to the oracle runs first.
 *
 * Outside the known range the two axes differ. A javac newer than [NEWEST_KNOWN_JAVAC] takes the behaviors of
 * [NEWEST_KNOWN_JAVAC], since each javac behavior has held in every release from its `since` on, and is shown as not
 * verified; a javac older than [OLDEST_KNOWN_JAVAC] is unknown. An ArchUnit newer than [NEWEST_KNOWN_ARCHUNIT] is
 * unknown, which for `catch` clauses gives the verdict of ArchUnit Lens 0.4.0.
 */
internal object VersionBehaviorTable {
    /** The oldest javac the javac entries are known for: ArchUnit runs on Java 8 and later. */
    const val OLDEST_KNOWN_JAVAC = 8

    /** The newest javac of the oracle's javac matrix. */
    const val NEWEST_KNOWN_JAVAC = 25

    /** The newest ArchUnit the oracle evaluates the corpus with. Every older release is known. */
    val NEWEST_KNOWN_ARCHUNIT = ArchUnitVersion(1, 5, 1)

    /** A behavior that depends on the javac that compiled the class file. */
    enum class JavacBehavior(
        val since: Int,
        val reference: String,
    ) {
        /**
         * javac records the interface, not `java.lang.Object`, as the owner of an `Object` method called on an
         * interface-typed receiver, whatever `--release` says.
         */
        INTERFACE_OWNS_OBJECT_METHOD(since = 18, reference = "https://bugs.openjdk.org/browse/JDK-8272564"),
        ;

        /**
         * Whether javac [feature] has this behavior; `null` when that javac is unknown or older than [OLDEST_KNOWN_JAVAC].
         * A javac newer than [NEWEST_KNOWN_JAVAC] has the behaviors of [NEWEST_KNOWN_JAVAC].
         */
        fun isPresentIn(feature: Int?): Boolean? = feature?.takeIf { it >= OLDEST_KNOWN_JAVAC }?.let { minOf(it, NEWEST_KNOWN_JAVAC) >= since }
    }

    /** A behavior that depends on the ArchUnit that imports and evaluates the classes. */
    enum class ArchUnitBehavior(
        val since: ArchUnitVersion,
        val reference: String,
    ) {
        /** ArchUnit reads the type of a `catch` clause as a dependency of the class whose code holds it. */
        CATCH_CLAUSE_DEPENDENCY(since = ArchUnitVersion(1, 5, 0), reference = "https://github.com/TNG/ArchUnit/pull/1555"),

        /**
         * `ImportOption.DoNotIncludeTests` and `OnlyIncludeTests` also count the Gradle source sets named `tests`,
         * `<name>Test`, and `<name>Tests` as test locations, see [TestLocationPatterns.ARCHUNIT_1_5].
         */
        TEST_LOCATION_PATTERNS_BY_SOURCE_SET(since = ArchUnitVersion(1, 5, 0), reference = "https://github.com/TNG/ArchUnit/pull/1660"),
        ;

        /** Whether ArchUnit [version] has this behavior; `null` when that ArchUnit is unknown or newer than the known versions. */
        fun isPresentIn(version: ArchUnitVersion?): Boolean? = version?.takeIf(::isKnownArchUnit)?.let { it >= since }
    }

    /** Whether the verdicts of javac [feature] are verified; a newer javac is inferred from [NEWEST_KNOWN_JAVAC]. */
    fun isKnownJavac(feature: Int): Boolean = feature in OLDEST_KNOWN_JAVAC..NEWEST_KNOWN_JAVAC

    fun isKnownArchUnit(version: ArchUnitVersion): Boolean = version <= NEWEST_KNOWN_ARCHUNIT
}

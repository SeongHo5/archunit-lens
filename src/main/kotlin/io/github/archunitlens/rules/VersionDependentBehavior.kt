package io.github.archunitlens.rules

/**
 * An ArchUnit version, such as `1.5.1`, as the `Implementation-Version` of the ArchUnit JAR manifest names it. A version
 * with a [qualifier], such as `1.0.0-rc1` or `1.6.0-SNAPSHOT`, counts as the release that it precedes: it compares as
 * equal to it, which decides every verdict, and differs from it only in [equals] and in the text that is shown.
 */
data class ArchUnitVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    /** The text after the numbers with its hyphen, such as `-rc1`, or empty. */
    val qualifier: String = "",
) : Comparable<ArchUnitVersion> {
    override fun compareTo(other: ArchUnitVersion): Int = compareValuesBy(this, other, ArchUnitVersion::major, ArchUnitVersion::minor, ArchUnitVersion::patch)

    override fun toString(): String = "$major.$minor.$patch$qualifier"

    companion object {
        private val VERSION = Regex("""(\d{1,6})\.(\d{1,6})\.(\d{1,6})(-\S+)?""")

        /** The version that [text] names, or `null` when it has another form than `major.minor.patch[-qualifier]`. */
        fun parse(text: String?): ArchUnitVersion? {
            val (major, minor, patch, qualifier) = text?.trim()?.let(VERSION::matchEntire)?.destructured ?: return null
            return ArchUnitVersion(major.toInt(), minor.toInt(), patch.toInt(), qualifier)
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
         * ArchUnit reads every kind of dependency and access that ArchUnit Lens evaluates, and no other. An older release
         * reads a different set: before 0.23.0 some kinds are missing, such as type arguments or method references, before
         * 1.0.0 the parameter types of the synthetic methods of lambdas count as well, and an access to a private member
         * that javac compiles into a synthetic `access$000` method belongs to the class of that method, and 1.0.0 loses the
         * `instanceof` checks and class literals in a lambda body. A rule that [readsDependencies] is evaluated only from
         * this release on; the kind that a later release added is [CATCH_CLAUSE_DEPENDENCY].
         */
        DEPENDENCIES_AS_EVALUATED(since = ArchUnitVersion(1, 0, 1), reference = "https://github.com/TNG/ArchUnit/issues/992"),

        /** An array type has the visibility of its element class; in an older release every array type is `public`. */
        ARRAY_HAS_ELEMENT_VISIBILITY(
            since = ArchUnitVersion(1, 3, 0),
            reference = "https://github.com/TNG/ArchUnit/commit/99e5dae867c6e8267c059bd8872a6a88f47d75b9",
        ),

        /**
         * The copy that `as(...)` of an `onionArchitecture()` rule returns, and with it `because(...)`, has the
         * `withOptionalLayers(...)` of the rule; in an older release no layer of the copy is optional
         * ([LayerRule.isOptionalWith]). It never changes which dependencies violate the rule.
         */
        ONION_COPY_KEEPS_OPTIONAL_LAYERS(since = ArchUnitVersion(1, 3, 0), reference = "https://github.com/TNG/ArchUnit/pull/1226"),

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

    /**
     * The version that the ArchUnit JARs of one classpath, of [versions], count as: the newest one when the table answers
     * the same for all of them ([ArchUnitBehavior.isPresentIn]), so that it does not matter which JAR the class loader
     * takes, and `null` when they differ in a behavior, when a version cannot be read, or when there is none.
     */
    fun sharedVersion(versions: Collection<ArchUnitVersion?>): ArchUnitVersion? {
        val sameBehaviors = null !in versions && ArchUnitBehavior.entries.all { behavior -> versions.distinctBy(behavior::isPresentIn).size <= 1 }
        return if (sameBehaviors) versions.filterNotNull().maxOrNull() else null
    }
}

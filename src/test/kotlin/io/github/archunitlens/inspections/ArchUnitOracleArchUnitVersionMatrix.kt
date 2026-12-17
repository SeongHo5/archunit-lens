package io.github.archunitlens.inspections

/** The two ArchUnit releases whose oracle verdicts `archunit-version-dependent.txt` holds. */
internal enum class ArchUnitRelease(val label: String) {
    /** The `archunit` version in `gradle/libs.versions.toml`. */
    REFERENCE("reference"),

    /** `archUnitOracleComparedVersion` in `build.gradle.kts`. */
    COMPARED("compared"),
}

/**
 * One verdict of the ArchUnit version table: whether each [ArchUnitRelease] reports [rule] as violated by [className],
 * and which of them ArchUnit Lens agrees with when that release is the ArchUnit JAR of the project.
 */
internal data class ArchUnitVersionedVerdict(
    val scenario: String,
    val rule: String,
    val className: String,
    val violatedBy: Map<ArchUnitRelease, Boolean>,
    val lensMatches: Set<ArchUnitRelease>,
) {
    val key: ScenarioVerdict get() = ScenarioVerdict(scenario, RuleClass(rule, className))

    val isVersionDependent: Boolean get() = violatedBy.values.toSet().size > 1
}

/**
 * Pure logic of the ArchUnit version table (#142), the counterpart of [JavacMatrix] for the ArchUnit release that checks
 * the classes: the oracle evaluates the corpus with the reference and the compared release, and every verdict that
 * differs between them must be listed with the verdict of each.
 */
internal object ArchUnitVersionMatrix {
    const val VERSION_TABLE_FILE = "archunit-version-dependent.txt"
    private const val NO_MATCH = "none"
    private const val FIELD_SEPARATOR = '|'
    private const val COMMENT_PREFIX = "#"
    private val ARCHUNIT_VERSION = Regex("""archunit=(\S+)""")

    fun parseTable(lines: List<String>): List<ArchUnitVersionedVerdict> {
        val releases = ArchUnitRelease.entries
        val table = lines.withIndex()
            .filterNot { (_, line) -> line.isBlank() || line.startsWith(COMMENT_PREFIX) }
            .map { (index, line) ->
                val fields = line.split(FIELD_SEPARATOR).map { it.trim() }
                require(fields.size == 3 + releases.size + 1 && fields.none { it.isEmpty() }) {
                    "$VERSION_TABLE_FILE:${index + 1}: expected " +
                        "'scenario | rule | class | ${releases.joinToString(" | ") { it.label }} | lens-matches', got: $line"
                }
                val violated = releases.withIndex().associate { (column, release) ->
                    val value = fields[3 + column]
                    require(value == "true" || value == "false") { "$VERSION_TABLE_FILE:${index + 1}: expected true or false, got: $value" }
                    release to value.toBoolean()
                }
                ArchUnitVersionedVerdict(fields[0], fields[1], fields[2], violated, parseLensMatches(fields.last(), index))
            }
        val repeated = table.groupingBy { it.key }.eachCount().filterValues { it > 1 }.keys
        require(repeated.isEmpty()) { "$VERSION_TABLE_FILE lists a verdict more than once: ${repeated.joinToString()}" }
        return table
    }

    /** The ArchUnit version that produced [verdicts], read from the header the oracle writes. */
    fun archUnitVersion(verdicts: OracleVerdicts): String? = ARCHUNIT_VERSION.find(verdicts.toolchain)?.groupValues?.get(1)

    /**
     * One message per row of [table] whose verdict differs from the oracle verdicts of its release, and per verdict that
     * differs between the releases without a row.
     */
    fun oracleFailures(
        verdictsByRelease: Map<ArchUnitRelease, OracleVerdicts>,
        table: List<ArchUnitVersionedVerdict>,
    ): List<String> {
        val byRelease = verdictsByRelease.mapValues { (_, verdicts) -> verdicts.verdicts() }
        val failures = mutableListOf<String>()
        table.forEach { row ->
            ArchUnitRelease.entries.forEach { release ->
                val actual = byRelease.getValue(release)[row.key]
                val expected = row.violatedBy.getValue(release)
                if (actual != expected) {
                    failures += "${release.label} ArchUnit: ${row.scenario} | ${row.rule} | ${row.className}: the table expects " +
                        "violated=$expected, the ArchUnit oracle gives ${actual ?: "no verdict"}."
                }
            }
        }
        val listed = table.mapTo(mutableSetOf()) { it.key }
        val keys = byRelease.values.flatMapTo(sortedSetOf(compareBy({ it.scenario }, { it.verdict.rule }, { it.verdict.className }))) { it.keys }
        keys.filter { it !in listed }.forEach { key ->
            val violated = ArchUnitRelease.entries.map { byRelease.getValue(it)[key] }
            if (violated.toSet().size > 1) {
                failures += "Unlisted ArchUnit-version-dependent verdict. List it in $VERSION_TABLE_FILE as:\n    " +
                    "${key.scenario} | ${key.verdict.rule} | ${key.verdict.className} | ${violated.joinToString(" | ")} | " +
                    "<ArchUnit releases Lens matches>"
            }
        }
        return failures
    }

    /**
     * One message per row of [table] whose recorded matches differ from the releases ArchUnit Lens agrees with, given the
     * `(rule, class)` pairs it warns about per scenario with the JAR of each release on the classpath.
     */
    fun lensMatchFailures(
        table: List<ArchUnitVersionedVerdict>,
        lensViolationsByRelease: Map<ArchUnitRelease, Map<String, Set<RuleClass>>>,
    ): List<String> = table.mapNotNull { row ->
        val lensViolated = ArchUnitRelease.entries.associateWith { release ->
            RuleClass(row.rule, row.className) in lensViolationsByRelease.getValue(release).getValue(row.scenario)
        }
        val actual = ArchUnitRelease.entries.filterTo(sortedSetOf()) { row.violatedBy.getValue(it) == lensViolated.getValue(it) }
        if (actual == row.lensMatches) return@mapNotNull null
        "${row.scenario} | ${row.rule} | ${row.className}: ArchUnit Lens " +
            ArchUnitRelease.entries.joinToString { "${if (lensViolated.getValue(it)) "warns" else "is silent"} with the ${it.label} JAR" } +
            ", which matches ${actual.describe()}, but the table lists ${row.lensMatches.describe()}. " +
            "Update the last column of $VERSION_TABLE_FILE."
    }

    private fun Set<ArchUnitRelease>.describe(): String = sorted().joinToString(",") { it.label }.ifEmpty { NO_MATCH }

    private fun OracleVerdicts.verdicts(): Map<ScenarioVerdict, Boolean> = scenarios.flatMap { scenario -> scenario.verdicts.map { (key, violated) -> ScenarioVerdict(scenario.id, key) to violated } }.toMap()

    private fun parseLensMatches(
        value: String,
        index: Int,
    ): Set<ArchUnitRelease> {
        if (value == NO_MATCH) return emptySet()
        return value.split(',').mapTo(sortedSetOf()) { label ->
            requireNotNull(ArchUnitRelease.entries.firstOrNull { it.label == label.trim() }) {
                "$VERSION_TABLE_FILE:${index + 1}: lens-matches must be $NO_MATCH or a comma-separated subset of " +
                    "${ArchUnitRelease.entries.map { it.label }}, got: $value"
            }
        }
    }
}

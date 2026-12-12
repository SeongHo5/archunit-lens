package io.github.archunitlens.inspections

/**
 * One verdict of the version table: whether ArchUnit reports [rule] as violated by [className] for class files
 * compiled with each javac version, and which of those versions ArchUnit Lens agrees with.
 *
 * [violatedByJavac] is keyed by the major version of javac; the value is `null` for a javac that does not
 * compile the scenario (`-` in the table). [lensMatchesJavac] is empty when ArchUnit Lens agrees with none of them.
 */
internal data class VersionedVerdict(
    val scenario: String,
    val rule: String,
    val className: String,
    val violatedByJavac: Map<Int, Boolean?>,
    val lensMatchesJavac: Set<Int>,
) {
    val key: ScenarioVerdict get() = ScenarioVerdict(scenario, RuleClass(rule, className))

    /** Whether the compiler version changes the verdict, as opposed to a stable control row. */
    val isVersionDependent: Boolean get() = violatedByJavac.values.filterNotNull().toSet().size > 1

    fun toEntry(): String = listOf(scenario, rule, className).plus(
        JavacMatrix.VERSIONS.map { violatedByJavac[it]?.toString() ?: JavacMatrix.NOT_COMPILED },
    ).plus(
        lensMatchesJavac.sorted().joinToString(",").ifEmpty { JavacMatrix.NO_MATCH },
    ).joinToString(" | ")
}

/** A [RuleClass] verdict qualified with the corpus scenario it belongs to. */
internal data class ScenarioVerdict(val scenario: String, val verdict: RuleClass)

/**
 * Pure logic of the javac version matrix of the ArchUnit oracle (issue #144).
 *
 * The oracle compiles the whole corpus once per javac version. A verdict that changes between versions, such
 * as the owner javac records for `Runnable.toString()`, must be listed in `version-dependent.txt` with the
 * expected value of each version, so that the oracle is the evidence for it rather than a comment.
 */
internal object JavacMatrix {
    const val VERSION_TABLE_FILE = "version-dependent.txt"
    const val NO_MATCH = "none"
    const val NOT_COMPILED = "-"
    val VERSIONS = listOf(17, 21, 25)
    private const val FIELD_SEPARATOR = '|'
    private const val COMMENT_PREFIX = "#"
    private val JAVAC_MAJOR_VERSION = Regex("""javac=(\d+)""")

    fun parseTable(lines: List<String>): List<VersionedVerdict> {
        val table = lines.withIndex()
            .filterNot { (_, line) -> line.isBlank() || line.startsWith(COMMENT_PREFIX) }
            .map { (index, line) ->
                val fields = line.split(FIELD_SEPARATOR).map { it.trim() }
                require(fields.size == 3 + VERSIONS.size + 1 && fields.none { it.isEmpty() }) {
                    "$VERSION_TABLE_FILE:${index + 1}: expected " +
                        "'scenario | rule | class | ${VERSIONS.joinToString(" | ") { "javac$it" }} | lens-matches', got: $line"
                }
                val violated = VERSIONS.indices.associate { VERSIONS[it] to parseViolated(fields[3 + it], index) }
                VersionedVerdict(fields[0], fields[1], fields[2], violated, parseLensMatches(fields.last(), index))
            }
        val repeated = table.groupingBy { it.key }.eachCount().filterValues { it > 1 }.keys
        require(repeated.isEmpty()) { "$VERSION_TABLE_FILE lists a verdict more than once: ${repeated.joinToString()}" }
        return table
    }

    /**
     * Returns one message per reason the oracle verdicts of the javac versions disagree with [table]: a file that
     * a different javac produced, a row whose verdict differs, and a verdict that differs between versions
     * without a row. A javac that skips a scenario as too old for it gives no verdict, which the table writes as `-`
     * and which counts as no difference.
     */
    fun oracleFailures(
        verdictsByJavac: Map<Int, OracleVerdicts>,
        table: List<VersionedVerdict>,
    ): List<String> {
        val failures = mutableListOf<String>()
        VERSIONS.forEach { version ->
            val toolchain = verdictsByJavac[version]?.toolchain
            val major = toolchain?.let { JAVAC_MAJOR_VERSION.find(it)?.groupValues?.get(1)?.toInt() }
            if (major != version) failures += "The javac $version verdicts were produced by '$toolchain', not by javac $version."
        }
        if (failures.isNotEmpty()) return failures

        val byVersion = VERSIONS.associateWith { version -> verdictsByJavac.getValue(version).verdicts() }
        val skippedByVersion = VERSIONS.associateWith { version -> verdictsByJavac.getValue(version).skippedScenarios }
        val allKeys = byVersion.values.flatMapTo(sortedSetOf(compareBy({ it.scenario }, { it.verdict.rule }, { it.verdict.className }))) { it.keys }
        table.forEach { row ->
            VERSIONS.forEach { version ->
                val actual = byVersion.getValue(version)[row.key]
                val expected = row.violatedByJavac.getValue(version)
                val skipped = row.scenario in skippedByVersion.getValue(version)
                if (actual != expected || (expected == null && !skipped)) {
                    failures += "javac $version: ${row.scenario} | ${row.rule} | ${row.className}: the table expects " +
                        "${expected?.let { "violated=$it" } ?: "a skipped scenario"}, the ArchUnit oracle gives " +
                        "${actual ?: if (skipped) "a skipped scenario" else "no verdict"}."
                }
            }
        }
        val listed = table.mapTo(mutableSetOf()) { it.key }
        allKeys.filter { it !in listed }.forEach { key ->
            val violated = VERSIONS.associateWith { byVersion.getValue(it)[key] }
            val compiledBy = VERSIONS.filterNot { key.scenario in skippedByVersion.getValue(it) }
            if (compiledBy.map { violated.getValue(it) }.toSet().size > 1) {
                failures += "Unlisted version-dependent verdict. List it in $VERSION_TABLE_FILE as:\n    " +
                    "${key.scenario} | ${key.verdict.rule} | ${key.verdict.className} | " +
                    "${violated.values.joinToString(" | ") { it?.toString() ?: NOT_COMPILED }} | <javac versions Lens matches>"
            }
        }
        return failures
    }

    /** Returns the javac versions whose oracle verdict equals the verdict of ArchUnit Lens for [row]. */
    fun matchingVersions(row: VersionedVerdict, lensViolated: Boolean): Set<Int> = VERSIONS.filterTo(sortedSetOf()) { row.violatedByJavac.getValue(it) == lensViolated }

    /**
     * Returns one message per row of [table] whose recorded javac matches differ from the versions ArchUnit Lens
     * actually agrees with, given the `(rule, class)` pairs it warns about per scenario.
     */
    fun lensMatchFailures(
        table: List<VersionedVerdict>,
        lensViolations: Map<String, Set<RuleClass>>,
    ): List<String> = table.mapNotNull { row ->
        val lensViolated = RuleClass(row.rule, row.className) in lensViolations.getValue(row.scenario)
        val actual = matchingVersions(row, lensViolated)
        if (actual == row.lensMatchesJavac) return@mapNotNull null
        "${row.scenario} | ${row.rule} | ${row.className}: ArchUnit Lens ${if (lensViolated) "warns" else "is silent"}, which matches " +
            "javac ${actual.joinToString(",").ifEmpty { NO_MATCH }}, but the table lists " +
            "${row.lensMatchesJavac.joinToString(",").ifEmpty { NO_MATCH }}. Update the last column of $VERSION_TABLE_FILE."
    }

    /** Describes, per row, the javac versions ArchUnit Lens matches; printed so that a passing run shows them. */
    fun summary(table: List<VersionedVerdict>): String = table.filter { it.isVersionDependent }.joinToString("\n") { row ->
        "  ${row.scenario} ${row.rule} ${row.className}: " +
            VERSIONS.joinToString(" ") { "javac$it=${row.violatedByJavac.getValue(it) ?: NOT_COMPILED}" } +
            "; ArchUnit Lens matches javac ${row.lensMatchesJavac.sorted().joinToString(",").ifEmpty { NO_MATCH }}"
    }

    private fun OracleVerdicts.verdicts(): Map<ScenarioVerdict, Boolean> = scenarios.flatMap { scenario -> scenario.verdicts.map { (key, violated) -> ScenarioVerdict(scenario.id, key) to violated } }.toMap()

    private fun parseViolated(value: String, index: Int): Boolean? {
        if (value == NOT_COMPILED) return null
        require(value == "true" || value == "false") {
            "$VERSION_TABLE_FILE:${index + 1}: expected true, false, or $NOT_COMPILED, got: $value"
        }
        return value.toBoolean()
    }

    private fun parseLensMatches(value: String, index: Int): Set<Int> {
        if (value == NO_MATCH) return emptySet()
        val versions = value.split(',').map { it.trim().toIntOrNull() }
        require(versions.none { it == null || it !in VERSIONS }) {
            "$VERSION_TABLE_FILE:${index + 1}: lens-matches must be $NO_MATCH or a comma-separated subset of $VERSIONS, got: $value"
        }
        return versions.filterNotNull().toSortedSet()
    }
}

package io.github.archunitlens.inspections

/**
 * A rule and the class it is evaluated for; the unit both ArchUnit and ArchUnit Lens give a verdict for.
 *
 * [className] is the JVM binary name of the class, such as `com.example.Outer$Inner`.
 */
internal data class RuleClass(val rule: String, val className: String)

/**
 * Verdicts real ArchUnit gives for one corpus scenario: whether each rule is violated by each class.
 *
 * [emptyShouldRules] names the rules whose `that()` clause selects no class. ArchUnit fails such a rule as
 * a whole and blames no class, so every class verdict of it is `false`. [emptyLayers] maps each layer rule to the names of
 * the layers that ArchUnit reports as empty, a violation that blames no class either.
 *
 * [descriptions] maps each rule to ArchUnit's rule description, `ArchRule.getDescription()`, which ends with
 * `, because <reason>` for a rule with `because(...)`. [violationMessages] maps each violated `(rule, class)` to the
 * descriptions of ArchUnit's violation events attributed to the class, sorted, with the line number of every source
 * location `(File.java:line)` dropped.
 *
 * [ruleErrors] maps each rule that ArchUnit cannot evaluate to the message of the exception, such as a `theClass(...)`
 * rule for a class that is not imported. It blames no class, so every class verdict of it is `false`.
 */
internal data class OracleScenario(
    val id: String,
    val verdicts: Map<RuleClass, Boolean>,
    val emptyShouldRules: Set<String> = emptySet(),
    val emptyLayers: Map<String, Set<String>> = emptyMap(),
    val descriptions: Map<String, String> = emptyMap(),
    val violationMessages: Map<RuleClass, List<String>> = emptyMap(),
    val ruleErrors: Map<String, String> = emptyMap(),
) {
    val rules: Set<String> = verdicts.keys.mapTo(sortedSetOf()) { it.rule }
    val classNames: Set<String> = verdicts.keys.mapTo(sortedSetOf()) { it.className }
}

/**
 * Parsed output of the `generateArchUnitOracleVerdicts` Gradle task.
 *
 * [toolchain] names the ArchUnit and javac versions that produced the verdicts. [skippedScenarios] names the
 * scenarios that need a newer javac than the one that produced them, so they have no verdicts.
 * [packageIdentifiers] maps every identifier of `package-identifiers.txt`, in file order, to null when
 * ArchUnit's `PackageMatcher.of` accepts it and to the exception detail when it throws.
 * [generatedPackagePatterns] are the identifiers that the oracle generates from [generatedPackageSeed], in index
 * order, with ArchUnit's results. [importOptions] maps every class file location of `import-option-locations.txt`, in
 * file order, to what each built-in `ImportOption` class, by simple name, decides for it.
 */
internal data class OracleVerdicts(
    val toolchain: String,
    val scenarios: List<OracleScenario>,
    val skippedScenarios: Set<String> = emptySet(),
    val packageIdentifiers: Map<String, String?> = emptyMap(),
    val generatedPackageSeed: Long? = null,
    val generatedPackagePatterns: List<GeneratedPackagePattern> = emptyList(),
    val importOptions: Map<String, Map<String, Boolean>> = emptyMap(),
)

/**
 * A package identifier that the oracle generated as case [index], with ArchUnit's results: [rejection] is the
 * exception detail of `PackageMatcher.of`, or null when it accepts [identifier], and [matches] maps each generated
 * package name to the result of `PackageMatcher.matches`. A rejected identifier has no package names.
 */
internal data class GeneratedPackagePattern(
    val index: Int,
    val identifier: String,
    val rejection: String?,
    val matches: Map<String, Boolean>,
)

/** Direction in which an ArchUnit Lens verdict differs from the ArchUnit verdict. */
internal enum class OracleDifferenceKind(val label: String) {
    /** ArchUnit Lens warns, ArchUnit passes: a false positive. */
    LENS_ONLY("lens-only"),

    /** ArchUnit reports a violation, ArchUnit Lens stays silent: a false negative. */
    ARCHUNIT_ONLY("archunit-only"),
}

/** One `(rule, class)` verdict of a scenario on which ArchUnit Lens and ArchUnit disagree. */
internal data class OracleDifference(
    val scenario: String,
    val rule: String,
    val className: String,
    val kind: OracleDifferenceKind,
) {
    /** The line that lists this difference in the known-differences file, without its reason. */
    fun toEntry(): String = listOf(scenario, rule, className, kind.label).joinToString(" | ")
}

/** A documented [difference] with the one-line [reason] recorded for it. */
internal data class KnownOracleDifference(
    val difference: OracleDifference,
    val reason: String,
)

/**
 * Pure comparison logic of the ArchUnit oracle differential tests.
 *
 * It parses the oracle verdicts and the known-differences list, and decides which differences fail a
 * scenario: every difference that is not listed, and every listed difference that no longer occurs.
 */
internal object ArchUnitOracleComparison {
    const val KNOWN_DIFFERENCES_FILE = "known-differences.txt"
    private const val FIELD_SEPARATOR = '|'
    private const val COMMENT_PREFIX = "#"
    private const val TOOLCHAIN_PREFIX = "# archunit="
    private const val EMPTY_SHOULD_MARKER = "empty-should"
    private const val EMPTY_LAYER_MARKER = "empty-layer"
    private const val REQUIRES_JAVAC_MARKER = "requires-javac"
    private const val PACKAGE_IDENTIFIER_MARKER = "package-identifier"
    private const val GENERATED_PACKAGE_SEED_MARKER = "generated-package-seed"
    private const val GENERATED_PACKAGE_PATTERN_MARKER = "generated-package-pattern"
    private const val GENERATED_PACKAGE_MATCH_MARKER = "generated-package-match"
    private const val IMPORT_OPTION_MARKER = "import-option"
    private const val RULE_DESCRIPTION_MARKER = "rule-description"
    private const val VIOLATION_MESSAGE_MARKER = "violation-message"
    private const val RULE_ERROR_MARKER = "rule-error"

    fun parseVerdicts(lines: List<String>): OracleVerdicts {
        val verdictsByScenario = linkedMapOf<String, MutableMap<RuleClass, Boolean>>()
        val emptyShouldRules = mutableMapOf<String, MutableSet<String>>()
        val emptyLayers = mutableMapOf<String, MutableMap<String, MutableSet<String>>>()
        val descriptions = mutableMapOf<String, MutableMap<String, String>>()
        val violationMessages = mutableMapOf<String, MutableMap<RuleClass, MutableList<String>>>()
        val ruleErrors = mutableMapOf<String, MutableMap<String, String>>()
        val skippedScenarios = sortedSetOf<String>()
        val packageIdentifiers = linkedMapOf<String, String?>()
        var generatedSeed: Long? = null
        val generatedPatterns = mutableListOf<GeneratedPackagePattern>()
        val generatedMatches = mutableMapOf<Int, MutableMap<String, Boolean>>()
        val importOptions = linkedMapOf<String, MutableMap<String, Boolean>>()
        lines.filterNot { it.isBlank() || it.startsWith(COMMENT_PREFIX) }.forEach { line ->
            val fields = line.split('\t')
            when (fields[0]) {
                RULE_DESCRIPTION_MARKER -> {
                    require(fields.size == 4 && fields[1].isNotEmpty() && fields[2].isNotEmpty() && fields[3].isQuoted()) {
                        "Malformed oracle rule description line: $line"
                    }
                    val previous = descriptions.getOrPut(fields[1], ::mutableMapOf).put(fields[2], fields[3].unquoted().unescaped())
                    require(previous == null) { "Duplicate oracle rule description line: $line" }
                    return@forEach
                }
                RULE_ERROR_MARKER -> {
                    require(fields.size == 4 && fields[1].isNotEmpty() && fields[2].isNotEmpty() && fields[3].isQuoted()) {
                        "Malformed oracle rule error line: $line"
                    }
                    val previous = ruleErrors.getOrPut(fields[1], ::mutableMapOf).put(fields[2], fields[3].unquoted().unescaped())
                    require(previous == null) { "Duplicate oracle rule error line: $line" }
                    return@forEach
                }
                VIOLATION_MESSAGE_MARKER -> {
                    require(fields.size == 5 && fields.subList(1, 4).none { it.isEmpty() } && fields[4].isQuoted()) {
                        "Malformed oracle violation message line: $line"
                    }
                    violationMessages.getOrPut(fields[1], ::mutableMapOf).getOrPut(RuleClass(fields[2], fields[3]), ::mutableListOf) +=
                        fields[4].unquoted().unescaped()
                    return@forEach
                }
                EMPTY_LAYER_MARKER -> {
                    require(fields.size == 4 && fields[1].isNotEmpty() && fields[2].isNotEmpty() && fields[3].isQuoted()) {
                        "Malformed oracle empty layer line: $line"
                    }
                    emptyLayers.getOrPut(fields[1], ::mutableMapOf).getOrPut(fields[2], ::mutableSetOf) += fields[3].unquoted().unescaped()
                    return@forEach
                }
                IMPORT_OPTION_MARKER -> {
                    require(fields.size == 4 && fields[1].isQuoted() && fields[2].isNotEmpty() && fields[3] in setOf("true", "false")) {
                        "Malformed oracle import option line: $line"
                    }
                    val previous = importOptions.getOrPut(fields[1].unquoted(), ::linkedMapOf).put(fields[2], fields[3].toBoolean())
                    require(previous == null) { "Duplicate oracle import option line: $line" }
                    return@forEach
                }
                GENERATED_PACKAGE_SEED_MARKER -> {
                    require(fields.size == 2 && generatedSeed == null) { "Malformed or repeated oracle seed line: $line" }
                    generatedSeed = requireNotNull(fields[1].toLongOrNull()) { "Malformed oracle seed line: $line" }
                    return@forEach
                }
                GENERATED_PACKAGE_PATTERN_MARKER -> {
                    val accepted = fields.size == 4 && fields[3] == "accepted"
                    val rejected = fields.size == 5 && fields[3] == "rejected" && fields[4].isNotEmpty()
                    require(fields[1].toIntOrNull() == generatedPatterns.size && fields[2].isQuoted() && (accepted || rejected)) {
                        "Malformed or out-of-order generated package identifier line: $line"
                    }
                    generatedPatterns += GeneratedPackagePattern(
                        index = generatedPatterns.size,
                        identifier = fields[2].unquoted(),
                        rejection = if (rejected) fields[4] else null,
                        matches = generatedMatches.getOrPut(generatedPatterns.size, ::linkedMapOf),
                    )
                    return@forEach
                }
                GENERATED_PACKAGE_MATCH_MARKER -> {
                    val pattern = fields.getOrNull(1)?.toIntOrNull()?.let(generatedPatterns::getOrNull)
                    require(fields.size == 4 && pattern != null && pattern.rejection == null && fields[2].isQuoted() && fields[3] in setOf("true", "false")) {
                        "Malformed generated package match line: $line"
                    }
                    val previous = generatedMatches.getValue(pattern.index).put(fields[2].unquoted(), fields[3].toBoolean())
                    require(previous == null) { "Duplicate generated package match line: $line" }
                    return@forEach
                }
            }
            if (fields.size == 3 && fields[0] == EMPTY_SHOULD_MARKER) {
                emptyShouldRules.getOrPut(fields[1], ::mutableSetOf) += fields[2]
                return@forEach
            }
            if (fields.size == 3 && fields[0] == REQUIRES_JAVAC_MARKER) {
                skippedScenarios += fields[1]
                return@forEach
            }
            if (fields[0] == PACKAGE_IDENTIFIER_MARKER) {
                val accepted = fields.size == 3 && fields[2] == "accepted"
                val rejected = fields.size == 4 && fields[2] == "rejected" && fields[3].isNotEmpty()
                require(fields[1].length >= 2 && fields[1].startsWith('"') && fields[1].endsWith('"') && (accepted || rejected)) {
                    "Malformed oracle package identifier line: $line"
                }
                val identifier = fields[1].substring(1, fields[1].length - 1)
                require(identifier !in packageIdentifiers) { "Duplicate oracle package identifier line: $line" }
                packageIdentifiers[identifier] = if (rejected) fields[3] else null
                return@forEach
            }
            require(fields.size == 4 && fields[3] in setOf("true", "false")) { "Malformed oracle verdict line: $line" }
            val (scenario, rule, className, violated) = fields
            val previous = verdictsByScenario.getOrPut(scenario, ::linkedMapOf).put(RuleClass(rule, className), violated.toBoolean())
            require(previous == null) { "Duplicate oracle verdict line: $line" }
        }
        return OracleVerdicts(
            toolchain = lines.firstOrNull { it.startsWith(TOOLCHAIN_PREFIX) }?.removePrefix("# ") ?: "unknown toolchain",
            scenarios = verdictsByScenario.map { (id, verdicts) ->
                OracleScenario(
                    id,
                    verdicts,
                    emptyShouldRules[id].orEmpty(),
                    emptyLayers[id].orEmpty(),
                    descriptions[id].orEmpty(),
                    violationMessages[id].orEmpty(),
                    ruleErrors[id].orEmpty(),
                )
            },
            skippedScenarios = skippedScenarios,
            packageIdentifiers = packageIdentifiers,
            generatedPackageSeed = generatedSeed,
            generatedPackagePatterns = generatedPatterns,
            importOptions = importOptions,
        )
    }

    private fun String.isQuoted(): Boolean = length >= 2 && startsWith('"') && endsWith('"')

    private fun String.unquoted(): String = substring(1, length - 1)

    /** Reverses the escapes of the oracle's quoted texts: `\\`, `\t`, `\n`, and `\r`. */
    private fun String.unescaped(): String = buildString(length) {
        var index = 0
        while (index < this@unescaped.length) {
            val char = this@unescaped[index]
            if (char != '\\') {
                append(char)
                index++
                continue
            }
            append(
                when (val escaped = this@unescaped.getOrNull(index + 1)) {
                    '\\' -> '\\'
                    't' -> '\t'
                    'n' -> '\n'
                    'r' -> '\r'
                    else -> throw IllegalArgumentException("Unknown escape \\$escaped in oracle text: ${this@unescaped}")
                },
            )
            index += 2
        }
    }

    fun parseKnownDifferences(lines: List<String>): List<KnownOracleDifference> {
        val known = lines.withIndex()
            .filterNot { (_, line) -> line.isBlank() || line.startsWith(COMMENT_PREFIX) }
            .map { (index, line) ->
                val fields = line.split(FIELD_SEPARATOR, limit = 5).map { it.trim() }
                val kind = OracleDifferenceKind.entries.firstOrNull { it.label == fields.getOrNull(3) }
                require(fields.size == 5 && fields.none { it.isEmpty() } && kind != null) {
                    "$KNOWN_DIFFERENCES_FILE:${index + 1}: expected " +
                        "'scenario | rule | class | ${OracleDifferenceKind.entries.joinToString("/") { it.label }} | reason', got: $line"
                }
                KnownOracleDifference(OracleDifference(fields[0], fields[1], fields[2], kind), reason = fields[4])
            }
        val repeated = known.groupingBy { with(it.difference) { "$scenario | $rule | $className" } }.eachCount().filterValues { it > 1 }.keys
        require(repeated.isEmpty()) { "$KNOWN_DIFFERENCES_FILE lists a verdict more than once: ${repeated.joinToString()}" }
        return known
    }

    /** Returns every verdict of [scenario] that differs from the classes ArchUnit Lens warns about. */
    fun differences(
        scenario: OracleScenario,
        lensViolations: Set<RuleClass>,
    ): Set<OracleDifference> {
        val archUnitOnly = scenario.verdicts
            .filter { (verdict, violated) -> violated && verdict !in lensViolations }
            .keys
            .map { OracleDifference(scenario.id, it.rule, it.className, OracleDifferenceKind.ARCHUNIT_ONLY) }
        val lensOnly = lensViolations
            .filter { scenario.verdicts[it] != true }
            .map { OracleDifference(scenario.id, it.rule, it.className, OracleDifferenceKind.LENS_ONLY) }
        return (archUnitOnly + lensOnly).toSet()
    }

    /**
     * Returns one message per reason [scenario] fails: a difference missing from [known], or an entry of
     * [known] for this scenario that no longer occurs. An empty result means the scenario passes.
     */
    fun failures(
        scenario: OracleScenario,
        actual: Set<OracleDifference>,
        known: List<KnownOracleDifference>,
    ): List<String> {
        val listed = known.filter { it.difference.scenario == scenario.id }.mapTo(mutableSetOf()) { it.difference }
        val unlisted = (actual - listed).sortedBy { it.toEntry() }.map { difference ->
            val verdict = scenario.verdicts[RuleClass(difference.rule, difference.className)]
            "Unlisted difference: ArchUnit ${verdict.describe()}, ArchUnit Lens " +
                "${if (difference.kind == OracleDifferenceKind.LENS_ONLY) "warns" else "is silent"}. " +
                "Fix the verdict, or list it in $KNOWN_DIFFERENCES_FILE as:\n" +
                "    ${difference.toEntry()} | <one-line reason>"
        }
        val stale = (listed - actual).sortedBy { it.toEntry() }.map { difference ->
            "Stale known difference: it no longer occurs. Remove or correct its entry in $KNOWN_DIFFERENCES_FILE:\n" +
                "    ${difference.toEntry()}"
        }
        return unlisted + stale
    }

    /**
     * Returns the synthetic switch map class that javac compiled for the top-level class [topLevelClass]: the class of
     * [compiledClasses] named `<topLevelClass>$<number>` that none of the [sourceClasses] of the same top-level class
     * stands for, or null when javac compiled none. javac generates at most one such class per top-level class
     * (`Lower.outerCacheClass`) and numbers it after the anonymous classes of the top-level class.
     */
    fun switchMapClass(
        topLevelClass: String,
        compiledClasses: Set<String>,
        sourceClasses: Set<String>,
    ): String? {
        val prefix = "$topLevelClass$"
        val candidates = compiledClasses.filter { name ->
            name.startsWith(prefix) && name.length > prefix.length && name.substring(prefix.length).all(Char::isDigit) && name !in sourceClasses
        }
        require(candidates.size <= 1) { "javac compiled more than one class without source for $topLevelClass: $candidates" }
        return candidates.singleOrNull()
    }

    /** Returns the entries of [known] that name a scenario outside [scenarioIds]. */
    fun orphans(
        known: List<KnownOracleDifference>,
        scenarioIds: Set<String>,
    ): List<OracleDifference> = known.map { it.difference }.filter { it.scenario !in scenarioIds }

    private fun Boolean?.describe(): String = when (this) {
        true -> "reports a violation"
        false -> "passes"
        null -> "has no such class in the compiled scenario"
    }
}

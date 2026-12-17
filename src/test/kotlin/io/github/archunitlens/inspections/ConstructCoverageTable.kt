package io.github.archunitlens.inspections

import java.io.File

/** A Java language construct of the code under inspection, such as a record or an anonymous class. */
internal data class ConstructRow(
    val id: String,
    val description: String,
    /** Must be found in the target sources of every scenario that covers a cell of this row. */
    val sourcePattern: Regex,
)

/** A rule family, such as class names or dependencies. */
internal data class ConstructColumn(
    val id: String,
    val description: String,
    /** Must be found in the `ArchitectureRules.java` of every scenario that covers a cell of this column. */
    val rulePattern: Regex,
)

/** One `cell` line of the table, kept unparsed so that an empty value can be reported instead of rejected. */
internal data class ConstructCell(
    val row: String,
    val column: String,
    val value: String,
    val line: Int,
) {
    val notApplicableReason: String? get() = value.takeIf { it.startsWith(NOT_APPLICABLE_PREFIX) }?.removePrefix(NOT_APPLICABLE_PREFIX)?.trim()

    val scenarios: List<String> get() = if (notApplicableReason != null) emptyList() else value.split(',').map { it.trim() }

    companion object {
        const val NOT_APPLICABLE_PREFIX = "n/a:"
    }
}

internal data class ConstructCoverage(
    val rows: List<ConstructRow>,
    val columns: List<ConstructColumn>,
    val cells: List<ConstructCell>,
)

/**
 * The "Java language construct x rule family" table of the ArchUnit oracle corpus (`construct-coverage.txt`).
 *
 * Every row x column cell must either name oracle scenarios that cover it or say why the combination does not
 * exist, so that adding a row or a column without filling its cells fails the build.
 */
internal object ConstructCoverageTable {
    const val FILE = "construct-coverage.txt"
    private const val COMMENT_PREFIX = "#"
    private const val RULES_FILE_NAME = "ArchitectureRules.java"
    private const val FIELD_SEPARATOR = '|'
    private const val DEFINITION_FIELDS = 4

    fun parse(lines: List<String>): ConstructCoverage {
        val rows = mutableListOf<ConstructRow>()
        val columns = mutableListOf<ConstructColumn>()
        val cells = mutableListOf<ConstructCell>()
        lines.withIndex().filterNot { (_, line) -> line.isBlank() || line.startsWith(COMMENT_PREFIX) }.forEach { (index, line) ->
            val number = index + 1
            val fields = line.split(FIELD_SEPARATOR, limit = DEFINITION_FIELDS).map { it.trim() }
            val kind = fields.first()
            require(kind in setOf("row", "column", "cell") && fields.size >= 3) { "$FILE:$number: expected a row, column or cell line, got: $line" }
            when (kind) {
                "cell" -> cells += ConstructCell(fields[1], fields[2], fields.getOrElse(3) { "" }, number)
                else -> {
                    require(fields.size == DEFINITION_FIELDS && fields.none { it.isEmpty() }) {
                        "$FILE:$number: expected '$kind | <id> | <description> | <regex>', got: $line"
                    }
                    val pattern = requireNotNull(runCatching { Regex(fields[3]) }.getOrNull()) { "$FILE:$number: invalid regular expression: ${fields[3]}" }
                    if (kind == "row") rows += ConstructRow(fields[1], fields[2], pattern) else columns += ConstructColumn(fields[1], fields[2], pattern)
                }
            }
        }
        require(rows.map { it.id }.distinct().size == rows.size) { "$FILE lists a row more than once" }
        require(columns.map { it.id }.distinct().size == columns.size) { "$FILE lists a column more than once" }
        return ConstructCoverage(rows, columns, cells)
    }

    /**
     * Returns one message per reason [table] is not a complete, correct coverage table: a row x column cell that is
     * missing, listed twice, or empty; a cell of an unknown row or column; and a scenario of [scenariosRoot] that is
     * absent, has no `ArchitectureRules.java`, or does not contain the construct of its row or a rule of its column.
     */
    fun problems(table: ConstructCoverage, scenariosRoot: File): List<String> {
        val problems = mutableListOf<String>()
        val rowsById = table.rows.associateBy { it.id }
        val columnsById = table.columns.associateBy { it.id }
        table.cells.filter { it.row !in rowsById || it.column !in columnsById }.forEach {
            problems += "$FILE:${it.line}: cell ${it.row} x ${it.column} names a row or column that is not defined."
        }
        for (row in table.rows) {
            for (column in table.columns) {
                val cells = table.cells.filter { it.row == row.id && it.column == column.id }
                val label = "Cell ${row.id} x ${column.id}"
                when {
                    cells.isEmpty() -> problems += "$label is missing. Add 'cell | ${row.id} | ${column.id} | <scenario> or n/a: <reason>' to $FILE."
                    cells.size > 1 -> problems += "$label is listed ${cells.size} times (lines ${cells.joinToString { it.line.toString() }})."
                    else -> problems += cellProblems(label, cells.single(), row, column, scenariosRoot)
                }
            }
        }
        return problems
    }

    private fun cellProblems(
        label: String,
        cell: ConstructCell,
        row: ConstructRow,
        column: ConstructColumn,
        scenariosRoot: File,
    ): List<String> {
        cell.notApplicableReason?.let { reason ->
            return if (reason.isEmpty()) listOf("$label is not applicable without a reason.") else emptyList()
        }
        val scenarios = cell.scenarios
        if (scenarios.any { it.isEmpty() }) return listOf("$label is empty. Name a scenario or write 'n/a: <reason>'.")
        return buildList {
            scenarios.groupBy { it }.filterValues { it.size > 1 }.keys.forEach { add("$label names scenario $it more than once.") }
            scenarios.distinct().forEach { scenario ->
                val directory = scenariosRoot.resolve(scenario)
                val rules = directory.resolve(RULES_FILE_NAME)
                if (!rules.isFile) {
                    add("$label names scenario $scenario, which has no $RULES_FILE_NAME under $scenariosRoot.")
                    return@forEach
                }
                val targets = directory.walkTopDown().filter { it.isFile && it.extension == "java" && it.name != RULES_FILE_NAME }.sortedBy { it.path }.toList()
                val sources = targets.joinToString("\n") { "// file: ${it.name}\n${it.readText()}" }
                if (row.sourcePattern.find(sources) == null) add("$label names scenario $scenario, whose sources hold no ${row.description} (${row.sourcePattern}).")
                if (column.rulePattern.find(rules.readText()) == null) add("$label names scenario $scenario, whose rules are no ${column.description} rule (${column.rulePattern}).")
            }
        }
    }
}

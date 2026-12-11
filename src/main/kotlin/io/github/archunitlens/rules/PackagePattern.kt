package io.github.archunitlens.rules

import com.intellij.openapi.progress.ProgressManager
import java.util.regex.PatternSyntaxException

/**
 * ArchUnit package identifier, such as `..domain..`, `..service.*`, or `com.example.(*)..`, compiled once into
 * the regular expression that ArchUnit 1.4.1 `PackageMatcher` matches package names with.
 *
 * Capturing groups such as `(*)` and `(**)` only decide whether a package matches; their values are not exposed.
 */
class PackagePattern private constructor(
    val identifier: String,
    private val regex: Regex,
) {
    /**
     * Returns whether the whole [packageName] matches, like `PackageMatcher.matches`.
     *
     * Valid identifiers such as `*..*..*..x` can backtrack for seconds on long package names, so matching checks
     * for cancellation while the regular expression reads [packageName].
     *
     * @throws com.intellij.openapi.progress.ProcessCanceledException when the current progress is canceled
     */
    fun matches(packageName: String): Boolean = regex.matches(CancelableCharSequence(packageName))

    override fun toString(): String = identifier

    companion object {
        /**
         * Returns why ArchUnit rejects [identifier] when a rule is created, or `null` when [of] accepts it.
         */
        fun invalidReason(identifier: String): String? = validationFailure(identifier) ?: try {
            Regex(convertToRegex(identifier))
            null
        } catch (exception: PatternSyntaxException) {
            exception.description
        }

        /** Returns whether [identifier] is a package identifier that ArchUnit accepts. */
        fun isSupported(identifier: String): Boolean = invalidReason(identifier) == null

        /**
         * Compiles [identifier] once for repeated matching.
         *
         * @throws IllegalArgumentException when [invalidReason] rejects [identifier]
         */
        fun of(identifier: String): PackagePattern {
            validationFailure(identifier)?.let { throw IllegalArgumentException(it) }
            return PackagePattern(identifier, Regex(convertToRegex(identifier)))
        }
    }
}

private const val READS_PER_CANCELLATION_CHECK = 1024

/**
 * Reads [text] for one regular expression match and calls [ProgressManager.checkCanceled] after every
 * [READS_PER_CANCELLATION_CHECK] character reads, so short matches never reach the check. Without a progress
 * indicator or an application, the check returns immediately.
 */
private class CancelableCharSequence(
    private val text: String,
) : CharSequence {
    private var reads = 0

    override val length: Int
        get() = text.length

    override fun get(index: Int): Char {
        if (++reads % READS_PER_CANCELLATION_CHECK == 0) {
            ProgressManager.checkCanceled()
        }
        return text[index]
    }

    override fun subSequence(
        startIndex: Int,
        endIndex: Int,
    ): CharSequence = text.subSequence(startIndex, endIndex)

    override fun toString(): String = text
}

// Ported from `validate` and `convertToRegex` of `com.tngtech.archunit.core.domain.PackageMatcher` in ArchUnit 1.4.1
// (https://github.com/TNG/ArchUnit/blob/v1.4.1/archunit/src/main/java/com/tngtech/archunit/core/domain/PackageMatcher.java),
// Copyright 2014-2025 TNG Technology Consulting GmbH, licensed under the Apache License, Version 2.0.
// Keep `\w` ASCII-only like 1.4.1: it excludes non-ASCII and `$` package segments from `..` and `*` matches.
private const val OPT_LETTERS_AT_START = """(?:^\w*)?"""
private const val OPT_LETTERS_AT_END = """(?:\w*$)?"""
private const val ARBITRARY_PACKAGES = """\.(?:\w+\.)*"""
private const val TWO_DOTS_REGEX = "(?:$OPT_LETTERS_AT_START$ARBITRARY_PACKAGES$OPT_LETTERS_AT_END)?"

private const val TWO_STAR_CAPTURE_LITERAL = "(**)"
private const val TWO_STAR_CAPTURE_REGEX = """(\w+(?:\.\w+)*)"""
private const val TWO_STAR_REGEX_MARKER = "#%#%#"

private val ALTERNATION_BRACKETS = Regex("""\[(.*?)]""")
private val ILLEGAL_ALTERNATION_PATTERN = Regex("""\[[^|]*]""")
private val ILLEGAL_NESTED_GROUP_PATTERN = Regex(
    nestedGroupRegex('(', ')', '(') +
        "|" + nestedGroupRegex('(', ')', '[') +
        "|" + nestedGroupRegex('[', ']', '(') +
        "|" + nestedGroupRegex('[', ']', '['),
)

private val PACKAGE_CONTROL_SYMBOLS = setOf('*', '(', ')', '.', '|', '[', ']')

private fun validationFailure(identifier: String): String? = when {
    identifier.contains("...") -> "Package Identifier may not contain more than two '.' in a row"
    identifier.replace(TWO_STAR_CAPTURE_LITERAL, "").contains("**") ->
        "Package Identifier may not contain more than one '*' in a row"
    identifier.contains("(..)") -> "Package Identifier does not support capturing via (..), use (**) instead"
    ILLEGAL_ALTERNATION_PATTERN.containsMatchIn(identifier) ->
        "Package Identifier does not allow alternation brackets '[]' without specifying any alternative via '|' inside"
    containsToplevelAlternation(identifier) -> "Package Identifier only supports '|' inside of '[]' or '()'"
    ILLEGAL_NESTED_GROUP_PATTERN.containsMatchIn(identifier) ->
        "Package Identifier does not support nesting '()' or '[]' within other '()' or '[]'"
    identifier.any { !Character.isJavaIdentifierPart(it) && it !in PACKAGE_CONTROL_SYMBOLS } ->
        "Package Identifier '$identifier' may only consist of valid java identifier parts or the symbols '.)(*'"
    else -> null
}

private fun containsToplevelAlternation(identifier: String): Boolean = identifier.indices
    .filter { identifier[it] == '|' }
    .map { alternationIndex -> identifier.substring(0, alternationIndex) }
    .any { beforeAlternation ->
        sameNumberOfOccurrences(beforeAlternation, '(', ')') && sameNumberOfOccurrences(beforeAlternation, '[', ']')
    }

private fun sameNumberOfOccurrences(
    string: String,
    first: Char,
    second: Char,
): Boolean = string.count { it == first } == string.count { it == second }

private fun convertToRegex(identifier: String): String = identifier
    .replace(ALTERNATION_BRACKETS, "(?:\$1)") // replacing all '[..|..]' with '(?:..|..)'
    .replace(TWO_STAR_CAPTURE_LITERAL, TWO_STAR_REGEX_MARKER)
    .replace("*", """\w+""")
    .replace(".", """\.""")
    .replace(TWO_STAR_REGEX_MARKER, TWO_STAR_CAPTURE_REGEX)
    .replace("""\.\.""", TWO_DOTS_REGEX)

private fun nestedGroupRegex(
    outerOpeningChar: Char,
    outerClosingChar: Char,
    nestedOpeningChar: Char,
): String = "\\" + outerOpeningChar + "[^" + outerClosingChar + "]*\\" + nestedOpeningChar

package io.github.archunitlens.rules

/**
 * Package identifiers with the result of ArchUnit 1.4.1 `PackageMatcher`, the `archunit` version in
 * `gradle/libs.versions.toml`: [ACCEPTED] creates a matcher, and [REJECTED] throws `IllegalArgumentException` with
 * the given detail when the rule is created. Shared by the tests of [PackagePattern] and of the rule lint, so that the
 * identifiers the rule lint reports are compared with the same ArchUnit results.
 */
object ArchUnitPackageIdentifiers {
    val ACCEPTED: List<String> = listOf(
        "com.example.service",
        "..domain..",
        "..controller",
        "org.springframework.web..",
        "..service.*",
        "com.example.(*)..",
        "..[api|web]..",
        "com..service",
        "com.*.service",
        "com.example..service",
        "com..example..service",
        "com.(*)",
        ".com.example",
        "com.(**)",
        "com.*(**)",
        "com.()",
        "com.(|)",
        "com.[|]",
        "pack.[a.c|b*].d",
        "[..|x]",
        "한글..",
        "a\$b..",
        "..",
        "*",
        "",
    )

    val REJECTED: Map<String, String> = linkedMapOf(
        "..." to "Package Identifier may not contain more than two '.' in a row",
        "com...service" to "Package Identifier may not contain more than two '.' in a row",
        "com.**.service" to "Package Identifier may not contain more than one '*' in a row",
        "(..)" to "Package Identifier does not support capturing via (..), use (**) instead",
        "com.(..).service" to "Package Identifier does not support capturing via (..), use (**) instead",
        "[]" to "Package Identifier does not allow alternation brackets '[]' without specifying any alternative via '|' inside",
        "com.[service].impl" to
            "Package Identifier does not allow alternation brackets '[]' without specifying any alternative via '|' inside",
        "com.service|impl" to "Package Identifier only supports '|' inside of '[]' or '()'",
        "com.(a|[b|c])" to "Package Identifier does not support nesting '()' or '[]' within other '()' or '[]'",
        "com.ex-ample" to "Package Identifier 'com.ex-ample' may only consist of valid java identifier parts or the symbols '.)(*'",
        // `validate` accepts these, but ArchUnit then fails to compile the converted regular expression.
        "com.(service" to "Unclosed group",
        "(" to "Unclosed group",
        "com.service)" to "Unmatched closing ')'",
        "com.[a|b" to "Unclosed character class",
    )
}

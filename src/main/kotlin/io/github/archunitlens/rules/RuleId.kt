package io.github.archunitlens.rules

/**
 * Identity of one `@ArchTest` declaration: the JVM binary name of its declaring class, the kind of the member, and its
 * name. ArchUnit's JUnit 5 engine builds the unique id of a rule from the same parts (its `class`, `field`, and `method`
 * segments, the class segment holding `Class.getName()`).
 *
 * The id belongs to the declaration, not to the test classes that run it: a rule that several classes include through
 * `ArchTests.in(...)` has the id of the class that declares it. It holds only strings, so it stays valid across edits
 * that keep the class and member names, and across PSI reloads.
 *
 * An id identifies a declaration within one classpath, not within the project: two modules can each declare a class of
 * the same binary name with a rule of the same name, and [declaringClass] is `null` for a member of a local or
 * anonymous class, which has no stable binary name. Key project-wide state by the declaring file together with the id;
 * an id without a class matches no execution path.
 */
data class RuleId(
    val declaringClass: String?,
    val kind: RuleMemberKind,
    val name: String,
) {
    /**
     * The name under which the rule is shown: the declaring class without its package, nested classes joined with `.`
     * as in source, then the member, with `()` for a method (`Outer.Inner.rule`, `Rules.check()`). A member whose class
     * has no binary name is shown by its name alone.
     *
     * The label is for display only and is not unique. A `$` that is part of a class's own name is shown as `.` too,
     * because the binary name does not tell it apart from a nesting separator; [declaringClass] keeps the exact name.
     */
    val label: String
        get() = declaringClass?.let { labelWith(it.substringAfterLast('.')) } ?: name

    /**
     * [label] with the package of the declaring class in front (`com.example.Outer.Inner.rule`). For a class in the
     * default package it equals [label], and a member whose class has no binary name is shown by its name alone.
     */
    val qualifiedLabel: String
        get() = declaringClass?.let(::labelWith) ?: name

    private fun labelWith(className: String): String {
        val member = if (kind == RuleMemberKind.METHOD) "$name()" else name
        return "${className.replace('$', '.')}.$member"
    }
}

/**
 * The names under which [ids] are shown together, by id: the [RuleId.label] of an id whose label no other of the
 * distinct [ids] has, otherwise its [RuleId.qualifiedLabel]. So rule classes of the same simple name in different
 * packages are told apart, and every other rule keeps its short name.
 *
 * Equal ids get the same name: a class of the same binary name declared in two files (in two modules), or members of
 * the same name in local or anonymous classes. The user then sees two entries of the same text: two Rule Overview rows
 * that select and open their own files, or a warning that names both rules but whose Alt+Enter popup shows only one
 * "Go to ArchUnit rule" fix, because the platform merges fixes of the same class and text into one entry. Two qualified
 * labels can also be equal when a `$` is part of a class's own name, see [RuleId.label].
 */
fun shownRuleNames(ids: Collection<RuleId>): Map<RuleId, String> {
    val distinctIds = ids.toSet()
    val idsPerLabel = distinctIds.groupingBy { it.label }.eachCount()
    return distinctIds.associateWith { if (idsPerLabel.getValue(it.label) > 1) it.qualifiedLabel else it.label }
}

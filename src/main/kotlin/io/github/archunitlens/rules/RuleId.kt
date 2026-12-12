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
        get() {
            val className = declaringClass ?: return name
            val member = if (kind == RuleMemberKind.METHOD) "$name()" else name
            return "${className.substringAfterLast('.').replace('$', '.')}.$member"
        }
}

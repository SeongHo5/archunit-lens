# How ArchUnit Lens evaluates rules

ArchUnit Lens does not run ArchUnit. It reads the rule and the code under it from source, through the IDE's syntax tree (PSI), and warns only when that source proves a violation. This page explains how to read a warning, a missing warning, and a result that differs from your ArchUnit test. It is the reference for the evaluation model. Which rule forms are evaluated is listed in the [support matrix](rule-support-matrix.md), not here.

```mermaid
flowchart TD
    member["@ArchTest member in a Java source file"] --> runs{"Does a test class that Lens finds run it?"}
    runs -- no --> unconfirmed["Execution path unconfirmed: listed, never evaluated"]
    runs -- yes --> parse{"Can every part of the rule and its scope be read from source?"}
    parse -- no --> metadata["Metadata-only: listed with a reason, never evaluated"]
    parse -- yes --> live["Live rule: typed selector and condition, or typed layers"]
    live --> scope{"Does the rule apply to the open file?"}
    scope -- no --> silent["No warning"]
    scope -- yes --> verdict{"Verdict on each class, member, access, or dependency"}
    verdict -- violated --> warning["Warning"]
    verdict -- "satisfied or not selected" --> silent
    verdict -- unknown --> withheld["Verdict withheld: no warning"]
```

## Live and metadata-only rules

Lens translates the call chain of a rule into a typed selector (what follows `that()`) and condition (what follows `should()`), or, for a `layeredArchitecture()` rule, into its layers and the constraints between them. An `onionArchitecture()` rule becomes the layer rule that ArchUnit builds from its parts, and everything below about layer rules holds for it. Lens never executes the rule, a helper method, a lambda, a `DescribedPredicate`, or an `ArchCondition`.

- A **live** rule was translated completely, so it can give warnings.
- A **metadata-only** rule was not. One part that Lens cannot read is enough, because a verdict from the remaining parts would be the verdict of another rule. The Rule Overview lists it with the reason, which names the call that blocks the evaluation when there is one. Typical causes are a method that Lens does not evaluate at that position, an argument whose value is not known without running code, a custom predicate or condition, a declaration that is not a `static final ArchRule` field, and an `@AnalyzeClasses` scope that cannot be resolved. See [Unsupported reasons](rule-support-matrix.md#unsupported-reasons).
- A rule with an **unconfirmed execution path** is not evaluated either: Lens found no test class with `@AnalyzeClasses` that runs it, and ArchUnit runs an `@ArchTest` member only from such a class.

The gutter icon of the rule field and the Rule Overview show which of these a rule is.

## Which files a rule applies to

ArchUnit checks the classes that a test class imports. Lens derives the same set for each test class that runs the rule, and the rule applies to a Java file when at least one of them imports it. For a test class, check that:

1. The file is under a production or test Java source root of a module.
2. Its package is in the packages of `@AnalyzeClasses`. Without `packages` and `packagesOf`, that is the package of the test class.
3. Its source root is on the test runtime classpath of the module that holds the test class: that module itself, or one it depends on.
4. The import options of `@AnalyzeClasses` include it. ArchUnit's [built-in import options](rule-support-matrix.md#built-in-import-options) count only when they include the file in every build layout that Lens considers (Gradle, Maven, and the IDE's own build); otherwise the file gets no warning.

Test sources are therefore checked like production sources unless an import option leaves them out. A test class whose scope cannot be resolved, for example because of a custom import option, contributes no files; when that is true of every test class that runs the rule, the rule is metadata-only.

The **Run by** lines of the Rule Overview show each test class with its scope, and **Current file only** lists the rules that apply to the open file. The scan exclusions in the settings and generated source roots concern where Lens looks for rules and test classes, not which files it checks.

## Three verdicts, and no warning without proof

Every step of an evaluation is true, false, or **unknown**. A step is unknown when the source does not settle it, for example because an annotation or a supertype does not resolve, or because a pattern depends on the number that javac puts into the name of an anonymous class. The principle is: **no warning when the verdict cannot be reached.** Lens prefers a missed warning to a false one, because your ArchUnit test still reports what Lens misses.

- The negation of unknown is unknown, so a negated selector never selects a class by accident.
- A selector or a condition is decided when its known parts are enough. `and()` selects nothing when one part is certainly false, and `or()` selects when one part is certainly true; `andShould()` does not hold when one part certainly does not, and `orShould()` holds when one part certainly does. Otherwise an undecided part leaves the whole undecided. The parts are joined from left to right, as in ArchUnit.
- A rule such as `classes()` or `methods()` is violated when its condition certainly does not hold, and a negative rule such as `noClasses()` or `noMethods()` when its condition, taken as a whole, certainly holds. An unknown condition therefore gives no warning in either kind of rule.
- A dependency or an access is judged by its target. A rule that forbids some classes, such as `noClasses().should().dependOnClassesThat()`, warns only on a target that it certainly selects, and a rule that allows only some classes, such as `classes().should().onlyDependOnClassesThat()`, only on one that it certainly does not. An unknown target is therefore never reported as "not allowed". A forbidden local or anonymous class counts as undecided too, because the warning could not name it.

- A `layeredArchitecture()` rule judges each dependency by the packages of its two classes, which are almost always known. ArchUnit reports a dependency that a layer may not receive while it checks the classes of that layer; Lens warns where the dependency is written, in the file of the class that has it, and only when a test class that runs the rule imports the class of the layer. When it is not known whether it does, as for a class that the build may put in a JAR that the test leaves out, or for a Groovy or Scala class, the verdict is withheld; a Kotlin class is treated like a Java class. ArchUnit also reports a class that the test does not import when an imported class refers to it, which no file shows alone.

An unknown selector, condition, or target **withholds** the verdict for that class, member, access, or dependency. The rule stays live and is still evaluated elsewhere in the file. The banner at the top of the editor reports the number of rules with a withheld verdict. It does not count a call or field access whose target does not resolve, which gives no warning either.

## What "no warning" can mean

| Meaning | How to tell |
| --- | --- |
| The file complies with every rule that applies | No banner, and for each class **Explain ArchUnit Rule Evaluation** shows the rules as satisfied, not selected, or with 0 warnings |
| No rule applies to the file | No banner; the explanation lists each rule with the reason it is skipped, such as out of scope or not imported |
| Some or all applicable rules are metadata-only | Banner; the Rule Overview gives the reason for each rule |
| A verdict was withheld | Banner; the explanation marks an undecided selector, or an undecided condition of a class or member rule, with `?` and its reason |
| The IDE is indexing | Banner, in a file whose rules were evaluated before |
| The file is not under a Java source root | Banner |
| The inspection profile or the highlighting level turns the inspection off | Banner |
| No test class that Lens finds runs the rule | No banner; the Rule Overview and the explanation show "execution path unconfirmed" |
| The rule's family is turned off in the settings | No banner; the explanation says so |
| The warning is suppressed | No banner; the **Suppressed ArchUnit Lens warning** inspection marks the place |
| A call or field access does not resolve | No banner; the code does not compile as the IDE sees it |
| javac generates the violating code, and Lens does not evaluate it | No banner; the details of the rule in the Rule Overview list its known blind spots, and [Known differences from ArchUnit](rule-support-matrix.md#known-differences-from-archunit) lists the other documented cases |
| A layer of a `layeredArchitecture()` rule, or a part of an `onionArchitecture()` rule, has no class, which ArchUnit reports for a layer that is not optional | No banner; the violation is in no file, and the details of the rule in the Rule Overview list it as a known blind spot, with a text of its own for a part that the rule leaves out |
| A class that the test does not import, because of its packages or its import options, violates a constraint of a layer rule on who may access a layer, as every constraint of an `onionArchitecture()` rule is, which ArchUnit reports when an imported class refers to that class | No banner; the rule does not apply to the file, and the details of the rule in the Rule Overview list it as a known blind spot |
| Lens did not discover the rule, for example because it is in a Kotlin file or an excluded directory, or `@ArchIgnore` leaves it out | No banner; the Rule Overview does not list the rule |
| The file is not a Java file, such as a Kotlin class | No banner; only your ArchUnit test checks it |

Three places answer the question, from the least to the most detail:

- The **banner** says that something that applies to the file was not evaluated. It can be turned off in **Settings | Tools | ArchUnit Lens**, and then its absence says nothing.
- **Code | Explain ArchUnit Rule Evaluation** shows each rule's steps on the class at the caret and the reason every other rule is skipped. Rules that are judged access by access or dependency by dependency show the number of warnings instead of condition steps, and a layer rule shows the layers of the class and the constraints that concern it.
- The **Rule Overview** shows the state of every discovered rule, and **Find violations of this rule** lists the warnings of one live rule in all files.

The README describes the [banner](../README.md#when-no-warning-does-not-mean-compliance), the [explanation](../README.md#explaining-why-a-warning-appears-or-not), and the [Rule Overview](../README.md#rule-overview).

## Caching and indexing

Lens finds rules through the project index, so no rule file has to be open. It keeps the parsed rules and reads a rule file again when the file changes or something it depends on does, such as a constant in another file, the module structure, or the scan exclusions.

Finding rules and resolving types both need the index. While the IDE is indexing (dumb mode), Lens therefore evaluates nothing, rather than giving verdicts from partial information:

- Warnings that were already shown stay, but are not updated.
- Rule files get no rule status, the IDE hides the content of the Rule Overview, and the explanation is not available.
- When indexing finishes, the IDE runs the inspection again, and a Rule Overview refresh that was requested meanwhile runs then.

## Source and bytecode

ArchUnit reads class files, and Lens reads the source they are compiled from. Lens aims at the verdict that ArchUnit reaches on the class file, so what exists only in source, such as an import, Javadoc, an annotation with `SOURCE` retention, or code that javac removes for a constant condition or in the `catch` clause of an empty `try` block, with the local and anonymous classes declared in it, does not count. The other direction is harder, because javac writes code that has no position in the source:

- **Members that the Java language prescribes**, such as an implicit default constructor, `values()` of an enum, or the accessors of a record, are evaluated like declared members. The warning is placed on the nearest element that exists, such as the class name or the record component.
- **Classes and members that are an implementation detail of javac**, such as the class that it writes for a `switch` on an enum or the field in which an inner class keeps its enclosing instance, are mostly not evaluated.
- **Accesses and dependencies in generated code** are evaluated only in part. An implicit `super()` call, for example, is evaluated, while a rule that forbids a method does not see the calls of it that boxing adds, and a rule that allows only some packages does not see the superclass `java.lang.Object` that a class does not name. A bridge method can count for one kind of rule and be missed by another.

What javac generates and Lens does not evaluate is a **known blind spot**, and so are an empty layer and a class that the test does not import but that ArchUnit still reads for a layer rule. The Rule Overview lists those that concern a rule in its details.

Some verdicts also depend on the javac or ArchUnit release. For the behaviors listed in [Version-dependent verdicts](rule-support-matrix.md#version-dependent-verdicts), Lens follows the SDK of the checked file's module and the ArchUnit JAR of the module whose test class runs the rule. When a version cannot be read, only the verdicts that depend on it are unknown. A dependency, access, or layer rule, also one with an exact access condition such as `callMethod(...)`, that runs only with an ArchUnit older than 1.0.1 is not evaluated, because such a release reads a different set of dependencies and accesses. A javac newer than the ones Lens knows is treated like the newest known one and shown as not verified. The Rule Overview shows the versions as the rule's **Verdict baseline**.

### How the differences are kept honest

The test suite compiles a corpus of small projects with javac, evaluates their rules with real ArchUnit, and compares the result with the warnings of Lens class by class. Under `src/test/testData/archunitOracle`:

- `known-differences.txt` lists every class of the corpus on which the two disagree, with the reason. A disagreement that is not listed fails the build, and so does a listed one that no longer occurs.
- `version-dependent.txt` and `archunit-version-dependent.txt` list the verdicts that change with the javac or ArchUnit release, and for which releases Lens agrees.

[Known differences from ArchUnit](rule-support-matrix.md#known-differences-from-archunit) describes these differences for users. The comparison covers the corpus only, so code of a shape that no scenario contains can still differ without being listed.

## When the ArchUnit test and the editor disagree

The ArchUnit test is the source of truth: it runs the actual rule on the actual class files. To find out why the editor shows something else, first rebuild, so that both look at the same code, and then go through these steps.

**The test reports a violation, and the editor is silent.**

1. Look for the reason in the [table above](#what-no-warning-can-mean). If the rule is not evaluated in the file, or the verdict is withheld, the silence is by design, unless the reason that Lens states is wrong.
2. Look at the known blind spots of the rule and at [Known differences from ArchUnit](rule-support-matrix.md#known-differences-from-archunit). The status of a row there says whether the difference is intentional or a fix is planned.
3. If the rule is live, applies to the file, has no undecided step, and no listed difference matches, it is a defect.

**The editor warns, and the test passes.**

1. Check whether the test accepts the violation in a way Lens does not read: a freeze store, `archunit_ignore_patterns.txt`, or a placement of `@ArchIgnore` that Lens does not read. In that case, [suppress the warning](../README.md#suppressing-warnings).
2. Check that the test ran the rule with the scope that **Run by** shows.
3. Look at [Known differences from ArchUnit](rule-support-matrix.md#known-differences-from-archunit). A false warning that is not listed there is a defect.

Report a defect with the [bug report form](https://github.com/SeongHo5/archunit-lens/issues/new?template=bug_report.yml). Add the rule, the smallest class that shows the difference, the ArchUnit result, and the text of **Copy diagnostics** from the Rule Overview.

## For contributors

A new leaf (one supported DSL method) has to keep the model above intact:

- Return `null` for a fact that the source does not settle, and pass it on. Do not turn it into `false`: a negation around the leaf would make it `true` and cause a false warning, and a rule that allows only some classes warns on every target whose leaf is `false`. `TargetClassFactsTest` checks each class predicate in both polarities. An unknown verdict reaches the banner and the explanation only when it stays `null`.
- Decide what ArchUnit reads from the class file, not what the source looks like, and let an oracle scenario confirm it. List a remaining difference instead of adjusting the scenario.
- Do not add a path for dumb mode. The extensions that evaluate rules are not `DumbAware`, so evaluation code may use the index and resolve types freely. `ExtensionDumbAwarenessTest` fails when one of them becomes dumb-aware. The banner is the one exception, and it only repeats what it knew before indexing started.

The steps are in [Adding a DSL leaf](../CONTRIBUTING.md#adding-a-dsl-leaf), and the oracle is described in [ArchUnit oracle scenarios](../CONTRIBUTING.md#archunit-oracle-scenarios).

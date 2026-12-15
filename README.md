# ArchUnit Lens

[![CI](https://github.com/SeongHo5/archunit-lens/actions/workflows/ci.yml/badge.svg)](https://github.com/SeongHo5/archunit-lens/actions/workflows/ci.yml)
[![Plugin Verification](https://github.com/SeongHo5/archunit-lens/actions/workflows/plugin-verification.yml/badge.svg)](https://github.com/SeongHo5/archunit-lens/actions/workflows/plugin-verification.yml)

[한국어](README.ko.md)

**See supported ArchUnit violations while coding.** ArchUnit Lens is an IntelliJ IDEA plugin that turns a conservative Java ArchUnit rule subset into live editor inspections. It gives early feedback, but ArchUnit tests remain the source of truth.

## Installation

Install the plugin from JetBrains Marketplace:

[Install Plugin](https://plugins.jetbrains.com/plugin/32603)

Or install it from your IDE:

1. Open **Settings / Preferences**
2. Go to **Plugins**
3. Open the **Marketplace** tab
4. Search for **ArchUnit Lens**
5. Click **Install**

To check that a plugin ZIP downloaded from [GitHub Releases](https://github.com/SeongHo5/archunit-lens/releases) was built by this repository's release workflow, run `gh attestation verify archunit-lens-VERSION-signed.zip -R SeongHo5/archunit-lens`. Releases after 0.3.3 attach this ZIP. A ZIP downloaded from JetBrains Marketplace carries an additional Marketplace signature and does not verify this way.

## First five minutes

1. Install the plugin or run it with `runIde`.
2. Open a Java project that already has `@ArchTest static final ArchRule` fields.
3. Edit a Java file inside the rule's `@AnalyzeClasses(packages = ...)` scope.
4. Review editor warnings and safe quick fixes.
5. Open **ArchUnit Lens** from the right tool window bar to inspect discovered rules.

```java
@ArchTest
static final ArchRule mapperAnnotationMustBeExclusive =
    classes()
        .that()
        .areAnnotatedWith("org.mapstruct.Mapper")
        .should()
        .notBeAnnotatedWith("com.example.SecondaryMapper")
        .because("Mapper annotations must be exclusive.");
```

## 0.4.0 support scope

ArchUnit Lens supports only statically provable Java rule-field patterns. Unsupported or ambiguous DSL chains are retained as Rule Overview metadata when possible and never produce live warnings. The canonical support reference is [`docs/rule-support-matrix.md`](docs/rule-support-matrix.md). Verdicts that are known to differ from ArchUnit are listed in [Known differences from ArchUnit](docs/rule-support-matrix.md#known-differences-from-archunit).

Live rules require a uniquely resolved static entry-point declaration owned by `com.tngtech.archunit.lang.syntax.ArchRuleDefinition`. Qualified calls and explicit or wildcard static imports are supported when resolution proves that owner. Same-name project helpers and unresolved or ambiguous roots stay metadata-only; helper bodies are never interpreted.

The initial live-warning subset includes:

- package dependency bans for `resideInAPackage(...)` / `resideInAnyPackage(...)`, reported where ArchUnit reads a dependency from the class file: supertypes, field, method, and constructor signatures, retained annotations, accesses with the owner javac records, `instanceof` checks, and class literals
- class suffix rules
- forbidden annotations: `noClasses()` with any supported class selector, or none, and the single condition `beAnnotatedWith(...)`
- annotation exclusivity
- static class conventions for positive/negative annotations and literal meta-annotations, single/any package patterns (including safe private static-final literal package arrays), suffix/not-suffix, interface/non-interface, enum/non-enum, record/non-record, and `JavaModifier.FINAL` checks
- class selectors and conditions on visibility (`arePublic()` ... `arePrivate()`, `bePublic()` ... `bePrivate()`, including package-private) and on the class modifiers that ArchUnit reads (`haveModifier`, `doNotHaveModifier`, `notHaveModifier` with `PUBLIC`, `PROTECTED`, `PRIVATE`, `STATIC`, `FINAL`, `ABSTRACT`, or `SYNTHETIC`), with the implicit modifiers javac writes, such as static member interfaces, enums, and records
- class selectors and conditions on the simple name (`haveSimpleName`, `haveSimpleNameStartingWith`, `haveSimpleNameContaining`) and on the fully qualified name (`haveFullyQualifiedName`, `haveNameMatching`), and their negations, with the names that ArchUnit reads from the class file: the simple name is empty for anonymous classes, and the fully qualified name is the binary name such as `com.example.Outer$Nested`. A top-level class whose name contains `$` gets no simple-name warning, and local and anonymous classes and the classes declared inside them get no full-name warning, because the source does not determine those names
- class selectors and conditions on the declaration position: top-level, nested, member, inner, anonymous, and local classes (`areTopLevelClasses()` ... `areLocalClasses()`, `beTopLevelClasses()` ... `beLocalClasses()`, and their negations), with ArchUnit's definition of an inner class as a nested class that javac does not mark static
- class selectors and conditions on the type kind and inheritance: `areAnnotations()`, `areAssignableTo`, `areAssignableFrom`, `implement`, `beAssignableTo`, `beAssignableFrom`, and their negations, with resolvable class or String type arguments. `areAssignableFrom(X)` stays silent for supertypes when X is library code or outside the `@AnalyzeClasses` packages, because ArchUnit then cannot see X as a subclass
- left-associative class predicate `and()` / `or()` and independent `andShould()` conditions when every leaf is statically supported
- QueryMapper-style interface rules with resolvable `beAssignableTo(...)`
- literal class and method meta-annotation rules, with any supported selector for `methods().should().notBeMetaAnnotatedWith(...)`, including direct and transitively composed annotations retained in class files (CLASS/RUNTIME or default CLASS; SOURCE edges are excluded)
- annotation checks match only declaration annotations that remain in class files, as ArchUnit sees them: SOURCE-retained annotations never match, a repeated `@Repeatable` annotation matches only as its container, and a type-use-only annotation on a field, method, or constructor does not match
- exact `noClasses()` field, signature-aware method, and constructor accesses. Inlined compile-time constant field reads are ignored; enum constant reads, other nonconstant reads and explicit writes remain detectable. Method and constructor signatures use ordered literal parameter class FQNs, including primitive, array, and erased vararg types. Source non-static member constructors include the enclosing-instance type as the first parameter. Compiled inner signatures that cannot be proven produce no warning. Bounded left-associative `andShould()` / `orShould()` is live only when every sibling is supported
- positive method/constructor declaration conventions plus statically decidable `noFields()`/`noMethods()` rules for annotations, names, convenience modifiers, and supported declaring-class facts
- members and classes that javac generates from mandated forms, as ArchUnit evaluates them: implicit default constructors (also of local classes), enum `values()`/`valueOf(String)` and private constructors, record canonical constructors, accessors, component fields, and `equals`/`hashCode`/`toString`, anonymous classes (simple name is empty) and their constructors, and `package-info` of an annotated package with its annotations. Warnings appear on the record header or component, the type name, the anonymous class base type, or the package name of the `package` statement and name the target. Compiler-synthesized members such as `$values()`, `$VALUES`, `this$0`, and lambda methods are not evaluated
- `@AnalyzeClasses` package scopes from literal/Java constant `packages` and resolved `packagesOf` class literals, including the test class package when both are empty
- execution scopes as ArchUnit's JUnit 5 engine runs rules: `@AnalyzeClasses` placed directly or as a runtime-retained meta-annotation, and rules that a test class inherits from superclasses and interfaces or includes through `@ArchTest ArchTests` fields. A rule that several test classes run applies in the union of their scopes, and the Rule Overview lists each test class that runs it (`Run by`). Each test class imports only the classes on the test runtime classpath of its module, so a rule warns only in files of that module and the modules it depends on
- trailing `.because(...)`, `.as(...)`, and `.allowEmptyShould(...)` calls in any order and count; they never change which declarations warn. `because` reason text can be a literal or a compile-time constant expression; a non-constant reason keeps the rule live without reason text. As in ArchUnit's final rule text, `.as(...)` replaces the description, so only `because` calls after the last `.as(...)` are shown as the reason. A modifier followed by any other call keeps the whole rule metadata-only
- Real ArchUnit `@ArchIgnore`, directly or as a meta-annotation, on a rule field or method excludes the rule from live warnings and Rule Overview; on the test class that runs a rule, on an `ArchTests` inclusion field, or on an included class it skips that way of running the rule. A test class or included class is also skipped when one of its interfaces carries `@ArchIgnore` or a superclass carries an `@Inherited` annotation that carries it; `@ArchIgnore` written on a superclass has no effect, as in ArchUnit. A class run by the JUnit 4 runner (`@RunWith(ArchUnitRunner.class)`) reads `@ArchIgnore` only where it is written on the class or member, while ArchUnit Lens applies the JUnit 5 lookup through meta-annotations, interfaces, and `@Inherited` annotations to every class, so for such a class it can show fewer warnings than the JUnit 4 run reports violations. An unrelated annotation with the same name does not disable a rule. Removing the annotation restores discovery after PSI refresh.

Every `@ArchTest` field and method in a scanned Java source file whose annotation resolves to ArchUnit's `com.tngtech.archunit.junit.ArchTest` is discovered, but only `static final` fields declared as `ArchRule` whose initializer is a rule call chain are evaluated. The other declarations that ArchUnit runs are listed in the Rule Overview as unsupported, not evaluated, with a reason that names the shape and a hint: `@ArchTest` methods, `@ArchTest ArchTests` fields (rule library inclusion; the included class's rules run with the scope of the including test class, and its members are listed only when that class is in the project's Java sources and not excluded), fields that are not `static` or not `final`, fields declared as a subtype of `ArchRule` (such as `ClassesShouldConjunction`) or as a type that is not an `ArchRule`, and fields without an initializer or whose initializer is a reference (such as a `GeneralCodingRules` constant), is wrapped in a cast or a conditional expression, or is not a call chain. They never produce editor warnings. When several shapes apply, the reason names the first in this order: method, `ArchTests` field, other type, not `static`, not `final`, `ArchRule` subtype, initializer. An annotation that does not resolve to ArchUnit's `@ArchTest`, for example because `archunit-junit` is missing, still lets ArchUnit Lens read the `static final ArchRule` fields it marks, as before, but adds no other entries.

Package identifiers in `resideInAPackage(...)` / `resideInAnyPackage(...)` and in the class selectors and conditions `resideOutsideOfPackage(...)` / `resideOutsideOfPackages(...)` follow ArchUnit 1.4.1 `PackageMatcher`, including `*`, inner `..`, `(*)` / `(**)` capture groups, and `[a|b]` alternations such as `..service.*`, `com.example.(*)..`, and `..[api|web]..`. Identifiers that ArchUnit rejects when the rule is created keep the whole rule metadata-only and show an `invalid package identifier` reason in the Rule Overview.

An unresolved scope value makes the whole rule metadata-only; mixed arrays never drop unknown entries. Nonempty `locations` or `classes`, an `importOptions` class that is user-defined or does not resolve, and `wholeClasspath = true` are also metadata-only because their exact imported classes are outside the static package-scope subset. Location providers and import options are never executed. ArchUnit's built-in import options, such as `ImportOption.DoNotIncludeTests`, keep the rules live: a file gets warnings only where the options include it in every build layout, so under `DoNotIncludeTests` a file in `src/test/java` gets none, and a file whose side cannot be told, such as one in `src/integrationTest/java`, gets none under `DoNotIncludeTests` or `OnlyIncludeTests`. See [Built-in import options](docs/rule-support-matrix.md#built-in-import-options). A rule's scope is the union of the scopes of the test classes that run it; a test class whose scope cannot be proven adds nothing, and when no test class can be proven the rule is metadata-only. A rule for which ArchUnit Lens finds no test class that runs it is not evaluated, because ArchUnit runs an `@ArchTest` member only from a class with `@AnalyzeClasses`: it gets no warnings and the Rule Overview lists it as **execution path unconfirmed**, in a group of its own with its own count and filter, and its gutter icon shows the same status. ArchUnit Lens reads test classes only from Java source files in the project's Java source roots that scan exclusions do not skip, so a rule that only a Kotlin test class, a compiled test class in a library, a Java test class in an excluded directory, a subclass that is a test class only through an inherited meta-annotation and declares no `@ArchTest` member, or a class that could reach `@AnalyzeClasses` only through an annotation whose type, retention, or meta-annotations do not resolve runs stays unconfirmed. To have such a rule evaluated, extend its class or include it through an `@ArchTest ArchTests.in(...)` field from a Java test class with `@AnalyzeClasses`, or annotate its class with `@AnalyzeClasses`, which makes that class a test class of its own that ArchUnit then also runs in your build with that scope. The rule lint still checks such rules. See the [execution scope evidence](docs/issue-172-execution-scope-evidence.md) for the cases and limits.

## Rule Overview

Open **ArchUnit Lens** from the right tool window bar to review discovered rules. The overview shows supported and unsupported `@ArchTest` fields and methods with filters, search, source navigation, current-file-only scope, subject/unsupported-reason grouping, reason text, scan metrics, and package cache metrics. When scan exclusions skip indexed candidate files, the scan diagnostics (shown while **Diagnostics** is selected) add a line with their number, split into files in generated source roots and files in excluded directories; the `ArchUnit Lens scan completed` debug log line reports the same counts (see [Troubleshooting](#troubleshooting)). Only Java files under production or test Java source roots are rule sources and inspection targets, because ArchUnit analyzes compiled classes only; rule candidates in other directories, such as a template in a resource directory or test data outside every source root, are ignored, and the scan diagnostics add a line with their number. The scan counts candidates outside source roots as ignored before applying scan exclusions. This includes candidates in excluded directories outside source roots. If warnings are missing, check that the directory is marked as a source root.

Each rule is shown as `Class.member`: its declaring class without the package, nested classes joined with `.` (`Outer.Inner.rule`), and `()` after an `@ArchTest` method. When two rule classes in the overview have the same simple name, both are shown with the package, such as `com.a.ArchitectureTest.services_x` and `com.b.ArchitectureTest.services_x`. A rule of a local or anonymous class keeps its bare name. Two files that declare the same class in the same package, as two modules can, add the declaring module to the name, such as `ArchitectureTest.services_x [app]`. Search matches the shown name, which includes the bare member name, the subject, polarity, scope, predicate, condition, reason, support status, and rule file name as the details show them, so a predicate such as `resideInPackages(..svc..)` copied from the details finds its rule. Search and the **Supported**, **Unsupported**, and **Diagnostics** filters re-filter the rules from the last scan without scanning again. While the tool window is showing, the overview picks up Java source edits shortly after they are made without **Refresh**; edits made while it is hidden are picked up when it is shown again. The selected rule stays selected across refreshes and filter changes, and the first rule is selected only when the selected rule is no longer listed; a field and an `@ArchTest` method of the same name are selected separately.

With **Current file only** enabled, the overview automatically follows the selected Java editor and shows the rules that apply to that file: its package is in the scope of a test class whose module classpath holds the file. Selecting a non-Java file or closing all editors shows all project rules and reports that no Java package is selected.

![Signature-aware code-access rules in Rule Overview](docs/images/issue-50-signature-code-access-overview.png)

### Rule status in rule files

In the Java file that declares the rules, each discovered `@ArchTest` field or method gets a gutter icon on its name: a green check (`InspectionsOK`) for a live rule, which can report warnings while editing unless its rule family is turned off in [Settings](#settings), and a pause icon (`InspectionsPause`) for a metadata-only rule. The tooltip shows the same status, subject, and scope lines as the Rule Overview, including the unsupported reason and, for a declaration shape that is not evaluated, the hint, and clicking the icon opens the Rule Overview and selects that rule; when the current overview filters or search do not list it, the overview details say so instead. When the reason names the call that ArchUnit Lens cannot evaluate (a wrong argument count, an unsupported argument, or an unresolved symbol) and exactly one call of the rule chain matches it, that call from its method name to its closing parenthesis also gets an information-level highlight with the reason; catch-all reasons such as an unsupported or ambiguous rule chain, and reasons that match no call or more than one, mark only the field. Rule files outside Java source roots and rule files skipped by scan exclusions show no icons or highlights. The icons apply only to discovered `@ArchTest` fields and methods, and the call highlights only to fields whose declaration is evaluated. The status and scope are those of the Rule Overview and the inspection, including the scope of the test classes that run the rule; the icons share the project scan with the inspection and refresh when the IDE highlights the rule file again, for example after an edit in another file that changes which test classes run the rule; turn it off with **Show evaluation status and unsupported calls in rule files** in [Settings](#settings), or hide only the icons under **Settings | Editor | General | Gutter Icons**.

### Rule defects in rule files

A second inspection, **ArchUnit rule defects** (Settings | Editor | Inspections | Architecture), reports defects in the rules themselves, in the initializers of discovered `@ArchTest` fields. It never evaluates target code and is independent of the **ArchUnit Lens** inspection, so each can be turned off alone. It reports only what it can prove from resolved code: the call must resolve to an ArchUnit method, and an argument that is not a literal or a compile-time constant, an unresolved type, or an unresolved retention reports nothing. An error means that ArchUnit rejects the rule when it creates or evaluates it; a warning means that the rule runs but cannot match what it names. Each check has a fixed level that does not follow the inspection profile.

- Error: a package identifier that ArchUnit rejects, such as `"com...service"` or `"com.(..)"`, in `resideInAPackage(...)` and the other leaves that take package identifiers.
- Error: an annotation with `@Retention(SOURCE)` given as a class literal to `areAnnotatedWith`/`beAnnotatedWith`, their negations, or their meta-annotation forms; ArchUnit rejects it when the rule is created. Warning: the same annotation given by name; the rule never finds it.
- Warning: a nested type named in dot notation (`"com.example.Outer.Nested"`) where ArchUnit compares binary names (`com.example.Outer$Nested`), with a quick fix that writes the binary name.
- Weak warning: an exact owner in `callMethod`, `accessField`, `getField`, or `setField` that is not final and has a subtype. ArchUnit records the static receiver type as the owner, so accesses through a subtype are missed; the message shows a form that includes them and widens only the owner, such as `callMethodWhere(target(rawParameterTypes(...)).and(target(owner(assignableTo(...)))).and(target(name(...))))` with `JavaCall.Predicates.target`, which keeps the parameter types of the rule. A method that only `java.lang.Object` declares is not reported, because javac records `Object` as the owner of such calls.

An `@ArchTest` field that is not `static final` is valid ArchUnit and is not a rule defect; its gutter icon in the rule file shows that ArchUnit Lens does not evaluate it, with the reason and hint (see [Rule status in rule files](#rule-status-in-rule-files)). The lint still checks its rule.

The checks, their leaves, and their limits are listed in the [support matrix](docs/rule-support-matrix.md#rule-lint).

### Suppressing warnings

IDE suppression does not affect the ArchUnit test result. Suppressing `ArchUnitLens` or `ArchUnitLensRuleLint`, for example with `@SuppressWarnings("ArchUnitLens")` or a `//noinspection ArchUnitLens` comment before a statement, hides only the editor warning; the ArchUnit test still reports the violation, and a defective rule stays as written. The platform's suppression actions stay available for both inspections, because ArchUnit Lens does not read freeze stores, `archunit_ignore_patterns.txt`, or every placement of `@ArchIgnore`, so a warning can stand on a violation that the ArchUnit test accepts, and suppression is the way to silence that one place. To keep the difference visible, a third inspection, **Suppressed ArchUnit Lens warning** (`ArchUnitLensSuppression`, weak warning), marks each place where one of the two ids is suppressed in a form that takes effect. Suppressing `ArchUnitLens` does not hide it; suppress `ArchUnitLensSuppression` or turn the inspection off. The forms are listed in the [support matrix](docs/rule-support-matrix.md#suppression).

## Quick fixes

Every warning names its rule as `Class.member`, such as `ArchUnit rule violation: ArchitectureRules.services_end_with_service`, and includes **Go to ArchUnit rule** for it. When several rules report the same requirement on the same element, they share one warning, `ArchUnit rule violations: ArchitectureRules.a, ArchitectureRules.b`, that shows the requirement once, the `because` reason of each rule after its name, and one **Go to ArchUnit rule** per rule. When two of these rules have the same `Class.member` name, the warning adds the package to both. Some violations also include a direct fix:

- Missing class suffix -> rename the class by appending the required suffix. This applies to every rule whose failed condition is `haveSimpleNameEndingWith(...)`, including class conventions with annotation or `and()` selectors and `andShould()` conditions; when several conditions of one rule fail, only the suffix warning offers the rename, and a rule that also checks the class name in another way, such as with `haveSimpleNameStartingWith(...)`, offers none. A suffix that would not leave a Java identifier, such as `-Impl`, offers navigation only. The rename does not check other rules: if the new name breaks one, that rule warns as usual.
- Forbidden annotation, `notBeAnnotatedWith(...)` or `notBeMetaAnnotatedWith(...)` in a `classes()` rule, `notBeMetaAnnotatedWith(...)` in a `methods()` rule, or a `noFields()`/`noMethods()` rule whose only condition is `beAnnotatedWith(...)` or `beMetaAnnotatedWith(...)` -> the warning is on each annotation that carries the forbidden annotation, and the fix removes it.
- Nested type named in dot notation in a rule (rule defect inspection) -> replace the string with the binary name.

A removal is offered only when it cannot make another condition of the same rule fail: a rule that also requires an annotation gets none. With more than one condition, an annotation is removable only when it is the only one that carries the forbidden annotation. A warning that several rules share offers a fix only when every rule offers it.

Dependency violations stay navigation/explanation-only; the plugin does not rewrite imports or architecture dependencies automatically.

Warnings on an anonymous class, a `package-info` class, or an implicit member such as a record accessor offer navigation only: there is no declaration to rename or annotation to remove. A class rule with only a package selector, such as a suffix rule, therefore also warns on every anonymous class in that package, as the rule fails in ArchUnit; add `.and().areNotAnonymousClasses()` to the selector of a `classes()` rule to exclude them. Member rules have no supported exclusion of anonymous or local classes: `areDeclaredInClassesThat().areNotAnonymousClasses()` makes the rule metadata-only, so narrow the declaring classes with a supported selector such as `haveSimpleNameEndingWith(...)` instead (an anonymous class has an empty simple name). A warning on the package name of `package-info.java` gets no suppress action on any supported IDE version, and neither `@SuppressWarnings` on the package statement nor a `//noinspection` comment before it hides it. From IntelliJ IDEA 2026.2, which treats the package statement as a documented element, a doc comment `/** @noinspection ArchUnitLens */` before the package statement hides it (not on 2025.3 or 2026.1), and the suppression notice does not mark that comment ([#327](https://github.com/SeongHo5/archunit-lens/issues/327)). To exclude `package-info` on every version from a `classes()` rule or a `noClasses()...should().beAnnotatedWith(...)` rule, add `.and().doNotHaveSimpleName("package-info")` to its selector.

## Known limitations

ArchUnit Lens does not execute ArchUnit rules or user/project code. It intentionally does not support live warnings for:

- custom `ArchCondition`, `DescribedPredicate`, helper methods, or rule-side lambdas
- method-style `@ArchTest` rules, `@ArchTest ArchTests` inclusions, and `@ArchTest` fields that are not `static final ArchRule` fields with a rule call chain initializer (listed in the Rule Overview only)
- Kotlin ArchUnit rule files (they are not listed in the Rule Overview) or Kotlin target files (a Kotlin class that violates a rule gets no warning). In a project with Java and Kotlin sources, Java files are inspected as usual, and their references to Kotlin classes are evaluated like references to Java classes.
- dependency warnings on imports, Javadoc, local variable types, casts, and other source-only references, because ArchUnit does not see them
- dependency and access warnings on code that javac removes for a constant condition, such as the body of `if (DEBUG)` with `static final boolean DEBUG = false`, the unselected operand of `?:`, and `call()` in `DEBUG && call()`, because the class file does not hold it; a condition that is not a constant expression keeps the warning, also where javac's code generator skips code after a constant operand of it, such as the body of `if (call() && DEBUG)` ([#344](https://github.com/SeongHo5/archunit-lens/issues/344))
- dependencies that only compiler-generated classes and members hold, such as the switch-map class of an enum `switch` or a bridge method ([#251](https://github.com/SeongHo5/archunit-lens/issues/251))
- unresolved dependency references, and calls and field accesses whose arguments fit no declaration, whose target is not accessible, or that use an instance member from a static context, such as `new Target(1)` when no constructor of `Target` takes an `int`, a call of an inaccessible method, and `new` on an abstract class; these intentionally produce no warning. Other code that does not compile, such as a call with an unhandled checked exception or a method reference, is still evaluated
- access `Where` predicates, method references in exact access rules, call graphs, bytecode analysis, and method/constructor access arguments that are not complete literal class schemas
- arbitrary member rules beyond the documented positive and negative declaration subsets
- positive/class condition `orShould()` outside the exact code-access subset (bounded negative `noFields()`/`noMethods()` condition trees are supported)
- any condition tree containing a custom, dynamic, helper-backed (including lambda), unresolved, or otherwise unsupported sibling

While the IDE is indexing (dumb mode), ArchUnit Lens does not evaluate rules, show rule status in rule files, or refresh the Rule Overview, and the IDE hides the Rule Overview content. Warnings shown before indexing are not updated during indexing. When indexing finishes, the IDE runs the inspection again, and a Rule Overview refresh requested during indexing runs then.

## Settings

Use **Settings | Tools | ArchUnit Lens** for per-rule-family enable/disable, overview visibility, the rule-file status display, scan exclusions, and diagnostics. A rule family switch turns a rule off by the conditions after `should()`, never by its `that()` selector, and a rule whose conditions belong to several families is checked only while each of them is on: for example, `classes().that().resideInAPackage("..domain..").should().notBeAnnotatedWith(Entity.class)` follows **Annotation rules** alone and stays live when **Class naming rules** is off. The page lists the conditions each switch covers, and the [support matrix](docs/rule-support-matrix.md) lists which switch governs which rule. Rule files in source roots marked as generated sources (for example roots that a Gradle or Maven import marks as generated, or a directory marked with **Mark Directory as | Generated Sources Root**) are never scanned, regardless of the exclusion setting. The exclusion setting, `generated` by default, adds comma-separated directory names (for example `generated`) or directory sequences (for example `build/generated`). An entry matches whole directory names in the rule file's path inside the project, taken from the topmost content root that contains the file (normally the project directory), so `generated` excludes `build/generated/...` but not `regenerated/...`; directories above that content root and file names are never compared. By default the rule families and scan exclusions apply to all projects and are kept in the IDE configuration. A project can use values of its own instead: with **Use the rule families and scan exclusions of this project** on, the family and exclusion fields of the page edit the project's values, which are stored in `.idea/archUnitLens.xml` (in the project file of a file-based `.ipr` project) and can be shared with the team through version control; nothing is written there until a project turns this on or changes a value. When a project without values of its own turns this on, its fields start with the values that apply to all projects, so turning it on alone changes no result and keeps your scan exclusions. The Rule Overview and rule-file display values always apply to all projects. On the Welcome screen and in **Settings for New Projects**, the page edits only the values for all projects. Applying rule-family, rule-file status, or scan-exclusion settings, and a change of `.idea/archUnitLens.xml` from version control, refreshes active editor diagnostics and rule-file status of the projects whose values changed without editing source files. Existing Rule Overview panels synchronize visibility and diagnostic filters and refresh when scan exclusions change. Inspection severity remains controlled by IntelliJ inspection profiles.

## Compatibility and local development

- Plugin version: `0.4.0`
- Supported IDEs: IntelliJ IDEA 2025.3 (build 253) and later. The [compatibility policy](docs/compatibility-policy.md) defines the supported range and when support for a version ends.
- Gradle toolchain and GitHub Actions CI: use JDK 21.
- ArchUnit reference sources are pinned by the `archunit` version in `gradle/libs.versions.toml` and unpacked only for local DSL analysis; ArchUnit is not on the plugin compile/runtime classpath.

```sh
./gradlew runIde
```

Verification commands:

```sh
./gradlew ktlintCheck
./gradlew test
./gradlew check
./gradlew buildPlugin
./gradlew verifyPlugin
```

For contribution rules and fixture conventions, see [`CONTRIBUTING.md`](CONTRIBUTING.md).

## Troubleshooting

If a warning does not appear:

1. Confirm the rule is an `@ArchTest static final ArchRule` field whose initializer is a rule call chain; the Rule Overview names any other declaration shape.
2. Confirm the edited Java file is inside `@AnalyzeClasses(packages = ...)`, if that annotation is present.
3. Check the rule shape in the [support matrix](docs/rule-support-matrix.md).
4. Check the rule field's gutter icon (see [Rule status in rule files](#rule-status-in-rule-files)) or open the **ArchUnit Lens** tool window to check unsupported metadata, scan metrics, and candidates skipped by a scan exclusion or because they are outside a source root (see [Settings](#settings)). Rules are found through the project index, so no rule file has to be open. When no rule is discovered, the overview lists likely causes, including missing ArchUnit libraries, candidates skipped during the scan, and files that mention `ArchTest` without an `@ArchTest` member that can be listed, for example because the annotation does not resolve to ArchUnit's. With **Current file only** on, "No rules apply to this file ({0} in total)." shows the project's rule count in place of `{0}` and means that rules exist, but none is run by a test class whose package scope includes the file's package and whose module classpath holds the file.
5. Select **Diagnostics** in the **ArchUnit Lens** tool window to see the scan diagnostics of the last rule scan: indexed, skipped, and ignored candidate files, rule counts, scan duration, and package cache metrics. To also write a line for every rule scan to the IDE log, add `#io.github.archunitlens.rules.ArchRuleProjectService` in **Help | Diagnostic Tools | Debug Log Settings**, then search `idea.log` (open its folder with **Help | Show Log in Explorer** on Windows, **Help | Show Log in Finder** on macOS, or **Help | Show Log in Files** on Linux) for `ArchUnit Lens scan completed`. The line is written at debug level, so it is not in the log while the category is off.

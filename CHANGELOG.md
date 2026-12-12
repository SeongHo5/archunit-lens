# ArchUnit Lens Changelog

## [Unreleased]

### Added

- Followed the test classes that run each rule, as ArchUnit 1.4.1's JUnit 5 engine does: `@AnalyzeClasses` placed as a runtime-retained meta-annotation (also through other meta-annotations or an `@Inherited` annotation of a superclass) now makes a class a test class, and a test class runs the rules it inherits from superclasses and interfaces and the rules of classes it includes through `@ArchTest ArchTests` fields with its own scope. A rule applies in the union of the scopes of the test classes that run it; a test class whose scope cannot be proven adds nothing, and an inclusion cycle proves nothing for the rules inside it. The Rule Overview shows a `Run by` line per test class with how it reaches the rule (declared, inherited, or included through which fields) and its scope. With `@RunWith(ArchUnitRunner.class)`, rules reached only through interfaces are not counted for that class, as the JUnit 4 runner skips them. The `ArchUnit Lens scan completed` debug log line reports the time spent searching for test classes and computing the execution graph as `executionGraphSearchMs` and `executionGraphBuildMs`. A test class name that more than one class declares, such as the same `ArchitectureTest` in two modules, is not followed yet, so the rules of those classes keep the scope they declare.
- Added a second inspection, **ArchUnit rule defects** (`ArchUnitLensRuleLint`, enabled by default), that reports defects of the rules in the `@ArchTest` fields of rule files: package identifiers that ArchUnit rejects (error), `@Retention(SOURCE)` annotations in `areAnnotatedWith`/`beAnnotatedWith`, their negations, and their meta-annotation forms (error as a class literal, which ArchUnit rejects when the rule is created; warning as a type name, which never matches), nested types named in dot notation where ArchUnit compares binary names, with a quick fix that writes the binary name (warning), and exact `callMethod`/`accessField`/`getField`/`setField` owners that are not final and have a subtype (weak warning). An error means that ArchUnit rejects the rule; a warning means that the rule runs but cannot match what it names. It checks only calls that resolve to ArchUnit, reports nothing when a type or retention does not resolve, never evaluates target code, and can be turned off independently of the **ArchUnit Lens** inspection.
- Kept rules live when they end with `.because(...)`, `.as(...)`, or `.allowEmptyShould(...)` in any order and count, and showed the `because` reason that ends ArchUnit's final rule text (only `because` calls after the last `.as(...)`), including constant expressions such as `"a" + ADR_LINK`; a modifier followed by another call keeps the rule metadata-only.
- Showed how many indexed rule candidate files scan exclusions skipped, split into generated source roots and excluded directories, as an extra Rule Overview scan diagnostics line and in the `ArchUnit Lens scan completed` debug log line.
- Matched `resideInAPackage(...)` and `resideInAnyPackage(...)` package identifiers with ArchUnit 1.4.1 `PackageMatcher` semantics, so rules that use `*`, inner `..`, `(*)`/`(**)` capture groups, or `[a|b]` alternations, such as `..service.*`, `com.example.(*)..`, and `..[api|web]..`, now produce live warnings in dependency, class suffix, forbidden-annotation, and class/member convention rules. Identifiers that ArchUnit rejects stay metadata-only with an `invalid package identifier` reason in the Rule Overview.
- Showed in the rule file whether each `@ArchTest` rule field is live or metadata-only: a gutter icon distinguishes the two, its tooltip shows the status (including the unsupported reason), subject, and scope of the rule as declared in its own file, while the scope given by the test classes that run the rule is shown in the Rule Overview and applied by the inspection, and clicking it selects the rule in the Rule Overview or, when the overview filters hide the rule, says so in the overview details. When the unsupported reason names a call (wrong argument count, unsupported argument, or unresolved symbol) and exactly one call of the rule chain matches it, that call gets an information-level highlight with the reason. A new setting, **Show evaluation status and unsupported calls in rule files** (on by default), turns both off.
- Offered the "Rename class to end with ..." quick fix on every missing-suffix warning, not only for `classes().that().resideInAPackage(...).should().haveSimpleNameEndingWith(...)`: class conventions with annotation or `and()` selectors and `andShould()` conditions now offer it ahead of **Go to ArchUnit rule** on the suffix warning, unless another condition of the rule checks the class name in another way, such as `haveSimpleNameStartingWith(...)`, which the rename could make fail. Other failed conditions, anonymous classes, and `package-info` classes still offer navigation only.
- Evaluated more class selectors after `that()` and conditions after `should()` in `classes()` rules, each with the verdict ArchUnit 1.4.1 gives on compiled classes: the simple name (`haveSimpleName`, `haveSimpleNameStartingWith`, `haveSimpleNameContaining`, and their negations) and the fully qualified name, which is the binary name such as `com.example.Outer$Nested` (`haveFullyQualifiedName`, `haveNameMatching`, and their negations). Arguments must be literals; a constant, helper call, or `DescribedPredicate` keeps the rule metadata-only with a reason, and so does a `haveNameMatching` pattern that is not a valid regular expression. A top-level class whose name contains `$` gets no simple-name warning, and local and anonymous classes get no full-name warning. The declaration position (`areTopLevelClasses`, `areNestedClasses`, `areMemberClasses`, `areInnerClasses`, `areAnonymousClasses`, `areLocalClasses`, the matching `be...Classes` conditions, and their negations) follows ArchUnit: an inner class is a nested class that javac does not mark static, so local enums and interfaces are inner and local records are not. Visibility (`arePublic`, `areProtected`, `arePackagePrivate`, `arePrivate`, the matching `be...` conditions, and their negations) and `haveModifier`/`doNotHaveModifier`/`notHaveModifier` now cover every class modifier ArchUnit reads (`PUBLIC`, `PROTECTED`, `PRIVATE`, `STATIC`, `FINAL`, `ABSTRACT`, `SYNTHETIC`) with the modifiers javac adds implicitly; previously only `FINAL` was supported. A modifier that applies only to fields or methods, such as `VOLATILE`, keeps the rule metadata-only. The type kind and inheritance leaves `areAnnotations`, `areAssignableTo`, `areAssignableFrom`, `implement`, `beAssignableTo`, `beAssignableFrom`, and their negations take a resolvable class or String argument; `areAssignableFrom(X)` stays silent for supertypes when ArchUnit cannot import X as a subclass, and `implement` with a class literal that is not an interface stays metadata-only, because ArchUnit rejects it when the rule is created. `resideOutsideOfPackage(...)` and `resideOutsideOfPackages(...)` use the same `PackageMatcher` semantics as `resideInAnyPackage(...)`.
- Added a third inspection, **Suppressed ArchUnit Lens warning** (`ArchUnitLensSuppression`, weak warning, enabled by default), that marks each place where `ArchUnitLens` or `ArchUnitLensRuleLint` is suppressed in a form that takes effect (`@SuppressWarnings` on a declaration, `//noinspection` before a statement, or the `@noinspection` doc tag), because IDE suppression does not affect the ArchUnit test result: it hides only the editor warning, and the ArchUnit test still reports the violation. The platform suppression actions stay available; the policy and the forms are documented in the README files, the inspection descriptions, and the new "Suppression" section of the support matrix.
- Documented where live verdicts differ from ArchUnit in the new "Known differences from ArchUnit" section of the support matrix, linked from the README files and the inspection description.

### Changed

- Reported `notBeAnnotatedWith(...)` and `notBeMetaAnnotatedWith(...)` violations of `classes()` rules, and violations of `noFields()` and `noMethods()` rules whose only condition is `beAnnotatedWith(...)` or `beMetaAnnotatedWith(...)`, on each annotation that carries the forbidden annotation instead of on the class or member name, with a quick fix that removes it, as the exact forbidden-annotation rules already did. The removal is offered only when it cannot make another condition of the same rule fail: not when the rule also requires an annotation, nor, with more than one condition, when another annotation also carries the forbidden one. A warning on a member or class without such an annotation in the source stays on the name and offers navigation only, as does the warning on `b` in `@Marker int a, b;`, whose annotation is written on `a`.
- Reported the same requirement violated by several rules on the same element as one warning instead of one identical warning per rule. Its first line, `ArchUnit rule violations: a, b`, names the rules in alphabetical order, the requirement follows once, the `because` reason of each rule follows as `Reason (a): ...`, and the warning offers **Go to ArchUnit rule** for each rule. A warning of a single rule keeps its text. Dependency warnings on imports and references are unchanged.
- Named each rule by its declaring class and member, `Class.member`, instead of the bare field name, so rules of the same name in different rule classes can be told apart: the Rule Overview rows, details, and search, the first line of a warning (`ArchUnit rule violation: ArchitectureRules.services_end_with_service`), the `Reason (...)` lines and rule order of a shared warning, and the **Go to ArchUnit rule** quick fix use it. The class is shown without its package and with nested classes joined by `.` (`Outer.Inner.rule`), and an `@ArchTest` method gets `()`; a rule of a local or anonymous class keeps its bare name. When two rule classes shown together, in the Rule Overview or in one warning, have the same simple name, both get their package, such as `com.a.ArchitectureTest.services_x` and `com.b.ArchitectureTest.services_x`. Two files that declare the same class in the same package, as two modules can, still show one name; selection and navigation tell them apart by file. Search still finds a rule by its member name. A field and an `@ArchTest` method of the same name in one class are now selected separately in the Rule Overview; before, a click on the gutter icon of either selected the first.
- Turned a `classes()` rule off only by the rule family settings of the conditions after `should()`, no longer also by the settings of its `that()` selector. For example, `classes().that().resideInAPackage("..domain..").should().notBeAnnotatedWith(Entity.class)` now stays live when **Class naming rules** is off and follows **Annotation rules** alone. The support matrix lists which setting governs which rule.
- Left out of the Rule Overview with **Current file only** on the `classes()` rules whose `that()` selector cannot select a class of the current package, such as `classes().that().resideInAPackage("..service..").and().areNotInterfaces()` for a file outside `..service..`; previously only the suffix, forbidden-annotation, and dependency shapes were filtered by package. A selector restricts the package only through `resideInAPackage(...)` and `resideInAnyPackage(...)`: every conjunct of `and()` counts, `or()` counts only when both sides name packages, and `resideOutsideOfPackage(...)` does not count. Warnings do not change.
- Raised the minimum IDE to IntelliJ IDEA 2025.3 (build 253): 0.4.0 and later versions no longer install on IntelliJ IDEA 2025.2, whose users stay on 0.3.3, the last version that JetBrains Marketplace offers them. The [compatibility policy](docs/compatibility-policy.md) ends support for a release line that needs a deprecated API, which 2025.2 did.
- Changed the scope of rules that test classes inherit or include: such a rule no longer applies in all packages, or in the scope of its own class only, but in the union of the scopes of the test classes that run it. A rule that no test class runs keeps its previous scope. An `@ArchTest ArchTests` field now says that the included rules run with the scope of the test class that runs the field, or that the included class could not be resolved.
- Changed which `@AnalyzeClasses` decides the scope of a test class that also reaches one through a meta-annotation or an `@Inherited` annotation of a superclass: when that annotation comes before the directly written `@AnalyzeClasses` in `Class.getAnnotations()` order, its scope now applies, because ArchUnit finds it first.
- Made rules metadata-only instead of live when the only test class that runs them has an annotation that cannot be followed (its retention or meta-annotations do not resolve) before its directly written `@AnalyzeClasses`, because the scope ArchUnit would use cannot be proven.
- Applied `@ArchIgnore` per way of running a rule, as ArchUnit does: on a superclass it no longer removes the rules a test subclass runs; on an inclusion field or an included class it skips the rules reached through it, and a rule that every test class skips is left out. Meta-annotated `@ArchIgnore` is honored, and a test class or included class is skipped as well when one of its interfaces carries `@ArchIgnore` or a superclass carries an `@Inherited` annotation that carries it. The empty `@AnalyzeClasses` package case now resolves against the test class that runs the rule.
- Showed "No rules apply to this package (N in total)" in the Rule Overview when **Current file only** is on and the project has rules but none applies to the current package, instead of the "not discovered" text. The empty overview no longer asks to open rule sources, since discovery searches the whole project through the index; it now describes the discovered declaration form, the scan exclusions, and the support matrix, and lists likely causes: ArchUnit missing from the project libraries, candidate files skipped by scan exclusions, and files that mention `ArchTest` without an `@ArchTest` member that can be listed.
- Skipped rule files in source roots marked as generated sources regardless of the scan exclusion setting, so generated roots that a build import registers as content roots of their own (for example Gradle annotation-processor output below `build/generated`) stay excluded.
- Changed the scan exclusion default from `build/generated,generated` to `generated`, which excludes the same directories under whole-directory matching. A stored value equal to the previous default is migrated on load; customized values are kept and read as directory names.
- Removed the `indexing` and `stale fallback` values from the Rule Overview scan line and the `ArchUnit Lens scan completed` debug log line. ArchUnit Lens does not evaluate rules or refresh the Rule Overview while the IDE indexes, so these values were always `smart` and `no`.
- Lowered the `ArchUnit Lens scan completed` scan metrics line from INFO to debug level, so rule scans after edits no longer add lines to `idea.log` by default. Enable the `#io.github.archunitlens.rules.ArchRuleProjectService` category in **Help | Diagnostic Tools | Debug Log Settings** to write it; the Rule Overview scan diagnostics show the same counts. The **Log scan metrics** setting is removed, and a value stored for it by an earlier version is ignored while the other stored settings are kept.
- Stopped accepting `notHaveNameMatching(...)` as a member condition. ArchUnit has no such method (its name is `haveNameNotMatching(...)`), so a rule containing it does not compile; ArchUnit Lens now lists such a chain as unsupported instead of evaluating it. Member rules with `haveNameMatching(...)` are unchanged, and `haveNameNotMatching(...)` on members stays unsupported.
- Changed how nested types appear in warnings and the Rule Overview: they are now shown by their binary name, such as `com.example.Outer$Nested` instead of `com.example.Outer.Nested`, which is the name ArchUnit prints in its own failure messages.

### Fixed

- Evaluated a Java rule that waited for a class written in another language, such as Kotlin, as soon as that class exists. Before, when the class appeared by an edit of an existing file (for example a Kotlin class renamed to the name the rule references), the rule stayed metadata-only in the Rule Overview and produced no warnings until the next Java edit or file creation. Likewise, a class written in another language that appears in the rule file's package now replaces a class of the same simple name that the rule found through an on-demand (`.*`) import, as the compiler does, instead of the rule checking the old class until the next Java edit.
- Reported a condition that is definitely violated in a `classes()` or member rule with `andShould()` even when another condition of the rule cannot be decided for that class or member, such as an annotation that does not resolve: ArchUnit fails the rule on the violated condition, but ArchUnit Lens stayed silent. Likewise a `noMethods()` or `noFields()` rule with `orShould()` now warns when one of its conditions definitely holds. A condition that cannot be decided still never produces a warning.
- Stopped offering "Rename class to end with ..." for `classes().that().resideInAPackage(...).should().haveSimpleNameEndingWith(...)` when the class name with the suffix appended is not a Java identifier at the file's language level, such as for the suffix `-Impl`; such warnings offer navigation only. The same check applies to the rename on class conventions.
- Listed every `@ArchTest` field and method of the scanned Java sources whose annotation resolves to ArchUnit's `@ArchTest` in the Rule Overview and in the rule-file gutter. Declarations that ArchUnit runs but ArchUnit Lens does not evaluate were missing from the overview: `@ArchTest` methods, `@ArchTest ArchTests` fields, fields that are not `static` or not `final`, fields declared as a subtype of `ArchRule` (such as `ClassesShouldConjunction`) or as another type, and fields without an initializer or whose initializer is a reference such as a `GeneralCodingRules` constant, a cast, a conditional expression, or no call chain. They are now listed as unsupported, not evaluated, with a reason that names the shape and a hint, and never produce warnings; a file whose only rules are `ArchTests` fields is no longer skipped. Only members whose annotation resolves to ArchUnit's `@ArchTest` are added; rules that were evaluated before keep their verdicts. An `@ArchIgnore` on an `@ArchTest` method excludes it like a field.
- Rules declared in Java files outside production and test source roots, such as resource templates and test data, no longer appear in Rule Overview or produce warnings in project sources. Rule-file gutter icons and unsupported-call highlights follow the same source-root check. Rule Overview scan diagnostics and the `ArchUnit Lens scan completed` debug log line show how many candidates were ignored. Marking or unmarking a source root takes effect without editing its files. Java scratch files and Java scripts with a hashbang outside source roots no longer receive ArchUnit Lens warnings.
- Showed `Unsupported or ambiguous ArchUnit rule chain` instead of `cannot resolve symbol` in the Rule Overview for rules whose class literals resolve but whose shape is unsupported, such as `noClasses().that()...should().callMethod(Base.class, "sm")` or `classes().should().callMethod(Base.class, "sm")`. For these shapes, `cannot resolve symbol` now appears only when a referenced class literal actually fails to resolve.
- Stopped the `Go to ArchUnit rule` quick fix from asking to make a read-only file writable when it only navigates; it is no longer offered in batch inspection results or as a "Fix all" action.
- Stopped the settings page from keeping Apply enabled after saving exclusion paths with leading or trailing whitespace, and made settings reloaded from storage at runtime rerun inspections and refresh the Rule Overview when inspection, scan exclusion, or overview values change.
- Evaluated the members and classes that javac generates from mandated forms, as ArchUnit does. Member rules now check record canonical constructors, accessors, component fields, and `equals`/`hashCode`/`toString`, and enum `values()` and `valueOf(String)`; enum and record constructors and implicit default constructors are evaluated by `constructors()...should().bePrivate()` like declared ones. Class rules now check anonymous classes, whose simple name is empty, and the `package-info` class of an annotated package; an enum constant body counts as an enum and a final class, and any other anonymous class as neither, as in the class file. A suffix or annotation rule with only a package selector therefore also warns on anonymous classes in that package, as it fails in ArchUnit; `.and().areNotAnonymousClasses()` in the selector excludes them. Member rules whose declaring-class predicate checks the simple name, such as `areDeclaredInClassesThat().haveSimpleNameEndingWith(...)`, now also apply to members of anonymous classes. Compiler-synthesized members such as `$values()` and `$VALUES` are not evaluated.
- Evaluated the constructors that javac generates for anonymous and local classes, and the annotations of `package-info`, as ArchUnit does ([#263](https://github.com/SeongHo5/archunit-lens/issues/263)). `constructors()...should().bePrivate()` now warns on the constructor of an anonymous class, which javac generates package-private, on the base type reference (not for the class body of an enum constant, whose constructor access depends on the bytecode target), and on the default constructor of a local class, which has the access of the class, on the class name; both offer navigation only. Class rules now read the package annotations that javac retains as the class annotations of `package-info`, with `SOURCE` retention, `@Target(ElementType.PACKAGE)`, repeated annotations, and meta-annotations handled as for classes, so annotation selectors and conditions and the exact `noClasses()...should().beAnnotatedWith(...)`, `classes().that().areAnnotatedWith(...).should().notBeAnnotatedWith(...)`, and `classes().that().areInterfaces().should().notBeMetaAnnotatedWith(...)` rules now warn on the package name of an annotated `package` statement.
- Translated the Rule Overview reason for helper-backed custom `ArchCondition` rules into Korean; it was shown in English because the key was missing from the Korean bundle.
- Stopped class rules from reporting warnings on the type parameters of generic classes and methods, which ArchUnit never treats as classes.
- Restored exact `accessField` warnings for enum constant reads, which 0.3.2 wrongly treated as inlined constants. Only `final` primitive and `String` constant variables remain excluded; `case` labels and annotation attribute values still produce no warning.
- Started the class suffix rename quick fix outside a write action so the IDE no longer logs "Refactorings should not be started inside write action" when it runs, and skipped the rename for read-only files.
- Resolved the inspection name, inspection group, and settings page display names from the plugin message bundle instead of showing raw `%` keys, and moved the settings page under Settings | Tools as documented.
- Matched Rule Overview search against the predicate and condition text shown in the details (for example `resideInPackages(..svc..)`) and the rule file name, instead of the internal representation of the rule model. The search hint now lists what is searched.
- Kept the selected rule selected when the Rule Overview refreshes or its search and filters change; the first rule is selected only when the selected rule is no longer listed.
- Refreshed the Rule Overview shortly after Java source edits while the tool window is showing, and when it is shown again after edits made while it was hidden, so edited rules no longer stay stale until **Refresh**.
- Stopped the Rule Overview from scanning rules again for each search keystroke and **Supported**, **Unsupported**, or **Diagnostics** filter change; these now re-filter the last scan result.
- Matched scan exclusions by whole directory names in the rule file's path inside the project, taken from the topmost content root that contains the file (normally the project directory), instead of substrings of the absolute path. Rule files in paths such as `regenerated/` or in a checkout below a `generated-*` directory are no longer silently excluded, and multi-segment entries such as `build/generated` match consecutive directories. A customized value that relied on matching part of a directory name or a file name no longer excludes those files.
- Corrected three display strings that misstated a rule: a supported `noClasses().should().callMethod(...)`, `accessField(...)`, or `callConstructor(...)` rule showed `Polarity: positive (should)` in the Rule Overview instead of `negative (no...should)`; member modifier conditions such as `noMethods().should().bePackagePrivate()` showed `bePackage-private` in the Rule Overview and `be package-private` in the warning instead of the DSL method name `bePackagePrivate` (likewise `be private` and `notBe final` are now `bePrivate` and `notBeFinal`); and the English name of the annotation removal quick fix, `Remove annotation forbidden by ArchUnit rule 'Service'`, now reads `Remove annotation 'Service' forbidden by an ArchUnit rule`.
- Stopped matching package segments that contain non-ASCII characters or `$` through `..`, as ArchUnit 1.4.1 does; for example, `..domain..` no longer matches `한글.domain` or `a$b.domain`.
- Matched identifiers that contain `$` as ArchUnit 1.4.1 does: the `$` acts as a regular-expression end anchor, so `com.a$b` no longer matches the package `com.a$b`.
- Applied ArchUnit 1.4.1 validity rules to empty and dot-only identifiers: `""` and `..` are now live and match like ArchUnit (`""` matches only the default package; `..` matches the default package and packages with at least two segments, but not a single-segment package such as `com`), while identifiers with three or more dots in a row, such as `...`, stay metadata-only.
- Matched exact `callMethod` and `accessField` owners to the owner javac records, as ArchUnit does: `java.lang.Object` methods such as an unqualified `wait()` or `plain.hashCode()` now match `Object`, unqualified static members of an enclosing class match their declaring class, statically imported members match the class named in the import, static calls through an on-demand import or a nested class qualifier such as `Outer.Nested.sm()` match the resolved class instead of a name guessed from the qualifier text, and calls on anonymous or local class instances such as `new Thread() { ... }.start()` no longer warn for the base class.
- Matched direct annotation checks (`areAnnotatedWith`, `beAnnotatedWith`, `notBeAnnotatedWith`, forbidden-annotation and member annotation rules) only against declaration annotations that remain in class files, as ArchUnit does. SOURCE-retained annotations such as Lombok's no longer produce warnings or the remove-annotation fix, a repeated `@Repeatable` annotation counts only as its container, and a type-use-only annotation on a field, method, or constructor no longer counts. Required-annotation rules now report such annotations as missing.
- Stopped reparsing every ArchUnit rule file after each Java edit. A rule file is parsed again only when it, a class, constant, supertype, or static import its rules resolved against, the project roots, or the indexing state changes, or when a new class shadows a name it imported on demand; rule files with unresolved names still refresh after any Java edit and after a file is created, deleted, moved, or renamed.
- Stated the violated requirement (the required suffix, the forbidden annotation or meta-annotation, the interface requirement, or the required supertype) in warnings from package-scoped suffix rules, forbidden and exclusive annotation rules, `haveSimpleNameEndingWith(...)` interface rules, and class and method meta-annotation rules. These warnings named only the rule, while the same requirement written as another rule shape already showed it.
- Displayed the rule name, `because` reason, and pattern and type names verbatim in the editor warning, its tooltip, the Problems view, and the Inspect Code results tree. Text such as `#ref`, `#loc`, `<code>`, or `&amp;` was interpreted by the IDE, so `.because("see adr.md#references")` was shown with the class name in place of `#ref`. Inspection result exports (XML, HTML, `inspect.sh`, Qodana) still show such text with escape characters; text without these sequences is exported unchanged.
- Stopped treating an annotation whose type does not resolve, for example because an import is missing, as absent: `beAnnotatedWith`/`notBeAnnotatedWith` class conditions now leave the verdict unknown, with no warning, when the class carries an annotation whose type does not resolve, has the same simple name as the rule's annotation (or is written more than once, since javac may then record a container of any name), and no resolved annotation decides it. An unresolved annotation with a different simple name still counts as a different annotation. The forbidden-annotation and exclusivity rules no longer match an unresolved annotation by its written name. `beAssignableTo` and QueryMapper-style interface rules likewise no longer warn on a class whose `extends`/`implements` hierarchy contains an unresolved type, such as a not-yet-generated base class.
- Read string type arguments as JVM binary names, as ArchUnit does: `areAnnotatedWith("pkg.Outer$Nested")` and the other annotation, meta-annotation, assignability, `implement`, raw return type, and exact code-access type arguments now match a nested type, while the canonical `"pkg.Outer.Nested"` matches no class; a canonical nested name that must resolve keeps the rule metadata-only.
- Stopped treating interfaces and annotation types as assignable to `java.lang.Object`: ArchUnit drops the superclass of an interface, so `beAssignableTo(Object.class)` now warns on them, `notBeAssignableTo(Object.class)` no longer does, and `areAssignableTo(Object.class)` no longer selects them, also after `areDeclaredInClassesThat()`.
- Stopped `beAssignableTo`, `implement`, and their negations from warning on an anonymous class whose base type, or a supertype of it, does not resolve: such a class cannot be compiled yet, so the verdict is unknown.
- Stopped `callConstructor` rules from warning on constructor calls that do not compile on IntelliJ IDEA 2025.3 and later. For a class without a declared constructor, `new Target(1)`, `super(1)`, `new` on an abstract class, and `new` on a class that the caller cannot access were reported as calls of its default constructor; they now produce no warning again, while valid calls such as `new Target()` and `super()` still do.

## [0.3.3] - 2026-12-10

Patch release that republishes the 0.3.2 plugin with the author signature applied to the Marketplace archive.

### Fixed

- Published the author-signed plugin archive. The 0.3.1 and 0.3.2 archives were uploaded without the author signature because the release pipeline selected the unsigned build output. Plugin behavior is unchanged from 0.3.2.

## [0.3.2] - 2026-10-09

Patch release focused on accurate ArchUnit scope and bytecode-aligned rule matching, with fresh editor diagnostics and rule overviews.

### Fixed

- Followed Java editor selection in Current file only Rule Overview, rejecting stale refreshes during rapid switches and restoring project-wide scope when no Java editor is selected.
- Refreshed active editor diagnostics and existing Rule Overview panels when settings are applied, and synchronized overview filters without restoring stale preferences.
- Excluded rules disabled by ArchUnit `@ArchIgnore` on fields or declaring test classes from live warnings and Rule Overview, refreshing cached discovery after ignore edits and annotation resolution changes.
- Excluded SOURCE-retained applied and intermediate annotations from live class/member meta-annotation facts and removal fixes, preserving CLASS/RUNTIME and default CLASS paths.
- Included enclosing-instance parameters in exact source inner-constructor signatures across construction and delegation calls, and suppressed unprovable compiled inner signatures.
- Preserved `@AnalyzeClasses` package scopes for Java constants, mixed arrays, resolved `packagesOf`, and default test-class packages. Unresolved/custom import scopes remain metadata-only instead of producing global or partial warnings; external constant edits refresh scope caches.
- Required uniquely resolved ArchUnit entry-point ownership before enabling live rules, keeping same-name project helpers and unresolved or ambiguous roots metadata-only.
- Excluded inlined primitive/String constant field reads from exact access warnings while preserving nonconstant reads and explicit writes.

## [0.3.1] - 2026-09-29

Patch release focused on accurate package-rule feedback, fresh rule discoveries, and safe rename previews.

### Fixed

- Kept unsupported package patterns metadata-only across dependency, class suffix, and forbidden-annotation rules, including mixed pattern lists.
- Matched dependency targets by their actual package, including nested classes, while preserving import/reference deduplication and avoiding dependency resolution during indexing.
- Refreshed cached rules and overview data after source edits with identical text hashes while retaining unchanged-file reuse.
- Disabled unsupported class-suffix rename previews without changing the actual rename, usage updates, or undo behavior.

## [0.3.0] - 2026-08-11

Minor release focused on live member conventions and exact signature-aware code-access feedback.

### Added

- Expanded statically provable class conventions with record, final-modifier, composed meta-annotation, and safe literal package-array facts.
- Added live positive method/constructor conventions and negative field/method conventions for supported annotations, names, modifiers, and declaring-class facts.
- Added exact `noClasses()` field, method, and constructor access checks with overload-aware erased signatures, primitive/array/vararg parameters, explicit and implicit constructor calls, and bounded `andShould()` / `orShould()` chains.

### Fixed

- Kept unresolved, indexing-mode, dynamic, helper-backed, and mixed unsupported rule shapes warning-free while bounding editor-path PSI resolution.

## [0.2.1] - 2026-07-31

Patch release focused on accurate meta-annotation warnings, clearer custom-condition metadata, and leaner editor inspections.

### Fixed

- Matched direct and transitively composed meta-annotations with cycle-safe traversal while keeping unresolved paths warning-free.
- Reported helper-backed custom `ArchCondition` rules with stable metadata, the helper condition name, and separate `.because(...)` reason text without enabling live warnings.
- Skipped Java reference resolution when no enabled package-dependency rule applies, reducing unnecessary editor hot-path work.

## [0.2.0] - 2026-07-16

Minor release focused on live editor feedback for statically provable Java class conventions.

### Added

- Added live Java class conventions for annotation, package, suffix, interface, enum, and resolvable assignability leaves.
- Added left-associative class predicate `and()` / `or()` and independent `andShould()` condition evaluation when the full tree is statically supported.
- Added Spring, MapStruct, and MyBatis convention coverage plus metadata-only proof for deferred method/constructor and code-access rules.

### Fixed

- Preserved receiver-only ArchUnit call chains and ordered argument kinds so dynamic or helper-backed arguments cannot be partially interpreted.

## [0.1.3] - 2026-07-08

Patch release that republishes the 0.1.2 plugin updates under a new immutable Marketplace version.

### Fixed

- Kept the published plugin behavior aligned with 0.1.2 after the release pipeline retry required a new Marketplace version.

## [0.1.2] - 2026-07-08

Patch release focused on safer navigation, clearer overview filtering, and more precise unsupported-rule messaging.

### Fixed

- Lowered **Go to ArchUnit rule** quick-fix priority so direct code fixes stay easier to pick.
- Kept quick-fix navigation and Rule Overview formatting inside safe IntelliJ read boundaries.
- Widened the Rule Overview search field for long rule names.
- Clarified unsupported reasons for multi-package rule shapes.

## [0.1.1] - 2026-07-03

Patch release focused on Rule Overview refresh stability.

### Fixed

- Prevented Rule Overview refresh from reading PSI outside IntelliJ read actions.

## [0.1.0] - 2026-07-01

Initial public release.

### Added

- Live IntelliJ IDEA inspections for a conservative Java ArchUnit rule subset.
- Rule support for package dependency bans, class suffix rules, forbidden annotations, annotation exclusivity, QueryMapper-style interface rules, and literal class/method meta-annotation rules.
- Static handling for `@AnalyzeClasses(packages = ...)` scope and `.because("...")` reason text.
- Resolved Java dependency-reference diagnostics for imports, inheritance, fields, methods, constructors, inline FQNs, and wildcard-import-backed references.
- Rule Overview tool window with supported/unsupported rule metadata, source navigation, filters, scan metrics, and indexing/cache diagnostics.
- Settings UI for rule-family toggles, scan exclusions, overview visibility, diagnostics, and metrics logging.
- Safe quick fixes for rule navigation, class suffix rename, and forbidden annotation removal.
- English/Korean README, inspection descriptions, support matrix, CI, plugin verification workflow, and contribution guide.

### Known limitations

- ArchUnit Lens never executes ArchUnit rules, helper methods, lambdas, `DescribedPredicate`, `ArchCondition`, or project code.
- Method-style `@ArchTest` rules, Kotlin rule parsing, Kotlin target inspection, unresolved references, and arbitrary boolean/member DSL chains do not produce live warnings.

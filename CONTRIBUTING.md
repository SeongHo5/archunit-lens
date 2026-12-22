# Contributing to ArchUnit Lens

Thanks for helping improve ArchUnit Lens. The plugin is intentionally conservative: ArchUnit tests remain the source of truth, and the IDE inspection is early feedback for statically provable Java DSL subsets only.

## Development environment

- Use JDK 21 for local builds and tests, matching the repository's CI baseline and configured Kotlin toolchain.
- `JAVA_HOME` selects the JDK that launches Gradle. The Kotlin Gradle plugin compiles with the configured JDK 21 toolchain, and the tests run on the JetBrains Runtime bundled with the IntelliJ IDEA release they run against; keeping `JAVA_HOME` and the toolchain on JDK 21 matches CI and avoids relying on a separate local toolchain installation.
- Use the Gradle wrapper from the repository root.

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21'
.\gradlew.bat test
.\gradlew.bat ktlintCheck
.\gradlew.bat check
.\gradlew.bat buildPlugin
.\gradlew.bat verifyPlugin
```

On Unix-like shells, use the same task names with `./gradlew`.

### Other IntelliJ Platform versions

The build compiles and tests against the compile target, the `intellijIdea(...)` version in `build.gradle.kts`, and derives the `since-build` of the plugin from it (see the [compatibility policy](docs/compatibility-policy.md)). The `platformVersion` property replaces the compile target with another IntelliJ IDEA release to run the tests on it. The `since-build` then follows that release, so such a build is for tests only: `signPlugin` and `publishPlugin` refuse it. The bytecode level stays the same: the compiler stays on the JDK 21 toolchain, and the tests run on the JetBrains Runtime bundled with the selected release.

```powershell
.\gradlew.bat test "-PplatformVersion=2026.3.1"
```

Each release is downloaded once into the Gradle cache and takes several GB there.

### Continuous integration

| Workflow | When | What |
| --- | --- | --- |
| `CI`, job `Gradle verification` | every pull request and push to `main` | `ktlintCheck`, `check`, `buildPlugin`, `verifyPluginStructure` on the compile target |
| `Plugin Verification` | pushes to `main`, tags, and pull requests that change the build or the plugin descriptor | `buildPlugin` and `verifyPlugin` on the `recommended()` IDE selection |
| `Scheduled Checks` | every Monday and on demand | `test` on the other supported release lines, `verifyPlugin`, and the `testIdePerformance` smoke and the `testIdeScenarios` IDE scenarios on the compile target |
| `ArchUnit DSL Comparison` | every Monday and on demand | `compareArchUnitDsl` against the latest ArchUnit release |

The release lines that `Scheduled Checks` tests are the `platform-version` list of its `platform-tests` job in `.github/workflows/scheduled-checks.yml`: one IntelliJ IDEA release, the latest patch, for every supported release line above the compile target. The [compatibility policy](docs/compatibility-policy.md#verification) says when that list changes. A pull request is tested on the compile target only, because another release line could otherwise fail it without any change of its own; to test a branch on the other release lines, start `Scheduled Checks` on that branch from the Actions tab. A failed `Scheduled Checks` run opens an issue titled "[Infrastructure] Scheduled Checks failed", or comments on it while it is open; close the issue once the failure is resolved. The run keeps the test reports of each release, the Plugin Verifier reports, and the artifacts of the performance smoke and the IDE scenarios, including their `idea.log`, for 90 days.

Maven Central answers too many requests with HTTP 429, and Gradle then fails the build even when a later repository has the artifact. The content filter of `mavenCentral()` in `settings.gradle.kts` therefore keeps Maven Central out of the lookups of IntelliJ Platform coordinates, which only the IntelliJ Platform repositories serve. The Gradle jobs of `CI`, `Plugin Verification`, `Scheduled Checks`, and `Publish Plugin` download their dependencies first, in a step that runs `./gradlew resolveDependencies` through `.github/scripts/retry.sh` and is repeated up to twice, after 60 and then 120 seconds; the steps after it find their dependencies in the Gradle cache, and a failed test or check is never repeated.

Maven Central refuses a runner, by its IP address, for longer than those pauses, while the other runners of the same run download without a refusal. So when a job of a `CI`, `Plugin Verification`, or `Scheduled Checks` run fails in `Download dependencies`, the `Rerun Refused Downloads` workflow (`.github/workflows/rerun-refused-downloads.yml`) runs the failed jobs of that run again once, on other runners; it never runs a second attempt again, and it leaves `Publish Plugin` to a person. The failure report of `Scheduled Checks` then comes from the second attempt, unless a job of the first attempt was cancelled, for example by its timeout: that run is reported at once. The jobs that run again repeat their tests and checks with the same commit; nothing else is repeated automatically.

## Rule-support policy

New live-warning support is accepted only when all of the following are true:

1. The rule can be interpreted from static Java PSI evidence.
2. No ArchUnit rule, project helper method, lambda, `DescribedPredicate`, or `ArchCondition` implementation needs to be executed.
3. Resolve failures or ambiguous chains produce no live warning.
4. Parser/discovery tests and inspection fixtures prove positive, negative, and no-warning behavior.
5. `docs/rule-support-matrix.md`, README files, inspection descriptions, and release notes stay aligned.

Unsupported or uncertain chains should be retained as metadata for the Rule Overview when possible, but they must not emit editor warnings.

## Adding a DSL leaf

A leaf is one supported ArchUnit DSL method, such as `haveSimpleNameEndingWith` or `bePackagePrivate`. A leaf at a class position (a class predicate after `classes().that()` or after a dependency condition, a class condition after `should()`, a code access condition, a dependency condition, or a class predicate after `areDeclaredInClassesThat()`) or at a member position (a member predicate after `that()` or a member condition after `should()` of a member rule) is one row of the specification table of that position in `rules/DslSpec.kt`, and the parser derives the rest of items 2 to 5 from the rows. Work through the list in order and search for the name of a neighbouring leaf to confirm that every place was found. Function names are given for orientation and may move; the purpose of each item stays.

1. IR node (only when no existing node fits): `PredicateExpr`, `ConditionExpr`, `MemberPredicateExpr`, `MemberConditionExpr` in `rules/RuleIr.kt`. `ArchUnitLensRuleIrDisplayContractTest` and `ArchUnitViolationMessageContractTest` enumerate `PredicateExpr`, `ConditionExpr`, and the violation types, and `ArchUnitLensConditionNotationAgreementTest` enumerates all four node types, through `SealedHierarchy.kt`, so a new subtype of those needs a sample there.
2. Row: add one row per position that supports the method to `CLASS_PREDICATE_LEAVES`, `CLASS_CONDITION_LEAVES`, `CODE_ACCESS_CONDITION_LEAVES`, `DEPENDENCY_CONDITION_LEAVES`, `MEMBER_DECLARING_CLASS_PREDICATE_LEAVES`, `MEMBER_PREDICATE_LEAVES`, or `MEMBER_CONDITION_LEAVES` in `rules/DslSpec.kt`: the method name, its argument kind (`DslArguments`), the rule polarities that take it when they differ from those of the table, and the IR node it builds. A row of a member position is taken in rules of both polarities; it names the member subjects whose rules take it when they differ from those of the table (`subjects`), and the node of a subject that needs another one (`subjectNodes`), as constructors do for `bePrivate`. List only the subjects whose ArchUnit type declares the method: `constructors()` continues with `CodeUnitsThat` and `CodeUnitsShould`, which have no `areStatic()` or `beStatic()`. The parser derives from the rows the name sets of those positions (`CLASS_PREDICATE_LEAF_NAMES`, `MEMBER_CONDITION_LEAF_NAMES`, and the others), the argument expectation that `validateStaticArguments` checks, the package identifier, regular expression, `JavaModifier`, and interface checks, the conversion of each position, the unsupported reason of a call that the position does not take (item 5), and `TYPE_NAME_ARGUMENT_NAMES`. Argument checks run by method name over the whole chain, so the rows of one name must have the same `DslArgumentCheck`; only the `TypeLookup` of a type argument may differ by position, as it does for `areAnnotatedWith`. An argument that no existing kind describes needs a new `DslArguments` kind and `DslArgumentCheck`, with its expectation in `expectation()` and its reading in `argumentReader` (both in `rules/ArchRuleParser.kt`). `DslSpecTableTest` fails when the rows of one name disagree on the check or a row has no argument expectation, and `DslSpecPositionTest` fails when a row is not accepted at its position, or at a member position in a rule of a subject and polarity that its row lists, or when a name is accepted at a position without a row.
3. Dependency targets: a row of `DEPENDENCY_CONDITION_LEAVES` takes the `CLASS_PREDICATE_LEAVES` row that follows it as its target, built by `parseDependencyConvention` into `ConditionExpr.Dependency`, whose `kind` and `mode` name the DSL method, so a class predicate row is a dependency target too. The polarities of the row are those in which one dependency alone violates the rule: `noClasses()` for `DependencyMode.ANY`, which forbids the targets that the predicate selects, and `classes()` for `DependencyMode.ONLY`, which forbids the others. In the other polarity a class violates the rule by a dependency that it lacks, which Lens cannot prove, since ArchUnit reads dependencies that Lens does not model; `conditionEvidence` (`rules/LiveArchRule.kt`) reads the polarities from the row. A new `DependencyMode` decides in `DependencyReporter` (`inspections/ArchUnitLensInspection.kt`) which targets it forbids. A new `DependencyKind` decides which evidence of `DependencyEvidenceCollector` it counts in `isCountedBy`, whether it reads the types that declarations name in `countsTypeReferences`, and whether it counts the accesses that javac writes without code in the source in `countsGeneratedAccesses` (all in `rules/evaluator/DependencyEvidence.kt`), the message of its warning in `detailMessage` (`inspections/ArchUnitViolation.kt`), and which known blind spots it lists in `KnownBlindSpots`; all are `when` expressions without `else`. Support must be identical across positions, or the difference must be deliberate and documented. A target is any class that Java code names, not only a Java source: a compiled class of the JDK or a library, whose facts are the flags of its class file, or a class of another JVM language such as a Kotlin light class, which decides only its name and package (`ClassFactSource` in `rules/evaluator/ClassDeclarationFacts.kt`). Sort a new `PredicateExpr` leaf into `readsClassFile` in `rules/evaluator/ClassSubjectEvaluator.kt`, a `when` without `else`, and give its value on an array type in `rules/evaluator/ArrayTypeFacts.kt`, from the facts that ArchUnit stubs for an array (`ImportedClasses.stubClassOf`), pinned by `dependencyRule/arrayTargets`. `TargetClassFactsTest` evaluates every `CLASS_PREDICATE_LEAVES` row with sample arguments on compiled JDK classes, on compiled library classes that javac would not write, and on a light class, and fails when a verdict differs from the one ArchUnit reads from the class file, which the test reads with ASM, or when a light class decides more than its name and package. It also evaluates the negation of each leaf (`negated()` there, a `when` without `else`) and fails when the two verdicts are not opposite or both `null`, also on classes whose supertypes or annotations do not resolve: a rule that allows only some classes warns on each `false`. A fact that the compiled class does not show, such as `SYNTHETIC`, must stay `null`; a new argument kind needs samples in `samplePredicates` there.
4. Cache invalidation: nothing to add. `ArchRuleFileDependencies` tracks the class that a String argument names, so the rule is re-evaluated when that class changes, for every name with `ArgumentExpectation.Annotation`, the expectation of an argument that names a type, whether an annotation or not: every row with a `DslArguments.TypeName` argument (`TYPE_NAME_ARGUMENT_NAMES` in `rules/ArchRuleParser.kt`). A leaf whose verdict depends on resolving other files in another way needs its own tracking there and a regression test in `ArchRuleFileDependencyCacheTest`.
5. Unsupported reasons: nothing to add for a row. The parser stops at the first call that blocks a rule and takes its reason from the rows there (`convertAt` in `rules/ArchRuleParser.kt`, [#161](https://github.com/SeongHo5/archunit-lens/issues/161)): a name with no row at that position is `UNSUPPORTED_AT_POSITION` when another position, the grammar, or a rule modifier takes it, otherwise `UNSUPPORTED_METHOD` or `UNKNOWN_METHOD` by whether the call resolves to ArchUnit; a row that does not list the subject of the rule or take its polarity is `UNSUPPORTED_FOR_SUBJECT` or `UNSUPPORTED_POLARITY`; and an argument that the row cannot read is the reason that the `DslArgumentReader` function of its `DslArguments` kind returns. A new `DslArguments` kind returns a `DslRead.Rejected` with the reason that names the call and the argument (`argumentReader` in `rules/ArchRuleParser.kt`). A shape outside the rows, such as a connective or a call after the target of a dependency condition, names its call with `ChainCalls.blocked` and a `UnsupportedCallKind`; a new kind needs its Rule Overview key (`overview.unsupported.call.*`) in both bundles. `UnsupportedCallReasonTest` pins the reasons by value.
6. Display strings: give the node its DSL notation in `dslText()` in `rules/RuleDslText.kt` (method name and arguments; `resideInAPackage` and `resideInAnyPackage` are documented as `resideInPackages`, and a call that selects classes for the next call takes that call as its argument). It is the only code that turns rule IR nodes into text: the Rule Overview, its search, the descriptor of member rules, and the warning detail that names a condition read it, and `RuleDslTextTest` fails when another file of the main source set renders a node. Give it ArchUnit's own wording in `archUnitText()` in the same file, the words that ArchUnit writes into its rule description, only once an oracle rule pins them; until then return `null`, and the requirement line of the warning keeps the DSL notation. Add the form to `ArchUnitWordingSamples`: `ArchUnitOracleDifferentialTest` fails when the wording differs from ArchUnit's rule description or when no oracle rule uses a worded form, and `ArchUnitWordingTest` fails when a node type has no sample.
7. Settings family: map the node to its toggle in `isEnabledBy` in `inspections/ArchUnitLensInspection.kt`. Missing it makes the toggle ineffective for the rule.
8. Evaluation: handle the node in `rules/evaluator/ClassSubjectEvaluator.kt` or `MemberSubjectEvaluator.kt`. These are `when` expressions over sealed types, so a gap usually fails to compile. A class node needs a branch in `rules/GeneratedClass.kt` and a member node one in `rules/GeneratedMember.kt` as well, which decide it for the class and the members that javac generates without a source element, so that the Rule Overview lists the ones that can violate a rule as known blind spots. A code access leaf is instead matched access by access by `CodeAccessMatcher` in `inspections/ArchUnitLensInspection.kt`, through `rules/evaluator/ExactCodeAccessEvaluator.kt`, and counts as one in `isCodeAccessLeaf` in `rules/RuleIr.kt`. A dependency leaf is matched dependency by dependency by `DependencyReporter` in `inspections/ArchUnitLensInspection.kt`, on the evidence of `DependencyEvidenceCollector`: its target leaf through `packageValue` or else `matchesPredicate` on the target class, and the selector on the class that holds the dependency, both in `ClassSubjectEvaluator.kt`; `conditionEvidence` in `rules/LiveArchRule.kt` decides which of the three paths evaluates a class rule.
9. Violation and message: add the violation type in the evaluator and its message in `inspections/ArchUnitViolation.kt`, with the key in both `messages/ArchUnitLensBundle.properties` and `ArchUnitLensBundle_ko.properties`. Add Rule Overview keys (`overview.*`) in both bundles as well.
10. Tests: parser tests for accepted and rejected shapes, an inspection fixture with a positive control for every no-warning assertion, and a sample in the contract tests named in item 1 when the node is enumerated there.
11. ArchUnit oracle: add a scenario under `src/test/testData/archunitOracle/scenarios` (see the oracle section) and remove or add `known-differences.txt` entries as the verdicts change.
12. Documentation: the files in "Documentation and release contract". A row also changes the appendix of `docs/rule-support-matrix.md`: copy the block that `DslSupportAppendixTest` prints when it fails.

`ArchUnitLensDisplayStringAgreementTest`, `ArchUnitLensGeneratedDisplayStringTest`, and `ArchUnitLensConditionNotationAgreementTest` check the display strings of item 6, and `DslSpecTableTest` and `DslSpecPositionTest` check items 2 and 3. `DslReferenceNameTest` checks that every name in the entry-point and leaf sets of items 2 and 3 exists in the ArchUnit reference version at that position (member positions against the union of the member subject types, and each member row against the type that `that()` or `should()` returns for every subject it lists), so a misspelled or invented name, or a subject whose type lacks the method, fails. It also checks each row of the entry point table `ARCHUNIT_ENTRY_POINTS` in `rules/DslSpec.kt` against the ArchUnit class that the row names as its owner, `ArchRuleDefinition` with its `Creator` or `Architectures`: one row per public static method, with the subject or the rule type of the type it returns, the argument of its overloads, and the polarity of its name. Tick the "Adding a DSL leaf" line of the pull request template once every item was checked.

### Layer rules

A `layeredArchitecture()` or `onionArchitecture()` chain has its own grammar, `LAYER_CHAIN_METHODS` in `rules/LayerRuleSpec.kt`: one row per method with the ArchUnit type it is called on, its argument kind (`LayerArguments`), the type it returns, and its effect on the `LayerRule` that `LayerRuleParser` builds. To read another method of such a chain, add its row; do not add a name list to a parser. `LayerRuleSpecReferenceTest` compares the rows with `Architectures` of the ArchUnit reference version and fails for a public method or overload that is neither a row nor on its `NOT_READ` list. An argument reason of a layer rule carries the index of its call, because a chain repeats `layer(...)`, `definedBy(...)`, and `whereLayer(...)`. An onion chain defines `OnionParts`, which `LayerRule.ofOnion` translates into the layers and constraints that ArchUnit builds from them, so after the parser only the texts and the known blind spot of an empty layer tell the two apart.

A rule that is read completely is a `LayerConventionRule`. `LayerRuleEvaluator` decides from the packages of the two classes which constraints a dependency violates, and `LayerDependencyReporter` applies it to the same `DependencyEvidence` that the dependency rules read, so a new kind of dependency reaches layer rules as well. Cover a change with a `layerRule/` or `onionRule/` oracle scenario.

## Test and fixture conventions

- Production Kotlin code lives under `src/main/kotlin/io/github/archunitlens`.
- Classes that run only inside an IDE that a test task starts, the performance smoke (`src/test/performance/README.md`) and the IDE scenarios (`src/test/ide-scenarios/README.md`), live in the `performanceSmoke` source set (`src/performanceSmoke/kotlin`). They are compiled against the plugin and never packaged; `check` compiles them, and `verifyPluginJarExcludesTestOnlyCode`, also part of `check`, fails when the plugin JAR contains a class or other file of `io.github.archunitlens.performance`.
- Tests mirror that package structure under `src/test/kotlin` and use JUnit 4 plus IntelliJ Platform fixtures.
- Java fixture inputs belong in `src/test/testData`; move high-value inline snippets there when changing a scenario.
- Name tests after the rule or quick fix behavior they protect.
- Add parser/package tests for rule interpretation changes and inspection fixture tests for editor behavior.
- Most fixtures use minimal source stubs (`addArchUnitEntryPointDeclarations`, `addArchUnitJavaModifierDeclaration`) that mirror ArchUnit 1.4.1 only as far as a test needs. Add stub files at the path their package declaration implies (`addJavaFileAtPackagePath`, or `com/tngtech/...` relative to the light fixture's `src` root), not under `src/test/java/...`.

### Real-library fixtures

`RealLibraryInspectionTest` runs against compiled classes: the JDK of the test run (`RealJdkProjectDescriptor`) and the real ArchUnit JAR as a PSI library root (`RealJdkAndArchUnitProjectDescriptor`). Use it for paths that only compiled PSI reaches, such as library enum constants, retention and meta-annotations of compiled annotations, `@SuppressWarnings` resolution, and the real signatures of `ArchRuleDefinition`; keep fast scenario tests on stubs. Fixture inputs are under `src/test/testData/realLibrary`.

The JAR is the artifact that the `oracle` configuration already resolves. The `test` task passes its path in the system property `archunitlens.oracle.archunitJar`, as a declared input, and the fixture attaches it as a library root. It must never be added to the test classpath, and no other library may be attached this way; `verifyArchUnitOracleIsolation` also checks the `test` task classpath. The `archunit-junit` artifacts are not available, so such fixtures declare `@ArchTest` and `@AnalyzeClasses` as source stubs (`src/test/testData/realLibrary/junit`).

## ArchUnit oracle scenarios

`./gradlew test`, and therefore `check`, compares ArchUnit Lens with real ArchUnit. The `generateArchUnitOracleVerdicts` task compiles every scenario under `src/test/testData/archunitOracle/scenarios` with javac, evaluates its rules with the ArchUnit reference version (see below), and writes one `(rule, class, violated)` verdict per line to `build/archunit-oracle/verdicts.tsv`. `ArchUnitOracleDifferentialTest` puts the same sources into an IntelliJ fixture and compares the inspection warnings class by class.

The same file records ArchUnit's wording, which the requirement line of a warning reproduces: a `rule-description` line per rule with `ArchRule.getDescription()`, the text that ends with `, because <reason>` when the rule has one, with a line feed for the platform line separator that ArchUnit writes between the lines of a layer rule, and a `violation-message` line per violation message of each violating class, sorted. The line number of each `(File.java:N)` source location in a message is removed to `(File.java)`, so that an edit to a scenario source does not change the messages of its other lines, and messages of a class that are then equal are written once. Each text is in double quotes, with `\`, tab, line feed, and carriage return escaped as `\\`, `\t`, `\n`, and `\r`. `ArchUnitOracleDifferentialTest` compares the description that ArchUnit Lens derives with the `rule-description` of every rule, and `ArchUnitOracleArchUnitVersionTest` checks that the reference and the compared ArchUnit release give the same descriptions. The violation messages are recorded for reference and not compared: the second line of a warning stays ArchUnit Lens's own sentence. An `empty-layer` line names each layer that ArchUnit reports as empty, which blames no class; the differential test compares it with the layers that Lens reads as not optional.

To add a scenario, create a directory `scenarios/<family>/<scenario>/` that holds:

- `ArchitectureRules.java` with the `@ArchTest static final ArchRule` fields. Use only rule forms that ArchUnit accepts and that ArchUnit Lens reports as supported.
- The Java sources the rules are evaluated on. Every file is placed by its `package` declaration, so the directory can stay flat. Use `com.example` packages.

Both sides evaluate the rules on every class of the scenario, unless the `@AnalyzeClasses` annotation of a rule class names packages: then the oracle imports these packages as ArchUnit does, with the other classes of the scenario on the class path, and still writes a verdict for every class (`layerRule/restrictedScope`).

No test code changes are needed. Run the comparison alone with `./gradlew test --tests '*ArchUnitOracle*'`.

When the two disagree, the test prints the line to add to `src/test/testData/archunitOracle/known-differences.txt`. List a difference there with a one-line reason and its tracking issue, or with `#<issue> policy` when that issue decided that the difference stays, instead of bending a verdict to make the scenario pass. A listed difference that no longer occurs fails the test too, so remove the entry in the change that fixes the verdict.

### Construct coverage table

`src/test/testData/archunitOracle/construct-coverage.txt` is the table of Java constructs of the code under inspection (type parameters, nested, inner, local and anonymous classes, records, enums, interfaces, sealed types, `package-info`) against the rule families (class names, class annotations, members, code access, dependencies). Every cell names the oracle scenarios that cover it, reusing existing scenarios where they already do, or states `n/a: <reason>`. `ConstructCoverageTableTest` fails for a missing or empty cell, a scenario that does not exist, and a scenario whose sources lack the construct of its row or whose rules lack the rule family of its column. When you add a construct or a rule family, add a `row` or `column` line with the regular expression that recognizes it and fill the new cells, with new scenarios under `scenarios/constructCoverage/` whose expected values come from the oracle. List the differences from ArchUnit that a new scenario shows in `known-differences.txt` with their tracking issue.

### javac version matrix

Verdicts that depend on the compiler (the owner javac records for `Runnable.toString()` changed in javac 18, and javac 25 adds a null check to inner class constructors) are pinned per javac version. `generateArchUnitOracleVerdicts` records the baseline with javac 21, and `generateArchUnitOracleVerdictsJavac17` and `generateArchUnitOracleVerdictsJavac25` record the same corpus with javac 17 and 25. Each task runs the oracle on a Gradle toolchain launcher of that version, so the JDKs come from the machine or are downloaded by the toolchain resolver; no `setup-java` entry is needed for them. `test` depends on all three.

A verdict that differs between the versions needs a row in `src/test/testData/archunitOracle/version-dependent.txt` (`scenario | rule | class | javac17 | javac21 | javac25 | lens-matches`). A javac that compiles the scenario but writes no class file for the class, such as javac 17 and 21 for an anonymous class in a branch they remove, is written `absent`. `ArchUnitOracleJavacMatrixTest` fails for a wrong row and for a version-dependent verdict without a row, and prints the line to add. `ArchUnitOracleDifferentialTest` recomputes the `lens-matches` column from the live warnings, once per javac version with a module SDK that reports that version. The corpus is still compared with Lens at javac 21 only, through `known-differences.txt`. Run the matrix with `./gradlew test --tests '*ArchUnitOracle*' --tests '*JavacMatrix*'`.

Lens follows the javac version of the module SDK only for the behaviors in `VersionBehaviorTable` (`rules/VersionDependentBehavior.kt`), treats a version earlier than `OLDEST_KNOWN_JAVAC` as unknown, and gives a version later than `NEWEST_KNOWN_JAVAC` the behaviors of `NEWEST_KNOWN_JAVAC`, shown as not verified. `ArchUnitOracleJavacMatrixTest` fails when `NEWEST_KNOWN_JAVAC` is not the newest version of the matrix, so add a javac version to the matrix and to the table together.

### ArchUnit version matrix

Verdicts that depend on the ArchUnit release (the `catch` clause type is a dependency from ArchUnit 1.5.0) are pinned for the reference version and for `archUnitOracleComparedVersion` in `build.gradle.kts`. `generateArchUnitOracleVerdictsComparedArchUnit` records the corpus, compiled with the baseline javac, with the compared version, which a test-only configuration resolves; `verifyArchUnitOracleIsolation` checks it as well. A verdict that differs between the two needs a row in `src/test/testData/archunitOracle/archunit-version-dependent.txt` (`scenario | rule | class | reference | compared | lens-matches`). `ArchUnitOracleArchUnitVersionTest` fails for a wrong row, for a difference without a row, and when the compared version is not `VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT`, the newest ArchUnit version Lens knows. `ArchUnitOracleDifferentialTest` recomputes the `lens-matches` column with the JAR of each version as the module library. To support a newer ArchUnit release, raise `archUnitOracleComparedVersion` and `NEWEST_KNOWN_ARCHUNIT` together and list the new differences. Compare each predefined rule that `PredefinedRuleCatalog` (`rules/PredefinedRuleCatalog.kt`) evaluates with its source in the new release and raise its `until` only when the definition is unchanged; `PredefinedRuleDiscoveryTest` fails while an entry ends before `NEWEST_KNOWN_ARCHUNIT`.

ArchUnit and the SLF4J API are dependencies of the `oracle` source set (`src/oracle/java`) only. `verifyArchUnitOracleIsolation`, which is part of `check`, fails when they reach a plugin or IntelliJ test classpath. The `oracleTest` task, also part of `check`, runs the plain JUnit tests of the oracle programs (`src/oracleTest/java`) without ArchUnit, the IntelliJ Platform, or the network.

## ArchUnit reference version

The `archunit` version in `gradle/libs.versions.toml` is the only declaration of the ArchUnit version that Lens is written against. `unpackArchUnitReferenceSources` (sources under `build/reference-sources/archunit/<version>`), the `oracle` source set, and the DSL surface comparison read it. Dependabot opens a pull request when a new ArchUnit release comes out; never merge it without the checklist below.

### Comparing the DSL surface

`compareArchUnitDsl` reads the class files of two ArchUnit JARs without running them and writes the public types of `ArchRuleDefinition`, `lang.syntax.elements`, and `lang.conditions`, with the public and protected methods they declare, as added, removed, and changed entries to `build/reports/archunit-dsl/comparison.md`. It compares the reference version with the version in the `archUnitCompareVersion` property, or with the latest stable release (pre-releases such as `1.0.0-rc1` are skipped) when the property is absent. The JAR it resolves stays off every plugin and test classpath.

```powershell
.\gradlew.bat compareArchUnitDsl
.\gradlew.bat compareArchUnitDsl "-ParchUnitCompareVersion=1.5.1"
```

PowerShell splits an unquoted `-P...=1.5.1` at the dot, so keep the quotes there. The `ArchUnit DSL Comparison` workflow runs the comparison against the latest release every Monday and on demand, and writes the report to the job summary; differences do not fail it. The report compares signatures only, so a release can change verdicts without any entry in it.

### Bumping the ArchUnit reference version

Work through the list in the pull request that changes the version, and search for the old version with `git grep -n -F <old version>` to find the places the list does not name.

1. Run `compareArchUnitDsl` with `-ParchUnitCompareVersion=<new version>` on `main`. On the bump branch, run it with the previous version instead; added and removed entries then swap. Read the upstream release notes too, for changes that keep the signatures, such as `catch` exception types that are dependencies from 1.5.0 (`ArchUnit#1555`) and type dependencies from 1.5.1 (`ArchUnit#1725`), or `java.lang.IO` in `ACCESS_STANDARD_STREAMS` from 1.5.1 (`ArchUnit#1687`).
2. New DSL methods stay unsupported (no warning) until they are added through "Adding a DSL leaf". For removed or changed methods that Lens supports, adjust their rows in `rules/DslSpec.kt` and their tests.
3. Oracle verdicts: `./gradlew test` regenerates them with the new version. For every new difference that `ArchUnitOracleDifferentialTest` reports, fix the verdict or list it in `known-differences.txt` with a reason and an issue; remove entries that no longer occur. Check the rows of `version-dependent.txt` and `archunit-version-dependent.txt` and the ArchUnit behaviors of `VersionBehaviorTable` as well: the corpus comparison puts no ArchUnit JAR on the module classpath, so Lens treats the ArchUnit version as unknown there, and a verdict that follows the ArchUnit version, such as `dependencyBan/catchClause` from 1.5.0, becomes a difference there.
4. `docs/rule-support-matrix.md`: the baseline sentence of "Known differences from ArchUnit", the rows marked **version-dependent** (for example the `catch` clause row), the version in the links to ArchUnit sources, and the support rows of changed methods.
5. Source stubs that mirror the old version: the entry-point stubs under `src/test/testData/archunitEntryPoints` (the comment in `lang/syntax/ArchRuleDefinition.java`, the constants of `core/domain/JavaModifier.java`), the `@ArchTest` and `@AnalyzeClasses` stubs under `src/test/testData/realLibrary/junit` and `archunitOracle/support`, and fixtures that depend on a version, such as `archrules/analyzeScopeClasses.java` for the `classes` attribute added in 1.5.0. Update the comments and expectations of the tests that name the version.
6. Texts that name the version: `README.md`, `README.ko.md`, both inspection descriptions, the message bundles, and comments in production code such as `rules/PackagePattern.kt`. Add a `CHANGELOG.md` entry for every verdict that changes.
7. Run `./gradlew unpackArchUnitReferenceSources` to read the new sources, then `./gradlew check`.

## Documentation and release contract

When changing rule behavior or user-visible messages, update the same slice:

- `docs/rule-support-matrix.md`
- `docs/evaluation-model.md`, when the change affects how rules are evaluated (scope, unknown verdicts, indexing, or what a missing warning means) rather than which rules are
- `README.md` and `README.ko.md`
- inspection descriptions under `src/main/resources/inspectionDescriptions/`
- `CHANGELOG.md`

`DslSupportAppendixTest` gates the appendix "Appendix: supported DSL methods" of `docs/rule-support-matrix.md`, which lists for each position and each method of the rows in `rules/DslSpec.kt` the arguments, whether a target must resolve, and the rule polarity, or at a member position the subjects instead: the entry points of `MEMBER_ENTRY_POINTS` (in `DslSpecPositionTest.kt`, which proves that the parser takes each row at them) that take the row. That list holds the rows of the entry point table `ARCHUNIT_ENTRY_POINTS` whose rules the member rule path evaluates, so an entry point that becomes evaluated joins it without an edit; the appendix begins with the entry point table itself. The block between the two `dsl-appendix` marker comments is rendered from `DSL_LEAF_TABLES`, never written by hand: when a row is added, changed or removed, `test` fails and prints the expected block, so the update is a copy. A new table needs a title in the test (`POSITIONS`).

`CitedDslNameTest` gates the documents above except `docs/evaluation-model.md` and `CHANGELOG.md`: a method name that `docs/rule-support-matrix.md`, `README.md`, `README.ko.md` or an inspection description cites in code (an entry-point chain such as `classes().that()...`, or a code span that starts with `name(`) must be an ArchUnit method of the reference version, so a misspelled name fails `test`. An unsupported ArchUnit method such as `areNotAnonymousClasses` passes. The test documents its extraction rule; when a document cites a Java API, fixture or Lens-specific name in a code span that starts with a bare call, add it to `NON_DSL_BARE_CALLS` with its reason.

When you fix or newly find a verdict difference from ArchUnit, update the "Known differences from ArchUnit" section of `docs/rule-support-matrix.md` and keep it consistent with `src/test/testData/archunitOracle/known-differences.txt`.

Write every link in `CHANGELOG.md` as an absolute `https://` URL (`mailto:` is also accepted). The text of a changelog section is published as the `<change-notes>` of the plugin (the "What's New" text on JetBrains Marketplace and in the IDE) and as the notes of the GitHub Release, and a relative link such as `docs/compatibility-policy.md` resolves nowhere in either. Point a link to a repository file at the release tag, for example `https://github.com/SeongHo5/archunit-lens/blob/0.4.0/docs/compatibility-policy.md`. The `verifyChangelogLinks` task, part of `check`, fails with the line and the target when `[Unreleased]` has a Markdown link, reference definition, autolink, or HTML `href`/`src` that is not an absolute `http(s)` URL or `mailto:`. It reads the section of the project version too on a tag build of the workflows and with `-PcheckChangelogVersionSection=true`, which the release preparation runs; sections of earlier versions are published already and are not read.

Release readiness requires a clean explanation of known limitations, the supported IntelliJ/JDK policy, Plugin Verifier status, and verification commands. [`docs/compatibility-policy.md`](docs/compatibility-policy.md) is that policy: it sets the supported IntelliJ IDEA versions, the IntelliJ Platform API the plugin may use, and when `since-build` may be raised.

## Pull request checklist

Before opening a PR, record the commands that match your change scope:

- [ ] `./gradlew ktlintCheck`
- [ ] `./gradlew test`
- [ ] `./gradlew check`
- [ ] `./gradlew verifyPlugin` when claiming release/plugin compatibility
- [ ] Documentation diff review when support status, README, inspection descriptions, or release notes changed
- [ ] Platform contract checks below when the change adds a feature, changes plugin runtime behavior (inspections, quick fixes, tool windows, settings, caches, parser support), or touches `plugin.xml`

Do not add external dependencies unless the change explicitly requires and justifies them.

### Platform contract checks

These are the checks of the IntelliJ Platform audit gate in `AGENTS.md`, which agent workflows run as `intellij-platform-auditor`. The rules behind them are in [`.codex/rules/intellij-plugin-contract.md`](.codex/rules/intellij-plugin-contract.md); [`.codex/rules/testing.md`](.codex/rules/testing.md) covers the tests. Open every changed Kotlin file, `plugin.xml`, and resource that affects runtime behavior, and do not tick an item from the diff summary alone. A failed item blocks the pull request.

- [ ] Threading and read actions: PSI, VFS, and project model reads run inside a read action, and writes inside a write action from a write-safe EDT context. No long-running PSI scan, resolve loop, index query, IO, or verification work runs on the EDT. PSI, VFS, project, and module objects that cross a read-action boundary are checked for validity before use.
- [ ] Hot paths: inspections, annotators, line markers, and other editor callbacks do no broad resolve loops, document loading, or repeated expensive PSI calls, and use a narrower text API than `getText()` where one is enough, unless the result is cached as described in the next item.
- [ ] Cache invalidation: every cache is invalidated by every input it depends on (PSI, settings, project state, the right modification tracker), stores `SmartPsiElementPointer` instead of raw PSI elements, and has a regression test that fails when stale data is reused.
- [ ] Dynamic unload safety: nothing that lives as long as the plugin holds PSI, extension instances, or other classloader-owned objects. Services, listeners, and background work are tied to a `Disposable` and cleaned up. Service instances are not kept in static fields or long-lived properties, and service constructors do no heavy initialization.
- [ ] Extension registration: every implementation registered in `plugin.xml` is a Kotlin `class`, not an `object` (`RegisteredExtensionClassKindTest` enforces this). Its `companion object` holds only simple constants or a logger; state, caches, `Regex` and `TokenSet` values, factories, and heavy helpers live in top-level declarations, services, or non-registered utility objects. Extension instances of dynamic extension points are not kept in long-lived collections.

`ArchUnitLensRuleOverviewFormatterPsiIndependenceTest` enforces that the Rule Overview formatter references no `com.intellij.psi` type. The JetBrains pages the gate follows are [Services](https://plugins.jetbrains.com/docs/intellij/plugin-services.html), [Threading Model](https://plugins.jetbrains.com/docs/intellij/threading-model.html), [Dynamic Plugins](https://plugins.jetbrains.com/docs/intellij/dynamic-plugins.html), [PSI Performance](https://plugins.jetbrains.com/docs/intellij/psi-performance.html), and [Extension Points](https://plugins.jetbrains.com/docs/intellij/plugin-extension-points.html).

## Labels

The `Labeler` workflow adds the labels that can be derived mechanically. It only adds labels, so manual triage is preserved.

- Pull requests get `component:` labels from the changed paths (`.github/labeler.yml`) and a `type:` label from the Conventional Commit type in the title. Pull requests from forks and from Dependabot are skipped because their workflow token is read-only; label those manually (Dependabot adds `type: dependency` itself).
- Issues get a `type:` label (or `epic`) from the `[Type]` title prefix, and `priority:`, `severity:`, `effort:`, and `component:` labels from the rows of a `## Metadata` table in the body.

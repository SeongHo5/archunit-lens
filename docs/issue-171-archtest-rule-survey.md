# Issue #171: ArchUnit rule shapes in public repositories

This report is a snapshot of the commit it names and is not updated. #167, the second step of its recommended order, is complete; the [rule support matrix](rule-support-matrix.md) lists what ArchUnit Lens evaluates now.

## Decision

**ORDER THE RULE-COVERAGE WORK BY MEASURED REACH.** The survey classified 2,370 rules from 146 public Java repositories. ArchUnit Lens evaluates 37 of them today (1.6%). The recommended order is #177, #167, FEAT-14 (new issue), #165, #156, FEAT-22 (new issue, inline factories only), #159, #160, evaluation of `@ArchTest` fields that are not `static final` (new issue), #169. In the classifier model, these ten steps make 1,130 rules (47.7%) parseable. #166 and #168 come after them.

| Item | Decision | Short reason |
| --- | --- | --- |
| #168 layered and onion rules | **Defer** | The layer definitions are literal-only in 17 of 31 layer rules (54.8%), so the premise holds only for about half of them. The family covers 1.3% of rules and depends on #167. |
| FEAT-11 `slices()` | **Defer** | 63 of 74 slices rules use `beFreeOfCycles()`, which needs a global dependency graph. Only 11 rules (0.5%) use the local check. |
| FEAT-12 `FreezingArchRule` | **Defer** | 43 rules (1.8%) in 9 repositories. Without the violation store, unwrapping the rule would warn about violations that ArchUnit accepts. |
| FEAT-14 rules outside `@ArchTest` fields | **Create an implementation issue** | Rules checked in plain tests: 620 (26.2%) in 59 repositories. `@ArchTest` methods: 161 (6.8%) in 26 repositories. In the greedy order, this is the third-largest unlock. |
| FEAT-15 split chains | **Defer** | 16 rules (0.7%) in 5 repositories. |
| FEAT-19 `archunit.properties` and ignore patterns | **Defer** | 20 repositories (13.7%) have the properties file, but most of its keys configure the freeze store. 3 repositories have an ignore-pattern file. |
| FEAT-22 built-in predicate factories | **Create an implementation issue, inline factories only** | Built-in-only object arguments block 187 rules (7.9%) in 60 repositories. Only 6.5% of user-defined helpers consist only of built-in factories, so substituting helpers is deferred. |
| FEAT-23 rule libraries in JARs | **Defer** | No primary repository does this. Two supplementary repositories do, both Apache Flink connectors. |
| FEAT-24 `modules()`, PlantUML, metrics | **Defer** | No primary repository uses `modules()` or metrics. PlantUML appears in 2 rules (2 repositories). |

## Headline findings

All numbers are for the primary sample (2,370 rules, 146 repositories) unless stated otherwise.

1. **Half of all rules are declared in a form that Lens does not evaluate.** `@ArchTest static final` fields hold 1,203 rules (50.8%). Another 594 rules (25.1%, 52 repositories) are checked inside `@Test` methods, 161 (6.8%) sit in `@ArchTest` methods, and 207 (8.7%) come from methods that return an `ArchRule`. On commit `7699a24`, before #173, the real parser discovered 1,174 rules (49.5%). Since #173, it also lists `@ArchTest` methods and the `@ArchTest` fields it cannot evaluate, with a reason, but does not evaluate them.
2. **`importOptions` is the largest single blocker.** 870 rules (36.7%, 67 repositories) belong to an `@AnalyzeClasses` whose `importOptions` lists only ArchUnit built-in options. `DoNotIncludeTests` alone appears in 72 of 146 repositories (49.3%). Among the discovered rules, 833 (71.0%) are metadata-only for the import-scope reason. In the classifier model, #177 alone makes 121 rules live (23 repositories).
3. **Dependency rules are the most common rule kind.** `dependOnClassesThat` appears in 599 rules (25.3%) and in 90 repositories (61.6%). Of the 810 rules with an outgoing dependency condition, the model places 543 outside the shape that is live today. #167 is the second step of the greedy order and adds 230 rules.
4. **Custom code sets a ceiling.** 612 rules (25.8%, 95 repositories) pass a custom `ArchCondition` or `DescribedPredicate` (anonymous classes, lambdas, user helpers). No planned issue makes them evaluable.
5. **Question 2 (#168).** Layer definitions are literal-only in 17 of 31 layered or onion rules (54.8%), in 12 of 22 repositories. With compile-time constants allowed, the share is 24 of 31 (77.4%).
6. **Question 3 (FEAT-22).** Of 354 distinct user-defined helpers passed to `that(...)`/`should(...)`, 23 (6.5%) consist only of ArchUnit built-in factories. Inline factory expressions are different: 220 of 331 (66.5%) are built-in-only.
7. **Kotlin is rare.** Code search finds 660 Kotlin files with `"ArchTest" "com.tngtech.archunit"`, against 14,112 Java files (4.5% of the total).
8. **The model and the real parser agree.** On the 341 discovered rules without a scope blocker, the classifier model and the real parser disagree on 6. In all 6 the plugin could not resolve a type that the sample does not contain.

## Method

### Selection

Searches and repository metadata were collected on 2026-12-12 through the read-only GitHub REST code search and GraphQL APIs.

- **Generic queries.** The `"ArchTest" "ArchRuleDefinition" language:java` query was split into six file-size ranges, because each query returns at most 1,000 results. The ranges reported 2,480, 1,886, 1,912, 1,456, 1,110, and 300 files, and 5,300 of these 9,144 files were fetched. A second query covered plain JUnit checks: `"ArchRuleDefinition" "ClassFileImporter" "check" NOT "ArchTest" language:java` (5,440 files reported, 1,000 fetched).
- **Library API queries.** These searched for `layeredArchitecture`, `onionArchitecture`, `slices`, `FreezingArchRule`, `GeneralCodingRules`, `ArchRuleDefinition.methods`, `ArchTests.in`, `PlantUmlArchCondition` (70 files), `ModuleRuleDefinition` (25), `ArchitectureMetrics` (43), `filename:archunit.properties` (779), and `filename:archunit_ignore_patterns.txt` (86). Language totals came from `"ArchTest" "com.tngtech.archunit"` in Java (14,112) and Kotlin (660), and from `"com.tngtech.archunit"` in Java (30,912) and Kotlin (1,704).
- **Repositories found.** 4,703 repositories, 3,393 of them by the generic queries. Code search returned no forks and no private repositories.
- **Filters.** A repository qualified if it was not a fork, not private, and not archived, and its last push was on or after 2024-12-12. Excluded by hand: `TNG/ArchUnit`, `TNG/ArchUnit-Examples`, this repository, tutorial and demo collections (`eugenp/tutorials`, `johanjanssen/JavaHiddenGems`, `xpinjection/test-driven-spring-boot`, `OdradekAI/harness-engineering-guide`), and ArchUnit extension libraries whose rules are library API (`enofex/taikai`, `rweisleder/archunit-spring`).
- **Primary sample (146 repositories).** Of the 3,393 generic-query repositories, 611 had no push since 2024-12-12, and 2,514 of the rest have fewer than 10 stars; both groups were left out. Tier A has 106 repositories: all 110 qualifying repositories with 100 or more stars, minus the four excluded by hand. Tier B has 40 of the 158 qualifying repositories with 10 to 99 stars, drawn at random with seed 171.
- **Supplementary sample (31 repositories, 485 rules in 29 of them).** These repositories have 100 or more stars and were found only by the library API queries. They are reported separately, so that searches aimed at rare APIs do not inflate the primary shares.
- **Files.** For each repository, `"com.tngtech.archunit"` files (Java and Kotlin) and the two configuration files were listed through `repo:` code searches. They were downloaded as blobs, 1,516 files in all. Each repository went into its own directory. The downloaded files were only parsed, never built or run.

The full repository lists are in [Appendix A](#appendix-a-primary-repositories) and [Appendix B](#appendix-b-supplementary-repositories).

### Classification

A classifier built on the JDK compiler tree API parsed every downloaded Java file without annotation processing. It used the ArchUnit 1.4.1 JAR only to tell ArchUnit API names from user code. Every chain that reaches `should()` or a library entry point counts as one rule, together with its declaration context. Each rule records these attributes:

- declaration shape
- entry point
- wrapping API
- selector and condition leaves
- dependency targets
- combinators
- argument shapes
- trailing calls
- the `@AnalyzeClasses` attributes of its class

Arguments are classified as one of the following shapes:

- string literal
- class literal
- constant (same file, concatenation, array, or ArchUnit constant)
- method call
- parameter or other dynamic value
- predicate or condition object

An object argument is either an inline ArchUnit factory, a user helper call, a reference, an anonymous class, a lambda, or a custom class instance. Its content is resolved through same-repository helper bodies to built-in-only, built-in plus code, custom, or unresolved. Some `@ArchTest` members only call a helper or name a rule that is also in the sample. These 126 members (12 repositories) are not counted again; the rule is counted once where its chain is written.

A blocker model then maps every rule to the reasons it cannot be live today, using the support boundary of the current parser. Each reason is linked to the issue or candidate that would remove it. The greedy order repeatedly picks the issue that makes the most additional rules free of blockers.

### Plugin measurement

A throwaway light-fixture test ran the real discovery and parser of ArchUnit Lens over the primary sample, one repository at a time. Its fixture had the JDK, the ArchUnit 1.4.1 JAR, and the `archunit-junit5-api` JAR. Empty stub declarations stood in for project types that the rule files import. Some multi-module repositories have files with the same qualified name, and these were loaded in separate rounds. The test is not committed; [Reproducing the survey](#reproducing-the-survey) explains how to run it again.

The measurement ran on commit `7699a24`, before #173 was merged (`5c8528f`). Since #173, three groups are listed in the Rule Overview with a declaration reason and stay unevaluated: the 54 undiscovered `static final` fields with a predefined-constant or reference initializer, the 136 fields that are not `static final`, and the 161 `@ArchTest` methods. This changes only the discovery numbers below. It does not change the live count or the model comparison, because #173 evaluates nothing new.

### Checks

- **Hand check.** 36 rules were drawn at random in two draws of 18 (seeds 171 and 1711). Each rule's source was compared with every recorded attribute. No attribute was wrong, so the observed error rate is 0 of 36. With 36 checks, an error rate below about 8% cannot be ruled out (rule of three, 95%). The draws included the uncertain helper verdicts: anonymous `ArchCondition`, `DescribedPredicate.describe` with a lambda, an unresolved constant from a file outside the sample, and a helper that wraps a predicate in an anonymous class. All four were classified correctly.
- **Recall check.** The comments-removed text has 2,560 `.should(` and layer entry calls. The classifier reported 2,576 chains. No file has fewer chains than text occurrences, and the 10 files with more contain chains assembled in helpers.
- **Model versus plugin.** Among the discovered rules, the model and the plugin agree on 335 rules without a scope blocker: 37 live and 298 not live. They disagree on 6, where the plugin could not resolve a type outside the sample. For the other 784 discovered rules, the model reports an `importOptions` or other scope blocker, and the plugin reports the import-scope reason. That reason hides the chain verdict, so those rules cannot be compared on the chain. The plugin did not discover 54 `@ArchTest static final` rules. All 54 are initialized from a predefined constant (27) or from another rule (27), which the parser does not follow. Since #173, these are listed with the reason "rule initializer is a reference to another field or constant".

## Frequency tables

Column meanings:

- **Rules**: the number of rules that have the shape.
- **Share of rules**: Rules divided by all 2,370 rules.
- **Repos**: the number of repositories with at least one such rule.
- **Share of repos**: Repos divided by 146.
- **Repo-weighted**: the mean, over all 146 repositories, of the shape's share among that repository's rules. It shows whether a small number of large repositories drives a row.
- **Largest repo**: the share of the row's rules that come from its largest contributor.

A rule counts once in every row that applies to it, so a column can sum to more than 100%. Each table shows its top rows; the full tables are produced by the analysis script.

The sample is spread out. The median repository has 8 rules. The largest, `OpenAEV-Platform/openaev`, holds 7.4% of all rules, and the five largest hold 24.9%.

### Declaration shape

| Declaration | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `@ArchTest static final` field | 1203 | 50.8% | 84 | 57.5% | 48.5% | 10.3% |
| `rule.check(...)` in a `@Test` method | 594 | 25.1% | 52 | 35.6% | 27.4% | 22.2% |
| method that returns `ArchRule` | 207 | 8.7% | 19 | 13.0% | 6.2% | 32.4% |
| `@ArchTest` method | 161 | 6.8% | 26 | 17.8% | 5.5% | 46.6% |
| `@ArchTest static` field (not final) | 50 | 2.1% | 7 | 4.8% | 2.9% | 40.0% |
| `@ArchTest final` field (not static) | 46 | 1.9% | 9 | 6.2% | 2.3% | 32.6% |
| `static final` field without `@ArchTest` | 41 | 1.7% | 9 | 6.2% | 2.3% | 24.4% |
| `@ArchTest` field, neither static nor final | 40 | 1.7% | 4 | 2.7% | 1.9% | 62.5% |
| other method (helpers, `@BeforeAll`, and so on) | 26 | 1.1% | 14 | 9.6% | 2.3% | 19.2% |

`ArchTests.in(...)` members: 25 in 4 repositories, all of which include a class from the same repository.

### Entry point

| Entry point | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `noClasses()` | 942 | 39.7% | 115 | 78.8% | 45.2% | 11.1% |
| `classes()` | 793 | 33.5% | 91 | 62.3% | 26.4% | 13.1% |
| `methods()` | 187 | 7.9% | 57 | 39.0% | 9.7% | 19.3% |
| method call that returns a rule (no chain at the declaration) | 108 | 4.6% | 14 | 9.6% | 1.7% | 67.6% |
| `slices()` | 74 | 3.1% | 35 | 24.0% | 4.2% | 12.2% |
| `GeneralCodingRules` constant | 67 | 2.8% | 23 | 15.8% | 3.7% | 11.9% |
| `fields()` | 45 | 1.9% | 27 | 18.5% | 1.9% | 8.9% |
| reference to another rule | 27 | 1.1% | 3 | 2.1% | 1.2% | 66.7% |
| `layeredArchitecture()` | 21 | 0.9% | 16 | 11.0% | 0.7% | 19.0% |
| `noFields()` | 16 | 0.7% | 12 | 8.2% | 0.8% | 18.8% |
| `noMethods()` | 15 | 0.6% | 11 | 7.5% | 0.8% | 20.0% |
| `onionArchitecture()` | 10 | 0.4% | 7 | 4.8% | 0.6% | 40.0% |
| `constructors()` | 10 | 0.4% | 6 | 4.1% | 0.3% | 40.0% |
| `DependencyRules` constant | 8 | 0.3% | 2 | 1.4% | 0.2% | 87.5% |

Smaller entry points:

- `codeUnits()`, `theClass()`, `noClass()`, `all()`, `members()`, `noCodeUnits()`, `noConstructors()`, `noMembers()`: 24 rules together.
- Chains split at a constant or helper (FEAT-15): 16 rules in 5 repositories.

### Wrapping APIs

| Wrapper | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| none | 2322 | 98.0% | 146 | 100.0% | 97.8% | 7.6% |
| `FreezingArchRule.freeze(...)` | 43 | 1.8% | 9 | 6.2% | 2.0% | 30.2% |
| `CompositeArchRule` | 5 | 0.2% | 5 | 3.4% | 0.2% | 20.0% |

### Class selector leaves (after `that()`)

The leaf tables count the 2,053 `ArchRuleDefinition` rules: 1,750 with a class subject and 299 with a member subject. Percentages still use all 2,370 rules. Rows marked † are not supported by the parser today.

| Leaf | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `resideInAPackage` | 631 | 26.6% | 86 | 58.9% | 27.0% | 9.4% |
| `resideInAnyPackage` | 139 | 5.9% | 35 | 24.0% | 7.0% | 30.2% |
| `that(object)` † | 124 | 5.2% | 34 | 23.3% | 4.7% | 16.9% |
| `areAnnotatedWith` | 116 | 4.9% | 34 | 23.3% | 3.7% | 15.5% |
| `resideOutsideOfPackage` † | 115 | 4.9% | 37 | 25.3% | 4.9% | 14.8% |
| `doNotBelongToAnyOf` † | 106 | 4.5% | 7 | 4.8% | 1.1% | 88.7% |
| `haveSimpleNameEndingWith` | 86 | 3.6% | 28 | 19.2% | 2.5% | 37.2% |
| `areAssignableTo` † | 81 | 3.4% | 24 | 16.4% | 2.8% | 9.9% |
| `areNotInterfaces` | 71 | 3.0% | 15 | 10.3% | 1.7% | 47.9% |
| `doNotHaveFullyQualifiedName` † | 66 | 2.8% | 20 | 13.7% | 4.0% | 27.3% |
| `implement` † | 61 | 2.6% | 19 | 13.0% | 2.5% | 26.2% |
| `doNotHaveModifier` † | 52 | 2.2% | 16 | 11.0% | 2.9% | 19.2% |
| `and(object)` † | 42 | 1.8% | 26 | 17.8% | 2.1% | 11.9% |
| `areTopLevelClasses` † | 41 | 1.7% | 8 | 5.5% | 0.9% | 53.7% |

### Class condition leaves (after `should()`)

| Leaf | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `dependOnClassesThat()` | 599 | 25.3% | 90 | 61.6% | 27.7% | 12.4% |
| `should(object)` † | 278 | 11.7% | 63 | 43.2% | 10.4% | 13.3% |
| `haveSimpleNameEndingWith` | 116 | 4.9% | 24 | 16.4% | 3.2% | 20.7% |
| `beAnnotatedWith` | 99 | 4.2% | 33 | 22.6% | 3.3% | 12.1% |
| `callMethod` (supported only without a selector) | 94 | 4.0% | 28 | 19.2% | 3.4% | 26.6% |
| `resideInAPackage` | 88 | 3.7% | 19 | 13.0% | 2.0% | 38.6% |
| `dependOnClassesThat(object)` † | 71 | 3.0% | 26 | 17.8% | 3.2% | 18.3% |
| `onlyDependOnClassesThat()` † | 53 | 2.2% | 17 | 11.6% | 1.8% | 24.5% |
| `callMethodWhere` † | 47 | 2.0% | 21 | 14.4% | 3.5% | 40.4% |
| `accessClassesThat()` † | 40 | 1.7% | 17 | 11.6% | 2.3% | 17.5% |
| `beAssignableTo` | 31 | 1.3% | 20 | 13.7% | 1.3% | 12.9% |
| `onlyDependOnClassesThat(object)` † | 30 | 1.3% | 9 | 6.2% | 1.3% | 36.7% |
| `haveNameMatching` † | 25 | 1.1% | 10 | 6.8% | 0.9% | 28.0% |
| `onlyBeAccessed()` † | 23 | 1.0% | 7 | 4.8% | 0.5% | 47.8% |

### Dependency targets (`dependOnClassesThat().X` and similar)

| Target | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `dependOnClassesThat().resideInAPackage` | 239 | 10.1% | 62 | 42.5% | 11.3% | 12.1% |
| `dependOnClassesThat().resideInAnyPackage` | 198 | 8.4% | 50 | 34.2% | 12.1% | 13.6% |
| `dependOnClassesThat().areAssignableTo` | 85 | 3.6% | 9 | 6.2% | 0.9% | 83.5% |
| `dependOnClassesThat().haveFullyQualifiedName` | 66 | 2.8% | 18 | 12.3% | 2.5% | 24.2% |
| `onlyDependOnClassesThat().resideInAnyPackage` | 50 | 2.1% | 14 | 9.6% | 1.3% | 26.0% |
| `onlyBeAccessed().byAnyPackage` | 21 | 0.9% | 6 | 4.1% | 0.4% | 52.4% |
| `accessClassesThat().resideInAPackage` | 20 | 0.8% | 12 | 8.2% | 1.5% | 15.0% |
| `onlyAccessClassesThat().resideInAnyPackage` | 12 | 0.5% | 3 | 2.1% | 0.2% | 50.0% |
| `dependOnClassesThat().belongToAnyOf` | 10 | 0.4% | 6 | 4.1% | 0.7% | 30.0% |

### Member selector leaves

| Leaf | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `areDeclaredInClassesThat()` | 80 | 3.4% | 46 | 31.5% | 5.2% | 10.0% |
| `that(object)` † | 78 | 3.3% | 19 | 13.0% | 2.6% | 46.2% |
| `areAnnotatedWith` | 66 | 2.8% | 28 | 19.2% | 2.8% | 27.3% |
| `and(object)` † | 35 | 1.5% | 18 | 12.3% | 2.1% | 14.3% |
| `arePublic` † | 34 | 1.4% | 24 | 16.4% | 3.0% | 8.8% |
| `areDeclaredInClassesThat().resideInAPackage` | 31 | 1.3% | 18 | 12.3% | 1.3% | 12.9% |
| `areDeclaredInClassesThat(object)` † | 23 | 1.0% | 14 | 9.6% | 1.5% | 21.7% |
| `haveRawType` † | 20 | 0.8% | 17 | 11.6% | 0.8% | 15.0% |
| `areNotStatic` † | 16 | 0.7% | 11 | 7.5% | 1.5% | 18.8% |
| `areDeclaredIn` † | 15 | 0.6% | 8 | 5.5% | 0.5% | 20.0% |
| `haveName` † | 12 | 0.5% | 8 | 5.5% | 0.5% | 25.0% |
| `areNotAnnotatedWith` † | 11 | 0.5% | 7 | 4.8% | 0.7% | 18.2% |

### Member condition leaves

| Leaf | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `should(object)` † | 159 | 6.7% | 45 | 30.8% | 7.8% | 24.5% |
| `beAnnotatedWith` | 34 | 1.4% | 24 | 16.4% | 2.2% | 11.8% |
| `beFinal` | 17 | 0.7% | 14 | 9.6% | 0.8% | 17.6% |
| `beDeclaredInClassesThat()` † | 15 | 0.6% | 8 | 5.5% | 0.6% | 26.7% |
| `beStatic` | 14 | 0.6% | 12 | 8.2% | 0.5% | 21.4% |
| `bePrivate` | 13 | 0.5% | 12 | 8.2% | 0.5% | 15.4% |
| `haveRawReturnType` | 13 | 0.5% | 9 | 6.2% | 0.6% | 30.8% |
| `onlyBeCalled()` † | 10 | 0.4% | 6 | 4.1% | 0.3% | 30.0% |

Some member conditions are supported only in negative rules, such as `beFinal` and `beAnnotatedWith`. The blocker model applies that polarity limit, but the table does not.

### Combinators

| Combinator | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| `and()` in a selector | 633 | 26.7% | 96 | 65.8% | 27.1% | 13.6% |
| `orShould()` | 128 | 5.4% | 51 | 34.9% | 5.3% | 7.8% |
| `andShould()` | 84 | 3.5% | 34 | 23.3% | 3.5% | 14.3% |
| `or()` in a selector | 54 | 2.3% | 28 | 19.2% | 3.3% | 16.7% |

### Argument shapes

A rule counts once per shape it uses.

| Argument shape | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| string literal | 1336 | 56.4% | 128 | 87.7% | 58.2% | 8.9% |
| class literal | 721 | 30.4% | 97 | 66.4% | 27.0% | 14.8% |
| object: user helper call | 274 | 11.6% | 45 | 30.8% | 10.1% | 16.4% |
| object: inline ArchUnit factory | 232 | 9.8% | 65 | 44.5% | 11.2% | 17.7% |
| no arguments | 218 | 9.2% | 43 | 29.5% | 7.1% | 33.5% |
| object: anonymous class | 154 | 6.5% | 32 | 21.9% | 7.5% | 39.6% |
| object: reference to a field or constant | 152 | 6.4% | 51 | 34.9% | 8.4% | 7.2% |
| constant from the same file | 151 | 6.4% | 32 | 21.9% | 7.1% | 23.8% |
| method call (not an object argument) | 98 | 4.1% | 34 | 23.3% | 6.9% | 18.4% |
| ArchUnit constant (for example `JavaModifier.PUBLIC`) | 92 | 3.9% | 26 | 17.8% | 4.4% | 12.0% |
| constant concatenation | 66 | 2.8% | 12 | 8.2% | 2.9% | 19.7% |
| object: custom class instance | 40 | 1.7% | 12 | 8.2% | 1.4% | 47.5% |
| constant array | 34 | 1.4% | 7 | 4.8% | 1.2% | 50.0% |
| dynamic value | 24 | 1.0% | 11 | 7.5% | 1.2% | 45.8% |

Counted one by one, the sample has 7,986 arguments. The largest groups are 4,197 string literals, 1,871 class literals, 348 helper calls, 311 inline factories, 278 same-file constants, and 183 constant concatenations.

### Trailing calls

| Call | Rules | Share of rules | Repos | Share of repos | Repo-weighted | Largest repo |
| --- | --- | --- | --- | --- | --- | --- |
| none | 1021 | 43.1% | 98 | 67.1% | 46.8% | 8.6% |
| `because(...)` | 729 | 30.8% | 73 | 50.0% | 29.0% | 17.4% |
| `check(...)` | 497 | 21.0% | 48 | 32.9% | 20.1% | 26.6% |
| `allowEmptyShould(...)` | 303 | 12.8% | 33 | 22.6% | 9.7% | 36.6% |
| `as(...)` | 214 | 9.0% | 25 | 17.1% | 8.9% | 26.6% |
| `evaluate(...)` | 22 | 0.9% | 4 | 2.7% | 0.1% | 86.4% |
| `ignoreDependency(...)` | 8 | 0.3% | 7 | 4.8% | 0.3% | 25.0% |
| `withOptionalLayers(...)` | 7 | 0.3% | 7 | 4.8% | 0.4% | 14.3% |

### `@AnalyzeClasses` attributes

The primary sample has 415 `@AnalyzeClasses` annotations in 100 repositories. In this table, the counts are annotations, not rules.

| Attribute | Annotations | Share of annotations | Repos | Share of repos |
| --- | --- | --- | --- | --- |
| `packages` | 362 | 87.2% | 90 | 61.6% |
| `packages` with string literals | 341 | 82.2% | 84 | 57.5% |
| `importOptions` | 286 | 68.9% | 79 | 54.1% |
| `importOptions = ImportOption.DoNotIncludeTests` | 237 | 57.1% | 72 | 49.3% |
| `packagesOf` | 48 | 11.6% | 10 | 6.8% |
| `importOptions` with `DoNotIncludeJars` | 11 | 2.7% | 7 | 4.8% |
| `importOptions` with `OnlyIncludeTests` | 10 | 2.4% | 7 | 4.8% |
| `importOptions` with `DoNotIncludeArchives` | 9 | 2.2% | 4 | 2.7% |
| `locations` | 8 | 1.9% | 2 | 1.4% |
| `cacheMode` | 7 | 1.7% | 2 | 1.4% |

User-defined import options are many and spread out: the most common is used in a single repository. 1,007 rules (42.5%, 76 repositories) have an `importOptions` attribute, and 870 of them (36.7%, 67 repositories) use built-in options only. 74 `@ArchTest` rules sit in a class that has no `@AnalyzeClasses`, either directly or through a superclass in the sample.

### Language and configuration files

- **Language.** Code search totals: Kotlin is 4.5% of files with `"ArchTest" "com.tngtech.archunit"` (660 Kotlin, 14,112 Java) and 5.2% of files with `"com.tngtech.archunit"` (1,704 Kotlin, 30,912 Java). The samples come from `language:java` queries, so their Kotlin count (one Kotlin `@ArchTest` file, in 3 repositories with Kotlin ArchUnit files) says nothing about the share. This is input for #170.
- **`archunit.properties`.** 20 primary repositories (13.7%) have one. Keys, by number of repositories:
  - `freeze.store.default.allowStoreCreation`: 14
  - `freeze.store.default.path`: 10
  - `freeze.store.default.allowStoreUpdate`: 10
  - `archRule.failOnEmptyShould`: 6
  - `freeze.refreeze`: 3
  - `cycles.maxNumberOfDependenciesPerEdge`, `freeze.store`, `resolveMissingDependenciesFromClassPath`: 1 each
- **`archunit_ignore_patterns.txt`.** 3 primary repositories (2.1%) have one.

## What keeps rules from being live

The blocker model gives each rule every reason it cannot be live today. 43 rules (1.8%, 13 repositories) have no blocker; the plugin measured 37 live rules.

| Blocker | Issue | Rules | Share | Repos | Only blocker: rules | Only blocker: repos |
| --- | --- | --- | --- | --- | --- | --- |
| built-in `importOptions` | #177 | 870 | 36.7% | 67 | 121 | 23 |
| `rule.check(...)` in a test method | FEAT-14 | 620 | 26.2% | 59 | 92 | 12 |
| custom predicate or condition object | none (custom code) | 612 | 25.8% | 95 | 40 | 10 |
| dependency shape outside the exact handler | #167 | 543 | 22.9% | 92 | 60 | 14 |
| class selector leaf | #165 | 386 | 16.3% | 70 | 15 | 5 |
| polarity or combination | #159 | 287 | 12.1% | 84 | 5 | 5 |
| rule in a non-`@ArchTest` field or a rule-returning method | none | 248 | 10.5% | 26 | 6 | 5 |
| constant argument | #156 | 214 | 9.0% | 38 | 3 | 1 |
| built-in-only object argument | FEAT-22 | 187 | 7.9% | 60 | 9 | 1 |
| class condition leaf | #165 | 164 | 6.9% | 58 | 0 | 0 |
| `@ArchTest` method | FEAT-14 | 161 | 6.8% | 26 | 0 | 0 |
| dynamic argument (parameter, variable, method result) | none | 153 | 6.5% | 42 | 3 | 2 |
| user-defined `importOptions` | none (user code) | 137 | 5.8% | 13 | 4 | 2 |
| `@ArchTest` field that is not `static final` | none (new issue proposed; #173 only lists these fields) | 136 | 5.7% | 18 | 10 | 3 |
| member selector leaf | #166 | 125 | 5.3% | 58 | 0 | 0 |
| method call that returns a rule | none | 108 | 4.6% | 14 | 0 | 0 |
| predefined constant | #169 | 75 | 3.2% | 24 | 12 | 3 |
| `slices()` | FEAT-11 | 74 | 3.1% | 35 | 8 | 1 |
| code access with a selector or in a positive rule | #160 | 74 | 3.1% | 22 | 6 | 2 |
| member condition leaf | #159, #166 | 55 | 2.3% | 25 | 3 | 2 |
| `freeze(...)` | FEAT-12 | 43 | 1.8% | 9 | 2 | 1 |
| other scope (`locations`, no `@AnalyzeClasses`) | #172 | 41 | 1.7% | 4 | 0 | 0 |
| `@ArchIgnore` or disabled | - | 33 | 1.4% | 6 | 0 | 0 |
| incoming dependency (`onlyBeAccessed`, `onlyHaveDependentClassesThat`) | none | 30 | 1.3% | 10 | 9 | 3 |
| `layeredArchitecture()` | #168 | 21 | 0.9% | 16 | 1 | 1 |
| split chain | FEAT-15 | 16 | 0.7% | 5 | 0 | 0 |
| `onionArchitecture()` | #168 | 10 | 0.4% | 7 | 0 | 0 |

The greedy order below picks, at each step, the issue that makes the most additional rules free of blockers, given the earlier steps.

| Step | Issue | New live rules | In repos | Live in total | Share |
| --- | --- | --- | --- | --- | --- |
| 1 | #177 | 121 | 23 | 164 | 6.9% |
| 2 | #167 | 230 | 38 | 394 | 16.6% |
| 3 | FEAT-14 | 182 | 25 | 576 | 24.3% |
| 4 | #165 | 130 | 27 | 706 | 29.8% |
| 5 | #156 | 101 | 24 | 807 | 34.1% |
| 6 | FEAT-22 (inline factories) | 71 | 24 | 878 | 37.0% |
| 7 | #159 | 77 | 35 | 955 | 40.3% |
| 8 | #160 | 65 | 19 | 1020 | 43.0% |
| 9 | evaluate `@ArchTest` fields that are not `static final` (new issue) | 54 | 11 | 1074 | 45.3% |
| 10 | #169 | 56 | 18 | 1130 | 47.7% |

Plugin verdicts for the 1,174 rules discovered on commit `7699a24`, before #173:

| Verdict or unsupported reason | Rules | Share of discovered | Repos |
| --- | --- | --- | --- |
| `UnsupportedArgument` (unresolved or unsupported import scope) | 833 | 71.0% | 62 |
| `UnsupportedOrAmbiguousRuleChain` | 144 | 12.3% | 23 |
| `HelperBackedCustomCondition` | 40 | 3.4% | 9 |
| live | 37 | 3.2% | 12 |
| `UnsupportedEntryPoint` (`freeze`) | 32 | 2.7% | 4 |
| `InvalidArity` | 23 | 2.0% | 13 |
| `UnsupportedMultiPackageRuleShape` | 19 | 1.6% | 5 |
| `UnresolvedSymbol` | 18 | 1.5% | 7 |
| `UnsupportedEntryPoint` (`slices`) | 8 | 0.7% | 1 |
| other `UnsupportedArgument` and `UnsupportedEntryPoint` reasons | 20 | 1.7% | 8 |

In the measurement, the import-scope reason comes before the chain verdict. The 71.0% row is therefore an upper bound on what #177 removes, not a count of rules that #177 alone makes live.

## Question 2: layer definitions and #168

Primary sample: 31 `layeredArchitecture()` or `onionArchitecture()` rules in 22 repositories.

| Layer definitions | Rules | Share | Repos |
| --- | --- | --- | --- |
| literal package patterns only | 17 | 54.8% | 12 |
| literals and compile-time constants only | 7 | 22.6% | 4 |
| contains a predicate (`definedBy(DescribedPredicate)`) | 3 | 9.7% | 2 |
| built outside the chain (loop or helper) | 2 | 6.5% | 2 |
| contains a method call | 1 | 3.2% | 1 |
| contains another dynamic value | 1 | 3.2% | 1 |

**Literal-only share: 17 of 31 rules (54.8%), in 12 of 22 repositories.** With compile-time constants allowed, the share is 24 of 31 (77.4%). Adding the supplementary sample (39 rules in 27 repositories) gives 19 of 39 literal-only (48.7%) and 26 of 39 (66.7%) with constants.

The calls used in these rules, by rules and repositories:

- `definedBy`: 19 rules in 14 repositories
- `whereLayer`: 18 in 13
- `mayOnlyBeAccessedByLayers`: 16 in 11
- `mayNotBeAccessedByAnyLayer`: 12 in 11
- `consideringAllDependencies`: 12 in 7
- `withOptionalLayers`: 7 in 7
- `consideringOnlyDependenciesInLayers`: 4 in 4
- `consideringOnlyDependenciesInAnyPackage`: 3 in 3
- `optionalLayer`, `mayOnlyAccessLayers`, `ignoreDependency`: 2 in 2 each

**Decision: defer #168.**

- The premise holds for about half of the layer rules. With #156 constants it holds for three quarters.
- The whole family is 31 rules, 1.3% of the sample, and it is the only blocker of 1 rule.
- #168 reuses the dependency conditions of #167, which is the second step of the greedy order.

Inference: when #167 and #156 are done, #168 can cover 77% of the layer rules with the literal-or-constant scope it already describes. The reach is still small for an XL effort, so keep it at P3.

## Question 3: helpers and FEAT-22

The primary sample has 1,065 predicate or condition objects in argument position, in 110 repositories.

| Shape | Content | Arguments | Repos |
| --- | --- | --- | --- |
| user helper call | custom | 337 | 44 |
| inline ArchUnit factory | built-in only | 200 | 49 |
| anonymous class | custom | 167 | 32 |
| reference to a user field or constant | custom | 130 | 41 |
| inline ArchUnit factory | custom (lambda or user code inside) | 98 | 30 |
| custom class instance | custom | 40 | 12 |
| reference to a user field or constant | built-in only | 28 | 9 |
| ArchUnit constant (for example `JavaClass.Predicates.INTERFACES`) | built-in only | 20 | 14 |

**User-defined helpers** are helper methods and user fields or constants that hold a predicate or condition. There are 527 such arguments in 80 repositories:

| Content | Arguments | Share |
| --- | --- | --- |
| custom | 470 | 89.2% |
| built-in only | 37 | 7.0% |
| built-in plus code | 10 | 1.9% |
| unresolved | 10 | 1.9% |

Counted as distinct helpers (repository and name), there are 354:

| Content | Distinct helpers | Share |
| --- | --- | --- |
| custom | 319 | 90.1% |
| built-in only | 23 | **6.5%** |
| built-in plus code | 7 | 2.0% |
| unresolved | 5 | 1.4% |

The premise of FEAT-22, that a considerable share of helpers uses only built-in factories, does not hold. Inline factory expressions are a different matter: 220 of 331 (66.5%) are built-in-only. These factories occur most often inside built-in-only objects, by arguments and repositories:

| Factory | Arguments | Repos |
| --- | --- | --- |
| `not` | 72 | 26 |
| `resideInAPackage` | 54 | 21 |
| `or` | 51 | 18 |
| `belongToAnyOf` | 44 | 8 |
| `and` | 36 | 19 |
| `resideInAnyPackage` | 28 | 15 |
| `assignableTo` | 26 | 11 |
| `as` | 21 | 8 |
| `target` | 13 | 8 |
| `annotatedWith` | 12 | 9 |
| `equivalentTo` | 12 | 9 |
| `owner` | 10 | 5 |
| `simpleNameEndingWith` | 8 | 3 |
| `implement` | 8 | 3 |

## Candidate decisions

### FEAT-11 `slices()`: deferred

- **Reach.** 74 rules (3.1%) in 35 repositories (24.0%). By repository, this is the most widespread library API after the predefined constants.
- **Conditions.** 63 rules (85.1%) use `beFreeOfCycles()`. Most of them (49) use `matching` with a literal pattern.
- **Local part.** `notDependOnEachOther()` is the only condition that can be checked locally. It covers 11 rules in 6 repositories.
- **Prerequisite.** A cycle check needs a project-wide dependency graph, which no issue provides yet (IDEA-03 in #168).

Reconsider FEAT-11 when such a graph exists. What `main` shows today depends on how the slices rule is declared:

- In an `@ArchTest static final ArchRule` field, it is listed as metadata-only with "Unsupported ArchUnit entry point: slices", or with the import-scope reason, which is reported first.
- In a field declared as `SliceRule`, it is listed with "@ArchTest field is declared as a subtype of ArchRule".
- Inside a plain test method, it is not listed.

A reason that names the slices family is still open and belongs to #161.

### FEAT-12 `FreezingArchRule`: deferred

- **Reach.** 43 rules (1.8%) in 9 repositories. The text `FreezingArchRule` appears in files of 15 repositories, including checks inside tests.
- **Inner rules.** 19 are `noClasses()` and 11 are `classes()`.
- **Why not unwrap.** Evaluating the inner rule without the violation store would report violations that ArchUnit has frozen, and that is a false positive against ArchUnit's verdict. Reading the store needs violation text identical to ArchUnit's (#180).

### FEAT-14 rules outside `@ArchTest` fields: create an implementation issue

- **Reach.** 620 rules (26.2%) in 59 repositories (40.4%) are checked inside test methods, and 161 (6.8%) in 26 repositories are `@ArchTest` methods. FEAT-14 is the third step of the greedy order (+182 rules).
- **How the test rules are written.** 441 chain `check(...)` onto the rule, and 154 check a local variable.
- **Where the scope comes from.** 165 test files hold these rules. In 98 files (50 repositories), the scope comes from `new ClassFileImporter().importPackages("literal")`. 87 files (38 repositories) add `withImportOption`, 16 use `importClasses`, and 37 get their `JavaClasses` from elsewhere, such as a shared field or a superclass.

Proposed issue:

- **Title:** Evaluate rules checked in plain JUnit tests and `@ArchTest` methods
- **Scope:**
  - Discover `ArchRule` chains that end in `check(classes)`, or that are assigned to a local variable that is then checked, inside methods annotated with `@Test` or `@ArchTest`.
  - Derive the scope from a `ClassFileImporter` in the same method or class: `importPackages` with literal or constant arguments, built-in `withImportOption` (shared with #177), and `importClasses` with class literals. Otherwise keep the scope unknown and the rule metadata-only.
  - Reuse the existing parser for the chain. Show the rule in the Rule Overview with its method as the source.
- **Out of scope:**
  - Rules returned by helper methods.
  - `JavaClasses` passed in from a field initialized elsewhere.
  - `evaluate(...)` with custom assertions.

### FEAT-15 split chains: deferred

- **Reach.** 16 rules (0.7%) in 5 primary repositories, plus 3 rules whose root does not resolve.
- **Supplementary sample.** One repository (`ls1intum/Artemis`) builds 47 rules from helpers such as `classesOfThisModule()`. Those are helper calls, not constant roots.

### FEAT-19 `archunit.properties` and ignore patterns: deferred

- **Reach.** 20 primary repositories (13.7%) have `archunit.properties`, and 3 (2.1%) have `archunit_ignore_patterns.txt`.
- **What the keys do.** Most keys configure the freeze store, which matters only with FEAT-12. `archRule.failOnEmptyShould` (6 repositories) controls a whole-rule emptiness check, and the plugin does not evaluate that per file. The rule-level `allowEmptyShould(...)` is in 303 rules and is already accepted.

### FEAT-22 built-in predicate factories: create an implementation issue for inline factories

- **Reach.** Built-in-only object arguments are a blocker for 187 rules (7.9%) in 60 repositories. FEAT-22 is the sixth step of the greedy order (+71 rules).
- **Helper substitution.** Deferred: only 23 of 354 distinct helpers (6.5%) consist only of built-in factories. It would also change the principle that helper bodies are not interpreted.

Proposed issue:

- **Title:** Interpret inline ArchUnit predicate factories in `that(...)` and `should(...)` arguments
- **Scope:**
  - Accept inline `DescribedPredicate.not/and/or`, `JavaClass.Predicates.*`, `HasName.Predicates.*`, `CanBeAnnotated.Predicates.*`, `ArchConditions.*`, and the `JavaAccess` `target(owner(...))` forms used by `callMethodWhere`.
  - Accept them only when every leaf maps to a leaf the IR already evaluates, using the factory table from #164.
  - Treat `as(...)` on a predicate as a description only.
  - Leave any lambda, anonymous class, or user method inside the expression unsupported, with a dedicated reason.
- **Order of factories:** `not`, `resideInAPackage`/`resideInAnyPackage`, `or`/`and`, `belongToAnyOf`, `assignableTo`, `annotatedWith`, `equivalentTo`, and `target`/`owner` (for `callMethodWhere`, 47 rules in 21 repositories).

### FEAT-23 rule libraries in JARs: deferred

- **Primary sample.** 25 `ArchTests.in(...)` members in 4 repositories, all of which include a class from the same repository.
- **Supplementary sample.** 22 members include a class from a published JAR. All are in two repositories, `apache/flink-connector-jdbc` and `apache/flink-connector-kafka`, and both use the Flink architecture test artifacts.

### FEAT-24 other library APIs: deferred

The primary sample has no `modules()` rule and no `ArchitectureMetrics` use. PlantUML (`adhereToPlantUmlDiagram`) appears in 2 rules in 2 repositories. The supplementary sample has 3 `modules()` rules in 2 repositories. Code search totals are small too: 70 files for `PlantUmlArchCondition`, 25 for `ModuleRuleDefinition`, and 43 for `ArchitectureMetrics`, against 14,112 Java files with `@ArchTest`.

## Priority opinion on existing issues

### #177 built-in import options

- **Opinion:** raise to the first position (P1).
- **Data:**
  - 870 rules (36.7%) in 67 repositories have only built-in options.
  - It is the only blocker for 121 rules (23 repositories).
  - Inference: many rules that later issues unlock sit in these 67 repositories, so those issues pay off fully only after #177.
  - `DoNotIncludeTests` alone is in 72 of 146 repositories.

### #167 dependency rule families

- **Opinion:** keep P2, second position.
- **Data:** 810 rules with an outgoing dependency condition (108 repositories). 543 of them are outside today's exact handler, and 233 (39 repositories) are blocked by nothing else. Most important first, the needs of those 543 rules are:
  1. compound selectors with `and()`/`or()`: 122 rules, 40 repositories
  2. no selector (`noClasses().should().dependOnClassesThat()...`): 86 rules, 31 repositories
  3. positive `classes().should().onlyDependOnClassesThat()` and similar: 107 rules, 28 repositories
  4. `resideOutsideOfPackage` as the selector: 81 rules, 27 repositories
  5. target `haveFullyQualifiedName`: 71 rules, 19 repositories
  6. `dependOnClassesThat(predicate)`: 71 rules, 26 repositories; this needs FEAT-22
  7. `onlyDependOnClassesThat()`: 52 rules, 16 repositories
  8. `accessClassesThat()`: 40 rules, 17 repositories
  9. target `areAssignableTo`: 90 rules, but 79% of them are in one repository
  10. selector `doNotBelongToAnyOf`: 74 rules, but 95% of them are in one repository
- **Out of scope as planned:** incoming conditions (`onlyBeAccessed`, `onlyHaveDependentClassesThat`), 30 rules in 10 repositories.

### #165 class predicate and condition leaves

- **Opinion:** keep P2, after FEAT-14.
- **Data:** the leaf blocks 386 rules (70 repositories) in selectors and 164 rules (58 repositories) in conditions. Only 35 rules (13 repositories) are blocked by #165 alone.
- **Leaves to add first, by repositories:**
  - Selectors:
    - `resideOutsideOfPackage` (37) and `resideOutsideOfPackages` (19)
    - `areAssignableTo` (24)
    - `doNotHaveFullyQualifiedName` (20) and `haveFullyQualifiedName` (7)
    - `implement` (19)
    - `doNotHaveModifier` (16)
    - `haveNameMatching` (11) and `haveNameNotMatching` (10)
    - `doNotHaveSimpleName` (9), `areTopLevelClasses` (8), `haveSimpleName` (7)
  - Conditions:
    - `haveNameMatching` (10)
    - `implement` (11)
    - `haveSimpleNameStartingWith` (8)
    - `haveOnlyPrivateConstructors` (6)
- **Greedy order within #165:** `areAssignableTo` and `areTopLevelClasses` free the most rules that #165 alone blocks.

### #166 member predicates

- **Opinion:** keep P2, but after #165, #156, and #159.
- **Data:** member selector leaves block 125 rules (58 repositories), and every one of them has another blocker too. Only 13 rules (7 repositories) are blocked by #166 alone.
- **Leaves that matter most, by repositories:**
  - `arePublic` (24)
  - `haveRawType` (17)
  - `areNotStatic` (11)
  - `areDeclaredIn` (8)
  - `haveName` (8)
  - `areNotAnnotatedWith` (7)
  - `areStatic` (6)
  - `haveRawReturnType` as a selector (6)
  - as a condition, `beDeclaredInClassesThat` (8)

### #156 compile-time constants

- **Opinion:** keep P2 and move it up to the fifth position.
- **Data:**
  - Constant arguments block 214 rules (9.0%, 38 repositories). In the greedy order, #156 adds 101 rules.
  - Shapes: same-file constants in 151 rules (32 repositories), concatenations in 66 (12), constant arrays in 34 (7). Constants from other files are rare in the sample (2), but the sample has only the files that mention ArchUnit.
  - #156 also lifts the #168 premise from 55% to 77%.

### #159 polarity, combinators, entry points

- **Opinion:** keep P2.
- **Data:** polarity or combination blocks 287 rules (12.1%, 84 repositories), the third-widest reach by repository. #159 adds 77 rules in the greedy order. The entry points `theClass()`, `noClass()`, and `all()` add 12 rules.

### #169 predefined rules

- **Opinion:** keep P3, but reorder the catalog.
- **Data:**
  - 75 predefined-constant rules in 24 repositories (16.4%).
  - None of them are evaluated. On commit `7699a24`, 27 `@ArchTest` constants were not discovered at all. Since #173, they are listed with the reason "rule initializer is a reference to another field or constant". 4 more, written as `CONSTANT.because(...)`, end as `UnsupportedEntryPoint(because)`.
  - By repositories: `NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING` (16), `NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS` (14), `NO_CLASSES_SHOULD_USE_JODATIME` (10), `NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS` (9), `NO_CLASSES_SHOULD_USE_FIELD_INJECTION` (6).
- **Recommendation:** phase 1 should include the logging, streams, and Joda-Time constants alongside field injection. Inference: they map onto dependency and code-access shapes that #167 and #160 will add.

### #155 trailing calls

Already done; the data confirms it was worth doing. `because(...)` is in 729 rules (73 repositories), `allowEmptyShould(...)` in 303 (33), and `as(...)` in 214 (25).

## Frequent unsupported shapes without an issue

- **Rules checked in plain tests and `@ArchTest` methods** (781 rules together). Covered by the FEAT-14 issue proposed above.
- **Inline built-in factory objects** (187 rules). Covered by the FEAT-22 issue proposed above.
- **Custom predicates and conditions** (612 rules, 95 repositories). They cannot be evaluated statically without interpreting user code, which the current principle rules out. No implementation issue is proposed. On `main`, they are listed as metadata-only with "helper-backed custom ArchCondition is not supported" or the catch-all "Unsupported or ambiguous ArchUnit rule chain". The catch-all also covers other shapes: in the measurement, 40 and 144 discovered rules had these reasons. A reason that names custom code is still open and belongs to #161, because these rules are the largest permanent group of metadata-only rules.
- **Rules built in non-`@ArchTest` fields and rule-returning methods** (248 rules, 26 repositories), and **method calls that return a rule at the declaration** (108 rules, 14 repositories). These are reached through helpers. No issue covers following a helper to the chain it returns. They are recorded here as a later candidate, with no new issue, because almost all of them also have other blockers: only 6 rules have no other blocker.
- **Incoming dependency conditions** (30 rules, 10 repositories). These are excluded from #167 on purpose, and their reach is small. No new issue.
- **`@ArchTest` fields that are not `static final`** (136 rules, 18 repositories). The fields fall into three shapes:
  - `static` but not `final`: 50 rules, 7 repositories
  - `final` but not `static`: 46 rules, 9 repositories
  - neither: 40 rules, 4 repositories

  #173 lists these fields with a reason but does not evaluate them, and its scope excludes live evaluation. In the greedy order, this step adds 54 rules (11 repositories), about as many as #169 (56) and #160 (65) at their steps. A third new issue is proposed; see [Evaluating fields that are not static final](#evaluating-fields-that-are-not-static-final).

### Evaluating fields that are not static final

ArchUnit runs these fields. archunit-junit reads a non-static field from a new instance of the declaring class, and it reads the field value when it discovers the tests. Lens can therefore read such a field statically when the value it reads cannot differ from the initializer:

- A `final` field with an initializer cannot hold another value. This covers 46 rules in 9 repositories.
- A field that is not `final` can be reassigned before ArchUnit reads it, for example in a static initializer or a constructor. A static reading is safe only when the field has no write other than its initializer, and the search that proves this covers every place that can write the field: the declaring class for a `private` field, otherwise the field's use scope.

Proposed issue:

- **Title:** Evaluate `@ArchTest` rule fields that are not `static final` when the initializer fixes their value
- **Scope:** Parse and evaluate `@ArchTest` fields declared as `ArchRule` whose initializer is a rule call chain and that are `final` but not `static`. In a second step, also evaluate fields that are not `final` when a write-reference search finds no write other than the initializer.
- **Unknown cases:** When the search cannot complete, or the field may be written elsewhere, keep the current listed, not-evaluated reason; that produces no warning.
- **Evidence for verdicts:** Expected verdicts come from ArchUnit runs, for example the oracle, on instance and non-final fields.

## Limits of the method

- **Code search ranking and caps.** Code search covers the default branch only. It skips forks, ranks results by an undocumented best-match order, and returns at most 1,000 results per query. 5,300 of 9,144 generic-query files were fetched, so repositories whose rule files rank low may be missing.
- **Popularity and activity filter.** Repositories inactive since 2024-12-12 (611) and those with fewer than 10 stars (2,514) were left out. The result describes maintained, somewhat popular projects, not the long tail of samples and tutorials. Tier B is a random draw of 40 of 158 repositories with a fixed seed. Another draw would move the small rows.
- **Java only.** The classifier reads Java only, and the samples were found with `language:java` queries. The Kotlin share comes from search totals, not from classified rules.
- **Name-based resolution.** Symbols resolve by name within the downloaded files. Helpers, constants, and superclasses in files that do not mention `com.tngtech.archunit` were not downloaded. They count as unresolved or as a reference to another file. The `@AnalyzeClasses` of such a superclass is therefore missing for some rules (74 `@ArchTest` rules have no `@AnalyzeClasses` in the sample).
- **Stubs in the plugin run.** The plugin run uses empty stubs for project types. Six rules that the model expects to be live were `UnresolvedSymbol` in the plugin, because the referenced types (for example Guava `Lists`) were not in the fixture. Live counts from the plugin are therefore a lower bound.
- **What the model means by live.** The model reflects the parser boundary as of commit `7699a24`. A rule counted as live after an issue lands means only that the parser would accept it. It says nothing about whether the warnings agree with ArchUnit.
- **Concentration.** Several rows rest on one repository, for example `doNotBelongToAnyOf` (88.7%) and the dependency target `areAssignableTo` (83.5%). The Largest repo and Repo-weighted columns show these cases; the recommendations rely on repository counts.
- **Hand check size.** 36 rules can show that errors are rare, not that they are absent.

## Reproducing the survey

The scripts and the downloaded sample are not committed: the sample is third-party code, and the scripts are one-off tools. The scripts are attached to issue #171 as comments. Each one takes its inputs and outputs as arguments, and the measurement test reads its inputs from system properties or environment variables. The sample is not attached. `fetch.py` downloads it again from the selection. Steps:

1. `search.py`: code searches, cached per page.
2. `repos.py`: repository metadata through GraphQL.
3. `select_repos.py`: filters, tiers, and exclusions.
4. `fetch.py`: lists and downloads rule files into one directory per repository.
5. `prune_orphans.py`: removes files that the manifest does not name.
6. `java Classify.java <sample> <archunit-1.4.1.jar> <classified.jsonl>`: the classifier.
7. `stubgen.py <sample> <stubs>`: stub declarations for the plugin run.
8. `SurveyParserMeasurementTest.kt`: the plugin run.
9. `python -I analyze.py <classified.jsonl> <selected.json> <tables.md> <plugin.jsonl or -> <manifest.json> <sample>`: all tables in this document.
10. `handcheck.py`, `recall.py`, and `check_in_test.py`: the checks and the FEAT-14 detail.

Run Python with `-I`, because the sample is untrusted input.

To rerun the plugin measurement after the parser changes:

1. Copy `SurveyParserMeasurementTest.kt` to `src/test/kotlin/io/github/archunitlens/rules/`.
2. Set `SURVEY_SAMPLE`, `SURVEY_STUBS`, `SURVEY_OUT`, and `SURVEY_JUNIT_API_JAR` (the path of `archunit-junit5-api-1.4.1.jar`). The matching `survey.*` system properties work as well.
3. Run `./gradlew test --tests '*SurveyParserMeasurementTest' --rerun`. The APIs it calls are unchanged on `5c8528f`. Since #173, its output also contains the listed, not-evaluated declarations with an `UnsupportedDeclaration` reason.
4. Run `analyze.py` with the new output, then delete the copied test.

## Appendix A: primary repositories

The tier is given by the star count: 100 or more stars is tier A, otherwise tier B. In the Rules column, a rule that an `@ArchTest` member reaches only through a helper counts once, where its chain is written. The last-push dates are from 2026-12-12.

| Repository | Stars | Last push | Rules | Of which `@ArchTest` fields | Kotlin files |
| --- | --- | --- | --- | --- | --- |
| [OpenAEV-Platform/openaev](https://github.com/OpenAEV-Platform/openaev) | 1880 | 2026-12-12 | 176 | 124 | 0 |
| [higher-kinded-j/higher-kinded-j](https://github.com/higher-kinded-j/higher-kinded-j) | 92 | 2026-12-12 | 132 | 0 | 0 |
| [Sywyar/PixivDownloader](https://github.com/Sywyar/PixivDownloader) | 39 | 2026-12-09 | 99 | 0 | 0 |
| [SORMAS-Foundation/SORMAS-Project](https://github.com/SORMAS-Foundation/SORMAS-Project) | 335 | 2026-12-11 | 93 | 13 | 0 |
| [jdubois/boot-ui](https://github.com/jdubois/boot-ui) | 361 | 2026-12-11 | 90 | 10 | 0 |
| [camunda/camunda](https://github.com/camunda/camunda) | 4380 | 2026-12-12 | 81 | 76 | 1 |
| [HtmlUnit/htmlunit](https://github.com/HtmlUnit/htmlunit) | 951 | 2026-12-12 | 65 | 62 | 0 |
| [JMRI/JMRI](https://github.com/JMRI/JMRI) | 312 | 2026-12-12 | 56 | 56 | 0 |
| [gradle/gradle](https://github.com/gradle/gradle) | 18976 | 2026-12-12 | 56 | 54 | 1 |
| [axkr/symja_android_library](https://github.com/axkr/symja_android_library) | 470 | 2026-12-11 | 52 | 45 | 0 |
| [remsfal/remsfal-backend](https://github.com/remsfal/remsfal-backend) | 12 | 2026-12-12 | 49 | 49 | 0 |
| [gravitee-io/gravitee-api-management](https://github.com/gravitee-io/gravitee-api-management) | 480 | 2026-12-12 | 47 | 18 | 0 |
| [Microservice-API-Patterns/LakesideMutual](https://github.com/Microservice-API-Patterns/LakesideMutual) | 195 | 2025-10-13 | 40 | 20 | 0 |
| [jtsato/java-clean-architecture-example](https://github.com/jtsato/java-clean-architecture-example) | 19 | 2026-07-31 | 40 | 32 | 0 |
| [woowacourse-teams/2025-moment](https://github.com/woowacourse-teams/2025-moment) | 10 | 2026-07-01 | 38 | 37 | 0 |
| [woowacourse-teams/2025-zzol](https://github.com/woowacourse-teams/2025-zzol) | 15 | 2026-12-07 | 37 | 33 | 0 |
| [tmseidel/ai-git-bot](https://github.com/tmseidel/ai-git-bot) | 212 | 2026-12-11 | 31 | 31 | 0 |
| [Sunagatov/Iced-Latte](https://github.com/Sunagatov/Iced-Latte) | 642 | 2026-12-10 | 30 | 30 | 0 |
| [freerouting/freerouting](https://github.com/freerouting/freerouting) | 2362 | 2026-12-10 | 30 | 0 | 0 |
| [TimefoldAI/timefold-quickstarts](https://github.com/TimefoldAI/timefold-quickstarts) | 614 | 2026-12-10 | 29 | 0 | 0 |
| [fuinorg/ddd-4-java](https://github.com/fuinorg/ddd-4-java) | 89 | 2026-08-31 | 29 | 19 | 0 |
| [jobrunr/jobrunr](https://github.com/jobrunr/jobrunr) | 3120 | 2026-12-10 | 25 | 0 | 0 |
| [apache/causeway](https://github.com/apache/causeway) | 910 | 2026-12-11 | 23 | 0 | 0 |
| [dddplus/dddplus](https://github.com/dddplus/dddplus) | 324 | 2025-12-19 | 23 | 0 | 0 |
| [funkygao/cp-ddd-framework](https://github.com/funkygao/cp-ddd-framework) | 1155 | 2025-12-19 | 23 | 0 | 0 |
| [eclipse-syson/syson](https://github.com/eclipse-syson/syson) | 369 | 2026-12-11 | 22 | 0 | 0 |
| [zapek/Xeres](https://github.com/zapek/Xeres) | 227 | 2026-12-11 | 22 | 0 | 0 |
| [jenkinsci/warnings-ng-plugin](https://github.com/jenkinsci/warnings-ng-plugin) | 353 | 2026-12-12 | 21 | 21 | 0 |
| [seed4j/seed4j](https://github.com/seed4j/seed4j) | 622 | 2026-12-12 | 21 | 0 | 0 |
| [spring-projects/spring-boot](https://github.com/spring-projects/spring-boot) | 81902 | 2026-12-11 | 21 | 0 | 0 |
| [lokeshgupta1981/Junit5Examples](https://github.com/lokeshgupta1981/Junit5Examples) | 32 | 2026-10-11 | 20 | 14 | 0 |
| [sofn/ArchForge](https://github.com/sofn/ArchForge) | 366 | 2026-10-25 | 20 | 0 | 0 |
| [JabRef/jabref](https://github.com/JabRef/jabref) | 4957 | 2026-12-11 | 19 | 0 | 0 |
| [wlddhj/forge-admin](https://github.com/wlddhj/forge-admin) | 20 | 2026-12-10 | 19 | 19 | 0 |
| [aws/aws-sdk-java-v2](https://github.com/aws/aws-sdk-java-v2) | 2633 | 2026-12-11 | 18 | 11 | 0 |
| [corebank-tech/corebank-server](https://github.com/corebank-tech/corebank-server) | 20 | 2026-11-26 | 18 | 17 | 0 |
| [daniel-frak/keycloak-user-migration](https://github.com/daniel-frak/keycloak-user-migration) | 374 | 2026-12-12 | 18 | 18 | 0 |
| [andifalk/bookmark-service](https://github.com/andifalk/bookmark-service) | 19 | 2026-02-09 | 17 | 17 | 0 |
| [bernardladenthin/BitcoinAddressFinder](https://github.com/bernardladenthin/BitcoinAddressFinder) | 254 | 2026-12-12 | 17 | 17 | 0 |
| [comet-ml/opik](https://github.com/comet-ml/opik) | 23606 | 2026-12-12 | 17 | 14 | 0 |
| [devlive-community/grantforge](https://github.com/devlive-community/grantforge) | 110 | 2026-12-10 | 17 | 17 | 0 |
| [1c-syntax/bsl-language-server](https://github.com/1c-syntax/bsl-language-server) | 520 | 2026-12-11 | 16 | 16 | 0 |
| [Angular2Guy/AngularPortfolioMgr](https://github.com/Angular2Guy/AngularPortfolioMgr) | 24 | 2026-12-09 | 16 | 0 | 0 |
| [Fintan-contents/nablarch-system-development-guide](https://github.com/Fintan-contents/nablarch-system-development-guide) | 13 | 2026-12-06 | 16 | 16 | 0 |
| [NotYuSheng/TracePcap](https://github.com/NotYuSheng/TracePcap) | 66 | 2026-12-11 | 16 | 16 | 0 |
| [fred4jupiter/fredbet](https://github.com/fred4jupiter/fredbet) | 134 | 2026-12-05 | 16 | 3 | 0 |
| [Mai-with-u/MaiCraftMod](https://github.com/Mai-with-u/MaiCraftMod) | 13 | 2026-12-10 | 15 | 15 | 0 |
| [joey-zhou/xiaozhi-esp32-server-java](https://github.com/joey-zhou/xiaozhi-esp32-server-java) | 1445 | 2026-12-12 | 15 | 0 | 0 |
| [arangodb/arangodb-java-driver](https://github.com/arangodb/arangodb-java-driver) | 210 | 2026-12-09 | 14 | 9 | 0 |
| [sinabs/spring-agent-scope](https://github.com/sinabs/spring-agent-scope) | 101 | 2026-11-24 | 14 | 14 | 0 |
| [dochia-dev/dochia-cli](https://github.com/dochia-dev/dochia-cli) | 147 | 2026-04-03 | 13 | 7 | 0 |
| [junit-team/junit-framework](https://github.com/junit-team/junit-framework) | 7068 | 2026-12-12 | 13 | 0 | 0 |
| [virtualcell/vcell](https://github.com/virtualcell/vcell) | 146 | 2026-12-12 | 13 | 0 | 0 |
| [axelixlabs/axelix](https://github.com/axelixlabs/axelix) | 208 | 2026-12-11 | 12 | 0 | 0 |
| [ionutbalosin/ecommerce-app](https://github.com/ionutbalosin/ecommerce-app) | 134 | 2025-12-29 | 12 | 0 | 0 |
| [kestra-io/kestra](https://github.com/kestra-io/kestra) | 30493 | 2026-12-11 | 12 | 9 | 0 |
| [open-metadata/OpenMetadata](https://github.com/open-metadata/OpenMetadata) | 16023 | 2026-12-12 | 12 | 12 | 0 |
| [DependencyTrack/dependency-track](https://github.com/DependencyTrack/dependency-track) | 4614 | 2026-12-11 | 11 | 11 | 0 |
| [SB14-HJ3S/sb14-monew-team03](https://github.com/SB14-HJ3S/sb14-monew-team03) | 11 | 2026-11-21 | 11 | 11 | 0 |
| [alikelleci/eventify](https://github.com/alikelleci/eventify) | 10 | 2026-11-29 | 11 | 0 | 0 |
| [apache/geode](https://github.com/apache/geode) | 2385 | 2026-12-10 | 11 | 9 | 0 |
| [wildmountainfarms/solarthing](https://github.com/wildmountainfarms/solarthing) | 154 | 2026-12-12 | 11 | 0 | 0 |
| [Angular2Guy/AIDocumentLibraryChat](https://github.com/Angular2Guy/AIDocumentLibraryChat) | 31 | 2026-11-29 | 10 | 1 | 0 |
| [Angular2Guy/AngularAndSpring](https://github.com/Angular2Guy/AngularAndSpring) | 115 | 2026-12-05 | 10 | 4 | 0 |
| [PavlidisLab/Gemma](https://github.com/PavlidisLab/Gemma) | 23 | 2026-12-12 | 10 | 6 | 0 |
| [bernardladenthin/streambuffer](https://github.com/bernardladenthin/streambuffer) | 11 | 2026-12-05 | 10 | 10 | 0 |
| [systelab/seed-springboot](https://github.com/systelab/seed-springboot) | 21 | 2025-08-21 | 10 | 0 | 0 |
| [LingFrame/LingFrame](https://github.com/LingFrame/LingFrame) | 198 | 2026-09-28 | 9 | 9 | 0 |
| [SonarSource/sonar-java](https://github.com/SonarSource/sonar-java) | 1221 | 2026-12-12 | 9 | 4 | 0 |
| [checkstyle/checkstyle](https://github.com/checkstyle/checkstyle) | 9682 | 2026-12-12 | 9 | 0 | 0 |
| [mfvanek/pg-index-health](https://github.com/mfvanek/pg-index-health) | 203 | 2026-12-07 | 9 | 9 | 0 |
| [apache/ignite-3](https://github.com/apache/ignite-3) | 338 | 2026-08-24 | 8 | 6 | 0 |
| [gbrandao07/livro-arquitetura-de-software-projects](https://github.com/gbrandao07/livro-arquitetura-de-software-projects) | 21 | 2026-01-26 | 8 | 8 | 0 |
| [hub4j/github-api](https://github.com/hub4j/github-api) | 1263 | 2026-12-02 | 8 | 0 | 0 |
| [serezhka/java-airplay](https://github.com/serezhka/java-airplay) | 422 | 2026-12-08 | 8 | 8 | 0 |
| [threema-ch/threema-android](https://github.com/threema-ch/threema-android) | 1019 | 2026-12-07 | 8 | 7 | 1 |
| [wiremock/wiremock](https://github.com/wiremock/wiremock) | 7468 | 2026-12-11 | 8 | 0 | 0 |
| [wkrzywiec/library-hexagonal](https://github.com/wkrzywiec/library-hexagonal) | 280 | 2025-07-14 | 8 | 8 | 0 |
| [DemchaAV/GraphCompose](https://github.com/DemchaAV/GraphCompose) | 122 | 2026-12-12 | 7 | 0 | 0 |
| [SkyBlock-Nerds/NerdBot](https://github.com/SkyBlock-Nerds/NerdBot) | 16 | 2026-12-10 | 7 | 0 | 0 |
| [UMC-PRODUCT/umc-product-server](https://github.com/UMC-PRODUCT/umc-product-server) | 13 | 2026-12-12 | 7 | 0 | 0 |
| [agentthink/industrial-iogateway](https://github.com/agentthink/industrial-iogateway) | 55 | 2026-10-19 | 7 | 7 | 0 |
| [asciidoctor/asciidoctor-intellij-plugin](https://github.com/asciidoctor/asciidoctor-intellij-plugin) | 393 | 2026-12-09 | 7 | 7 | 0 |
| [datahub-project/datahub](https://github.com/datahub-project/datahub) | 13079 | 2026-12-12 | 7 | 0 | 0 |
| [startreedata/thirdeye](https://github.com/startreedata/thirdeye) | 128 | 2026-11-02 | 7 | 0 | 0 |
| [ClawRunr/JavaClaw](https://github.com/ClawRunr/JavaClaw) | 761 | 2026-12-08 | 6 | 6 | 0 |
| [apache/iotdb](https://github.com/apache/iotdb) | 6444 | 2026-12-12 | 6 | 0 | 0 |
| [dotCMS/core](https://github.com/dotCMS/core) | 972 | 2026-12-11 | 6 | 0 | 0 |
| [eng-floe/floecat](https://github.com/eng-floe/floecat) | 105 | 2026-11-27 | 6 | 0 | 0 |
| [jenkinsci/checks-api-plugin](https://github.com/jenkinsci/checks-api-plugin) | 49 | 2026-11-30 | 6 | 6 | 0 |
| [olx-india/java-service-template-clean-architecture](https://github.com/olx-india/java-service-template-clean-architecture) | 10 | 2026-11-22 | 6 | 0 | 0 |
| [selenide/selenide](https://github.com/selenide/selenide) | 1916 | 2026-12-11 | 6 | 0 | 0 |
| [urlaubsverwaltung/urlaubsverwaltung](https://github.com/urlaubsverwaltung/urlaubsverwaltung) | 309 | 2026-12-11 | 6 | 0 | 0 |
| [xerial/sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) | 3310 | 2026-12-09 | 6 | 1 | 0 |
| [micrometer-metrics/micrometer](https://github.com/micrometer-metrics/micrometer) | 4913 | 2026-12-11 | 5 | 4 | 0 |
| [neo4j/neo4j-jdbc](https://github.com/neo4j/neo4j-jdbc) | 155 | 2026-12-07 | 5 | 0 | 0 |
| [open-telemetry/opentelemetry-java](https://github.com/open-telemetry/opentelemetry-java) | 2492 | 2026-12-11 | 5 | 0 | 0 |
| [sivaprasadreddy/spring-modular-monolith](https://github.com/sivaprasadreddy/spring-modular-monolith) | 192 | 2026-12-12 | 5 | 5 | 0 |
| [unmeshjoshi/tickloom](https://github.com/unmeshjoshi/tickloom) | 92 | 2026-11-04 | 5 | 5 | 0 |
| [youlaitech/youlai-boot](https://github.com/youlaitech/youlai-boot) | 377 | 2026-12-11 | 5 | 5 | 0 |
| [DIGI-UW/OpenELIS-Global-2](https://github.com/DIGI-UW/OpenELIS-Global-2) | 307 | 2026-12-12 | 4 | 2 | 0 |
| [ProgrammeVitam/vitam](https://github.com/ProgrammeVitam/vitam) | 136 | 2026-11-10 | 4 | 0 | 0 |
| [assofohdz/subspace-infinity](https://github.com/assofohdz/subspace-infinity) | 26 | 2026-08-30 | 4 | 4 | 0 |
| [devondragon/SpringUserFramework](https://github.com/devondragon/SpringUserFramework) | 194 | 2026-12-07 | 4 | 4 | 0 |
| [hosh-shell/hosh](https://github.com/hosh-shell/hosh) | 34 | 2026-11-02 | 4 | 2 | 0 |
| [membrane/api-gateway](https://github.com/membrane/api-gateway) | 664 | 2026-12-11 | 4 | 3 | 0 |
| [reactor/reactor-core](https://github.com/reactor/reactor-core) | 5243 | 2026-12-07 | 4 | 0 | 0 |
| [redis/lettuce](https://github.com/redis/lettuce) | 5795 | 2026-12-12 | 4 | 3 | 0 |
| [twilio/twilio-java](https://github.com/twilio/twilio-java) | 527 | 2026-12-04 | 4 | 0 | 0 |
| [Robinyo/serendipity](https://github.com/Robinyo/serendipity) | 389 | 2026-12-12 | 3 | 3 | 0 |
| [The-OAG-Development-Project/Application-Gateway](https://github.com/The-OAG-Development-Project/Application-Gateway) | 88 | 2026-11-01 | 3 | 3 | 0 |
| [alien-tools/roseau](https://github.com/alien-tools/roseau) | 46 | 2026-11-30 | 3 | 3 | 0 |
| [apache/fineract](https://github.com/apache/fineract) | 2719 | 2026-12-11 | 3 | 0 | 0 |
| [infinitest/infinitest](https://github.com/infinitest/infinitest) | 592 | 2026-02-04 | 3 | 1 | 0 |
| [mp911de/dependency-assistant](https://github.com/mp911de/dependency-assistant) | 11 | 2026-12-11 | 3 | 0 | 0 |
| [pivovarit/more-gatherers](https://github.com/pivovarit/more-gatherers) | 55 | 2026-11-13 | 3 | 3 | 0 |
| [pivovarit/throwing-function](https://github.com/pivovarit/throwing-function) | 391 | 2026-12-01 | 3 | 3 | 0 |
| [space-format/prince-of-space](https://github.com/space-format/prince-of-space) | 29 | 2026-12-11 | 3 | 0 | 0 |
| [tapdata/tapdata](https://github.com/tapdata/tapdata) | 663 | 2026-12-11 | 3 | 0 | 0 |
| [ProgrammeVitam/sedatools](https://github.com/ProgrammeVitam/sedatools) | 16 | 2026-11-26 | 2 | 0 | 0 |
| [SeleniumHQ/htmlunit-driver](https://github.com/SeleniumHQ/htmlunit-driver) | 264 | 2026-11-24 | 2 | 2 | 0 |
| [ShaftHQ/SHAFT_ENGINE](https://github.com/ShaftHQ/SHAFT_ENGINE) | 427 | 2026-12-12 | 2 | 0 | 0 |
| [SonarSource/sonar-scanner-gradle](https://github.com/SonarSource/sonar-scanner-gradle) | 227 | 2026-12-12 | 2 | 0 | 0 |
| [apache/ignite](https://github.com/apache/ignite) | 5094 | 2026-12-11 | 2 | 2 | 0 |
| [apache/jackrabbit-oak](https://github.com/apache/jackrabbit-oak) | 416 | 2026-12-11 | 2 | 2 | 0 |
| [apache/zookeeper](https://github.com/apache/zookeeper) | 12843 | 2026-11-25 | 2 | 0 | 0 |
| [cBioPortal/cbioportal](https://github.com/cBioPortal/cbioportal) | 1072 | 2026-12-10 | 2 | 2 | 0 |
| [cibseven/cibseven](https://github.com/cibseven/cibseven) | 154 | 2026-12-11 | 2 | 2 | 0 |
| [debezium/debezium](https://github.com/debezium/debezium) | 13430 | 2026-12-11 | 2 | 2 | 0 |
| [langchain4j/langchain4j](https://github.com/langchain4j/langchain4j) | 13504 | 2026-12-11 | 2 | 0 | 0 |
| [mateaix/mateclaw](https://github.com/mateaix/mateclaw) | 1226 | 2026-12-11 | 2 | 0 | 0 |
| [mayerrobert/jmurmel](https://github.com/mayerrobert/jmurmel) | 26 | 2026-10-15 | 2 | 0 | 0 |
| [nvdweem/PCPanel](https://github.com/nvdweem/PCPanel) | 147 | 2026-12-12 | 2 | 2 | 0 |
| [openrewrite/rewrite](https://github.com/openrewrite/rewrite) | 4038 | 2026-12-12 | 2 | 2 | 0 |
| [oskardudycz/EventSourcing.JVM](https://github.com/oskardudycz/EventSourcing.JVM) | 332 | 2026-12-06 | 2 | 2 | 0 |
| [otto-de/gitactionboard](https://github.com/otto-de/gitactionboard) | 163 | 2026-12-10 | 2 | 0 | 0 |
| [snowflakedb/snowflake-jdbc](https://github.com/snowflakedb/snowflake-jdbc) | 203 | 2026-12-09 | 2 | 0 | 0 |
| [spring-projects/spring-hateoas](https://github.com/spring-projects/spring-hateoas) | 1089 | 2026-11-23 | 2 | 0 | 0 |
| [timtebeek/archunit-unreferenced](https://github.com/timtebeek/archunit-unreferenced) | 10 | 2026-11-24 | 2 | 0 | 0 |
| [xiaoshicae/easy-extension](https://github.com/xiaoshicae/easy-extension) | 116 | 2026-10-10 | 2 | 2 | 0 |
| [OCR4all/LAREX](https://github.com/OCR4all/LAREX) | 206 | 2026-12-10 | 1 | 1 | 0 |
| [SvenWoltmann/hexagonal-architecture-java](https://github.com/SvenWoltmann/hexagonal-architecture-java) | 242 | 2026-12-10 | 1 | 0 | 0 |
| [dm-drogeriemarkt/log-capture](https://github.com/dm-drogeriemarkt/log-capture) | 16 | 2026-05-05 | 1 | 0 | 0 |
| [jhipster/jhipster-sample-app-quarkus](https://github.com/jhipster/jhipster-sample-app-quarkus) | 26 | 2025-04-04 | 1 | 0 | 0 |
| [today-tech/today-infrastructure](https://github.com/today-tech/today-infrastructure) | 131 | 2026-12-11 | 1 | 0 | 0 |
| [zihjiang/filling](https://github.com/zihjiang/filling) | 215 | 2026-06-06 | 1 | 0 | 0 |

## Appendix B: supplementary repositories

These repositories were found only by the library API queries, and their rules are not part of the primary shares. Supplementary sample highlights:

- `noClasses()`: 133 rules
- `classes()`: 94 rules
- `slices()`: 33 rules in 13 repositories
- `GeneralCodingRules` constants: 18 rules in 7 repositories
- `layeredArchitecture()`: 7 rules in 4 repositories
- `freeze(...)`: 14 rules in 4 repositories
- `modules()`: 3 rules in 2 repositories

| Repository | Stars | Last push | Rules | Found by |
| --- | --- | --- | --- | --- |
| [ls1intum/Artemis](https://github.com/ls1intum/Artemis) | 844 | 2026-12-12 | 189 | GeneralCodingRules, member API |
| [xmolecules/jmolecules-integrations](https://github.com/xmolecules/jmolecules-integrations) | 117 | 2026-11-27 | 69 | layeredArchitecture, onionArchitecture |
| [eclipse-sirius/sirius-web](https://github.com/eclipse-sirius/sirius-web) | 131 | 2026-12-11 | 34 | modules(), onionArchitecture |
| [gtiwari333/spring-boot-real-world-web-application-example](https://github.com/gtiwari333/spring-boot-real-world-web-application-example) | 429 | 2026-07-23 | 25 | GeneralCodingRules, member API, archunit.properties |
| [apache/flink](https://github.com/apache/flink) | 26518 | 2026-12-11 | 16 | ArchTests.in, FreezingArchRule |
| [torakiki/pdfsam](https://github.com/torakiki/pdfsam) | 4708 | 2026-11-19 | 15 | slices() |
| [devlauer/plantuml-generator](https://github.com/devlauer/plantuml-generator) | 117 | 2025-11-15 | 14 | GeneralCodingRules |
| [Endava/cats](https://github.com/Endava/cats) | 1380 | 2026-12-10 | 14 | GeneralCodingRules |
| [finos/waltz](https://github.com/finos/waltz) | 238 | 2026-12-09 | 12 | GeneralCodingRules |
| [AxonIQ/AxonFramework](https://github.com/AxonIQ/AxonFramework) | 3632 | 2026-12-11 | 10 | FreezingArchRule, archunit.properties |
| [umlink/java-full-stack](https://github.com/umlink/java-full-stack) | 130 | 2026-10-10 | 9 | slices() |
| [DitriXNew/EDT-MCP](https://github.com/DitriXNew/EDT-MCP) | 363 | 2026-12-12 | 8 | FreezingArchRule, archunit.properties |
| [isa-group/RESTest](https://github.com/isa-group/RESTest) | 233 | 2026-12-11 | 8 | layeredArchitecture |
| [opentripplanner/OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner) | 2801 | 2026-12-11 | 8 | slices() |
| [pivovarit/parallel-collectors](https://github.com/pivovarit/parallel-collectors) | 684 | 2026-12-03 | 8 | GeneralCodingRules |
| [nordic-institute/X-Road](https://github.com/nordic-institute/X-Road) | 883 | 2026-12-12 | 6 | member API |
| [spring-projects/spring-graphql](https://github.com/spring-projects/spring-graphql) | 1596 | 2026-12-11 | 6 | slices() |
| [junrar/junrar](https://github.com/junrar/junrar) | 322 | 2026-11-03 | 5 | GeneralCodingRules |
| [oracle/graalvm-reachability-metadata](https://github.com/oracle/graalvm-reachability-metadata) | 486 | 2026-12-12 | 5 | FreezingArchRule, modules() |
| [spring-projects/spring-framework](https://github.com/spring-projects/spring-framework) | 60350 | 2026-12-11 | 5 | slices() |
| [metasfresh/metasfresh](https://github.com/metasfresh/metasfresh) | 2479 | 2026-12-12 | 4 | FreezingArchRule, archunit.properties |
| [OpenAPITools/openapi-generator](https://github.com/OpenAPITools/openapi-generator) | 26903 | 2026-12-10 | 4 | GeneralCodingRules, ignore patterns |
| [torakiki/sejda](https://github.com/torakiki/sejda) | 553 | 2026-12-09 | 4 | slices() |
| [spring-projects/spring-modulith](https://github.com/spring-projects/spring-modulith) | 1219 | 2026-11-27 | 2 | any ArchUnit use, slices() |
| [apache/flink-connector-kafka](https://github.com/apache/flink-connector-kafka) | 195 | 2026-12-11 | 1 | FreezingArchRule, archunit.properties |
| [DomainDrivers/dd-java](https://github.com/DomainDrivers/dd-java) | 120 | 2026-09-14 | 1 | layeredArchitecture |
| [jeka-dev/jeka](https://github.com/jeka-dev/jeka) | 176 | 2026-12-12 | 1 | slices() |
| [making/yavi](https://github.com/making/yavi) | 854 | 2026-12-11 | 1 | slices() |
| [sivaprasadreddy/spring-boot-application-architecture-patterns](https://github.com/sivaprasadreddy/spring-boot-application-architecture-patterns) | 119 | 2026-08-02 | 1 | onionArchitecture |
| [apache/flink-connector-jdbc](https://github.com/apache/flink-connector-jdbc) | 182 | 2026-12-09 | 0 | ArchTests.in, archunit.properties |
| [Wikia/selenium-tests](https://github.com/Wikia/selenium-tests) | 207 | 2026-03-09 | 0 | ArchTests.in |

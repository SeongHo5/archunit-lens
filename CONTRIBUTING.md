# Contributing to ArchUnit Lens

Thanks for helping improve ArchUnit Lens. The plugin is intentionally conservative: ArchUnit tests remain the source of truth, and the IDE inspection is early feedback for statically provable Java DSL subsets only.

## Development environment

- Use JDK 21 for local builds and tests, matching the repository's CI baseline and configured Kotlin toolchain.
- `JAVA_HOME` selects the JDK that launches Gradle. The Kotlin Gradle plugin uses the configured JDK 21 toolchain for compilation and tests; keeping both on JDK 21 matches CI and avoids relying on a separate local toolchain installation.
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

## Rule-support policy

New live-warning support is accepted only when all of the following are true:

1. The rule can be interpreted from static Java PSI evidence.
2. No ArchUnit rule, project helper method, lambda, `DescribedPredicate`, or `ArchCondition` implementation needs to be executed.
3. Resolve failures or ambiguous chains produce no live warning.
4. Parser/discovery tests and inspection fixtures prove positive, negative, and no-warning behavior.
5. `docs/rule-support-matrix.md`, README files, inspection descriptions, and release notes stay aligned.

Unsupported or uncertain chains should be retained as metadata for the Rule Overview when possible, but they must not emit editor warnings.

## Test and fixture conventions

- Production Kotlin code lives under `src/main/kotlin/io/github/archunitlens`.
- Tests mirror that package structure under `src/test/kotlin` and use JUnit 4 plus IntelliJ Platform fixtures.
- Java fixture inputs belong in `src/test/testData`; move high-value inline snippets there when changing a scenario.
- Name tests after the rule or quick fix behavior they protect.
- Add parser/package tests for rule interpretation changes and inspection fixture tests for editor behavior.

## ArchUnit oracle scenarios

`./gradlew test`, and therefore `check`, compares ArchUnit Lens with real ArchUnit. The `generateArchUnitOracleVerdicts` task compiles every scenario under `src/test/testData/archunitOracle/scenarios` with javac, evaluates its rules with the ArchUnit version in `archUnit.reference.version`, and writes one `(rule, class, violated)` verdict per line to `build/archunit-oracle/verdicts.tsv`. `ArchUnitOracleDifferentialTest` puts the same sources into an IntelliJ fixture and compares the inspection warnings class by class.

To add a scenario, create a directory `scenarios/<family>/<scenario>/` that holds:

- `ArchitectureRules.java` with the `@ArchTest static final ArchRule` fields. Use only rule forms that ArchUnit accepts and that ArchUnit Lens reports as supported.
- The Java sources the rules are evaluated on. Every file is placed by its `package` declaration, so the directory can stay flat. Use `com.example` packages.

No test code changes are needed. Run the comparison alone with `./gradlew test --tests '*ArchUnitOracle*'`.

When the two disagree, the test prints the line to add to `src/test/testData/archunitOracle/known-differences.txt`. List a difference there with a one-line reason and its tracking issue instead of bending a verdict to make the scenario pass. A listed difference that no longer occurs fails the test too, so remove the entry in the change that fixes the verdict.

ArchUnit and the SLF4J API are dependencies of the `oracle` source set (`src/oracle/java`) only. `verifyArchUnitOracleIsolation`, which is part of `check`, fails when they reach a plugin or IntelliJ test classpath.

## Documentation and release contract

When changing rule behavior or user-visible messages, update the same slice:

- `docs/rule-support-matrix.md`
- `README.md` and `README.ko.md`
- inspection descriptions under `src/main/resources/inspectionDescriptions/`
- `CHANGELOG.md`

When you fix or newly find a verdict difference from ArchUnit, update the "Known differences from ArchUnit" section of `docs/rule-support-matrix.md` and keep it consistent with `src/test/testData/archunitOracle/known-differences.txt`.

Release readiness requires a clean explanation of known limitations, the supported IntelliJ/JDK policy, Plugin Verifier status, and verification commands.

## Pull request checklist

Before opening a PR, record the commands that match your change scope:

- [ ] `./gradlew ktlintCheck`
- [ ] `./gradlew test`
- [ ] `./gradlew check`
- [ ] `./gradlew verifyPlugin` when claiming release/plugin compatibility
- [ ] Documentation diff review when support status, README, inspection descriptions, or release notes changed

Do not add external dependencies unless the change explicitly requires and justifies them.

## Labels

The `Labeler` workflow adds the labels that can be derived mechanically. It only adds labels, so manual triage is preserved.

- Pull requests get `component:` labels from the changed paths (`.github/labeler.yml`) and a `type:` label from the Conventional Commit type in the title. Pull requests from forks and from Dependabot are skipped because their workflow token is read-only; label those manually (Dependabot adds `type: dependency` itself).
- Issues get a `type:` label (or `epic`) from the `[Type]` title prefix, and `priority:`, `severity:`, `effort:`, and `component:` labels from the rows of a `## Metadata` table in the body.

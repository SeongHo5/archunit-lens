# Testing

## MUST

- Use JUnit 4 for tests.
- Use IntelliJ Platform test fixtures for editor behavior.
- Add parser tests for rule interpretation changes.
- Add package tests for rule interpretation changes.
- Add inspection fixture tests for editor behavior changes.
- Put Java fixture inputs in `src/test/testData`.
- Read a fixture with `testData` from `src/test/kotlin/io/github/archunitlens/testing/TestData.kt`.
- Cover one rule family or one feature in each test class.
- Name test scenarios after the rule or quick fix.
- Pair every no-warning assertion with a positive control in the same fixture that asserts at least one warning when the condition holds.
- Highlight the file of an inspection test with `checkedHighlighting` from `src/test/kotlin/io/github/archunitlens/testing/InspectionHighlighting.kt`.
- Fix an error that `checkedHighlighting` reports in the fixture, or name its code and the reason in `ExpectedErrors` when the scenario is about code that does not compile.

## MUST NOT

- Do not call `doHighlighting` directly in an inspection test.

## CONDITIONAL

IF changing only a small behavior:

- Run `./gradlew test`.

IF preparing a pull request:

- Run `./gradlew check`.

IF a new inspection scenario asserts every highlight of one file:

- Mark the expected warnings with `<warning descr="...">` in a fixture under `src/test/testData`.
- Assert them with `checkHighlightingMarkup` from the same helper file.
- Follow `testSuffixRuleIgnoresClassMethodAndBoundedTypeParameters` of `ClassRuleTypeParameterInspectionTest` and its fixture `javaSources/classRuleTypeParameters/Order.java`.

# ArchUnit Support Scope

## MUST

- Treat ArchUnit tests as the source of truth.
- Recognize only a conservative Java ArchUnit subset statically.
- Declare the ArchUnit reference version only as the `archunit` version in `gradle/libs.versions.toml`.
- Use `unpackArchUnitReferenceSources` for local ArchUnit source inspection.
- Keep ArchUnit reference sources off plugin compile classpaths.
- Keep ArchUnit reference sources off plugin runtime classpaths.

## MUST NOT

- Do not execute ArchUnit from the plugin.
- Do not partially support unsupported DSL chains without tests.

## CONDITIONAL

IF adding or changing a supported ArchUnit DSL method:

- Follow the "Adding a DSL leaf" checklist in `CONTRIBUTING.md`.

IF adding or changing a class predicate, class condition, code access condition, dependency condition, class predicate after `areDeclaredInClassesThat()`, member predicate, or member condition:

- Add or change its row in the table of that position in `rules/DslSpec.kt`.
- Do not add a name list or a per-name `when` branch for it to `rules/ArchRuleParser.kt`.

IF changing the ArchUnit reference version:

- Follow the "Bumping the ArchUnit reference version" checklist in `CONTRIBUTING.md`.

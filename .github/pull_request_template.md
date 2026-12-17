## Summary

-

## Verification

- [ ] `./gradlew ktlintCheck --no-daemon`
- [ ] `./gradlew test --no-daemon`
- [ ] `./gradlew check --no-daemon`
- [ ] `./gradlew verifyPlugin --no-daemon` (release/plugin compatibility changes only)
- [ ] Documentation diff review (support matrix, README, inspection descriptions, changelog)
- [ ] Platform contract checks in `CONTRIBUTING.md` (features, plugin runtime behavior, or `plugin.xml` changes only)

## Rule-support impact

- [ ] No rule-support behavior changed
- [ ] `docs/rule-support-matrix.md` updated
- [ ] DSL leaf added or changed: code-side checklist in `CONTRIBUTING.md` ("Adding a DSL leaf") followed
- [ ] Unsupported/custom/helper code remains metadata-only and emits no live warnings

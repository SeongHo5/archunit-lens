# Platform Compatibility

## MUST

- Compile against the latest patch of the `since-build` release line.
- Keep `since-build` derived from the `intellijIdea(...)` target in `build.gradle.kts`.
- Keep the Kotlin `apiVersion` at the standard library bundled with the `since-build` release line.
- Keep `pluginVerification.ides` on `recommended()`.
- Keep every level listed in `pluginVerification.failureLevel`.
- Comment every deprecated IntelliJ Platform API call with its replacement and the release line that provides it.
- Raise `since-build` only in a minor or major plugin release.

## MUST NOT

- Do not set `until-build` or `strict-until-build`.
- Do not use IntelliJ Platform API marked `@ApiStatus.Internal` in code packaged in the plugin.
- Do not use IntelliJ Platform API marked `@ApiStatus.ScheduledForRemoval` or `@Deprecated(forRemoval = true)`.
- Do not use IntelliJ Platform API marked `@ApiStatus.Experimental` in code packaged in the plugin without a maintainer-approved issue.
- Do not call IntelliJ Platform API marked `@ApiStatus.OverrideOnly`.
- Do not extend or implement IntelliJ Platform API marked `@ApiStatus.NonExtendable`.
- Do not use a deprecated IntelliJ Platform API that has a replacement in the `since-build` release line.
- Do not use reflection to reach IntelliJ Platform API that differs between release lines.
- Do not ignore or suppress a Plugin Verifier finding to make `verifyPlugin` pass.

## CONDITIONAL

IF adding a call to an IntelliJ Platform API that the plugin does not use yet:

- Check its deprecation and `@ApiStatus` annotations.

IF a release line needs a deprecated API, a compatibility layer, or reflection to stay supported:

- Propose raising `since-build` before adding the workaround.

IF code that runs only inside an IDE started by a test task needs IntelliJ Platform API marked `@ApiStatus.Internal` or `@ApiStatus.Experimental`:

- Confirm that no public API does the same.
- List the class and its use in the README of the scenarios that run that code.
- Run that code only on the IDE release of the `intellijIdea(...)` target.

IF changing the `intellijIdea(...)` target or `pluginVerification`:

- Read `docs/compatibility-policy.md`.
- Run `./gradlew verifyPlugin`.

IF raising `since-build`:

- Raise the `intellijIdea(...)` target to the latest patch of the new release line.
- Remove the release lines up to the new `since-build` from the `platform-version` matrix in `.github/workflows/scheduled-checks.yml`.
- Set the Kotlin `apiVersion` to the standard library bundled with the new release line.
- Replace every deprecated call whose comment names the new release line or an older one.
- Update the supported IntelliJ IDEA version in `README.md` and `README.ko.md`.
- Record the change in `CHANGELOG.md`.

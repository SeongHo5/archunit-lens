# IntelliJ Platform compatibility policy

This policy defines which IntelliJ IDEA versions ArchUnit Lens supports, which IntelliJ Platform API it may use, and when support for a version ends.

## Terms

- **Release line**: one stable IntelliJ IDEA release with all of its patch updates, named by its branch number. IntelliJ IDEA 2025.3 and 2025.3.6 are both release line 253.
- **`since-build`**: the oldest release line that the published plugin installs on. The IntelliJ Platform Gradle Plugin derives it from the `intellijIdea(...)` target in `build.gradle.kts`, so it is never set by hand.

## Supported versions

| Range | Release lines | Commitment |
| --- | --- | --- |
| Guaranteed | The latest stable release line and the two before it | Compatibility problems are fixed. |
| Maintained | From `since-build` up to the guaranteed range | The plugin installs and passes Plugin Verifier. Support ends when a reason under [Ending support](#ending-support) applies. |
| EAP | Pre-release builds of the next release line | Verified ahead of the release, without a guarantee. |
| Unsupported | Older than `since-build` | No new plugin versions and no backports. |

The release lines are those of IntelliJ IDEA. Other IntelliJ-based IDEs that bundle the Java plugin can install ArchUnit Lens when their build is in range, but they are neither tested nor verified.

`until-build` stays unset, so a published plugin version also installs on later IDE releases. When a later release proves incompatible, a fix release follows, or the compatibility range of the affected plugin version is restricted on JetBrains Marketplace.

## Build targets

- Compile target: the latest patch of the `since-build` release line. A build that replaces it with the `platformVersion` property runs tests only and cannot be signed or published, because `signPlugin` and `publishPlugin` refuse it.
- Kotlin `apiVersion`: the Kotlin standard library bundled with the `since-build` release line, because the plugin ships without its own.
- JDK: 21 runs Gradle, compiles the plugin, and runs Plugin Verifier. The tests run on the JetBrains Runtime bundled with the IntelliJ IDEA release under test.

## IntelliJ Platform API usage

| API | Rule |
| --- | --- |
| Deprecated | Allowed only while the `since-build` release line has no replacement. A comment at the call names the replacement and the release line that provides it. The call is replaced in the plugin release that raises `since-build` to that line. |
| Scheduled for removal (`@ApiStatus.ScheduledForRemoval`, `@Deprecated(forRemoval = true)`) | Not allowed. When a deprecated API in use becomes scheduled for removal, the next minor or major plugin release raises `since-build` to drop it. |
| `@ApiStatus.Internal` | Not allowed. |
| `@ApiStatus.OverrideOnly`, `@ApiStatus.NonExtendable` | Not called, and not extended or implemented, respectively. |
| `@ApiStatus.Experimental` | Not allowed. An exception needs an issue that shows there is no stable alternative. |
| Reflection | Not allowed as a way to reach API that differs between release lines. Plugin Verifier cannot see such calls. |
| Compatibility layer | Raising `since-build` is considered first. A layer that is still needed records the release line that removes it. |

The table applies to the API that the packaged plugin calls. The IDE scenario classes of the `performanceSmoke` source set, which are never packaged, may use the internal or experimental classes that `src/test/ide-scenarios/README.md` lists, and run only on the IDE release of the `intellijIdea(...)` target.

## Verification

`./gradlew verifyPlugin` runs Plugin Verifier on the IDE builds that the `recommended()` set of the IntelliJ Platform Gradle Plugin selects: one recent build of every release line from `since-build`, pre-release builds included. The release workflow runs it before publishing, the Plugin Verification workflow runs it for every push to `main`, and the Scheduled Checks workflow runs it every week, so new IDE builds are verified without a change in the repository.

The build fails on compatibility problems, on usages of internal, override-only, non-extendable, scheduled-for-removal, or experimental API, and when Plugin Verifier says that the plugin probably cannot be enabled or disabled without an IDE restart. Deprecated API usages are reported without failing the build; each one must meet the deprecated API rule above.

Tests run on the compile target for every pull request and push to `main`, and on the latest patch of every other supported release line in the weekly Scheduled Checks workflow. Those releases are the `platform-version` list in `.github/workflows/scheduled-checks.yml`, one release per line: a release line is added when it ships, its version is raised when a patch of the line ships, and the lines up to a raised `since-build` are removed. Pre-release builds are covered by the static checks of Plugin Verifier only.

## Ending support

`since-build` is raised only in a minor or major plugin release, never in a patch release, and `CHANGELOG.md` records the change.

A release line leaves the guaranteed range when a new stable release line ships. It stays in the maintained range until the next minor or major plugin release after one of these reasons applies:

- The release line requires a deprecated API, a compatibility layer, or reflection.
- Plugin Verifier reports a compatibility problem for the release line.
- A feature or fix needs API that the release line does not have.

## Compatibility range on JetBrains Marketplace

The compatibility range of a plugin version comes from the `plugin.xml` in the uploaded archive: the `since-build` that the build writes, and no `until-build`. Publishing needs no manual step on Marketplace.

Raising `since-build` changes the range of new plugin versions only. An IDE asks Marketplace for the latest plugin version that is compatible with its build, so an older IDE keeps receiving the last plugin version that includes its release line. That version must stay published: it is neither hidden nor deleted.

The range of a published version is edited on Marketplace only to restrict a version that proved incompatible with a later IDE release. JetBrains can restrict a version as well, after its own verification.

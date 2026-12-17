---
name: release-plugin
description: Cut and publish an ArchUnit Lens version end-to-end. Use when the user asks to release, tag, publish, or ship a specific plugin version to JetBrains Marketplace.
---

# Release Plugin

Run the complete release flow: prepare a release PR, merge it, tag the merged commit, wait for the user to approve publishing, verify Marketplace publishing, and publish the attested GitHub Release. The version supplied by the user is authoritative.

## Guardrails

- Use a clean worktree based on current `main`. Keep unrelated changes out of the release slice.
- Use bare semver tags such as `0.1.4`; do not use `v0.1.4`.
- Never tag a release branch or an unmerged commit. Tag only the merged release-prep commit on `main`.
- Never move, delete, or reuse an existing remote tag. Marketplace versions are immutable; recover with a new patch version.
- Stop before tagging if any required verification or PR check fails. Do not bypass branch protection or required review.
- Start `Publish Plugin` manually only from the release tag, never from a branch.
- Leave the approval of the `marketplace` deployment to the user.
- Do not create or publish the GitHub Release for `VERSION` before the `release-assets` job attaches its assets. The job creates the release as a draft, and an immutable release cannot take assets after it is published.
- Publish the draft GitHub Release only after the user confirms.

## Phase 1: Prepare and merge the release PR

1. Read `.codex/rules/project-structure.md`, `.codex/rules/build-and-verification.md`, `.codex/rules/git-and-review-scope.md`, and `.codex/rules/commit-messages.md`.
2. Inspect `git status --short --branch`, `git fetch origin --tags`, and the current tags. Isolate unrelated work before continuing.
3. Classify the version only when the caller did not provide one: patch for bug fixes, minor for user-visible features or supported-rule expansion, and major for explicit breaking changes or support-policy resets.
4. Create `release/VERSION` from current `main`.
5. Update only the release files:
   - Set `version=VERSION` in `gradle.properties`.
   - Add dated, user-facing notes to `CHANGELOG.md`.
   - Update the visible version and support-scope headings in `README.md` and `README.ko.md`.
   - Update `docs/rule-support-matrix.md` only when supported rule behavior changed.
6. Run this release gate with JDK 21:

```bash
git diff --check
./gradlew ktlintCheck --no-daemon
./gradlew test --no-daemon
./gradlew check --no-daemon
./gradlew verifyChangelogLinks -PcheckChangelogVersionSection=true --no-daemon
./gradlew buildPlugin --no-daemon
./gradlew verifyPlugin --no-daemon
```

7. Commit only that slice as `build(plugin): prepare VERSION release`, push the branch, and create a non-draft PR to `main`. Include the exact verification commands and whether rule support changed.
8. Wait for required PR checks and merge only after they pass. If the repository requires review or blocks the merge, report that exact blocker.

## Release-notes template

Use this normal-release shape, based on the 0.1.3 entry's concise user-facing style:

```markdown
## [VERSION] - YYYY-MM-DD

Patch release focused on USER-VISIBLE OUTCOME.

### Fixed

- USER-VISIBLE CHANGE.
```

For an immutable Marketplace republish, use this variant instead:

```markdown
## [VERSION] - YYYY-MM-DD

Patch release that republishes the PREVIOUS_VERSION plugin updates under a new immutable Marketplace version.

### Fixed

- Kept the published plugin behavior aligned with PREVIOUS_VERSION after the release pipeline retry required a new Marketplace version.
```

Write every link in the notes as an absolute `https://` URL, because relative links break in the Marketplace change notes and the GitHub Release notes. Point a link to a repository file at the release tag, such as `https://github.com/SeongHo5/archunit-lens/blob/VERSION/docs/FILE.md`.

Exclude dependency, CI, and workflow maintenance unless it changes user-visible distribution behavior. Keep unsupported/custom/helper rules described as metadata-only unless implementation and tests prove live-warning support.

## Phase 2: Tag the merged release

1. Refresh `main` and identify its merged release-prep commit.
2. Confirm `origin/main` contains `version=VERSION`, the matching changelog heading, and matching README versions.
3. Confirm `git ls-remote --tags origin VERSION` returns no existing tag.
4. Confirm that the `marketplace` environment requires approval:

```bash
gh api 'repos/{owner}/{repo}/environments/marketplace' --jq '[.protection_rules[].type]'
```

The output must include `required_reviewers`. If it does not, or the call returns 404, the publish job starts without approval as soon as `verify-plugin` passes: GitHub creates a missing environment on first use without protection rules, and the job then reads the repository-level secrets. Tell the user, and push the tag only after the user confirms.

5. Create and push the bare tag on that exact `origin/main` commit:

```bash
git tag VERSION origin/main
git push origin VERSION
```

6. Re-read the tagged `gradle.properties` and confirm its version equals the tag before treating the release as published.

## Phase 3: Verify publication

1. Watch the tag-triggered `Publish Plugin` workflow.
2. Confirm its `verify-plugin` job passed the tag version check, `check`, `buildPlugin`, and `verifyPlugin`.
3. When the `publish-plugin` job waits for review on the `marketplace` environment, send the user the run URL and ask them to approve it with **Review deployments** and **Approve and deploy**. Rejecting it fails the run without publishing.
4. After the approval, watch the run to completion.
5. Confirm its `publish-plugin` job log shows `> Task :signPlugin` without `UP-TO-DATE` or `FROM-CACHE`.
6. Confirm the same log shows `Publishing signed archive: archunit-lens-VERSION-signed.zip` before `> Task :publishPlugin` completes.
7. Confirm the `publish-plugin` steps `Record signed archive digest` and `Upload signed archive` succeeded, and note the logged `Signed archive SHA-256`.
8. Confirm the `release-assets` job passed and the draft release has both assets:

```bash
gh release view VERSION --json isDraft,assets --jq '{isDraft, assets: [.assets[].name]}'
```

The output must show `"isDraft": true` and the assets `archunit-lens-VERSION-signed.zip` and `archunit-lens-VERSION-signed.zip.sha256`.

9. Download the assets into a new empty temporary directory and verify the checksum and the provenance attestation:

```bash
tmp="$(mktemp -d)"
gh release download VERSION --pattern 'archunit-lens-VERSION-signed.zip*' --dir "$tmp"
(cd "$tmp" && sha256sum -c archunit-lens-VERSION-signed.zip.sha256)
gh attestation verify "$tmp/archunit-lens-VERSION-signed.zip" -R SeongHo5/archunit-lens
```

The checksum must match the logged `Signed archive SHA-256`.

10. Show the user the draft release notes. They come from the `CHANGELOG.md` section, or are a placeholder when the `Extract release notes` step failed. After the user confirms or edits them, publish the draft:

```bash
gh release edit VERSION --draft=false
```

11. Confirm `gh release view VERSION --json isDraft,isImmutable` shows the release as published and immutable.
12. Confirm the matching tag-triggered plugin-verification workflow completed and its artifacts are available.
13. Confirm the Marketplace shows `VERSION` when the listing is accessible.
14. Report the PR URL, merge commit, tag, workflow URLs, approval, Marketplace result, release URL, attestation result, and any validation gap.

If publishing fails after the tag exists, do not retag:

- Before any re-run of `publish-plugin`, check whether Marketplace already has `VERSION`. Check the `publish-plugin` log for a completed `> Task :publishPlugin`, and list the published versions; an update still under Marketplace review may be missing from the list:

```bash
curl -fsS 'https://plugins.jetbrains.com/api/plugins/32603/updates?size=5' | jq -r '.[].version'
```

- If Marketplace already has `VERSION`, do not re-run `publish-plugin`. Report the gap in the release assets and ask the user how to proceed.
- If the tagged commit needs no change (for example a transient error, a missing secret, or a rejected approval), re-run the failed jobs with `gh run rerun RUN_ID --failed` and ask the user to approve again. Start a manual run with `gh workflow run publish-plugin.yml --ref VERSION` only when the tag push started no run or its run can no longer be re-run. Never start it from a branch: a branch run fails the version check and does not publish.
- Otherwise, capture the failed workflow evidence, fix the cause on `main`, and start a new patch release.

If only `release-assets` failed, Marketplace already has `VERSION`:

- Re-run it with `gh run rerun RUN_ID --failed`. This does not run `publish-plugin` again and needs no approval. It reuses the existing draft and replaces its assets.
- If `Upload signed archive` failed, the exact signed archive is lost and no draft exists. Do not re-run `publish-plugin`. Report the gap and ask the user whether to create and publish the release without assets.
- If only `Record signed archive digest` failed, the `signed-plugin` artifact still exists, but `release-assets` fails its digest check and cannot attest it, and a re-run fails the same way. Do not re-run `publish-plugin`. Report the gap and offer the manual option: download the artifact with `gh run download RUN_ID -n signed-plugin`, create the draft release, and attach the ZIP and its `sha256sum` output by hand. Tell the user that this release has no provenance attestation.
- If the release was already published, it cannot take assets. Report the gap.

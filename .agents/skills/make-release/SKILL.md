---
name: make-release
description: Use when the user asks to release, publish, or bump a patch, minor, or major version.
---

# Make a Release

Create a non-interactive Git tag release from a clean, fully synced `main`.

## Resolve The Bump

Study the changes and choose between `patch` and `minor`. Use patch for bug fixes only, and minor if there are any new features or breaking changes. Never do a major release unless explicitly asked for.

## Preconditions

1. Do not switch branches, commit, stash, pull, or push to make the tree releasable. The release script pushes `main` first and aborts if that push fails.
2. If the working tree has changes other than `CHANGELOG.md`, or `git push origin main` would fail, stop and report what the user must do first.

## Write The Changelog

Every release needs notes in `CHANGELOG.md`; the script refuses to release without them, and the GitHub release only links to the version's section there.

1. Find the latest tag with `git describe --tags --abbrev=0 --match 'v*'` and read every change since it with `git log --no-merges --format='%h %s%n%b' <latest-tag>..HEAD`. If there is no tag yet, read the whole history. Open a commit with `git show` when its message does not make the user-facing effect clear.
2. Write the notes under a `## Unreleased` heading directly below the `# Changelog` title, above the newest release. If the section already exists, merge the new changes into it instead of replacing what is there.
3. Keep only what users notice in the app: features, fixes, settings, rule and template behavior, and upgrade steps. Leave out tests, CI, refactors, docs-only and agent-instruction changes.
4. Group bullets under `### Breaking changes`, `### Features` and `### Fixes`, in that order, and omit empty groups. Only changes that need manual work after updating the app count as breaking, such as rules, settings or recorded notifications that are lost and must be recreated, or an APK signing key change that forces an uninstall. Merge commits that make up one change into one bullet. Write each bullet from the user's point of view and say what they must do for every breaking change.
5. Do not write the version or date yourself, and do not commit `CHANGELOG.md`. The script renames `## Unreleased` to `## v<version>` with the date and commits it together with the version bump.

## Release

Run from the repository root with a timeout of at least 180 seconds:

```bash
python3 scripts/release.py <patch|minor|major>
```

Do not pass a raw version number. Do not add confirmation flags. Do not delete or recreate existing tags.

The script bumps `versionName` and increments `versionCode` in `app/build.gradle.kts`. The first release, when no `v*` tag exists yet, publishes the current `versionName` as is and ignores the bump.

## Afterward

Report the printed tag (for example `v1.0.1`) and the changelog section you wrote. The `Build and maybe release` GitHub Actions workflow builds the signed APK from that tag and creates the GitHub release with `notification2ynab-<version>-release.apk` attached and a link to the tag's `CHANGELOG.md` heading. Do not create a GitHub release by hand.

If the script fails before it commits, the `## Unreleased` section stays in place; fix the cause and run it again.

Do not run `./gradlew testDebugUnitTest` solely because a release was requested.

#!/usr/bin/env python3
"""Bump the app version, date the changelog notes, commit, tag and push.

The "Build and maybe release" workflow then builds the signed APK and publishes the
GitHub release for the tag.

Usage: python3 scripts/release.py <patch|minor|major>
"""

from __future__ import annotations

import datetime
import re
import subprocess
import sys
from pathlib import Path
from typing import NoReturn

CHANGELOG_PATH = Path("CHANGELOG.md")
GRADLE_PATH = Path("app/build.gradle.kts")
UNRELEASED_HEADING = "## Unreleased"
VERSION_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
VERSION_NAME_RE = re.compile(r'^(\s*versionName = )"([^"]+)"$', re.MULTILINE)
VERSION_CODE_RE = re.compile(r"^(\s*versionCode = )(\d+)$", re.MULTILINE)


def fail(message: str) -> NoReturn:
    """Print the error and exit; release steps never continue after a failed check."""
    print(f"Error: {message}", file=sys.stderr)
    sys.exit(1)


def git(*args: str, strip: bool = True) -> str:
    """Run git and return stdout, trimmed unless strip is False, raising on a non-zero exit."""
    out = subprocess.run(["git", *args], check=True, text=True, stdout=subprocess.PIPE).stdout
    return out.strip() if strip else out


def try_git(*args: str) -> str | None:
    """Like git() but return None instead of raising on failure."""
    try:
        return git(*args)
    except subprocess.CalledProcessError:
        return None


def require_clean_working_tree() -> None:
    """Fail early so a dirty tree cannot leak into the version bump commit.

    The changelog is the one exception: the agent drafts the release notes in it right
    before releasing, and they belong in the bump commit so the tag carries them.
    """
    dirty = [
        line[3:]
        # Unstripped: porcelain lines start with a status column that may be a space.
        for line in git("status", "--porcelain", strip=False).splitlines()
        if line.strip() and line[3:] != str(CHANGELOG_PATH)
    ]
    if dirty:
        fail(f"There are uncommitted changes or untracked files besides {CHANGELOG_PATH}: {', '.join(dirty)}")


def require_main_branch() -> None:
    """Releases must come from main so tags always point at the integration branch."""
    branch = git("rev-parse", "--abbrev-ref", "HEAD")
    if branch != "main":
        fail(f"You must be on the 'main' branch to release. Current branch: '{branch}'.")


def require_synced_with_origin_main() -> None:
    """A rejected push is the remote saying this tip cannot become the release."""
    if try_git("push", "origin", "main") is None:
        fail("Local main is not in sync with origin/main. Pull until `git push origin main` succeeds.")
    # Treat origin as authoritative so stale local tags cannot affect the next version.
    git("fetch", "origin", "--tags", "--force", "--prune", "--prune-tags")


def parse_version(version: str) -> tuple[int, int, int]:
    """Parse a plain x.y.z version; this script never produces prerelease versions."""
    match = VERSION_RE.match(version)
    if match is None:
        fail(f"Invalid version {version}; expected x.y.z.")
    return int(match[1]), int(match[2]), int(match[3])


def increment_version(version: str, bump: str) -> str:
    major, minor, patch = parse_version(version)
    if bump == "major":
        return f"{major + 1}.0.0"
    if bump == "minor":
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


class Changelog:
    """CHANGELOG.md, whose "## Unreleased" section becomes the new version's section.

    Every GitHub release links to its heading, so the heading must be exactly the tag:
    GitHub then derives a predictable anchor from it (v2.0.0 -> #v200).
    """

    def __init__(self) -> None:
        try:
            self.content = CHANGELOG_PATH.read_text(encoding="utf-8")
        except FileNotFoundError:
            fail(f"{CHANGELOG_PATH} is missing.")

    def require_unreleased_notes(self) -> None:
        """Refuse a release unless the agent has written a non-empty Unreleased section."""
        lines = self.content.split("\n")
        if UNRELEASED_HEADING not in lines:
            fail(f'{CHANGELOG_PATH} has no "{UNRELEASED_HEADING}" section. Write the release notes there first.')
        start = lines.index(UNRELEASED_HEADING) + 1
        end = next((i for i in range(start, len(lines)) if lines[i].startswith("## ")), len(lines))
        if not "\n".join(lines[start:end]).strip():
            fail(f'The "{UNRELEASED_HEADING}" section in {CHANGELOG_PATH} is empty.')

    def require_no_section_for(self, tag: str) -> None:
        """A second section for the same tag would make its GitHub anchor ambiguous."""
        if f"## {tag}" in self.content.split("\n"):
            fail(f'{CHANGELOG_PATH} already has a "## {tag}" section.')

    def release(self, tag: str) -> None:
        """Rename the Unreleased section to the tag, date it, and save the file."""
        date = datetime.date.today().isoformat()
        self.content = re.sub(r"^## Unreleased$", f"## {tag}\n\n_{date}_", self.content, count=1, flags=re.MULTILINE)
        CHANGELOG_PATH.write_text(self.content, encoding="utf-8")


class GradleVersion:
    """The app version in app/build.gradle.kts.

    versionName is shown to users and put in the APK file name. versionCode must strictly
    increase for Android to accept the APK as an update, so every release bumps it by one.
    """

    def __init__(self) -> None:
        self.content = GRADLE_PATH.read_text(encoding="utf-8")
        name = VERSION_NAME_RE.search(self.content)
        code = VERSION_CODE_RE.search(self.content)
        if name is None or code is None:
            fail(f"Could not find versionName and versionCode in {GRADLE_PATH}.")
        self.version_name = name[2]
        self.version_code = int(code[2])

    def write(self, version_name: str) -> None:
        """Write the new versionName and the next versionCode."""
        updated = VERSION_NAME_RE.sub(lambda m: f'{m[1]}"{version_name}"', self.content, count=1)
        updated = VERSION_CODE_RE.sub(lambda m: f"{m[1]}{self.version_code + 1}", updated, count=1)
        GRADLE_PATH.write_text(updated, encoding="utf-8")


def resolve_next_version(gradle: GradleVersion, bump: str) -> str:
    """Increment the latest published tag so the next version cannot collide with a release.

    The very first release has no tag to bump, so it publishes the versionName already in
    build.gradle.kts as is.
    """
    versions = [tag.removeprefix("v") for tag in git("tag", "-l", "v*").splitlines()]
    versions = sorted((v for v in versions if VERSION_RE.match(v)), key=parse_version)
    if not versions:
        print(f"No release tags yet; releasing the current versionName {gradle.version_name}.")
        parse_version(gradle.version_name)
        return gradle.version_name
    print(f"Latest release tag: v{versions[-1]}")
    return increment_version(versions[-1], bump)


def require_unused_tag(tag: str) -> None:
    """Refuse to rewrite a published tag; non-interactive releases must never be destructive."""
    local = git("tag", "-l", tag)
    remote = try_git("ls-remote", "--tags", "origin", tag) or ""
    if local == tag or f"refs/tags/{tag}" in remote:
        fail(f"Tag {tag} already exists. Choose a newer bump or delete it manually.")


def main() -> None:
    # Skills cannot answer prompts, so the bump type is a required CLI argument.
    if len(sys.argv) != 2 or sys.argv[1] not in ("patch", "minor", "major"):
        fail("Usage: python3 scripts/release.py <patch|minor|major>")
    bump = sys.argv[1]

    require_clean_working_tree()
    require_main_branch()

    changelog = Changelog()
    changelog.require_unreleased_notes()

    require_synced_with_origin_main()

    gradle = GradleVersion()
    new_version = resolve_next_version(gradle, bump)
    new_tag = f"v{new_version}"
    print(f"Releasing {new_tag} ({bump})")

    require_unused_tag(new_tag)
    changelog.require_no_section_for(new_tag)

    gradle.write(new_version)
    changelog.release(new_tag)

    git("add", str(GRADLE_PATH), str(CHANGELOG_PATH))
    if git("diff", "--cached", "--name-only"):
        git("commit", "-m", f"Bump version to {new_version}")
    else:
        print("No version changes to commit, skipping commit.")

    git("tag", "-a", new_tag, "-m", f"Release {new_tag}")
    git("push", "origin", "HEAD")
    git("push", "origin", new_tag)
    print(f"Released {new_tag}")


if __name__ == "__main__":
    main()

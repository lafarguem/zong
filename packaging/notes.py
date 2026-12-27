"""Writes a release's page: what to download, how to open it the first time, and what's new (from CHANGELOG.md).

    python3 packaging/notes.py 0.31.0 Zong_0.31.0_aarch64.dmg Zong_0.31.0.apk
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).parent.parent
REPO = "https://github.com/lafarguem/zong"
APPS = {  # by what their files end in: for what, and what that needs
    ".dmg": ("Mac", "Apple Silicon, macOS 14 or newer"),
    ".apk": ("Android", "Android 15 or newer, 64-bit ARM"),
}
OPENING = {
    ".dmg": "**On a Mac,** drag Zong into Applications. macOS refuses to open it the first time, as it isn't signed with a paid Apple account: allow it in "
            "System Settings → Privacy & Security → **Open Anyway**. It then downloads what it needs, about 3 GB, once.",
    ".apk": "**On Android,** open the file on your phone, and allow your browser to install apps when it asks. In some countries, Android also has you "
            "wait a day before the first app that isn't from a store. Zong then downloads "
            "what it listens with, about 1.1 GB, once.",
}


def new(version: str, changelog: str) -> str:
    """What CHANGELOG.md says of a version."""
    found = re.search(rf"^## {re.escape(version)}\n(.*?)(?=^## |\Z)", changelog, re.MULTILINE | re.DOTALL)
    if not found or not found[1].strip():
        raise SystemExit(f"CHANGELOG.md doesn't say what's new in {version}: add a “## {version}” part.")
    return found[1].strip()


def page(version: str, files: dict[str, int], changelog: str) -> str:
    """Its page, in Markdown, with these files, of so many bytes."""
    kinds = {kind: name for kind in APPS for name in files if name.endswith(kind)}
    rows = [f"| **{APPS[kind][0]}** | [{name}]({REPO}/releases/download/v{version}/{name}) ({files[name] / 1e6:.0f} MB) | {APPS[kind][1]} |" for kind, name in kinds.items()]
    return "\n".join([
        "Record yourself singing: Zong finds the song, files the take, and rates it.", "",
        "## Download", "",
        "| For | Get | Needs |", "|---|---|---|", *rows,
        "| **The terminal** | `brew install lafarguem/tap/zong` | Apple Silicon |", "",
        "<details><summary><b>Opening it the first time</b></summary>", "", *(line for kind in kinds for line in (OPENING[kind], "")), "</details>", "",
        "## What's new", "", new(version, changelog), ""])


if __name__ == "__main__":
    version, *paths = sys.argv[1:]
    print(page(version, {Path(path).name: Path(path).stat().st_size for path in paths}, (ROOT / "CHANGELOG.md").read_text()))

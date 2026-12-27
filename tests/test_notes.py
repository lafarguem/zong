import importlib.util
from pathlib import Path

import pytest

spec = importlib.util.spec_from_file_location("notes", Path(__file__).parent.parent / "packaging/notes.py")
assert spec and spec.loader
notes = importlib.util.module_from_spec(spec)
spec.loader.exec_module(notes)

CHANGELOG = "# What's new\n\n## 0.31.0\n\n- **One.** It's new.\n\n## 0.30.3\n\n- Older.\n\n## 0.30.2\n"


def test_a_releases_page_has_what_to_download_and_whats_new_in_that_version():
    page = notes.page("0.31.0", {"Zong_0.31.0_aarch64.dmg": 18_900_000, "Zong_0.31.0.apk": 66_000_000}, CHANGELOG)
    assert "[Zong_0.31.0.apk](https://github.com/lafarguem/zong/releases/download/v0.31.0/Zong_0.31.0.apk) (66 MB)" in page
    assert "It's new." in page and "Older." not in page
    assert "On Android" in page and "On Android" not in notes.page("0.30.3", {"Zong_0.30.3_aarch64.dmg": 1}, CHANGELOG)


@pytest.mark.parametrize("version", ["0.32.0", "0.30.2"])
def test_a_version_that_says_nothing_new_isnt_released(version):
    with pytest.raises(SystemExit, match="what's new"):
        notes.page(version, {}, CHANGELOG)

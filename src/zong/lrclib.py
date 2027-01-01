"""Songs' lyrics as they're written, from LRCLIB (lrclib.net), which anyone can ask, and add to: its answers are read by the core
(core/src/sheets.rs), as the phone app reads them. It looks songs up by their name, not by their words: that's Genius's part
(genius.py).
"""

import http.client
import urllib.error
import urllib.parse
import urllib.request

from zong import zong_core

API = "https://lrclib.net/api/search"
SUGGESTED = 6  # songs, for a name being typed


class LrclibError(Exception):
    pass


def _ask(**asked: str) -> str:
    request = urllib.request.Request(f"{API}?{urllib.parse.urlencode(asked)}", headers={"User-Agent": "zong"})
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            return response.read(8 << 20).decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        raise LrclibError(f"LRCLIB didn't answer (HTTP {e.code})") from None
    except (OSError, http.client.HTTPException) as e:
        raise LrclibError(f"Couldn't reach LRCLIB ({getattr(e, 'reason', e)})") from None


def _read(answer: str) -> list[zong_core.Sheet]:
    if (found := zong_core.sheets(answer)) is None:  # a login page's, say
        raise LrclibError("LRCLIB's answer couldn't be read")
    return found


def of(title: str, artist: str | None) -> list[zong_core.Sheet]:
    """The lyrics of the song called that, by that artist if they're known."""
    return _read(_ask(track_name=title, **({"artist_name": artist} if artist else {})))


def search(typed: str) -> list[zong_core.Sheet]:
    """The lyrics of the songs whose title, artist or album has what's typed."""
    return _read(_ask(q=typed))


def near(title: str, artist: str) -> list[zong_core.Sheet]:
    """For when it has none of that title by that artist: theirs whose title or album is about that, then others' of that title."""
    return [*search(f"{artist} {title}"), *of(title, None)]


def named(typed: str) -> list[zong_core.Named]:
    """The songs it may be the start of the name of."""
    answers = [_ask(q=typed)]
    found = zong_core.songs_named(answers, typed, SUGGESTED)
    if len(found) < SUGGESTED and (shorter := zong_core.all_but_last(typed)):
        found = zong_core.songs_named([*answers, _ask(q=shorter)], typed, SUGGESTED)
    return found


def link(sheet: zong_core.Sheet) -> str:
    return f"https://lrclib.net/api/get/{sheet.id}"

"""Recognizing a song you haven't recorded before by searching Genius for its lyrics, through its API.

That finds songs but doesn't give their lyrics, and Genius doesn't want them read from its pages: they're LRCLIB's (lrclib.py).
"""

import http.client
import json
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, replace

from zong import zong_core

API = "https://api.genius.com/search"
SONGS = "https://api.genius.com/songs"


# What a network that comes and goes makes of an answer: none, half of it (http.client's), or a login page's (ValueError).
_CUT_OFF = (OSError, http.client.HTTPException, ValueError, KeyError)


class GeniusError(Exception):
    pass


class InvalidToken(GeniusError):
    pass


@dataclass
class Candidate:
    title: str
    artist: str
    genius_id: int
    sure: bool = False  # it came first for at least two searches, and more often than any other song


def search(query: str, token: str) -> list[dict]:
    """Songs Genius returns for a query, best match first."""
    body = _get(f"{API}?{urllib.parse.urlencode({'q': query})}", token)
    return [hit["result"] for hit in body["hits"] if hit["type"] == "song"]


def song(genius_id: int, token: str) -> dict:
    """A song's page on Genius, with how it's linked to other songs (the one it's a cover of, say)."""
    return _get(f"{SONGS}/{genius_id}", token)["song"]


def _get(url: str, token: str) -> dict:
    request = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}", "User-Agent": "zong"})
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return json.load(response)["response"]
    except urllib.error.HTTPError as e:
        if e.code == 401:
            raise InvalidToken("Genius rejected the access token; run `zong init` to change it") from None
        raise GeniusError(f"Genius search failed (HTTP {e.code})") from None
    except _CUT_OFF as e:
        raise GeniusError(f"Couldn't reach Genius ({getattr(e, 'reason', e)})") from None


def snippets(lines: list[str]) -> list[str]:
    """Distinct chunks of 6-10 words, spread across the take, to search for: 5 at most."""
    return zong_core.searches(lines)


def identify(lines: list[str], token: str) -> list[Candidate]:
    """The likeliest song the transcribed lines are from, by its original artist (see original()): none if Genius finds
    nothing. Covers of a song share its title, so they count together; translations and playlists don't (core/src/genius.rs)."""
    found = [[zong_core.Hit(title=result["title"], artist=result["primary_artist"]["name"], id=result["id"])
              for result in search(query, token)] for query in snippets(lines)]
    if (guess := zong_core.guess(found)) is None:
        return []
    candidate = Candidate(guess.title, guess.artist, guess.id, guess.sure)
    try:
        return [original(candidate, token)]
    except GeniusError:
        return [candidate]  # it's still the song you sang, if maybe as someone's cover of it


def original(candidate: Candidate, token: str) -> Candidate:
    """The song `candidate` is a cover or a live version of, when Genius links it to one. Only one of the same
    title, though: a cover in another language is sung to other words, so to Zong it's a song of its own."""
    first = zong_core.original(json.dumps(song(candidate.genius_id, token)), candidate.title)
    return replace(candidate, artist=first.artist, genius_id=first.id) if first else candidate


def is_confident(candidates: list[Candidate]) -> bool:
    return bool(candidates) and candidates[0].sure

import subprocess

import pytest
from mutagen import File

from zong import audio, library


def test_a_phone_gets_apple_lossless_as_an_mp3(tmp_path):
    wav, take = tmp_path / "take.wav", tmp_path / "take.m4a"
    subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "sine=duration=2", str(wav)], check=True)
    audio.export(wav, take, 0, 2)
    kind, sound = audio.for_phones(take)
    assert kind == "audio/mpeg"
    sent = tmp_path / "sent.mp3"
    sent.write_bytes(sound)
    assert abs(len(audio.load(sent)) / audio.SAMPLE_RATE - 2) < 0.1
    assert audio.for_phones(sent) == ("audio/mpeg", sound)  # as it is


@pytest.mark.parametrize("suffix", [".mp3", ".m4a"])
def test_a_take_to_share_says_nothing_but_its_title(tmp_path, suffix):
    wav, take = tmp_path / "take.wav", tmp_path / f"take{suffix}"
    subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", "sine=duration=2", str(wav)], check=True)
    audio.export(wav, take, 0, 2)
    tags = library._tags(take)
    tags["zong_transcript"] = "what was heard"
    tags.save()
    before = take.read_bytes()
    shared = audio.to_share(take, tmp_path / "St. Harbor (take 1)", "St. Harbor (take 1)")
    assert shared.name == "St. Harbor (take 1).mp3"
    assert b"what was heard" in before and b"what was heard" not in shared.read_bytes()
    assert File(shared).tags["TIT2"].text == ["St. Harbor (take 1)"]
    assert abs(len(audio.load(shared)) / audio.SAMPLE_RATE - 2) < 0.1
    assert take.read_bytes() == before

import sys
from types import SimpleNamespace

import numpy as np

from zong import transcribe

SILENCE = np.zeros(16_000, np.float32)


def test_lines_come_with_when_each_word_is_sung(monkeypatch):
    def heard(*words):  # Whisper's words: each with its leading space, and when it's sung
        return {"text": "".join(words), "words": [{"word": w, "start": i, "end": i + 0.5} for i, w in enumerate(words)]}

    segments = [heard(" [Music]"), heard(" Thank", " you."), heard(" Sous-titrage", " ST'", " 501"),
                heard(" Don't", " let", " (guitar", " strumming)", " the", " light", " go", " ♪")]
    monkeypatch.setitem(sys.modules, "mlx_whisper", SimpleNamespace(transcribe=lambda *a, **kw: {"segments": segments}))

    [line] = transcribe.transcribe(SILENCE)

    assert line.text == "Don't let the light go"
    assert [(w.text, w.start) for w in line.words] == [("dont", 0), ("let", 1), ("the", 4), ("light", 5), ("go", 6)]


def test_the_same_take_is_always_heard_the_same_way(monkeypatch):
    import mlx.core as mx

    def whisper(*args, **kwargs):  # decodes a line again at random, as Whisper does when it goes badly
        guess = int(mx.random.randint(0, 1_000_000, [1]).item())
        return {"segments": [{"text": f" line {guess}", "words": [{"word": f" line{guess}", "start": 0, "end": 1}]}]}

    monkeypatch.setitem(sys.modules, "mlx_whisper", SimpleNamespace(transcribe=whisper))
    mx.random.seed(123)
    first = transcribe.transcribe(SILENCE)
    mx.random.randint(0, 10, [5])  # whatever else ran in between
    assert transcribe.transcribe(SILENCE) == first


def test_it_tells_how_far_it_is(monkeypatch):
    import mlx_whisper  # noqa: F401 (the bar it moves on is replaced)

    module, told = sys.modules["mlx_whisper.transcribe"], []

    def whisper(*args, **kwargs):
        with module.tqdm.tqdm(total=200, unit="frames", disable=True) as bar:
            bar.update(50)
            bar.update(150)
        return {"segments": []}

    monkeypatch.setattr(sys.modules["mlx_whisper"], "transcribe", whisper)
    before = module.tqdm
    transcribe.transcribe(SILENCE, progress=told.append)
    assert told == [0.25, 1] and module.tqdm is before


def test_a_verse_whisper_missed_is_listened_to_again(monkeypatch):
    def heard(text, *starts):
        return {"text": text, "words": [{"word": f" {word}", "start": at, "end": at + 0.4} for word, at in zip(text.split(), starts, strict=True)]}

    asked = []

    def whisper(samples, **kwargs):
        asked.append(len(samples) / 16_000)
        if len(asked) == 1:  # a word of the verse, then the chorus
            return {"segments": [heard("captain", 9), heard("la " * 20, *range(20, 40))]}
        return {"segments": [heard("in nineteen forty two when I was in the army then", *range(1, 12))]}

    monkeypatch.setitem(sys.modules, "mlx_whisper", SimpleNamespace(transcribe=whisper))
    voice = 0.1 * np.sin(np.arange(40 * 16_000) * 0.1).astype(np.float32)
    voice[:16_000 * 2] = 0

    lines = transcribe.transcribe(voice)

    assert len(asked) == 2 and 17 < asked[1] < 19  # only from where the voice starts to the chorus
    assert [line.text.split()[0] for line in lines] == ["in", "la"]
    assert 2.5 < lines[0].words[0].start < 2.7  # timed in the whole recording

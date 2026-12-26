//! What Whisper missed of the words sung. It listens to 30 seconds at a time, and may give up on them for one bad start: of a
//! song's first verse, 45 s long, it heard "Le Capitaine" and a subtitler's credit; listened to again from where the verse starts,
//! 88 words. So where a voice is heard and hardly any words, it listens again to that alone. On the 8 other originals this was tried
//! on, that was only moans and synths, which it made up a few words for, if any: too few to be kept.

use crate::{
    lyrics::{Said, SaidWord},
    mel::RATE,
    sound::floats,
};

const FRAMES: usize = 10; // the voice's loudness is looked at so many times a second
const UNDER: f64 = 22.0; // it sings within so many dB of its loud parts…
const QUIETEST: f64 = -55.0; // …and over this
const AROUND: f64 = 0.5; // seconds before and after a word that are its own…
const LONGEST: f64 = 2.0; // …and how long it's sung at most: one said to last longer hides what was missed after it
const GAP: usize = 4 * FRAMES; // a stretch without words is this long, and so near the next one that they're one
const LEAST: usize = 8 * FRAMES; // sung in it without words, for it to be listened to again
const EDGE: f64 = 0.4; // seconds more at either end: less than AROUND, so that no word around is cut
const FEWEST: usize = 8; // words then heard in it, for them to be believed…
const A_SECOND: f64 = 0.5; // …and so many a second: 1.9 in that verse, 0.5 at most in what isn't words

/// A part of the recording to listen to again, in seconds.
#[derive(Clone, Copy, Debug, PartialEq, uniffi::Record)]
pub struct Missed {
    pub start: f64,
    pub end: f64,
}

/// Where the voice sings (16,000 samples a second, 32-bit floats, as bytes) and hardly any words were heard.
#[uniffi::export]
pub fn missed(voice: &[u8], said: Vec<Said>) -> Vec<Missed> {
    let voice = floats(voice);
    let sings = sings(&voice);
    let mut worded = vec![false; sings.len()];
    for word in said.iter().flat_map(|line| &line.words) {
        let at = |seconds: f64| ((seconds.max(0.0) * FRAMES as f64) as usize).min(worded.len());
        let (from, to) = (at(word.start - AROUND), at(word.end.min(word.start + LONGEST) + AROUND));
        worded[from..to.max(from)].fill(true);
    }
    let mut found: Vec<(usize, usize)> = Vec::new();
    let mut from = 0;
    for stretch in worded.chunk_by(|one, next| one == next) {
        let here = from..from + stretch.len();
        from = here.end;
        let sung: Vec<usize> = here.filter(|&i| !worded[i] && sings[i]).collect();
        let (Some(&first), Some(&last)) = (sung.first(), sung.last()) else { continue };
        if sung.len() < GAP {
            continue;
        }
        match found.last_mut() {
            Some((_, end)) if first - *end <= GAP => *end = last + 1,
            _ => found.push((first, last + 1)),
        }
    }
    let seconds = voice.len() as f64 / RATE as f64;
    let at = |frame: usize| frame as f64 / FRAMES as f64;
    found
        .into_iter()
        .filter(|&(from, to)| (from..to).filter(|&i| sings[i] && !worded[i]).count() >= LEAST)
        .map(|(from, to)| Missed { start: (at(from) - EDGE).max(0.0), end: (at(to) + EDGE).min(seconds) })
        .collect()
}

/// Whether it does, frame by frame.
fn sings(voice: &[f32]) -> Vec<bool> {
    let loud: Vec<f64> = voice
        .chunks_exact(RATE / FRAMES)
        .map(|frame| 10.0 * (frame.iter().map(|&x| f64::from(x).powi(2)).sum::<f64>() / frame.len() as f64 + 1e-12).log10())
        .collect();
    let mut sorted = loud.clone();
    sorted.sort_by(f64::total_cmp);
    let least = sorted.get(sorted.len() * 95 / 100).map_or(0.0, |loudest| (loudest - UNDER).max(QUIETEST));
    loud.into_iter().map(|loud| loud > least).collect()
}

/// The lines `said`, with those heard `again` in a part missed (timed from its start) instead of the few it had, if they're
/// likely what's sung.
#[uniffi::export]
pub fn heard_again(said: Vec<Said>, again: Vec<Said>, part: Missed) -> Vec<Said> {
    let span = |line: &Said| Some((line.words.first()?.start, line.words.last()?.end));
    let (few, mut kept): (Vec<Said>, Vec<Said>) =
        said.iter().cloned().partition(|line| span(line).is_some_and(|(start, end)| part.start <= start && end <= part.end));
    let later = |word: SaidWord| SaidWord { start: word.start + part.start, end: word.end + part.start, ..word };
    let new: Vec<Said> = again
        .into_iter()
        .map(|line| Said { words: line.words.into_iter().map(later).collect(), ..line })
        .filter(|line| span(line).is_some_and(|(start, end)| kept.iter().filter_map(span).all(|(from, to)| end <= from || to <= start)))
        .collect();
    let count = |lines: &[Said]| lines.iter().map(|line| line.words.len()).sum::<usize>();
    let words = count(&new);
    if words < FEWEST || (words as f64) < A_SECOND * (part.end - part.start) || words <= count(&few) {
        return said;
    }
    let next = kept.iter().position(|line| span(line).is_some_and(|(start, _)| start >= part.start)).unwrap_or(kept.len());
    kept.splice(next..next, new);
    kept
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::sound::bytes;

    /// A voice that sings from one time to another, 40 s long.
    fn voice(sung: &[(f64, f64)]) -> Vec<u8> {
        let sings = |i: usize| sung.iter().any(|(from, to)| (*from..*to).contains(&(i as f64 / RATE as f64)));
        bytes(&(0..40 * RATE).map(|i| if sings(i) { 0.1 * (i as f32 * 0.1).sin() } else { 0.0 }).collect::<Vec<_>>())
    }

    /// A line of so many words, two a second.
    fn line(text: &str, start: f64, words: usize) -> Said {
        let word = |i: usize| SaidWord { text: text.into(), start: start + i as f64 / 2.0, end: start + i as f64 / 2.0 + 0.4 };
        Said { text: text.into(), words: (0..words).map(word).collect() }
    }

    fn texts(lines: &[Said]) -> Vec<&str> {
        lines.iter().map(|line| line.text.as_str()).collect()
    }

    #[test]
    fn a_verse_with_hardly_any_words_was_missed() {
        let found = missed(&voice(&[(5.0, 38.0)]), vec![line("few", 12.0, 2), line("next", 25.0, 26)]);
        let [part] = found[..] else { panic!("{found:?}") };
        assert!((part.start - 4.6).abs() < 0.11 && (part.end - 24.9).abs() < 0.11, "{part:?}");
    }

    #[test]
    fn nothing_was_where_words_were_heard_or_nobody_sings() {
        assert_eq!(missed(&voice(&[(5.0, 18.0), (30.0, 35.0)]), vec![line("verse", 5.0, 26)]), []); // 5 s of an "ooh"
        assert_eq!(missed(&voice(&[]), Vec::new()), []);
        assert_eq!(missed(&[], Vec::new()), []);
    }

    #[test]
    fn a_word_said_to_last_hides_nothing() {
        let mut long = line("long", 5.0, 1);
        long.words[0].end = 25.0;
        assert_eq!(missed(&voice(&[(5.0, 25.0)]), vec![long]).len(), 1);
    }

    #[test]
    fn whats_heard_again_takes_the_place_of_the_few_words_there() {
        let said = vec![line("before", 1.0, 4), line("few", 12.0, 2), line("after", 25.0, 8)];
        let heard = heard_again(said, vec![line("first", 0.5, 10), line("second", 8.0, 10)], Missed { start: 4.6, end: 24.9 });
        assert_eq!(texts(&heard), ["before", "first", "second", "after"]);
        assert!((heard[1].words[0].start - 5.1).abs() < 1e-9);
    }

    #[test]
    fn a_few_words_made_up_over_a_moan_arent_kept() {
        let said = vec![line("before", 1.0, 4), line("after", 25.0, 8)];
        let heard = heard_again(said, vec![line("oh my god", 0.5, 3)], Missed { start: 4.6, end: 24.9 });
        assert_eq!(texts(&heard), ["before", "after"]);
    }
}

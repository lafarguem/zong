//! Lyrics as they're written, from LRCLIB (lrclib.net): what it found, which of it is a recording's, and what's kept of the
//! times it gives once they're edited. The apps do the asking.

use crate::{
    compare::Heard,
    genius::{plain, same_title},
    lyrics::words,
};
use serde_json::Value;
use std::collections::{HashMap, HashSet, hash_map::Entry};

const SAME_LENGTH: f64 = 3.0; // seconds: recordings that close in length are taken for the same one
const MOSTLY: f64 = 0.7; // how alike the words heard and those of its singer's lyrics must be, for these to be its own under another title
const BY_ITS_SINGER: f64 = 0.1; // …what being by its singer counts for: a cover's words are often the same, but not when they're sung
const OTHERWISE_NAMED: f64 = 0.03; // …and what another title costs
const FEWEST_IN_COMMON: f64 = 0.35; // of the words heard in a recording, for lyrics to be its own

/// A song's lyrics, someone's writing of them.
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct Sheet {
    pub id: i64,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    /// How long the recording they were written for is.
    pub seconds: f64,
    pub text: Vec<String>,
    /// When each line starts in that recording. Empty if they don't say.
    pub since: Vec<Option<f64>>,
}

/// The lyrics in LRCLIB's answer to a search, each once, timed if any of the same are: not the instrumentals. None if it isn't one.
#[uniffi::export]
pub fn sheets(answer: &str) -> Option<Vec<Sheet>> {
    let found: Value = serde_json::from_str(answer).ok()?;
    let mut sheets: Vec<Sheet> = Vec::new();
    let mut places = HashMap::new();
    for sheet in found.as_array()?.iter().filter_map(sheet) {
        match places.entry((words(&sheet.title), words(&sheet.artist), words(&sheet.text.join(" ")))) {
            Entry::Vacant(new) => {
                new.insert(sheets.len());
                sheets.push(sheet);
            }
            Entry::Occupied(there) if sheets[*there.get()].since.is_empty() => sheets[*there.get()] = sheet,
            Entry::Occupied(_) => {}
        }
    }
    Some(sheets)
}

fn sheet(found: &Value) -> Option<Sheet> {
    let given = |name: &str| found[name].as_str().map(|text| text.split_whitespace().collect::<Vec<_>>().join(" ")).filter(|text| !text.is_empty());
    let (text, since) = found["syncedLyrics"].as_str().map(timed).filter(|(text, _)| !text.is_empty()).unwrap_or_else(|| {
        let text = found["plainLyrics"].as_str().unwrap_or_default();
        (text.lines().filter_map(written).collect(), Vec::new())
    });
    (!text.is_empty()).then_some(Sheet {
        id: found["id"].as_i64()?,
        title: given("trackName")?,
        artist: given("artistName")?,
        album: given("albumName"),
        seconds: found["duration"].as_f64().unwrap_or(0.0),
        text,
        since,
    })
}

/// A line as it's shown. None if there's nothing to sing in it: a heading ("[Chorus]"), a "♪".
fn written(line: &str) -> Option<String> {
    let line = line.split_whitespace().collect::<Vec<_>>().join(" ");
    let heading = line.strip_prefix('[').and_then(|line| line.strip_suffix(']')).is_some_and(|line| !line.contains(']'));
    (!heading && !words(&line).is_empty()).then_some(line)
}

/// Lines like "[01:02.34] Down the winter town". One with several times is sung at each.
fn timed(text: &str) -> (Vec<String>, Vec<Option<f64>>) {
    let mut lines: Vec<(f64, String)> = Vec::new();
    for line in text.lines() {
        let (mut rest, mut times) = (line.trim(), Vec::new());
        while let Some((time, after)) = rest.strip_prefix('[').and_then(|line| line.split_once(']')) {
            let Some(time) = clock(time) else { break };
            times.push(time);
            rest = after.trim_start();
        }
        if let Some(line) = written(rest) {
            lines.extend(times.into_iter().map(|time| (time, line.clone())));
        }
    }
    lines.sort_by(|a, b| a.0.total_cmp(&b.0));
    lines.into_iter().map(|(time, line)| (line, Some(time))).unzip()
}

fn clock(time: &str) -> Option<f64> {
    let (minutes, seconds) = time.split_once(':')?;
    let (minutes, seconds): (u32, f64) = (minutes.parse().ok()?, seconds.replace(':', ".").parse().ok()?);
    (0.0..60.0).contains(&seconds).then_some(f64::from(minutes) * 60.0 + seconds)
}

/// Which of them are a recording's: those with the most of what's heard in it, and the least of what isn't. Among those as good,
/// the ones by its `artist`, if that's known, and that say when their lines are sung, in a recording as long. Its artist's may have
/// another title, if they're clearly what's heard: "Les Champs-Élysées" is also called "Aux Champs-Élysées". None if none are.
#[uniffi::export]
pub fn best_sheet(sheets: Vec<Sheet>, title: &str, artist: Option<String>, heard: &Heard, seconds: f64) -> Option<u32> {
    let singer = artist.map(|artist| words(&artist)).filter(|artist| !artist.is_empty());
    let sung: Vec<&str> = heard.words.iter().map(|word| word.text.as_str()).collect();
    let score = |sheet: &Sheet| {
        let written: Vec<String> = sheet.text.iter().flat_map(|line| words(line)).collect();
        let common = in_common(&written.iter().map(String::as_str).collect::<Vec<_>>(), &sung);
        let share = common as f64 / sung.len().max(1) as f64;
        if share < FEWEST_IN_COMMON {
            return None;
        }
        let alike = 2.0 * common as f64 / (sung.len() + written.len()) as f64;
        // Maybe among others, or said twice: "The Tide & Someone".
        let theirs = singer.as_ref().is_some_and(|singer| words(&sheet.artist).windows(singer.len()).any(|name| name == singer));
        let named = same_title(&sheet.title, title);
        if !(named || theirs && alike >= MOSTLY) {
            return None;
        }
        let timed = !sheet.since.is_empty();
        let as_long = (sheet.seconds - seconds).abs() <= SAME_LENGTH;
        Some(
            alike + if theirs { BY_ITS_SINGER } else { 0.0 } - if named { 0.0 } else { OTHERWISE_NAMED }
                + if timed { 0.05 } else { 0.0 }
                + if timed && as_long { 0.05 } else { 0.0 },
        )
    };
    let scored = sheets.iter().enumerate().filter_map(|(i, sheet)| Some((i, score(sheet)?)));
    // The first of those as good: LRCLIB's likeliest.
    scored.reduce(|best, other| if other.1 > best.1 + 0.005 { other } else { best }).map(|(i, _)| i as u32)
}

/// How many words two texts have in common, in the same order.
fn in_common(a: &[&str], b: &[&str]) -> usize {
    let mut above = vec![0; b.len() + 1];
    for one in a {
        let mut row = vec![0; b.len() + 1];
        for (j, other) in b.iter().enumerate() {
            row[j + 1] = if one == other { above[j] + 1 } else { row[j].max(above[j + 1]) };
        }
        above = row;
    }
    above[b.len()]
}

/// A song by its name, for one being typed.
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct Named {
    pub title: String,
    pub artist: String,
}

/// What to look for as well while the last word of what's `typed` may not be whole: LRCLIB only finds whole words. None if there's
/// just the one.
#[uniffi::export]
pub fn all_but_last(typed: &str) -> Option<String> {
    typed.trim().rsplit_once(char::is_whitespace).map(|(before, _)| before.trim().to_owned())
}

/// The songs in LRCLIB's answers whose title and artist have all the words `typed`, the last ones maybe only begun: those that start
/// with it first, `most` of them at most, each once, whichever versions of it there are.
#[uniffi::export]
pub fn songs_named(answers: Vec<String>, typed: &str, most: u32) -> Vec<Named> {
    let sought = words(typed);
    let mut seen = HashSet::new();
    let mut found = Vec::new();
    for one in answers.iter().filter_map(|answer| serde_json::from_str::<Vec<Value>>(answer).ok()).flatten() {
        let (Some(title), Some(artist)) = (one["trackName"].as_str(), one["artistName"].as_str()) else { continue };
        let song = Named { title: plain(title), artist: artist.trim().to_owned() };
        let (named, by) = (words(&song.title), words(&song.artist));
        let fits = sought.iter().all(|word| named.iter().chain(&by).any(|other| other.starts_with(word)));
        if song.title.is_empty() || song.artist.is_empty() || !fits || !seen.insert((named.clone(), by)) {
            continue;
        }
        found.push((!named.join(" ").starts_with(&sought.join(" ")), song));
    }
    found.sort_by_key(|(later, _)| *later);
    found.into_iter().map(|(_, song)| song).take(most as usize).collect()
}

/// Lyrics once edited.
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct Edited {
    pub text: Vec<String>,
    pub since: Vec<Option<f64>>,
}

/// Lyrics as someone corrected them, a line each, with the times known of the lines there were: a line that's the same keeps its
/// own, and so do those corrected where they were. A new one has none.
#[uniffi::export]
pub fn edited(text: Vec<String>, since: Vec<Option<f64>>, now: &str) -> Edited {
    let lines: Vec<String> = now.lines().filter_map(written).collect();
    if since.len() != text.len() {
        return Edited { text: lines, since: Vec::new() };
    }
    let (n, m) = (text.len(), lines.len());
    let mut same = vec![vec![0u32; m + 1]; n + 1]; // how many lines are the same from there on
    for i in (0..n).rev() {
        for j in (0..m).rev() {
            same[i][j] = if text[i] == lines[j] { same[i + 1][j + 1] + 1 } else { same[i + 1][j].max(same[i][j + 1]) };
        }
    }
    let mut times = vec![None; m];
    let (mut i, mut j) = (0, 0);
    while i < n || j < m {
        let from = (i, j);
        while i < n && j < m && text[i] != lines[j] || (i < n) != (j < m) {
            if i < n && (j == m || same[i + 1][j] >= same[i][j + 1]) { i += 1 } else { j += 1 }
        }
        if i - from.0 == j - from.1 {
            times[from.1..j].copy_from_slice(&since[from.0..i]); // as many: they were corrected
        }
        if i < n && j < m {
            times[j] = since[i];
            (i, j) = (i + 1, j + 1);
        }
    }
    Edited { text: lines, since: times }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::compare::HeardWord;

    const ANSWER: &str = r#"[
        {"id": 1, "trackName": "Harbor Lights", "artistName": "The Tide", "albumName": "Out", "duration": 60, "instrumental": false,
         "plainLyrics": "[Verse]\nThe harbor lights are low\n\nAnd I'm going home", "syncedLyrics": "[00:10.00] The harbor lights are low\n[00:14.00] ♪\n[00:15.50] And I'm going home"},
        {"id": 2, "trackName": "Harbor Lights (Live)", "artistName": "The Tide", "albumName": null, "duration": 90, "plainLyrics": "The harbor lights are low\nAnd I'm going home", "syncedLyrics": null},
        {"id": 3, "trackName": "Harbor Lights", "artistName": "the tide", "albumName": "Best of", "duration": 60, "plainLyrics": "", "syncedLyrics": "[00:10.00] The harbor lights are low\n[00:15.50] And I'm going home"},
        {"id": 4, "trackName": "Harbor Lights", "artistName": "Others", "albumName": "", "duration": 60, "instrumental": true, "plainLyrics": null, "syncedLyrics": null},
        {"id": 5, "trackName": "Harbor Lights", "artistName": "Others", "albumName": "", "duration": 60, "plainLyrics": "Something else entirely\nThat nobody sings here", "syncedLyrics": null}]"#;

    fn lines(text: &[&str]) -> Vec<String> {
        text.iter().map(|line| (*line).to_owned()).collect()
    }

    fn hearing(text: &str) -> Heard {
        let said = words(text).into_iter().enumerate().map(|(i, text)| HeardWord { text, start: i as f64, end: i as f64 + 0.5, line: 0 });
        Heard { lines: vec![text.into()], words: said.collect(), notes: Vec::new(), chords: None }
    }

    #[test]
    fn what_was_found_is_read() {
        let found = sheets(ANSWER).unwrap();
        assert_eq!(found.iter().map(|sheet| sheet.id).collect::<Vec<_>>(), [1, 2, 5]); // the third is the first again, the fourth has none
        assert_eq!(found[0].text, ["The harbor lights are low", "And I'm going home"]);
        assert_eq!((found[0].since.clone(), found[1].since.len()), (vec![Some(10.0), Some(15.5)], 0));
        assert_eq!((found[0].album.as_deref(), found[2].album.as_deref()), (Some("Out"), None));
        assert!(sheets("<html>").is_none() && sheets("{}").is_none());
        assert_eq!(timed("[00:20.00][00:05.5] Oh, the tide\n[ar:The Tide]\n[00:10] Low").0, ["Oh, the tide", "Low", "Oh, the tide"]);
    }

    #[test]
    fn a_recording_gets_its_own_lyrics() {
        let found = sheets(ANSWER).unwrap();
        let sung = hearing("the harbor lights are low and I'm going home");
        assert_eq!(best_sheet(found.clone(), "Harbor Lights", None, &sung, 61.0), Some(0));
        assert_eq!(best_sheet(found[1..].to_vec(), "harbor lights", None, &sung, 61.0), Some(0));
        assert_eq!(best_sheet(found.clone(), "Harbor Lights", None, &hearing("something else entirely that nobody sings here"), 60.0), Some(2));
        assert_eq!(best_sheet(found.clone(), "Harbor Lights", None, &hearing("not one of these at all"), 60.0), None);
        assert_eq!(best_sheet(found, "Gravel Road", None, &sung, 60.0), None);
    }

    #[test]
    fn its_singers_lyrics_come_before_a_covers_even_under_another_title() {
        let sheet = |id, title: &str, artist: &str| Sheet {
            id,
            title: title.into(),
            artist: artist.into(),
            album: None,
            seconds: 60.0,
            text: lines(&["The harbor lights are low", "And I'm going home"]),
            since: vec![Some(10.0), Some(15.5)],
        };
        let found = vec![sheet(1, "Harbor Lights", "Coverers"), sheet(2, "The Harbor Lights", "The Tide")];
        let best = |artist: Option<&str>, heard: &str| best_sheet(found.clone(), "Harbor Lights", artist.map(Into::into), &hearing(heard), 60.0);
        assert_eq!(best(Some("the tide"), "the harbor lights are low and I'm going home"), Some(1));
        let duet = vec![sheet(1, "The Harbor Lights", "The Tide"), sheet(2, "Harbor Lights", "The Tide & Someone")];
        assert_eq!(best_sheet(duet, "Harbor Lights", Some("The Tide".into()), &hearing("the harbor lights are low and I'm going home"), 60.0), Some(1));
        assert_eq!(best(None, "the harbor lights are low and I'm going home"), Some(0)); // another title may be another song
        assert_eq!(best(Some("The Tide"), "the harbor lights are low tonight but nobody ever comes to see"), Some(0)); // not clearly the same
    }

    #[test]
    fn a_song_is_named_once() {
        let songs = songs_named(vec![ANSWER.into()], "harbor", 5);
        assert_eq!(
            songs.iter().map(|song| (song.title.as_str(), song.artist.as_str())).collect::<Vec<_>>(),
            [("Harbor Lights", "The Tide"), ("Harbor Lights", "Others")]
        );
        assert!(songs_named(vec![ANSWER.into()], "harbor", 1).len() == 1 && songs_named(vec!["oops".into()], "harbor", 5).is_empty());
    }

    #[test]
    fn songs_are_found_by_a_word_begun() {
        let answer = |songs: &[(&str, &str)]| {
            serde_json::to_string(&songs.iter().map(|(title, artist)| serde_json::json!({"trackName": title, "artistName": artist})).collect::<Vec<_>>())
                .unwrap()
        };
        let whole = answer(&[("How to Sing Harbor Li", "Low")]);
        let more = answer(&[("Harbor", "The Tide"), ("The Harbor Lights", "Others"), ("Harbor Lights", "The Tide"), ("Harbor Lights (Live)", "The Tide")]);
        let titles = |typed: &str, most| {
            songs_named(vec![whole.clone(), more.clone(), "<html>".into()], typed, most).into_iter().map(|song| song.title).collect::<Vec<_>>()
        };
        assert_eq!(titles("harbor li", 6), ["Harbor Lights", "How to Sing Harbor Li", "The Harbor Lights"]);
        assert_eq!(titles("harbor li", 1), ["Harbor Lights"]);
        assert_eq!(titles("harbor lights tid", 6), ["Harbor Lights"]); // its artist's name tells it too
        assert_eq!(all_but_last(" harbor  li ").as_deref(), Some("harbor"));
        assert_eq!(all_but_last("harbor"), None);
    }

    #[test]
    fn corrected_lines_keep_their_times() {
        let (text, since) = (lines(&["one", "two", "three", "four"]), vec![Some(1.0), Some(2.0), Some(3.0), None]);
        let now = |text_now: &str| edited(text.clone(), since.clone(), text_now);
        assert_eq!(now("one\ntoo\n\n  three \nfour").since, [Some(1.0), Some(2.0), Some(3.0), None]);
        assert_eq!(now("one\ntwo\nand a half\nthree\nfour").since, [Some(1.0), Some(2.0), None, Some(3.0), None]);
        assert_eq!(now("two\nthree"), Edited { text: lines(&["two", "three"]), since: vec![Some(2.0), Some(3.0)] });
        assert_eq!(now("one\ntwo\nthree\nfour\nfive").since, [Some(1.0), Some(2.0), Some(3.0), None, None]);
        assert_eq!(now(""), Edited { text: vec![], since: vec![] });
        assert_eq!(edited(text, Vec::new(), "one\ntwo"), Edited { text: lines(&["one", "two"]), since: vec![] });
    }
}

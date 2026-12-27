//! What the Mac (src/zong, through the Python bindings python.py makes) and the phone app share: once neural networks have heard a
//! take, what makes its rating and tells its song; your pitch as you sing, a song's lines and its tab timed in its recording, a
//! take laid along it, a guitar's strings. Then the files takes are recorded in, which the phone app alone uses.

pub mod chords;
mod compare;
mod course;
mod follow;
mod genius;
pub mod instrument;
mod lines;
mod live;
mod lyrics;
mod mel;
mod melody;
mod missed;
mod rating;
mod sheets;
mod sound;
mod spectrum;
mod tab;
mod take;
mod tuner;
mod wav;

pub use compare::{Comparison, Heard, HeardWord, Limits, Line, Passage, Remark, closest, compare, furthest, key, limits, remarks};
pub use follow::{Followed, contour, follow, octaves};
pub use genius::{Guess, Hit, guess, original, plain_title, same_title, searches};
pub use instrument::Instrument;
pub use lines::{SungLine, SungWord, Syllable, TabSyllable, TabWord, as_written, heard_lines, tab_lines, written_lines};
pub use live::{Live, Peaks, Reading, Window, peaks, picture};
pub use lyrics::{Known, Match, Matches, Said, SaidWord, Unlike, matches, sings_another, spoken, sung, sure, words};
pub use melody::{Melody, Note, Sung};
pub use missed::{Missed, heard_again, missed};
pub use rating::{Marks, Pitch, Scores, held, make_sense, pitch, scores, usual_marks};
pub use sheets::{Edited, Named, Sheet, all_but_last, best_sheet, edited, sheets, songs_named};
pub use tab::{Placed, SongsterrSong, SongsterrTrack, TabNote, Track, Unusable, guitar_pro, place, songsterr_found, songsterr_song, songsterr_tracks};
pub use take::{Listened, Listening, Outcome, Playing, Recorded, heard, playing, playing_in, recorded, recorded_in};
pub use tuner::{Tuned, TunerLimits, Tuning, tuned, tuner_limits, tunings};
pub use wav::{Failed, Wav, head, mend, outline};

uniffi::setup_scaffolding!();

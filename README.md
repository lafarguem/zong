# Zong

Record yourself singing, and hear yourself get better. Zong works out which song you sang, files the take with your
others of it, and rates it out of 10 for pitch and timing. It works with a guitar, a piano or any other instrument, or
none.

It's free, and your recordings stay on your own devices.

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/pictures/mac-song-dark.png"><img src="docs/pictures/mac-song-light.png" width="71%" alt="A song on the Mac: how its takes rated over time, and the lines furthest from the melody and closest to it"></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/pictures/phone-song-dark.png"><img src="docs/pictures/phone-song-light.png" width="26%" alt="The same song on the phone"></picture>
</p>

## Get it

| For | Get | Needs |
|---|---|---|
| **Mac** | The `.dmg` of the [latest release](https://github.com/lafarguem/zong/releases/latest) | Apple Silicon, macOS 14 or newer |
| **Android** | The `.apk` of the [latest release](https://github.com/lafarguem/zong/releases/latest) | Android 15 or newer, 64-bit ARM |
| **The terminal** | `brew install lafarguem/tap/zong`, then `zong init` | Apple Silicon |

**On a Mac,** drag Zong into Applications. macOS refuses to open it the first time, as it isn't signed with a paid Apple
account: allow it in System Settings → Privacy & Security → **Open Anyway**. It then downloads what it needs, about 3 GB, once.

**On Android,** open the file on your phone, and allow your browser to install apps when it asks. In some countries, Android
also has you wait a day before the first app that isn't from a store. Zong then downloads what it listens with, about 1.1 GB, once.

Both apps tell you when there's a newer version.

## What it does

- **Files your takes by itself.** It knows a song by its lyrics, and asks you when it isn't sure. You can also add
  recordings you already have.
- **Shows how each song evolves,** take after take, and which lines to work on.
- **Makes a karaoke of a song,** from YouTube or a file of yours: it separates the singer from the band, and times the lyrics word by
  word. Turn the singer down, or off, and sing along with the melody scrolling by and your pitch drawn over it. It plays in
  Zong, and isn't exported as a video. Put headphones on.
- **Replays a take over the melody,** to see where you were off.
- **Tunes your guitar,** in standard and 11 other tunings.
- **Works on both.** The phone works on its own; paired with your Mac, both have the same songs and takes.

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/pictures/mac-replay-dark.png"><img src="docs/pictures/mac-replay-light.png" width="71%" alt="A take replayed over the melody on the Mac: green on the note, yellow a semitone off, red further"></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/pictures/phone-replay-dark.png"><img src="docs/pictures/phone-replay-light.png" width="26%" alt="The same on the phone"></picture>
</p>

## Getting started

1. **Record a song** and stop: a minute or so later, it's filed and rated.
2. **For Zong to recognize new songs,** add a free Genius token in Settings, which tells you how to get one. Without it,
   you name each new song once.
3. **Give a song its original,** from its page: found on YouTube, or a recording you have. You can then sing along to it, and
   your pitch is rated against its melody rather than only its scale.
4. **Pair your phone** by scanning the QR code in the Mac app's Phone tab, from Settings in the phone's app.

## Good to know

- **Ratings are a guide.** A point or two between takes means little, and harmonies or a melody changed on purpose count as off.
  You can change how strict they are in Settings.
- **What goes online:** a few lyric lines, to Genius, to find which song it is; a song's name and artist, to LRCLIB, for its
  lyrics, and what you type when you name one; what you look for on YouTube or Songsterr; and checks for newer versions. Never your recordings.
- **Your library is just folders** of audio files, in `~/Music/Zong` on the Mac: one folder per song, which you can rename or
  reorganize in Finder.

## From the terminal

```sh
zong rec              # record until you press a key
zong add ~/Downloads  # file the songs among recordings you already have
zong progress harbor  # how your takes of a song rated
zong serve            # record from your phone's browser
zong --help           # everything else
```

## More

[How Zong works](docs/technical.md) has the details: how takes are rated and how accurate that is, every command, and how to build
it. [What's new](CHANGELOG.md) says what each version brings.

Zong's own code is under the [MIT license](LICENSE); the Android app as a whole is under the
[GPL, version 3](packaging/licenses/GPL-3.0.txt). One of the models it downloads
[may not be used commercially](docs/technical.md#licenses).

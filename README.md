# BoomListener

A **local** music player for Android. Free, open source, no ads, no account.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/home.png" width="260" alt="Home: recently added, albums and artists"></td>
    <td><img src="docs/screenshots/player.png" width="260" alt="Full-screen player with the wave visualizer over the cover"></td>
    <td><img src="docs/screenshots/lyrics.png" width="260" alt="Synced lyrics in the player"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/artist.png" width="260" alt="Artist page with popular songs on Deezer"></td>
    <td><img src="docs/screenshots/profile.png" width="260" alt="Your profile with listening stats"></td>
    <td><img src="docs/screenshots/home-sections.png" width="260" alt="Home: albums, artists and song search"></td>
  </tr>
</table>

## What it does

### Playing music
- **Plays the music on your phone** with a Material 3 Expressive look: a floating mini player that grows into the full-screen player, a wavy progress bar that moves smoothly, and big expressive controls
- **Swipe to change songs** on the mini player or on the cover
- **Queue** you can reorder, "Play next", shuffle and repeat, and a **Mix** that plays a few similar songs next (same artist or genre) and then the rest of your library, shuffled
- **Synced lyrics** from the file or from LRCLIB (you choose which comes first), with a button to jump back to the line that is playing after you scroll. In the tag editor, one tap looks up the synced version of a song whose lyrics have no times and, when you save, stores it in the file, so it also works offline
- **Audio visualizer over the cover** (bars or wave), turned on from the player menu. It reads the app's own audio, so it needs no microphone permission
- **Playback options:** crossfade between songs, fade on play/pause, gapless playback, ReplayGain, playback speed, sleep timer, resume when your headphones reconnect, and remember shuffle
- **Picks up where you left off** after closing the app, or stops completely when you swipe it away from recents (optional)
- **Buttons in the cover's color**: the player and mini player buttons take the color of the song's cover (can be turned off)
- **Choose the audio output** from the player, with your Bluetooth headphones' custom name
- Background playback with notification, lock screen and headphone controls
- Plays MP3, AAC/M4A, OGG, Opus, WAV and FLAC (ALAC depends on your phone)

### Your library
- Home with recently added songs, albums and artists, plus search
- Library with genres, artists, playlists and albums, each in a list or grid
- **Favorites and playlists**, with a 2×2 cover mosaic for playlists with several albums
- Long-press anything for a menu: play next, add to playlist, go to album or artist, details, share, delete from the phone
- Filter the library by folder and minimum length
- Fast scroller with letter bubble on long lists
- **Select several songs** in the song lists (Home, albums, genres, playlists, favorites) and act on all of them at once: edit tags, add to the queue or a playlist, favorite, remove from a playlist or delete from the phone

### Tags
- **Edit tags**: title, artist, album, album artist, year, genre, track and disc number, cover and lyrics
- **Edit several songs in a row**: with a selection, the editor opens on the first song and moves to the next each time you save (or skip)
- **Tag scan** (Settings → Library, still in development): reads your library and shows how many songs are missing an artist, album, year, genre, track number, album artist, cover or lyrics saved in the file, then takes you through them in the editor. Everything stays on your phone
- **Fix automatically with cards**: after a Tag scan, one swipeable card per song (right to accept, left to fix by hand later), saved in one go
- **Automatic tags** from Deezer, with MusicBrainz and Cover Art Archive as backup and genres from Last.fm, plus the synced lyrics from LRCLIB. Songs with several artists ("feat.", "x", "&") are matched too
- If your tags are already right, nothing is overwritten. When a different cover is found, you see both side by side and decide

### Artists and releases
- **Artist pages** with photo, biography (Wikipedia), popular songs and the full discography, marking what you have and what you're missing
- Songs with more than one artist let you pick which one to open, with their photos
- **Releases**: follow artists and see their new albums, EPs and singles in one place, filtered by type and time
- **Release alerts** on your phone, which you can turn off for everything or just for one artist
  - To look for new releases, the app asks Deezer about the artists you follow about twice a day, in the background, sending only their Deezer IDs. This happens only if you follow artists, and offline mode stops it

### Your profile
- Just for you: name, description, photo, cover (GIFs and short videos too) and color, as a gradient or solid page
- Listening stats, most played songs, listening time, peak hours, top artists and full history
- It never leaves your phone. There are no social features

### Sharing
- Share a song as a YouTube Music search link, or as a **banner** image or a video with up to 30 seconds of the song and a live equalizer
- Set a favorite app to share with in one tap

### And also
- **Backup and restore** everything (favorites, playlists, profile, stats, settings) to a single file. Songs are found again on a new phone
- **Offline mode**: the app never goes online (except to check for updates), and keeps showing what's cached
- Light, dark and AMOLED themes, your wallpaper colors, and the player tinted by the cover
- Background blur behind screens and the player (Android 12+, can be turned off)
- **English, Portuguese and Spanish**, with per-app language on Android 13+
- Tells you when a new version is out, with the release notes. You can pause these notices or skip a version
- Made for phones held upright: on phones the app stays in portrait, and tablets use the same layout

The app **never streams** from external services. Deezer, MusicBrainz, Wikipedia and Last.fm are used only for information, and outside links open in the service you choose.

## Privacy and permissions

Your library, playlists, favorites, profile, followed artists and stats stay **on your phone only**. There is no account, no ads, no analytics and no server of ours keeping your data. The app only goes online for:

- public artist, album and lyrics information (Deezer, MusicBrainz, Cover Art Archive, Wikipedia, Last.fm and LRCLIB), unless offline mode is on. Last.fm goes through the project's Cloudflare Worker by default; in Settings → System you can enter your own free Last.fm key, and the app then asks Last.fm directly
- checking GitHub for a new version, and showing the developer's GitHub photo in Settings → About

It asks for access to your music and audio, and (on Android 13 and newer) for permission to show release alerts, which you can turn off. The full details are in the [Privacy Policy](https://rilclesaraiva.github.io/BoomListener/privacy).

## 🤖 Built with AI ("vibe coding")

In the spirit of transparency: **BoomListener is developed with heavy use of AI.**
Most of the code is written by [Claude](https://claude.ai) (Anthropic) under the
direction of the human maintainer, a workflow often called *vibe coding*.
We take care that it doesn't turn into AI slop:

- **The maintainer decides, the AI executes.** Every feature starts from a real
  need, and every build is tested on a real Android phone before the next round.
- **Written rules the AI has to follow.** [`CLAUDE.md`](CLAUDE.md) and
  [`ARCHITECTURE.md`](ARCHITECTURE.md) (in Portuguese) set the architecture,
  privacy limits and process, and are updated with every decision.
- **Tests and automated builds.** Every change goes through GitHub Actions,
  and a failing test means no build.
- **No release without approval.** Nothing is published without the
  maintainer's explicit approval.
- **Honest changelogs.** [`CHANGELOG.md`](CHANGELOG.md) says what changed,
  including what is still broken.

If AI-assisted code is a concern for you, now you know, and you are welcome to
read every line. Found something careless? Please [open an issue](../../issues).

## Download

Get the APK from [Releases](../../releases) and install it on your phone (Android 8.0 or newer). The app tells you when a new version is out.

Built with Kotlin, Jetpack Compose (Material 3) and Media3, and signed automatically by GitHub Actions.

## License

[GNU GPL v3](LICENSE). Libraries and services used: [Licenses and attributions](https://rilclesaraiva.github.io/BoomListener/licenses).

## Legal

- [Privacy Policy](https://rilclesaraiva.github.io/BoomListener/privacy)
- [Terms of Use](https://rilclesaraiva.github.io/BoomListener/terms)

## ☕ Support the project

BoomListener is free and maintained independently. If it's useful to you, you can
support its development with a coffee:

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-support-FFDD00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/saraivarilcle)

**Contact:** [saraivarilcle@gmail.com](mailto:saraivarilcle@gmail.com)

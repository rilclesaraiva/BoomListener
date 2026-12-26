---
title: Privacy Policy
---

# Privacy Policy — BoomListener

_Last updated: December 26, 2026_

BoomListener ("the app") is a free, open-source music player for Android that plays the music files stored on your phone. This policy explains what the app does with information, based on what its [source code](https://github.com/rilclesaraiva/BoomListener) actually does.

**Who is responsible:** the app is maintained by **rilclesaraiva** ([github.com/rilclesaraiva](https://github.com/rilclesaraiva)). Contact: [saraivarilcle@gmail.com](mailto:saraivarilcle@gmail.com), or [open an issue](https://github.com/rilclesaraiva/BoomListener/issues) on the project repository.

## In short

- There is no account, no ads, no analytics and no tracking.
- Your music, playlists, favorites, listening history, stats, profile and settings are stored **only on your phone**. The maintainer has no server that receives them.
- The app goes online only to look up public information (artist photos, album details, lyrics, tags) and to check for new versions. You can turn this off with **offline mode** (Settings → System), which leaves only the update check.

## What stays on your phone

The app keeps the following in its private storage on your device:

- the list of songs Android gives it (title, artist, album, length, file location) and the covers inside your files;
- your playlists, favorites, play counts, listening history and listening stats, including a daily summary of what you listened to (songs, artists, genres and how long you listened, including which hours of the day);
- your profile (name, description, color, photo and cover), which is only shown to you;
- your settings, the artists you follow and which release alerts you have seen;
- an optional diagnostic log (Settings → System → Diagnostics; off by default) with screen names, counts and states, but never song titles, artists or file locations. It stays on your phone unless you choose to share it;
- temporary copies of public information downloaded from the services below (a cache), so it doesn't have to be downloaded again;
- temporary files in the app's cache: a copy of an audio file when you open it with BoomListener from another app ("Open with"; the app deletes copies older than a day when you open another file, and Android also clears the cache on its own), and the images you create to share (the song banner and your Wrapped summary) until you share them or Android clears the cache.

None of this is sent anywhere. If you make a **backup** (Settings → System → Backup), the app writes a file to the place you choose; what you do with that file is up to you.

## What is sent over the internet, and to whom

Each request goes directly from your phone to the service. Like any internet request, the service can see your IP address. The app sends only what each lookup needs:

| Service | When | What is sent |
|---|---|---|
| **Deezer** (api.deezer.com and its image servers) | Showing artists on Home, in Library → Artists and in your Profile (their photos; when an artist has no photo, the cover of their latest release is used instead), opening an artist page, choosing between the artists of a song, searching artists in the Library, searching artists, albums and songs in Discover, fixing tags, and the release check for artists you follow (about twice a day, in the background, including the cover of each new release shown in its notice) | Artist names, song title, artist and length, what you type in the artist search and in Discover, the names of the artists you listen to most or follow (to suggest similar artists in Discover → For you; the suggestions are worked out on your device), Deezer IDs of artists you follow |
| **MusicBrainz** and **Cover Art Archive** | When Deezer doesn't know an artist or song, when fixing tags (to read the song's genres), and in Discover → For you when Deezer has no similar artists (to find the artist's MusicBrainz ID) | Artist names, song title, artist and length, and MusicBrainz IDs of the song, its release and its artist |
| **ListenBrainz** (api.listenbrainz.org, MetaBrainz) | **Only if you turn it on** in Settings → Sharing by pasting your ListenBrainz token. Then, each time you listen to a song for 30 seconds or more. If there is no connection, the songs wait on your phone (up to 500) and are sent later; disconnecting deletes the token and the waiting list | Your token, and for each song: artist, title, album and the time you listened |
| **ListenBrainz Labs** (labs.api.listenbrainz.org, MetaBrainz) | In Discover → For you, when Deezer has no similar artists for one of the artists you listen to most. This needs no account or token | The MusicBrainz ID of that artist (found by its name through MusicBrainz) |
| **Listen together** (STUN servers of Google and Cloudflare, and public MQTT servers: EMQX, HiveMQ and Mosquitto) | **Only when you create or join a room** in Listen together. The phones connect directly to each other. The public servers are used only to find each other: your phone publishes the room's *meeting messages*, encrypted with a key made from the room code, and that is all they pass along; the STUN servers only tell your phone its own public address. Nothing connects before you create or join a room, and leaving the room closes everything | Encrypted meeting messages (your name and the connection details, which include your IP address), and the usual requests to a STUN server. **The people in your room see your IP address, your name and your profile photo** (a small 128-pixel copy of it, if you set one; it is sent to the room, through the host, only while you are in it and is kept in memory only; with no photo, your initial is shown instead), and they hear the music your phone plays for them (a stream of at most ~128 kbps, never the file itself). The room code has 6 characters, so anyone who learns it can ask to join (you can turn on approval for each person) and the operator of a public server could try to guess it: don't share it with people you don't trust |
| **LRCLIB** | When you open the lyrics of a song, pick "Lyrics" for the share banner, or tap "Find synced lyrics" in the tag editor | Song title, artist, album and length |
| **GitHub** | When the app opens (new version check) and in Settings → About (the developer's photo: usually once a week; if it couldn't be downloaded, it tries again when you open About, at most every 10 minutes) | Only a request for the latest release and for the photo |

The app identifies itself to MusicBrainz, ListenBrainz, LRCLIB and GitHub with its name ("BoomListener"), as those services ask. These services have their own privacy policies.

**Sharing:** when you share a song, the app builds a YouTube Music *search link* (or an image or a short video made on your phone) and hands it to the app you pick. Nothing is looked up online for that, except the lyrics if you choose a banner with lyrics.

## Permissions

- **Music and audio** (`READ_MEDIA_AUDIO`, or storage read access on Android 12 and older): to find and play the songs on your phone.
- **Notifications** (Android 13 and newer): only for release alerts and for a once-a-year notification in December when your Wrapped is ready; you can turn each off (Settings → System → Notifications for the Wrapped one). The app never asks for this permission because of the Wrapped: without it, a card in your Profile is shown instead. The playback controls in the notification area don't need it.
- **Media management** (`MANAGE_MEDIA`, Android 12 and newer, optional): lets the app delete songs you chose to delete without Android asking again each time. It is off until you allow “Media management apps” for BoomListener in Settings → Library, you can turn it off in the same place, and the app only uses it to delete songs you asked to delete.
- **Internet**: for the lookups listed above.
- **Foreground service (media playback)**: to keep playing with the screen off.
- **Write to storage** (Android 8 and 9 only): to save tags you edit. On Android 10 and newer, Android asks you file by file instead.

The app doesn't ask for photos, videos, contacts, location, microphone or Bluetooth. Photos for your profile or a song cover are picked with Android's photo picker, which gives the app only the image you choose.

## How long data is kept and how to delete it

Everything stays on your phone until you delete it: remove items inside the app, clear the app's data in Android's settings, or uninstall the app. Note that "Clear history" removes only the list of songs in your History: the daily listening summary behind your Statistics and Wrapped, and your most-played counts, are kept, and can be erased by clearing the app's data (or uninstalling). Cached public information is kept for a limited time and is also removed by clearing the app's cache or data. Because the maintainer holds no copy of your data, there is nothing to request from us; if you have a question, write to [saraivarilcle@gmail.com](mailto:saraivarilcle@gmail.com) or [open an issue](https://github.com/rilclesaraiva/BoomListener/issues).

## Your rights (LGPD and GDPR)

Brazil's LGPD and the EU's GDPR give you rights over your personal data, such as access, correction and deletion. Since the app keeps your data only on your device, you exercise them directly in the app or in Android's settings. Requests made to the services above (Deezer, MusicBrainz, ListenBrainz, LRCLIB, GitHub) are covered by their own policies.

## Children

The app is not directed at children and collects no personal data from anyone.

## Changes

When what the app does with information changes, this page is updated in the same change, with a new date. The history is public in the [repository](https://github.com/rilclesaraiva/BoomListener/commits/main/docs/privacy.md).

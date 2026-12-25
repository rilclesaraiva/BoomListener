---
title: Licenses and attributions
---

# Licenses and attributions — BoomListener

_Last updated: November 4, 2026_

## The app

BoomListener is free software, licensed under the **GNU General Public License v3.0**. You can use, study, modify and share it. The full text and the source code are at [github.com/rilclesaraiva/BoomListener](https://github.com/rilclesaraiva/BoomListener) ([LICENSE](https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE)).

## Libraries

| Library | Author | License |
|---|---|---|
| Jetpack Compose and AndroidX | Google | Apache License 2.0 |
| Material 3 and Material Icons | Google | Apache License 2.0 |
| Media3 (ExoPlayer) | Google | Apache License 2.0 |
| DataStore | Google | Apache License 2.0 |
| Kotlin and kotlinx.coroutines | JetBrains | Apache License 2.0 |
| Palette | Google | Apache License 2.0 |
| Jetpack Glance (home screen widget) | Google | Apache License 2.0 |
| Reorderable | Calvin Liang | Apache License 2.0 |
| TagLib | TagLib team | LGPL 2.1 / MPL 1.1 |
| TagLib for Android | Kyant | Apache License 2.0 |
| OkHttp | Square | Apache License 2.0 |
| WebRTC for Android (webrtc-sdk build) | LiveKit and the WebRTC project authors | BSD 3-Clause (the project page also says MIT; both are compatible with GPL-3.0) |

## Services

The app uses these services only for information. It never plays or streams music from them (see the [Privacy Policy](privacy) for what is sent to each one).

| Service | Used for | Notes |
|---|---|---|
| LRCLIB (lrclib.net) | Song lyrics | Lyrics database |
| Deezer API | Artist information | |
| MusicBrainz (MetaBrainz Foundation) | Song and artist data | CC0 |
| ListenBrainz (MetaBrainz Foundation) | Optional sending of your listening history, with your own token | Open source service |
| Cover Art Archive (MetaBrainz Foundation and Internet Archive) | Album covers | |
| STUN servers (Google, Cloudflare) | Listen together: finding your own public address | Only when you create or join a room |
| Public MQTT servers (EMQX, HiveMQ, Eclipse Mosquitto) | Listen together: phones finding each other (encrypted messages only) | Only when you create or join a room |

All trademarks belong to their owners. The app is not affiliated with or endorsed by any of these services.

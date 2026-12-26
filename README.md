# PlexQuest

**A Plex app for Meta Quest that stays out of the way: one resizable window you can watch beside everything else.**

PlexQuest is a native 2D app, not a VR scene. Put it next to your browser, shrink it into a corner, or stretch it out for a film.

## What it does

**Multitasking**
- Every screen adapts from a large window down to about 400 x 240
- Keeps playing when you click into another app, and can keep the sound going when the window is hidden
- Its own volume, so you can turn the film down under a call or another app
- Shrinks the film to a strip at the bottom while you browse for the next one
- Pauses when you take the headset off, if you like
- Appears in the system media controls; a paired keyboard works too (Space or K, J, L)

**Your library**
- Sign in with a code at plex.tv/link, with Plex Home users and PINs
- Films, shows, seasons, episodes, collections, playlists and search
- Sort, filter by genre or unwatched, and jump by letter in large libraries
- Continue watching, watched state, trailers and related titles
- Everything by an actor, director, genre or studio, one click from any title
- Your Plex watchlist, sorted by what is already in your libraries
- Quick actions on every poster: point at it, or press and hold

**Playback**
- Plays the original file when the headset can, converts only the sound when that is enough, and converts the picture last
- Audio tracks, text and picture subtitles, chapters, thumbnails while scrubbing, speed and quality
- Skip intro and credits, next episode, play all and shuffle, sleep timer
- An Up Next queue you can add to while something plays
- Fill the window, or keep the whole picture; 3D files show one eye
- Finds missing subtitles through your Plex server

Not included: music, photos, live TV, downloads.

---

## Sideloading

### Requirements
- Meta Quest 2, 3, 3S, or Pro
- Developer mode enabled on your headset (via the Meta Quest companion app)
- ADB installed on your computer, **or** use [SideQuest](https://sidequestvr.com)

### Install via ADB

```bash
# Enable USB debugging, then:
adb install app-debug.apk
```

### Install via SideQuest
1. Download the latest APK from [Releases](../../releases)
2. Drag the APK onto SideQuest while your Quest is connected

The app appears in **Unknown Sources** in your Quest library.

---

## Building from source

**Requirements:** JDK 17 and the Android SDK (or a recent Android Studio)

```bash
git clone https://github.com/dalt0n0/PlexQuest.git
cd PlexQuest

# Debug build
./gradlew assembleDebug

# Install directly to a connected Quest
./gradlew installDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

### TrueHD and DTS

Quest has no decoder for these. Without one, PlexQuest uses another track in the file if there is a match, or has the server convert the sound. To decode them on the headset, run `scripts/build-audio-decoders.sh` on Linux before building; GitHub builds do this for you. It uses FFmpeg under the LGPL: see [licenses/FFmpeg.md](licenses/FFmpeg.md).

---

## How it is put together

| Path | Purpose |
|---|---|
| [`MainActivity.kt`](app/src/main/java/com/plexquest/app/MainActivity.kt) | The window, and how the picture shares it with browsing |
| [`PlexQuestApp.kt`](app/src/main/java/com/plexquest/app/PlexQuestApp.kt) | State that outlives the window |
| [`plex/`](app/src/main/java/com/plexquest/app/plex) | Plex server and plex.tv client |
| [`data/`](app/src/main/java/com/plexquest/app/data) | Sign-in flow and settings |
| [`playback/`](app/src/main/java/com/plexquest/app/playback) | Choosing how to play a file, the player, the media session |
| [`ui/`](app/src/main/java/com/plexquest/app/ui) | Compose interface |

Your Plex token is stored in the app's private storage and sent only to plex.tv and your server. Servers on your network may use plain HTTP, so PlexQuest allows it.

---

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for setup instructions and guidelines.
See [ROADMAP.md](ROADMAP.md) for what's planned and what needs help.

---

## Legal

PlexQuest is an independent, community-built project. It is not affiliated with, endorsed by, or sponsored by Plex Inc.

Plex® is a registered trademark of Plex Inc. This app uses the publicly documented Plex Media Server HTTP API.

Licensed under the [Apache 2.0 License](LICENSE). The bundled fonts, Bricolage Grotesque and Hanken Grotesk, are under the [SIL Open Font License](licenses).

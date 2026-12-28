# PlexQuest

**A Plex app for Meta Quest that stays out of the way: one resizable window you can watch beside everything else.**

PlexQuest is a native 2D app, not a VR scene. Put it next to your browser, shrink it into a corner, or stretch it out for a film.

![Home screen, with a film to resume, a Continue watching row and recently added films](docs/screenshots/home.png)

## Screenshots

**One window, any size**

<p>
<img src="docs/screenshots/docked.png" alt="Home screen with the film docked to a strip along the bottom" width="49%">
<img src="docs/screenshots/narrow.png" alt="Home screen in a narrow window, with the menu along the bottom" width="24%">
<img src="docs/screenshots/tiny.png" alt="Player controls and a Skip intro button in a very small window" width="24%">
</p>

**Library**

| A film | A library |
|---|---|
| <img src="docs/screenshots/film.png" alt="Film page with file details, genres, studio, cast and director" width="100%"> | <img src="docs/screenshots/library.png" alt="Film library as a grid of posters, with sorting and genre filter" width="100%"> |

**Playing**

| Up Next | Sound and subtitles |
|---|---|
| <img src="docs/screenshots/up-next.png" alt="Player with the Up Next queue open" width="100%"> | <img src="docs/screenshots/tracks.png" alt="Player with the sound and subtitle choices open" width="100%"> |

These are the app's real screens, drawn by its tests on a computer. The titles are made up, and plain colours stand in for artwork and video.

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
- Decodes TrueHD and DTS sound on the headset, in builds that [include the decoder](#truehd-and-dts)
- Audio tracks, text and picture subtitles, chapters, thumbnails while scrubbing, speed and quality
- Skip intro and credits, next episode, play all and shuffle, sleep timer
- An Up Next queue you can add to while something plays
- Fill the window, or keep the whole picture; 3D files show one eye
- Finds missing subtitles through your Plex server

Not included: music, photos, live TV, downloads.

---

## Installing

There is no packaged release yet, so you need a build:

- **Build it yourself:** see [Building from source](#building-from-source).
- **Use one from GitHub:** sign in to GitHub, open the latest successful run under [Actions](../../actions/workflows/build.yml) and download its `plexquest-debug` file, kept for 14 days. Unzip it to get `app-debug.apk`.

You also need:

- A Meta Quest 2, 3, 3S or Pro. So far it has been tested on Quest 3 only.
- Developer mode, turned on in the Meta Horizon phone app
- [ADB](https://developer.android.com/tools/adb) or [SideQuest](https://sidequestvr.com) on your computer

With the headset connected by USB and debugging allowed, drag the APK onto SideQuest, or run:

```bash
adb install -r app-debug.apk
```

PlexQuest then appears under **Unknown Sources** in your Quest library.

If an update is refused because the signatures don't match, the new build came from a different computer. Uninstall the old one first; you will need to sign in again.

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

Quest has no decoder for these. Without one, PlexQuest uses another track in the file if there is a match, or has the server convert the sound. To decode them on the headset, run `scripts/build-audio-decoders.sh` on Linux, or in WSL on Windows, before building; GitHub builds do this for you. It uses FFmpeg under the LGPL: see [licenses/FFmpeg.md](licenses/FFmpeg.md).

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
